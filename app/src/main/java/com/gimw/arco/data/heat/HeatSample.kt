package com.gimw.arco.data.heat

/**
 * 热度时间序列的一行采样（数据文档：热度/推荐率调研）。
 *
 * 🔴 hotScore / goodRatePct 可空：官方当日无数据时返回字面量 `--`（2026-10-15 实测），
 * 该缺口必须原样保留为 null，禁止补 0——补 0 会让趋势图把「没数据」画成「热度归零」。
 */
data class HeatSample(
    val day: String,
    val hotScore: Int?,
    val goodRatePct: Double?,
)
