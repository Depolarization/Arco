package com.gimw.arco.domain.sync

/** 好友上报差分；[needsBootstrap]=true 时调用方必须走覆盖式全量，而不是只提交 [added]。 */
data class FriendReportDelta(
    val added: List<String>,
    val removed: List<String>,
    val needsBootstrap: Boolean,
)

/**
 * 由上次成功推送的快照与本次 uid 集合计算差分。
 * 🔴 零 Android 依赖；输入先归一去重，输出排序仅为保证提交与测试稳定。
 */
fun friendReportDelta(
    previousUids: Collection<String>?,
    currentUids: Collection<String>,
): FriendReportDelta {
    val current = currentUids.toSet()
    if (previousUids == null) {
        return FriendReportDelta(
            added = current.sorted(),
            removed = emptyList(),
            needsBootstrap = true,
        )
    }
    val previous = previousUids.toSet()
    return FriendReportDelta(
        added = (current - previous).sorted(),
        removed = (previous - current).sorted(),
        needsBootstrap = false,
    )
}

/**
 * 差分提交前的**护栏裁决**（2026-11-01 新增，修「表被清空」事故）：
 *
 * - **空列表** = 容器在、条目零——code 41 的「缺容器按失败」只拦了缺容器，这里补齐：
 *   官方按时段波动时可能给出空列表，而空 bootstrap/差分会把云端已有行**整表清光**（2026-10-31 实证）。
 *   空列表一律 no-op（不提交、不推进节流），下轮重试。
 * - **整表消失** = 快照里全部好友这次一个都不在、且没有任何新增——真实世界「好友全部同时消失」
 *   远比「官方口径波动」罕见，按可疑拒绝，保留云端拓扑行，下轮重试。
 *   （个别好友的正常增删不受影响；该护栏只挡「全部消失」这一种形状。首次报告（bootstrap）不受影响。）
 */
sealed interface FriendReportDecision {
    /** 正常提交 [delta]（[FriendReportDelta.needsBootstrap]=true 时走覆盖式 bootstrap）。 */
    data class Submit(val delta: FriendReportDelta) : FriendReportDecision

    /** 可疑变化，no-op：不提交、不推进节流、不改快照，下轮重试。 */
    data class Suspect(val reason: String) : FriendReportDecision
}

fun friendReportGuard(
    previousUids: Collection<String>?,
    currentUids: Collection<String>,
    delta: FriendReportDelta,
): FriendReportDecision {
    if (currentUids.isEmpty()) {
        return FriendReportDecision.Suspect("official list empty (submitting would wipe cloud rows)")
    }
    if (delta.needsBootstrap || previousUids.isNullOrEmpty()) {
        return FriendReportDecision.Submit(delta)
    }
    if (delta.added.isEmpty() && delta.removed.size >= previousUids.size) {
        return FriendReportDecision.Suspect(
            "full-list disappearance suspect: removed=${delta.removed.size} of ${previousUids.size}",
        )
    }
    return FriendReportDecision.Submit(delta)
}
