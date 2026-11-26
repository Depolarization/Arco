package com.gimw.arco.data.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class V1CookieDerivationTest {

    @Test
    fun `exchange 请求体顺序与字段固定 且 DS 签的就是这段原文`() {
        val body = buildCookieTokenExchangeBody("STOKEN", "MID123")
        assertEquals(
            """{"dst_token_type":4,"src_token":{"token":"STOKEN","token_type":1},"mid":"MID123"}""",
            body,
        )

        val nowSec = 1_700_000_000L
        val r = "aB3xY9"
        val expectedHash = md5("salt=${DsSigner.SALT_PASSPORT_SDK}&t=$nowSec&r=$r&b=$body&q=")
        assertEquals("$nowSec,$r,$expectedHash", DsSigner.ds2Passport(body, nowSec, r))
        assertTrue(DsSigner.ds2Passport(body, nowSec) != DsSigner.ds2Passport(body, nowSec))
    }

    @Test
    fun `从 exchange 响应只提取 V1 cookie_token 与 aid`() {
        val root = json(
            """{"retcode":0,"data":{"token":{"token_type":4,"token":"V1_TOKEN"},""" +
                """"user_info":{"aid":"361655932","email":"private@example.com","mobile":"13800000000"}}}""",
        )
        assertEquals("cookie_token=V1_TOKEN; account_id=361655932", parseCookieTokenExchange(root))
    }

    @Test
    fun `token_type 不是 V1 cookie_token 时拒绝拼装`() {
        val root = json(
            """{"retcode":0,"data":{"token":{"token_type":2,"token":"V2_TOKEN"},"user_info":{"aid":"1"}}}""",
        )
        assertNull(parseCookieTokenExchange(root))
    }

    @Test
    fun `服务端未回 aid 时用本地 accountId 兜底 两者都缺则返回 null`() {
        val noAid = json("""{"retcode":0,"data":{"token":{"token_type":4,"token":"T"}}}""")
        assertEquals("cookie_token=T; account_id=LOCAL", parseCookieTokenExchange(noAid, "LOCAL"))
        assertNull(parseCookieTokenExchange(noAid))

        val noToken = json("""{"retcode":0,"data":{"user_info":{"aid":"1"}}}""")
        assertNull(parseCookieTokenExchange(noToken, "LOCAL"))
    }

    private fun json(text: String): JsonObject =
        Json.parseToJsonElement(text) as JsonObject

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
