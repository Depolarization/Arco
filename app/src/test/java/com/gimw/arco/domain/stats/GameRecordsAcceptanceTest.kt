package com.gimw.arco.domain.stats

import com.gimw.arco.data.gateway.GameRecordsDecoder
import com.gimw.arco.data.gateway.ProtoCodec
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.model.LEVEL_FIELD_MAPPINGS
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.domain.model.mapResult
import com.gimw.arco.domain.model.matchSemanticValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 规格 §8.3 验收基准表：真实取证响应 `P1_game_records_menggong.bin`（猛弓 76 局）端到端重算。
 * 链路 = GameRecordsDecoder（纯 JVM）→ §4.3 语义层映射 → MatchStats 纯函数，全程不碰 Room / 网络 / Android。
 * 🔴 断言值逐字抄自规格 §8.3 表格；对不上只能改实现，不许改断言凑数。
 */
class GameRecordsAcceptanceTest {

    private val mapping = requireNotNull(LEVEL_FIELD_MAPPINGS[ArcoConstants.LEVEL_ID])
    private val window = TimeWindow(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 7))

    private fun decoded(): GameRecordsDecoder.Result {
        val bytes = requireNotNull(javaClass.getResourceAsStream(EVIDENCE_RESOURCE))
            .use { it.readBytes() }
        return GameRecordsDecoder.decode(bytes)
    }

    private fun evidenceMatches(): List<Match> = decoded().records.map { record ->
        Match(
            playAt = record.playAt,
            kill = matchSemanticValue(record.kv, mapping.killKeys),
            death = matchSemanticValue(record.kv, mapping.deathKeys),
            assist = matchSemanticValue(record.kv, mapping.assistKeys),
            result = mapResult(record.resultRaw, mapping),
        )
    }

    @Test
    fun `解码器跳层正确——顶层f4容器到f1条目共76条`() {
        val result = decoded()
        assertFalse("f4 容器必须存在（跳层少写会恒 0 条）", result.containerAbsent)
        assertEquals("单条 malformed 必须可观测", 0, result.malformedEntries)
        assertEquals(76, result.records.size)
        assertTrue(result.records.all { it.playAt > 0 })
    }

    @Test
    fun `kv 第三位常量3原样保留在原始字段里——不参与映射但不丢`() {
        val entries = decoded().entries
        val kvMessages = entries.flatMap { it.rawKvFields }
        assertEquals("76 局里只有 60 个胜负局带 kv，每局 3 个键", 180, kvMessages.size)
        val thirdSlot = kvMessages.count { kvFields ->
            kvFields.any { it.number == 3 && it.wireType == ProtoCodec.WIRE_LENGTH_DELIMITED && it.stringValue() == "3" }
        }
        assertEquals(kvMessages.size, thirdSlot)
        val distinctKeys = entries.flatMap { it.record.kv.mapNotNull { kv -> kv.first } }.distinct().sorted()
        assertEquals(listOf("击杀", "助攻", "阵亡"), distinctKeys)
    }

    @Test
    fun `验收表——场次N与四态计数`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(76, stats.matchCount)
        assertEquals(33, stats.win)
        assertEquals(27, stats.lose)
        assertEquals(15, stats.finished)
        assertEquals(1, stats.unfinished)
        assertEquals("映射未命中的未知局必须为 0", 0, stats.unknown)
    }

    @Test
    fun `验收表——四态占比分母为N`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(0.43, round(stats.share(33)!!, 2), 1e-9)   // 33/76 = 0.4342 → 43%
        assertEquals(0.36, round(stats.share(27)!!, 2), 1e-9)   // 27/76 = 0.3553 → 36%
        assertEquals(0.20, round(stats.share(15)!!, 2), 1e-9)   // 15/76 = 0.1974 → 20%
        assertEquals(0.01, round(stats.share(1)!!, 2), 1e-9)    //  1/76 = 0.0132 →  1%
        assertEquals(stats.matchCount, stats.win + stats.lose + stats.finished + stats.unfinished + stats.unknown)
    }

    @Test
    fun `验收表——胜率只以胜负局为分母`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(0.55, stats.winRate!!, 1e-9)                          // 33/(33+27)
        assertEquals(55.0, round(stats.winRate!! * 100, 1), 1e-9)          // 显示口径
    }

    @Test
    fun `验收表——净胜场`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(6, stats.netWins)
    }

    @Test
    fun `验收表——有战绩局数与总战绩`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(60, stats.statsMatchCount)
        assertEquals(418, stats.totalKill)
        assertEquals(386, stats.totalDeath)
        assertEquals(355, stats.totalAssist)
    }

    @Test
    fun `验收表——场均按显示口径1位小数`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(7.0, round(stats.avgKill!!, 1), 1e-9)      // 6.9667
        assertEquals(6.4, round(stats.avgDeath!!, 1), 1e-9)     // 6.4333
        assertEquals(5.9, round(stats.avgAssist!!, 1), 1e-9)    // 5.9167
        assertEquals(6.97, round(stats.avgKill!!, 2), 1e-9)
        assertEquals(6.43, round(stats.avgDeath!!, 2), 1e-9)
        assertEquals(5.92, round(stats.avgAssist!!, 2), 1e-9)
    }

    @Test
    fun `验收表——KDA比`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(2.00, round(stats.kda!!, 2), 1e-9)         // (418+355)/386 = 2.0026
    }

    @Test
    fun `验收表——最长连胜连败与当前连段`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(6, stats.longestWinStreak!!)
        assertEquals(4, stats.longestLoseStreak!!)
        assertEquals("正数=连胜", 2, stats.currentStreak!!)
    }

    @Test
    fun `验收表——活跃自然日5天`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(5, stats.activeDays)
        val days = evidenceMatches()
            .map { Instant.ofEpochSecond(it.playAt).atZone(ArcoConstants.ZONE).toLocalDate() }
            .distinct()
            .sorted()
        assertEquals(
            listOf(
                LocalDate.of(2026, 10, 1), LocalDate.of(2026, 10, 4), LocalDate.of(2026, 10, 5),
                LocalDate.of(2026, 10, 6), LocalDate.of(2026, 10, 7),
            ),
            days,
        )
    }

    @Test
    fun `验收表——单局最高击杀与最佳KDA局`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(18, stats.maxSingleKill!!)
        assertEquals(10.50, round(stats.bestMatchKda!!, 2), 1e-9)
    }

    @Test
    fun `验收表——记录跨度UTC加8`() {
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withLocale(java.util.Locale.ROOT)
        val times = evidenceMatches().map {
            Instant.ofEpochSecond(it.playAt).atZone(ArcoConstants.ZONE)
        }.sorted()
        assertEquals("2026-10-01 16:27", times.first().format(formatter))
        assertEquals("2026-10-07 02:46", times.last().format(formatter))
    }

    @Test
    fun `验收表——活跃时段24桶`() {
        val stats = summarize(evidenceMatches(), window)
        val expected = listOf(
            11, 15, 8, 0, 0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 7, 8, 6, 0, 0, 2, 9, 10,
        )
        assertEquals(24, stats.hourCounts.size)
        assertEquals(expected, stats.hourCounts)
        assertEquals(76, stats.hourCounts.sum())
    }

    @Test
    fun `补充口径——周内分布与每局间隔`() {
        val stats = summarize(evidenceMatches(), window)
        assertEquals(listOf(27, 31, 16, 1, 0, 0, 1), stats.weekdayCounts)  // 周一..周日
        assertEquals(75, stats.gapSeconds.size)
        assertTrue(stats.gapSeconds.all { it >= 0 })
        assertEquals(49L, stats.gapSeconds.min())
        assertEquals(round(76.0 / 7.0, 4), round(stats.matchesPerDay, 4), 1e-9)  // 窗口 7 天（含 0 场天）
    }

    private fun round(value: Double, decimals: Int): Double =
        BigDecimal(value).setScale(decimals, RoundingMode.HALF_UP).toDouble()

    private companion object {
        const val EVIDENCE_RESOURCE = "/P1_game_records_menggong.bin"
    }
}
