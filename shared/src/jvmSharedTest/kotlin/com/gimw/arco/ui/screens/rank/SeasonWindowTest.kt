package com.gimw.arco.ui.screens.rank

import com.gimw.arco.data.local.entity.SeasonEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 🔴 赛季时间区间的唯一口径回归闸（2026-10-18 用户裁决，规格 §2.3.1）：
 * **从逻辑到 UI 的赛季时间区间一律用「赛季完整阶段」（whole），赛季交接无断档。**
 *
 * 为什么必须有这组用例：`playStart..playEnd` 与 `wholeStart..wholeEnd` 之间夹着
 * 「本季展示期 + 下季准备期」。只按 play 判定会在那段区间里判错季，
 * 进而让段位页/天梯页显示错赛季、让算分丢对局（线上实测丢 60 局 / 7 人）。
 */
class SeasonWindowTest {

    private fun season(
        key: String,
        prepStart: Long?, prepEnd: Long?,
        playStart: Long?, playEnd: Long?,
        showStart: Long?, showEnd: Long?,
        wholeStart: Long?,
        wholeEnd: Long?,
    ) = SeasonEntity(
        seasonKey = key,
        name = key,
        versionLabel = key.substringBefore('-'),
        prepStart = prepStart, prepEnd = prepEnd,
        playStart = playStart, playEnd = playEnd,
        showStart = showStart, showEnd = showEnd,
        wholeStart = wholeStart, wholeEnd = wholeEnd,
        annId = null,
        source = "OFFICIAL",
        parsedBy = 1,
        capturedAt = 0L,
    )

    /**
     * 与线上真实数据同形的两个赛季（UTC epoch 取自 `arco_seasons`）：
     * 7.0 准备 08-11 22:00 / 游玩 08-13 02:00 ~ 09-21 19:59 / 展示 ~ 09-22 23:00 / whole 同界
     * 7.1 whole 起点 == 7.0 whole 终点（gap = 0）
     */
    private val s70 = season(
        key = "7.0-幻演赛季",
        prepStart = 1786485600, prepEnd = 1786586340,
        playStart = 1786586400, playEnd = 1790020740,
        showStart = 1790020800, showEnd = 1790118000,
        wholeStart = 1786485600, wholeEnd = 1790118000,
    )
    private val s71 = season(
        key = "7.1-霄练赛季",
        prepStart = 1790118000, prepEnd = 1790215140,
        playStart = 1790215200, playEnd = 1793649540,
        showStart = 1793649600, showEnd = 1793743200,
        wholeStart = 1790118000, wholeEnd = 1793743200,
    )
    private val all = listOf(s70, s71)

    @Test
    fun playingPeriodResolvesToOwnSeason() {
        // 7.0 游玩期中段
        assertEquals("7.0-幻演赛季", currentSeasonOf(all, 1788000000L)?.seasonKey)
        // 7.1 游玩期中段
        assertEquals("7.1-霄练赛季", currentSeasonOf(all, 1791000000L)?.seasonKey)
    }

    /**
     * 🔴 **本用例是这条裁决的核心**：7.0 展示期（play_end 之后、whole_end 之前）
     * 仍必须判为 7.0。旧实现（只看 play）会退化到「playStart 最大者」= 7.1，属于错判。
     */
    @Test
    fun showPeriodStillBelongsToThatSeason_notNextSeason() {
        // 1790020740 = 7.0 游玩期结束；1790118000 = 7.0 whole 结束（= 7.1 whole 开始）
        val inShow = 1790050000L
        assertEquals("7.0-幻演赛季", currentSeasonOf(all, inShow)?.seasonKey)
    }

    /** 7.1 准备期（7.1 whole 开始之后、7.1 游玩期之前）应判为 7.1。 */
    @Test
    fun prepPeriodBelongsToOwnSeason() {
        val inPrep = 1790150000L
        assertEquals("7.1-霄练赛季", currentSeasonOf(all, inPrep)?.seasonKey)
    }

    /** 赛季无缝衔接：whole 边界那一刻仍落在「前一个赛季」的闭区间内，且不产生空档。 */
    @Test
    fun wholeBoundaryIsSeamless_noGap() {
        val boundary = 1790118000L
        // 0 秒空档：boundary 被两个赛季的闭区间同时覆盖（优先取 timeKey 更大者 = 7.1）
        assertEquals("7.1-霄练赛季", currentSeasonOf(all, boundary)?.seasonKey)
        // 边界前后各 1 秒都必须有赛季归属，不能返回 null
        assertEquals("7.0-幻演赛季", currentSeasonOf(all, boundary - 1)?.seasonKey)
        assertEquals("7.1-霄练赛季", currentSeasonOf(all, boundary + 1)?.seasonKey)
    }

    /** 全部赛季都结束之后，退化为「时间键最大者」，而不是 null。 */
    @Test
    fun afterAllSeasonsFallsBackToLatest() {
        assertEquals("7.1-霄练赛季", currentSeasonOf(all, 1794000000L)?.seasonKey)
    }

    /** 无赛季 → null（调用方据此显示「尚未捕获到赛季」，不编造）。 */
    @Test
    fun noSeasonsReturnsNull() {
        assertNull(currentSeasonOf(emptyList(), 1790000000L))
    }

    /** whole 缺失的老数据退化到 play，不得因此判不出赛季。 */
    @Test
    fun fallsBackToPlayWhenWholeMissing() {
        val legacy = season(
            key = "6.9-旧赛季",
            prepStart = null, prepEnd = null,
            playStart = 100L, playEnd = 200L,
            showStart = null, showEnd = null,
            wholeStart = null, wholeEnd = null,
        )
        assertEquals("6.9-旧赛季", currentSeasonOf(listOf(legacy), 150L)?.seasonKey)
    }
}
