package com.gimw.arco.ui.login

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R-07 二维码保存相册纯函数单测：文件名主干拼接、日期格式化。
 * MediaStore / Bitmap 路径依赖 Android framework，不在纯 JVM 测范围。
 */
class QrSaveTest {

    /** qrSaveBaseName：前缀_日期，实测产物主干 扫码登录_2026-10-10（.png 由 saver 内部拼，不入测） */
    @Test
    fun qrSaveBaseNameJoinsPrefixAndDate() {
        assertEquals("扫码登录_2026-10-10", qrSaveBaseName("扫码登录", "2026-10-10"))
    }

    /**
     * qrDateText：用默认时区 Calendar 构造 2026-10-10 正午的 millis（正午保证任何
     * 常见时区偏移下日期都不跨界），与被测函数同走默认时区，断言精确日期。
     */
    @Test
    fun qrDateTextFormatsLocalNoon() {
        val cal = Calendar.getInstance().apply {
            clear()
            set(2026, Calendar.OCTOBER, 10, 12, 0, 0)
        }
        assertEquals("2026-10-10", qrDateText(cal.timeInMillis))
    }

    /**
     * 固定 millis 弱断言：格式恒为 yyyy-MM-dd 形状。
     * 该值 UTC 为 2025-10-09、UTC+8 为 2025-10-10，随测试机时区漂移，故只钉形状不钉具体日期。
     */
    @Test
    fun qrDateTextShapeIsStableForFixedMillis() {
        val text = qrDateText(1_760_044_800_000L)
        assertEquals(10, text.length)
        assertEquals(2, text.count { it == '-' })
        assertTrue(text.matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
    }
}
