package com.gimw.arco.data.season

import com.gimw.arco.data.season.SeasonHtmlParser.ScheduleEndpoint
import com.gimw.arco.domain.ArcoConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.time.ZonedDateTime

/**
 * 派单 §七.1：用官方正文 `ann-21900-season-raw.html` 离线跑解析，断言三段赛程。
 *
 * 期望 epoch 由测试侧 `ZonedDateTime.of(年, 月, 日, 时, 分, ...)` 用**整数**独立算出：
 * 与解析器共享 `ArcoConstants.ZONE`，但不共享任何日期字符串写法或正则——
 * 断言的是「epoch 对不对」，而不是「解析器按自己的正则理解自己」。
 */
class HtmlParserTest {

    private fun resource(name: String): ByteArray =
        checkNotNull(javaClass.classLoader?.getResourceAsStream(name)?.readBytes()) {
            "测试资源缺失：$name"
        }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    /** 上海墙上时间 → epoch 秒（🔴 显式 ZONE，禁用本机默认时区，PITFALLS B5）。 */
    private fun shEpoch(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ArcoConstants.ZONE).toEpochSecond()

    @Test
    fun `copy keeps test resources byte identical to evidence source`() {
        // 源：.document/evidence/（只读取证材料）⇒ 复制进 test/resources 后必须逐字节一致。
        assertEquals(
            "dc1cdcbc789bc42d355a0398252137b8ed031e0595bfadcc108dc82bf84f9b01",
            sha256(resource("ann-21900-season-raw.html")),
        )
        assertEquals(
            "e160f8d61e76c781f5bdbe5ed89c88d847210d2c302ba434b0b00128353d3179",
            sha256(resource("annlist.json")),
        )
        assertEquals(
            "1bb4d2e1feabae532fac975ac8fee34f44e55d553154f9a5bf6af6e4b643037f",
            sha256(resource("anncontent.json")),
        )
    }

    @Test
    fun `plain text strips every tag but keeps t inner`() {
        val html = "<p>MARK</p><p>A:<span x=\"1\">&lt;t class=\"t_lc\"&gt;<span>INNER</span>&lt;/t&gt; ~ B</span></p>"
        assertEquals("MARKA:INNER ~ B", SeasonHtmlParser.toPlainText(html))
    }

    @Test
    fun `ampersand is decoded last so literal ampersands survive`() {
        assertEquals("<a>b&c", SeasonHtmlParser.decodeEntities("&lt;a&gt;b&amp;c"))
        assertEquals("&lt;", SeasonHtmlParser.decodeEntities("&amp;lt;"))
    }

    @Test
    fun `season time block stops at the next marker`() {
        val text = "前言〓赛季时间〓A〓参与条件〓唤醒「千星奇域」奇偶后"
        assertEquals("A", SeasonHtmlParser.extractSeasonTimeBlock(text))
        assertNull(SeasonHtmlParser.extractSeasonTimeBlock("没有赛程块"))
    }

    @Test
    fun `parses ann 21900 season schedule from official html`() {
        val content = String(resource("ann-21900-season-raw.html"), Charsets.UTF_8)
        val parsed = SeasonHtmlParser.parse(content)
        assertTrue("解析不出赛程块", parsed != null && !parsed.isEmpty)
        parsed!!

        // 准备期：版本更新后 ~ 2026 年 9 月 24 日 09:59
        assertEquals(ScheduleEndpoint.OpenStart, parsed.prep?.start)
        assertEquals(ScheduleEndpoint.Absolute(shEpoch(2026, 9, 24, 9, 59)), parsed.prep?.end)
        // 游玩期：2026 年 9 月 24 日 10:00 ~ 2026 年 11 月 3 日 03:59（规格 §11.2 验收行）
        assertEquals(ScheduleEndpoint.Absolute(shEpoch(2026, 9, 24, 10, 0)), parsed.play?.start)
        assertEquals(ScheduleEndpoint.Absolute(shEpoch(2026, 11, 3, 3, 59)), parsed.play?.end)
        // 展示期：2026 年 11 月 3 日 04:00 ~ 版本结束
        assertEquals(ScheduleEndpoint.Absolute(shEpoch(2026, 11, 3, 4, 0)), parsed.show?.start)
        assertEquals(ScheduleEndpoint.OpenEnd, parsed.show?.end)

        // 基准 epoch 数值本身也钉死，防止换算口径漂移
        assertEquals(1_790_215_140L, shEpoch(2026, 9, 24, 9, 59))
        assertEquals(1_790_215_200L, shEpoch(2026, 9, 24, 10, 0))
        assertEquals(1_793_649_540L, shEpoch(2026, 11, 3, 3, 59))
        assertEquals(1_793_649_600L, shEpoch(2026, 11, 3, 4, 0))
    }

    @Test
    fun `open endpoints are only marked here, never filled`() {
        // parser 层不碰版本公告时间（填值属于 capture 层 A6）
        assertNull(SeasonHtmlParser.classifyEndpoint("  "))
        assertNull(SeasonHtmlParser.classifyEndpoint("待定"))
        assertEquals(ScheduleEndpoint.OpenStart, SeasonHtmlParser.classifyEndpoint("7.1版本更新后"))
        assertEquals(ScheduleEndpoint.OpenEnd, SeasonHtmlParser.classifyEndpoint("7.1版本结束"))
    }
}
