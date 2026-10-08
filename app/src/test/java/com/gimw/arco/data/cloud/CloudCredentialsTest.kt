package com.gimw.arco.data.cloud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §4.2 凭据派生 + 自实现 RFC 4648 Base32。🔴 纯 JVM，不碰外网、不碰 Android。
 */
class CloudCredentialsTest {

    private fun b32(s: String) = base32Encode(s.toByteArray(Charsets.UTF_8))

    // ------------------------------------------------------------------ Base32（RFC 4648 已知向量，去掉 padding）

    @Test
    fun base32_rfc4648Vectors() {
        assertEquals("", b32(""))
        assertEquals("MY", b32("f"))                 // MY====== 去 padding
        assertEquals("MZXQ", b32("fo"))              // MZXQ====
        assertEquals("MZXW6", b32("foo"))            // MZXW6===
        assertEquals("MZXW6YQ", b32("foob"))         // MZXW6YQA
        assertEquals("MZXW6YTB", b32("fooba"))       // MZXW6YTB
        assertEquals("MZXW6YTBOI", b32("foobar"))    // MZXW6YTBOI==
    }

    @Test
    fun base32_alphabetOnlyUppercaseA27_andNoPadding() {
        val code = b32("depolarization sample bytes")
        assertTrue("字母表必须只有 A–Z2–7：$code", code.all { it in 'A'..'Z' || it in '2'..'7' })
        assertTrue("不得出现 padding", '=' !in code)
    }

    @Test
    fun base32_lengthIsCeilOfBitsOverFive() {
        // 32 字节 HMAC ⇒ ceil(256/5) = 52 个字符
        val raw = ByteArray(32) { (it % 251).toByte() }
        assertEquals(52, base32Encode(raw).length)
    }

    // ------------------------------------------------------------------ 用户名

    @Test
    fun cloudUsername_isPrefixedGameUid() {
        assertEquals("u261958214", cloudUsername("261958214"))
    }

    // ------------------------------------------------------------------ 密码

    private val salt = TestSalts.SALT

    @Test
    fun cloudPassword_sameInputTwice_equal() {
        assertEquals(cloudPassword(salt, "261958214"), cloudPassword(salt, "261958214"))
    }

    @Test
    fun cloudPassword_length32_prefixA1_thenBase32() {
        val pw = cloudPassword(salt, "261958214")
        assertEquals(32, pw.length)
        assertTrue(pw.startsWith("Aa1"))
        assertTrue(pw.drop(3).all { it in 'A'..'Z' || it in '2'..'7' })
    }

    @Test
    fun cloudPassword_meetsCloudBasePolicy_threeOfFourCategories() {
        // 🔴 现场实证的控制台策略：小写/大写/数字/特殊符至少含三类、不得以特殊符开头
        val pw = cloudPassword(salt, "261958214")
        assertTrue(pw.any { it in 'a'..'z' })
        assertTrue(pw.any { it in 'A'..'Z' })
        assertTrue(pw.any { it in '0'..'9' })
        assertFalse(pw.first() in "()!@#\$%^&*|?><_-")
    }

    @Test
    fun cloudPassword_differentGameUidOrSalt_differentResult() {
        assertNotEquals(cloudPassword(salt, "261958214"), cloudPassword(salt, "261958215"))
        assertNotEquals(cloudPassword(salt, "261958214"), cloudPassword(salt + "x", "261958214"))
    }

    @Test
    fun cloudPassword_blankSalt_rejected() {
        // 空盐 ⇒ 密码退化成「只由 gameUid 决定」；宁可抛，也不产出可用的弱派生
        assertThrows(IllegalArgumentException::class.java) { cloudPassword("", "261958214") }
        assertThrows(IllegalArgumentException::class.java) { cloudPassword("   ", "261958214") }
    }

    @Test
    fun cloudPassword_blankGameUid_rejected() {
        assertThrows(IllegalArgumentException::class.java) { cloudPassword(salt, "") }
    }

    @Test
    fun failureMessage_isFixedPhrase_withoutSaltOrUid() {
        // 🔴 §12.8：盐不进任何会被打印的对象 ⇒ 派生失败的消息只能是固定短语
        val e = assertThrows(IllegalArgumentException::class.java) { cloudPassword("", "261958214") }
        assertEquals("云密码派生被拒：盐未配置", e.message)
    }
}

/** 测试专用盐：🔴 与生产无关，只为让断言可复现，绝不当真凭据用。 */
private object TestSalts {
    const val SALT = "unit-test-salt-not-a-real-credential"
}
