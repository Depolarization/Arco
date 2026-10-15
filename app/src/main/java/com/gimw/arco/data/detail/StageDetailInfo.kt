package com.gimw.arco.data.detail

/**
 * 奇域详情页「关卡信息」字段面（`level/full/info` → `level_detail`，免登录实测 2026-10-15）。
 *
 * 🔴 诚实性：官方没给的字段一律 null，禁止补 ""/0/占位——UI 需要区分「没有」与「是 0」。
 * 热度/推荐率不在这里：由 T1 的 LevelHeatClient/HeatRepository 单独提供，勿重复实现。
 */
data class StageDetailInfo(
    val levelName: String?,
    val levelIntro: String?,
    val desc: String?,
    val playType: String?,
    val playTags: List<String>?,
    val limitPlayNumMin: Int?,
    val limitPlayNumMax: Int?,
    val showLimitPlayNumStr: String?,
    val coverImgUrl: String?,
    val imageUrls: List<String>?,
    /** 更新日志，与详情同一次 `level/full/info` 请求取回（见 DetailRepository.loadDetail）。 */
    val updates: List<UpdateEntry> = emptyList(),
)
