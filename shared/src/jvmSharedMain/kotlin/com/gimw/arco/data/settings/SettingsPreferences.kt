// 用户设置的持久层（T9 §7）：与窗口偏好解耦，便于后续设置项扩展。
// 🔴 只存「用户选了什么」，派生计算一律交给上游纯函数；本文件不碰 Room / 时间口径。
package com.gimw.arco.data.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.gimw.arco.domain.sync.backupEnabledFromLegacyInterval
import com.gimw.arco.platform.ArcoDataStores
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 天的分界默认值（D12：原神换日时间 4 点）；全工程引用此常量，禁止各处再写字面量 4。 */
const val DEFAULT_BOUNDARY_HOUR = 4

/** R-06：「忽略完成对局」默认打开——只影响可见性，本地/云端照常存储、照常上传。 */
const val DEFAULT_IGNORE_FINISHED = true

/** 端外天梯上榜开关默认开（方案 §2.5：用户没表态过就默认上榜，反隐私设计要先动它）。 */
const val DEFAULT_LADDER_VISIBLE = true

class SettingsPreferences internal constructor() {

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
     * 🔴 存量迁移（spec §1.6）：新键缺失 ⇒ 读旧键 [Keys.CLOUD_SYNC_INTERVAL_DAYS] 经
     *    [backupEnabledFromLegacyInterval] 归一（1/3/7/20 → 开，0 → 关，缺失/未知 → 开）。
     *    用户第一次写新键即固化；旧键**不清除**（留着只读、不再消费），回滚老版本仍能读。
     */
    val cloudBackupEnabled: Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.CLOUD_BACKUP_ENABLED]
            ?: backupEnabledFromLegacyInterval(prefs[Keys.CLOUD_SYNC_INTERVAL_DAYS])
    }

    suspend fun setCloudBackupEnabled(value: Boolean) {
        store.edit { prefs -> prefs[Keys.CLOUD_BACKUP_ENABLED] = value }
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
     * 端外天梯上榜开关（方案 §2.5）；键缺失 ⇒ 默认 [DEFAULT_LADDER_VISIBLE]（true，开榜）。
     *
     * 🔴 **与「云端备份」的耦合刻意不在本 Flow 内做**：云端备份关 ⇒ 有效值恒为 false，
     *    但那是**产品语义（UI 置灰 + 客户端补一次下榜 RPC）**，判定归上层，别把两个独立开关
     *    在持久层揉成一个值——否则用户重新打开备份时会连同他当初的选择一起被抹掉。
     *    本 Flow 只如实反映「用户选了什么」，读取方负责 `cloudBackupEnabled && ladderVisible` 的合取。
     *
     * 🔴 本开关**不直接写云**：它是本地偏好，切换时由 UI 直连 `CloudGateway.setLadderVisibility`
     *    （可见性专线，不受同步窗口 / 合并上行门控）。
     */
    val ladderVisible: Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.LADDER_VISIBLE] ?: DEFAULT_LADDER_VISIBLE
    }

    suspend fun setLadderVisible(value: Boolean) {
        store.edit { prefs -> prefs[Keys.LADDER_VISIBLE] = value }
    }
}

private object Keys {
    val DAY_BOUNDARY_HOUR = intPreferencesKey("day_boundary_hour")
    val IGNORE_FINISHED = booleanPreferencesKey("ignore_finished")
    /**
     * 🔴 已废（spec §1.6）：只被 [cloudBackupEnabled] 的存量迁移**只读**消费。
     * 永不清除——回滚老版本仍能读出用户原档位。
     */
    val CLOUD_SYNC_INTERVAL_DAYS = intPreferencesKey("cloud_sync_interval_days")
    val CLOUD_BACKUP_ENABLED = booleanPreferencesKey("cloud_backup_enabled")
    val LAST_EVENT_SYNC_AT = longPreferencesKey("last_event_sync_at")

    /** 端外天梯上榜开关（方案 §2.5）；缺失 ⇒ [DEFAULT_LADDER_VISIBLE]。 */
    val LADDER_VISIBLE = booleanPreferencesKey("ladder_visible")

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
