// 用户设置的持久层（T9 §7）：与窗口偏好解耦，便于后续设置项扩展。
// 🔴 只存「用户选了什么」，派生计算一律交给上游纯函数；本文件不碰 Room / 时间口径。
package com.gimw.arco.data.settings

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.gimw.arco.domain.sync.backupEnabledFromLegacyInterval
import com.gimw.arco.platform.ArcoDataStores
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/** 天的分界默认值（D12：原神换日时间 4 点）；全工程引用此常量，禁止各处再写字面量 4。 */
const val DEFAULT_BOUNDARY_HOUR = 4

/** R-06：「忽略完成对局」默认打开——只影响可见性，本地/云端照常存储、照常上传。 */
const val DEFAULT_IGNORE_FINISHED = true

/** 端外天梯上榜开关默认开（方案 §2.5：用户没表态过就默认上榜，反隐私设计要先动它）。 */
const val DEFAULT_LADDER_VISIBLE = true

class SettingsPreferences internal constructor() {

    /** 见 [cachedCloudBackupEnabled]：进程内最近一次读到的值，仅作 UI 初值，不参与任何判定。 */
    private val backupCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    private val ladderCache = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    private val store = ArcoDataStores.settings

    /** 天分界小时（0 或 4）；键缺失 ⇒ 默认 [DEFAULT_BOUNDARY_HOUR]。 */
    val dayBoundaryHour: Flow<Int> = store.data.map { prefs ->
        prefs[Keys.DAY_BOUNDARY_HOUR] ?: DEFAULT_BOUNDARY_HOUR
    }

    suspend fun setDayBoundaryHour(hour: Int) {
        store.edit { prefs -> prefs[Keys.DAY_BOUNDARY_HOUR] = hour }
    }

    /** 是否忽略完成对局（R-06）；键缺失 ⇒ 默认 [DEFAULT_IGNORE_FINISHED]。纯可见性开关，不碰数据链路。 */
    val ignoreFinished: Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.IGNORE_FINISHED] ?: DEFAULT_IGNORE_FINISHED
    }

    suspend fun setIgnoreFinished(value: Boolean) {
        store.edit { prefs -> prefs[Keys.IGNORE_FINISHED] = value }
    }

    /**
     * 该账号上次**云端**同步成功的墙钟；null = 从未同步过。
     *
     * 🔴 按 gameUid 分键：多账号各自计时，切号不会互相"蹭"掉彼此的到期窗口。
     */
    fun lastCloudSyncAtMs(gameUid: String): Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.cloudSyncAt(gameUid)]
    }

    suspend fun setLastCloudSyncAtMs(gameUid: String, atMs: Long) {
        store.edit { prefs -> prefs[Keys.cloudSyncAt(gameUid)] = atMs }
    }

    /**
     * 「云端备份」总闸（spec §1.1 唯一保留的用户控件）：关 ⇒ 上行/下行**一个请求都不发**。
     *
     * 🔴 **按账号独立**（2026-10-19 用户裁决）：这是**唯一**可能在不同账号间不一致的设置项
     *    （「天的分界」「忽略完成对局」是全局共享的）。A 号关掉备份不影响 B 号。
     * 🔴 读路径的兜底顺序：本账号键 → 旧全局键（[Keys.CLOUD_BACKUP_ENABLED]）→ 旧档位键归一 → 默认开。
     *    后两级是**只读兜底**，不是迁移框架：用户第一次拨这个账号的开关就写本账号键，从此只认它。
     *    保留兜底的理由是隐私：若直接默认「开」，升级后会把当初主动关掉备份的用户静默打开。
     */
    fun cloudBackupEnabled(gameUid: String): Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.cloudBackupEnabled(gameUid)]
            ?: legacyGlobalOrNull(prefs, Keys.CLOUD_BACKUP_ENABLED)
            ?: backupEnabledFromLegacyInterval(prefs[Keys.CLOUD_SYNC_INTERVAL_DAYS])
    }.onEach { backupCache[gameUid] = it }

    /**
     * 本进程**最近一次读到的**该账号备份开关值；UI 用它作 `collectAsStateWithLifecycle` 的初值。
     *
     * 🔴 为什么需要：切号时 flow 会重新订阅，若初值仍写常量 `true`，会先渲染「开」再跳到真实值
     *    （= 用户看到的「开关重新选中」）。用上次读到的值作初值，切回已看过的账号就不再闪。
     */
    fun cachedCloudBackupEnabled(gameUid: String): Boolean? = backupCache[gameUid]

    suspend fun setCloudBackupEnabled(gameUid: String, value: Boolean) {
        store.edit { prefs ->
            prefs[Keys.cloudBackupEnabled(gameUid)] = value
            // 🔴 2026-10-22（湖北 IP 事件残留 1）：从此刻起旧全局键不再兜底。
            prefs[Keys.LEGACY_GLOBAL_CONSUMED] = true
        }
    }

    /**
     * 该账号上次**下行恢复**成功的墙钟；null = 本设备/账号从未恢复过 ⇒ 首启/换号必做一次。
     *
     * 🔴 与 [lastCloudSyncAtMs]（上行计时）**分家**：合并上行 10min 一跑，会把上行时间戳
     *    刷得每 10 分钟就前进一次；若两者共用一个键，12h 的下行节流会被上行“捎带”成永不到期。
     */
    fun lastCloudRestoreAtMs(gameUid: String): Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.cloudRestoreAt(gameUid)]
    }

    suspend fun setLastCloudRestoreAtMs(gameUid: String, atMs: Long) {
        store.edit { prefs -> prefs[Keys.cloudRestoreAt(gameUid)] = atMs }
    }

    /**
     * 上次**因事件**（获焦 / resume）触发同步的墙钟；null = 从未因事件同步过。
     *
     * 🔴 纯本地节流钟，不是档位也不影响云端：只用来判 [shouldTriggerEventSync] 的 10min 冷却。
     *    启动与账号激活路径**不**写这里（否则会把刚启动的那次白算成事件同步）。
     */
    val lastEventSyncAtMs: Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.LAST_EVENT_SYNC_AT]
    }

    suspend fun setLastEventSyncAtMs(atMs: Long) {
        store.edit { prefs -> prefs[Keys.LAST_EVENT_SYNC_AT] = atMs }
    }

    /**
     * 端外天梯上榜开关（方案 §2.5）；**按账号独立**（2026-10-19 用户裁决）。
     * 键缺失 ⇒ 旧全局键 → 默认 [DEFAULT_LADDER_VISIBLE]（true，开榜）。
     *
     * 🔴 **与「云端备份」的耦合刻意不在本 Flow 内做**：云端备份关 ⇒ 有效值恒为 false，
     *    但那是**产品语义（UI 置灰 + 客户端补一次下榜 RPC）**，判定归上层，别把两个独立开关
     *    在持久层揉成一个值——否则用户重新打开备份时会连同他当初的选择一起被抹掉。
     *    本 Flow 只如实反映「用户选了什么」，读取方负责 `cloudBackupEnabled && ladderVisible` 的合取。
     *
     * 🔴 本开关**不直接写云**：它是本地偏好，切换时由 UI 经 `SyncOrchestrator.setLadderVisibility` 上行。
     */
    fun ladderVisible(gameUid: String): Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.ladderVisible(gameUid)]
            ?: legacyGlobalOrNull(prefs, Keys.LADDER_VISIBLE)
            ?: DEFAULT_LADDER_VISIBLE
    }.onEach { ladderCache[gameUid] = it }

    /** 同 [cachedCloudBackupEnabled]，用于「参与端外天梯」开关。 */
    fun cachedLadderVisible(gameUid: String): Boolean? = ladderCache[gameUid]

    suspend fun setLadderVisible(gameUid: String, value: Boolean) {
        store.edit { prefs ->
            prefs[Keys.ladderVisible(gameUid)] = value
            // 🔴 2026-10-22（湖北 IP 事件残留 1）：从此刻起旧全局键不再兜底。
            prefs[Keys.LEGACY_GLOBAL_CONSUMED] = true
        }
    }

    /**
     * 把旧**全局**键的值一次性落到**每个** [gameUids] 自己的键上（升级迁移），此后全球键永久失效。
     *
     * 🔴 2026-10-22（湖北 IP 事件残留 1）：此前 `cloudBackupEnabled` / `ladderVisible` 对
     *    「per-uid 键缺失」是**永久**回退到旧全局键的 ⇒ 从旧版本升级后**新加**的账号
     *    会继承旧账号那两个开关的值（跨账号残留，与 T6 同族）。
     *    修法：全球键只允许被消费一次 —— 由 AppGate 启动时对**全部已保存账号**调本方法，
     *    把值搬进各自自己的键并置位 [Keys.LEGACY_GLOBAL_CONSUMED]；之后任何账号都不再兜底。
     * 🔴 **必须覆盖全部账号，不能只搬活跃账号**：非活跃账号同样可能只有全局键没有自己的键，
     *    只搬活跃账号会把它们的设置从「继承全局值」打落成「默认值」= 引入新回归。
     * 🔴 不清除旧全局键本身（回滚老版本仍要能读出用户原档位），只用消费标记让它失效。
     * 🔴 只搬「全局布尔键」，**不搬** `CLOUD_SYNC_INTERVAL_DAYS` 派生值（那条本就是废弃档位迁移）。
     */
    suspend fun claimLegacyGlobalForAll(gameUids: List<String>) {
        if (gameUids.isEmpty()) return
        store.edit { prefs ->
            if (prefs[Keys.LEGACY_GLOBAL_CONSUMED] == true) return@edit
            val legacyLadder = prefs[Keys.LADDER_VISIBLE]
            val legacyBackup = prefs[Keys.CLOUD_BACKUP_ENABLED]
            for (uid in gameUids) {
                if (legacyLadder != null && prefs[Keys.ladderVisible(uid)] == null) {
                    prefs[Keys.ladderVisible(uid)] = legacyLadder
                }
                if (legacyBackup != null && prefs[Keys.cloudBackupEnabled(uid)] == null) {
                    prefs[Keys.cloudBackupEnabled(uid)] = legacyBackup
                }
            }
            prefs[Keys.LEGACY_GLOBAL_CONSUMED] = true
        }
    }
}

/**
 * 旧**全局**键的一次性兜底读取（2026-10-22，湖北 IP 事件残留 1）。
 *
 * 🔴 语义：全局键只能被消费**一次**。已置位 [Keys.LEGACY_GLOBAL_CONSUMED]（某账号拨过开关，
 *    或 AppGate 启动时已为活跃账号做完迁移）⇒ 恒返回 null，此后新账号一律走默认值，
 *    **不再继承旧账号的设置**。
 * 🔴 为什么不直接删全局键：回滚老版本仍要能读出用户原档位，故只让它失效、不清除。
 */
private fun legacyGlobalOrNull(prefs: Preferences, key: Preferences.Key<Boolean>): Boolean? {
    if (prefs[Keys.LEGACY_GLOBAL_CONSUMED] == true) return null
    return prefs[key]
}

private object Keys {
    val DAY_BOUNDARY_HOUR = intPreferencesKey("day_boundary_hour")
    val IGNORE_FINISHED = booleanPreferencesKey("ignore_finished")
    /**
     * 🔴 已废（spec §1.6）：只被 [cloudBackupEnabled] 的存量迁移**只读**消费。
     * 永不清除——回滚老版本仍能读出用户原档位。
     */
    val CLOUD_SYNC_INTERVAL_DAYS = intPreferencesKey("cloud_sync_interval_days")
    /** 🔴 旧**全局**键，只作新账号键缺失时的只读兜底（见 [cloudBackupEnabled]）。 */
    val CLOUD_BACKUP_ENABLED = booleanPreferencesKey("cloud_backup_enabled")
    val LAST_EVENT_SYNC_AT = longPreferencesKey("last_event_sync_at")

    /** 🔴 旧**全局**键，只作新账号键缺失时的只读兜底（见 [ladderVisible]）。 */
    val LADDER_VISIBLE = booleanPreferencesKey("ladder_visible")

    /**
     * 旧全局键的**一次性**消费标记（2026-10-22，湖北 IP 事件残留 1）。
     * 置位后 [legacyGlobalOrNull] 恒返回 null ⇒ 全球键永久退出兜底，
     * 但从不清除全局键本身（回滚老版本仍要能读出用户原档位）。
     */
    val LEGACY_GLOBAL_CONSUMED = booleanPreferencesKey("legacy_global_consumed")

    /** 动态键：每个 gameUid 一份「云端备份」总闸。 */
    fun cloudBackupEnabled(gameUid: String) = booleanPreferencesKey("cloud_backup_enabled_$gameUid")

    /** 动态键：每个 gameUid 一份端外天梯上榜开关。 */
    fun ladderVisible(gameUid: String) = booleanPreferencesKey("ladder_visible_$gameUid")

    /** 动态键：每个 gameUid 一条上次云端同步时刻。 */
    fun cloudSyncAt(gameUid: String) = longPreferencesKey("cloud_sync_at_$gameUid")

    /** 动态键：每个 gameUid 一条上次云端**下行恢复**时刻（与上行计时分家）。 */
    fun cloudRestoreAt(gameUid: String) = longPreferencesKey("cloud_restore_at_$gameUid")
}

/**
 * 🔴 W5b：`Any?` 容错工厂（照 `ArcoDatabase.getInstance` 先例，语义同 [com.gimw.arco.data.window.WindowPreferences]）：
 * androidMain actual 传 Context 就用它、传平台无关句柄则回退已装 application Context；desktopMain actual 忽略参数。
 */
expect fun SettingsPreferences(context: Any? = null): SettingsPreferences
