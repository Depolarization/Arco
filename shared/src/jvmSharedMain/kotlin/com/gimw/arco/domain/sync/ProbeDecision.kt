package com.gimw.arco.domain.sync

// 🔴 零 Android 依赖：全部判定集中在本文件，禁止散落到 UI / 数据层各处（数据文档 §10.2）。

/**
 * 探测快照：单关 levels/play_time 的两项哨兵字段 + 探测墙钟。
 */
data class ProbeSnapshot(
    val lastPlayAtSec: Long?,
    val totalPlaySeconds: Long?,
    val probedAtMs: Long,
)

/**
 * 触发全量同步的原因。
 */
enum class FullSyncReason { NONE, FIRST_RUN, CHANGED, FORCED_12H, SEASON_GAP }

data class ProbeDecision(val runFull: Boolean, val reason: FullSyncReason)

/**
 * 两段式同步的纯决策（数据文档 §10.5.2 补丁逐条落实；按优先级先命中先返回）。
 *
 * @param current 本次探测拿到的快照
 * @param cached 上一次按账号缓存的探测快照
 * @param lastFullSuccessAtMs 该账号上一次全量成功墙钟（sync_state.lastSuccessAt）
 * @param nowMs 本次墙钟
 * @param seasonCoversToday 本地赛季表是否覆盖今天（补丁 3 修法 a）
 * @param minIntervalMs 全量兜底间隔（= ArcoConstants.SYNC_MIN_INTERVAL_MS，12h）
 */
fun decideFullSync(
    current: ProbeSnapshot?,
    cached: ProbeSnapshot?,
    lastFullSuccessAtMs: Long?,
    nowMs: Long,
    seasonCoversToday: Boolean,
    minIntervalMs: Long,
): ProbeDecision {
    // 补丁（§10.2「首次安装 / 无本地缓存 ⇒ 直接全量」）：
    // 首次探测或无历史缓存可比，直接全量。current=null = 接口本次没给该关条目，同样按首次处理。
    if (current == null || cached == null) {
        return ProbeDecision(true, FullSyncReason.FIRST_RUN)
    }

    // 补丁 3（修法 a）：本地赛季表未覆盖今天 ⇒ 强制全量。
    // 保证新赛季首日 S6 公告抓取必跑、赛季边界必刷新、段位桶必重算，不等 12h 兜底。
    if (!seasonCoversToday) {
        return ProbeDecision(true, FullSyncReason.SEASON_GAP)
    }

    // 补丁（§10.2「距上次成功全量 ≥ 12h ⇒ 无论探测结果强制全量」）：防探测本身失灵。
    if (lastFullSuccessAtMs == null || nowMs - lastFullSuccessAtMs >= minIntervalMs) {
        return ProbeDecision(true, FullSyncReason.FORCED_12H)
    }

    // 补丁（§10.2「f4 变化 或 f5 增长 ⇒ 有新游玩」）：任一字段不同即判定数据已变。
    // 🔴 2026-12-13（新关卡迁移）修正「f5 单调不减」的旧假设：f5 是**按关卡**累计的，
    //    换关卡（7027512957 → 33023432589）后会从 1,620,446 秒直接掉到 1,268 秒。
    //    因此判据必须是 `!=`（下降也算变化），不能写成「变大才算」；本函数本来就用 `!=`，
    //    这次只是把注释与测试补齐，逻辑不变。
    if (current.lastPlayAtSec != cached.lastPlayAtSec ||
        current.totalPlaySeconds != cached.totalPlaySeconds
    ) {
        return ProbeDecision(true, FullSyncReason.CHANGED)
    }

    // 无任何变化：跳过全量，省下 S1–S7（约 6–8 个请求，含上云写操作）。
    return ProbeDecision(false, FullSyncReason.NONE)
}
