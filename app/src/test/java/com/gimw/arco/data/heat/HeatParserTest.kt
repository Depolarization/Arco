package com.gimw.arco.data.heat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * HeatParser 纯函数单测（无 Context / 无网络 / 无 Room）。
 *
 * 🔴 核心契约：官方「没有数据」的字面量 `--` 与畸形输入一律解析成 null，绝不返回 0。
 */
class HeatParserTest {

    // 2026-10-15 免登录实测的真实信封（level/full/info，agg_req_list=level_detail）。
    private val fullJson = """
        {"retcode":0,"message":"ok","data":{"resp_map":{"level_detail":{"retcode":0,"message":"ok",
        "data":{"level_detail_response":{"level_info":
        {"hot_score":"2860","good_rate":"68%"}}}}}}}
    """.trimIndent()

    // ---------------------------------------------------------------- parseHotScore

    @Test
    fun hotScoreDigitsParse() {
        assertEquals(2860, HeatParser.parseHotScore("2860"))
        assertEquals(0, HeatParser.parseHotScore("0"))
        assertEquals(2860, HeatParser.parseHotScore(" 2860 "))
    }

    @Test
    fun hotScoreNoDataOrNullYieldsNull() {
        assertNull(HeatParser.parseHotScore("--"))
        assertNull(HeatParser.parseHotScore(null))
        assertNull(HeatParser.parseHotScore(""))
        assertNull(HeatParser.parseHotScore("   "))
    }

    @Test
    fun hotScoreNonPureDigitsYieldsNull() {
        assertNull(HeatParser.parseHotScore("abc"))
        assertNull(HeatParser.parseHotScore("28.6"))
        assertNull(HeatParser.parseHotScore("2860分"))
        assertNull(HeatParser.parseHotScore("12 34"))
        assertNull(HeatParser.parseHotScore("-1"))
        assertNull(HeatParser.parseHotScore("99999999999"))
    }

    // ---------------------------------------------------------------- parseGoodRate

    @Test
    fun goodRatePercentParse() {
        assertEquals(68.0, HeatParser.parseGoodRate("68%")!!, 0.0)
        assertEquals(68.5, HeatParser.parseGoodRate("68.5%")!!, 0.0)
        assertEquals(0.0, HeatParser.parseGoodRate("0%")!!, 0.0)
        assertEquals(68.0, HeatParser.parseGoodRate(" 68% ")!!, 0.0)
    }

    @Test
    fun goodRateBadShapeYieldsNull() {
        assertNull(HeatParser.parseGoodRate("--"))
        assertNull(HeatParser.parseGoodRate(null))
        assertNull(HeatParser.parseGoodRate(""))
        assertNull(HeatParser.parseGoodRate("68"))
        assertNull(HeatParser.parseGoodRate("abc%"))
        assertNull(HeatParser.parseGoodRate("%"))
        assertNull(HeatParser.parseGoodRate("1.2.3%"))
        assertNull(HeatParser.parseGoodRate("68%%"))
    }

    // ---------------------------------------------------------------- rawHotFrom / rawGoodFrom

    @Test
    fun rawFieldsFromRealEnvelope() {
        assertEquals("2860", HeatParser.rawHotFrom(fullJson))
        assertEquals("68%", HeatParser.rawGoodFrom(fullJson))
        assertEquals(2860, HeatParser.parseHotScore(HeatParser.rawHotFrom(fullJson)))
        assertEquals(68.0, HeatParser.parseGoodRate(HeatParser.rawGoodFrom(fullJson))!!, 0.0)
    }

    @Test
    fun rawOfficialNoDataStaysLiteral() {
        val noData = fullJson.replace("\"2860\"", "\"--\"").replace("\"68%\"", "\"--\"")
        assertEquals("--", HeatParser.rawHotFrom(noData))
        assertNull(HeatParser.parseHotScore(HeatParser.rawHotFrom(noData)))
        assertNull(HeatParser.parseGoodRate(HeatParser.rawGoodFrom(noData)))
    }

    @Test
    fun rawMissingPathOrGarbageYieldsNull() {
        assertNull(HeatParser.rawHotFrom("{}"))
        assertNull(HeatParser.rawGoodFrom("{}"))
        assertNull(HeatParser.rawHotFrom("""{"data":{"resp_map":{}}}"""))
        assertNull(HeatParser.rawHotFrom("not json at all"))
        assertNull(HeatParser.rawHotFrom(""))
        assertNull(HeatParser.rawGoodFrom("null"))
        // 缺 hot_score 键 ⇒ null，不能拿空串冒充。
        val missingHot = """{"data":{"resp_map":{"level_detail":{"data":
            {"level_detail_response":{"level_info":{"good_rate":"68%"}}}}}}}"""
        assertNull(HeatParser.rawHotFrom(missingHot))
        assertEquals("68%", HeatParser.rawGoodFrom(missingHot))
    }
}
