package com.gimw.arco.domain.stats

/** 结果语义（规格 §4.3 recordResultMap 的值域）；未命中映射时为 null=「未知」。 */
object MatchResults {
    const val WIN = "WIN"
    const val LOSE = "LOSE"
    const val FINISHED = "FINISHED"
    const val UNFINISHED = "UNFINISHED"
}

/**
 * 分析层入参模型（规格 §6.1）：不依赖 Room Entity，字段来自 §4.3 语义层映射。
 *
 * @param playAt 结算时刻，epoch 秒，按 Asia/Shanghai 语义解释
 * @param result WIN / LOSE / FINISHED / UNFINISHED；null = 未知（不进任何分母）
 */
data class Match(
    val playAt: Long,
    val kill: Int? = null,
    val death: Int? = null,
    val assist: Int? = null,
    val result: String? = null,
)
