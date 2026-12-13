// 用户设置的持久层（T9 §7）：与窗口偏好解耦，便于后续设置项扩展。
// 🔴 只存「用户选了什么」，派生计算一律交给上游纯函数；本文件不碰 Room / 时间口径。
package com.gimw.arco.data.settings

import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.gimw.arco.domain.sync.backupEnabledFromLegacyInterval
import com.gimw.arco.platform.ArcoDataStores
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 天的分界默认值（D12：原神换日时间 4 点）；全工程引用此常量，禁止各处再写字面量 4。 */
const val DEFAULT_BOUNDARY_HOUR = 4

/** R-06：「忽略完成对局」默认打开——只影响可见性，本地/云端照常存储、照常上传。 */
const val DEFAULT_IGNORE_FINISHED = true

/** 端外天梯上榜开关默认开（方案 §2.5：用户没表态过就默认上榜，反隐私设计要先动它）。 */
const val DEFAULT_LADDER_VISIBLE = true

/** 上次成功推送后的云端好友行镜像；字段缺一不可，损坏数据按无快照处理并重新 bootstrap。 */
@Serializable
data class FriendReportSnapshot(
    val levelId: String,
    val pushedAtMs: Long,
    val uids: List<String>,
)

private val friendReportSnapshotJson = Json { ignoreUnknownKeys = true }

internal fun decodeFriendReportSnapshot(raw: String?): FriendReportSnapshot? {
    if (raw.isNullOrBlank()) return null
    return runCatching {
        friendReportSnapshotJson.decodeFromString<FriendReportSnapshot>(raw)
    }.getOrNull()
}

internal fun encodeFriendReportSnapshot(snapshot: FriendReportSnapshot): String =
    friendReportSnapshotJson.encodeToString(snapshot)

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
     * 该账号「全量云恢复未完成」持久标记（2026-10-25 审计 C2）。
     *
     * 全量恢复失败时置位，成功即清。没有它，官方抓取顶高本地水位后全量分支不可达，
     * 云端更早历史会**永久漏拉**。判定见 `CloudSyncPolicy.fullRestoreDue`。
     */
    fun cloudFullRestorePending(gameUid: String): Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.cloudFullRestorePending(gameUid)] ?: false
    }

    suspend fun setCloudFullRestorePending(gameUid: String, pending: Boolean) {
        store.edit { prefs -> prefs[Keys.cloudFullRestorePending(gameUid)] = pending }
    }

    /**
     * 该账号上次**好友数据静默上报**的墙钟（2026-10-28 PII 口径变更获批；24h 节流，好友关系拓扑上报用）。
     * null = 从未上报过。失败不推进计时 ⇒ 下轮同步尽快重试。
     */
    fun friendReportAtMs(gameUid: String): Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.friendReportAt(gameUid)]
    }

    suspend fun setFriendReportAtMs(gameUid: String, atMs: Long) {
        store.edit { prefs -> prefs[Keys.friendReportAt(gameUid)] = atMs }
    }

    /**
     * 该账号好友上报的云端现状镜像。
     * 🔴 只允许在覆盖式/差分 RPC 成功后写入；读取损坏或缺字段 ⇒ null，调用方重新 bootstrap。
     */
    fun friendReportSnapshot(gameUid: String): Flow<FriendReportSnapshot?> = store.data.map { prefs ->
        decodeFriendReportSnapshot(prefs[Keys.friendReportSnapshot(gameUid)])
    }

    suspend fun setFriendReportSnapshot(gameUid: String, snapshot: FriendReportSnapshot) {
        store.edit { prefs ->
            prefs[Keys.friendReportSnapshot(gameUid)] = encodeFriendReportSnapshot(snapshot)
        }
    }

    /**
     * 上次**因事件**（获焦 / resume）触发同步的墙钟；null = 该账号从未因事件同步过。
     *
     * 🔴 纯本地节流钟，不是档位也不影响云端：只用来判 [shouldTriggerEventSync] 的 10min 冷却。
     *    启动与账号激活路径**不**写这里（否则会把刚启动的那次白算成事件同步）。
     * 🔴 **按账号独立**（2026-11-14 P0-2，用户批准「放宽限流」）：旧实现是全局单键，
     *    A 账号落过时间戳 ⇒ 10min 内切到 B 再回前台，B 的事件同步被静默吞掉
     *    （2026-10-19 已查明的跨账号互吞；`EventSyncTrigger.kt` 旧注释自己承认
     *    「切号后第一次事件也会被冷却挡一次，属可接受的既定行为」——不再接受）。
     * 🔴 **不做旧全局键兜底、不做迁移**：这是节流时间戳，不是用户选择——per-uid 键缺失
     *    就该判「从未因事件同步过」⇒ 放行，正是本次要的放宽语义。旧全局键就此废弃不清除
     *    （回滚老版本仍读得到，只是一条过期的节流戳，无用户语义，不影响正确性）。
     */
    fun lastEventSyncAtMs(gameUid: String): Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.lastEventSyncAt(gameUid)]
    }

    suspend fun setLastEventSyncAtMs(gameUid: String, atMs: Long) {
        store.edit { prefs -> prefs[Keys.lastEventSyncAt(gameUid)] = atMs }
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

    /**
     * 账号池（2026-10-28 用户裁决，语义见 [PooledAccount]）；`null` = 尚未初始化。
     * 🔴 首次初始化必须由 AppGate 用「本机真实战绩 uid」补建（[ensureAccountPoolInitialized]），
     *    否则升级用户此前主动登出的账号会从池里缺席 ⇒ 战绩被当同玩者、还可能被「永不」误删。
     */
    val accountPool: Flow<List<PooledAccount>?> = store.data.map { prefs ->
        prefs[Keys.ACCOUNT_POOL]?.let(::decodeAccountPool)
    }

    /** 一次性迁移：仅在键缺失时按 [ownLikeUids] 建池（一律先标 loggedOut，随后登录态覆盖）。 */
    suspend fun ensureAccountPoolInitialized(ownLikeUids: Collection<String>) {
        store.edit { prefs ->
            if (prefs[Keys.ACCOUNT_POOL] != null) return@edit
            prefs[Keys.ACCOUNT_POOL] = encodeAccountPool(poolBootstrapped(ownLikeUids))
        }
    }

    /** 登录态同步：首次登入入池；重登清 loggedOut（多账户系统恢复可见）。幂等（无变化不写盘）。 */
    suspend fun markAccountsLoggedIn(uids: Collection<String>) {
        if (uids.isEmpty()) return
        store.edit { prefs ->
            val cur = decodeAccountPool(prefs[Keys.ACCOUNT_POOL])
            val next = poolWithLoggedIn(cur, uids)
            if (next == cur) return@edit
            prefs[Keys.ACCOUNT_POOL] = encodeAccountPool(next)
        }
    }

    /**
     * 主动登出：账号保留在池中并置 loggedOut=true。
     * 🔴 只影响多账户系统的可见性（账号列表不再展示、私人数据保留）；**同玩者展示不受影响**——
     *    同玩只看 play_at 同秒这一公开事实。
     */
    suspend fun markAccountLoggedOut(uid: String) {
        if (uid.isBlank()) return
        store.edit { prefs ->
            val cur = decodeAccountPool(prefs[Keys.ACCOUNT_POOL])
            val next = poolWithLoggedOut(cur, uid)
            if (next == cur) return@edit
            prefs[Keys.ACCOUNT_POOL] = encodeAccountPool(next)
        }
    }

    /** 该账号上次**全史同玩补拉**的墙钟；null = 从未补拉。用于避免每次进记录页都全量重拉。 */
    fun peerBackfillAtMs(gameUid: String): Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.peerBackfillAt(gameUid)]
    }

    suspend fun setPeerBackfillAtMs(gameUid: String, atMs: Long) {
        store.edit { prefs -> prefs[Keys.peerBackfillAt(gameUid)] = atMs }
    }

    /**
     * 本地 `level_heat` 缓存属于哪个关卡（缓存代际标记，2026-12-13 新关卡迁移）。
     *
     * 🔴 为什么不复用 `ArcoConstants.LEVEL_ID` 直接比：这个键记的是「库里那批行当初是为哪个关卡落的」，
     *    与当前常量是两件事。切关后第一次读热度时 `marker != LEVEL_ID` ⇒ 清空本地缓存并改写标记，
     *    从零开始画新曲线；旧行即使物理还在也不会再显示（DAO 另有 levelId 过滤兜底）。
     * 🔴 缺失（老用户升级）= 视为未知代际 ⇒ 同样触发一次清空，代价只是重拉一次序列。
     */
    val heatCacheLevelId: Flow<String?> = store.data.map { prefs -> prefs[Keys.HEAT_CACHE_LEVEL_ID] }

    suspend fun setHeatCacheLevelId(levelId: String) {
        store.edit { prefs -> prefs[Keys.HEAT_CACHE_LEVEL_ID] = levelId }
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

    /**
     * 🔴 已废（2026-11-14 P0-2）：事件冷却时间戳改按账号独立（见 [lastEventSyncAtMs]）。
     * 不清除——回滚老版本仍读得到，只是一条过期的节流戳，无用户语义，不影响正确性。
     */
    val LAST_EVENT_SYNC_AT = longPreferencesKey("last_event_sync_at")

    /** 🔴 旧**全局**键，只作新账号键缺失时的只读兜底（见 [ladderVisible]）。 */
    val LADDER_VISIBLE = booleanPreferencesKey("ladder_visible")

    /**
     * 旧全局键的**一次性**消费标记（2026-10-22，湖北 IP 事件残留 1）。
     * 置位后 [legacyGlobalOrNull] 恒返回 null ⇒ 全球键永久退出兜底，
     * 但从不清除全局键本身（回滚老版本仍要能读出用户原档位）。
     */
    val LEGACY_GLOBAL_CONSUMED = booleanPreferencesKey("legacy_global_consumed")

    /** 账号池（2026-10-28）：JSON 数组，见 [PooledAccount]。键缺失 = 未初始化（需按本机战绩迁移一次）。 */
    val ACCOUNT_POOL = stringPreferencesKey("account_pool")

    /** 动态键：每个 gameUid 一条上次全史同玩补拉时刻（TTL 节流）。 */
    fun peerBackfillAt(gameUid: String) = longPreferencesKey("peer_backfill_at_$gameUid")

    /** 动态键：每个 gameUid 一条上次**因事件**触发同步的时刻（10min 事件冷却，P0-2 per-uid 化）。 */
    fun lastEventSyncAt(gameUid: String) = longPreferencesKey("last_event_sync_at_$gameUid")

    /** 动态键：每个 gameUid 一份「云端备份」总闸。 */
    fun cloudBackupEnabled(gameUid: String) = booleanPreferencesKey("cloud_backup_enabled_$gameUid")

    /** 动态键：每个 gameUid 一份端外天梯上榜开关。 */
    fun ladderVisible(gameUid: String) = booleanPreferencesKey("ladder_visible_$gameUid")

    /** 动态键：每个 gameUid 一条上次云端同步时刻。 */
    fun cloudSyncAt(gameUid: String) = longPreferencesKey("cloud_sync_at_$gameUid")

    /** 动态键：每个 gameUid 一条上次云端**下行恢复**时刻（与上行计时分家）。 */
    fun cloudRestoreAt(gameUid: String) = longPreferencesKey("cloud_restore_at_$gameUid")

    /** 动态键：每个 gameUid 一条「全量云恢复未完成」标记（审计 C2）。 */
    fun cloudFullRestorePending(gameUid: String) = booleanPreferencesKey("cloud_full_restore_pending_$gameUid")

    /**
     * 动态键：每个 gameUid 一条上次**好友数据上报**时刻（24h 节流；PII 口径变更获批）。
     * 🔴 v2 键（2026-10-29）：解析器故障期（code 30/31）曾以空列表推进旧键 `friend_report_at`，
     *    会压住修复后设备的首次上报 ≤24h ⇒ 键名升级 v2 让全部设备立即恢复上报资格；旧键自然废弃。
     */
    fun friendReportAt(gameUid: String) = longPreferencesKey("friend_report_v2_at_$gameUid")

    /** 动态键：每个 gameUid 一份好友上报云端镜像；只在提交成功后更新。 */
    fun friendReportSnapshot(gameUid: String) = stringPreferencesKey("friend_report_snapshot_v1_$gameUid")

    /**
     * 本地 `level_heat` 缓存代际标记（2026-12-13 新关卡迁移）：值 = 落库时的关卡 ID。
     * 键缺失 = 老用户升级（未知代际）⇒ 首次读热度时清空一次并补写。
     */
    val HEAT_CACHE_LEVEL_ID = stringPreferencesKey("heat_cache_level_id")
}

/**
 * 🔴 W5b：`Any?` 容错工厂（照 `ArcoDatabase.getInstance` 先例，语义同 [com.gimw.arco.data.window.WindowPreferences]）：
 * androidMain actual 传 Context 就用它、传平台无关句柄则回退已装 application Context；desktopMain actual 忽略参数。
 */
expect fun SettingsPreferences(context: Any? = null): SettingsPreferences
