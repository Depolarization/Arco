package com.gimw.arco.data.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    @Test
    fun `V2 ltoken 请求体使用 dst_token_type 2 且 DS 覆盖原文`() {
        val body = buildLTokenV2ExchangeBody("STOKEN", "MID123")
        assertEquals(
            """{"dst_token_type":2,"src_token":{"token":"STOKEN","token_type":1},"mid":"MID123"}""",
            body,
        )
        val nowSec = 1_700_000_000L
        val r = "aB3xY9"
        val expectedHash = md5("salt=${DsSigner.SALT_PASSPORT_SDK}&t=$nowSec&r=$r&b=$body&q=")
        assertEquals("$nowSec,$r,$expectedHash", DsSigner.ds2Passport(body, nowSec, r))
    }

    @Test
    fun `V2 ltoken 只与 mid 配对 且服务端 mid 优先`() {
        val root = json(
            """{"retcode":0,"data":{"token":{"token_type":2,"token":"v2_TOKEN"},""" +
                """"user_info":{"mid":"SERVER_MID","aid":"1","email":"private@example.com"}}}""",
        )
        assertEquals("ltoken_v2=v2_TOKEN; ltmid_v2=SERVER_MID", parseLTokenV2Exchange(root, "LOCAL"))
        assertEquals("ltoken_v2=v2_TOKEN; ltmid_v2=LOCAL", parseLTokenV2Exchange(
            json("""{"retcode":0,"data":{"token":{"token_type":2,"token":"v2_TOKEN"}}}"""),
            "LOCAL",
        ))
        assertNull(parseLTokenV2Exchange(
            json("""{"retcode":0,"data":{"token":{"token_type":2,"token":"v2_TOKEN"}}}"""),
        ))
    }

    @Test
    fun `V2 ltoken 拒绝其他 token 类型与空值`() {
        assertNull(parseLTokenV2Exchange(json(
            """{"retcode":0,"data":{"token":{"token_type":4,"token":"V1_TOKEN"},"user_info":{"mid":"M"}}}""",
        ), "M"))
        assertNull(parseLTokenV2Exchange(json(
            """{"retcode":0,"data":{"token":{"token_type":2,"token":" "},"user_info":{"mid":"M"}}}""",
        ), "M"))
        assertNull(parseLTokenV2Exchange(json("""{"retcode":0,"data":null}"""), "M"))
    }

    @Test
    fun `V1 ltoken 拒绝 V2 或泛化 token 字段`() {
        val v2 = json("""{"retcode":0,"data":{"ltoken_v2":"V2","token":"GENERIC"}}""")
        assertNull(parseLTokenV1Exchange(v2, "1"))
        val valid = json("""{"retcode":0,"data":{"ltoken":"V1","ltuid":"SERVER"}}""")
        assertEquals("ltoken=V1; ltuid=SERVER", parseLTokenV1Exchange(valid, "LOCAL"))
        assertEquals("ltoken=V1; ltuid=LOCAL", parseLTokenV1Exchange(
            json("""{"retcode":0,"data":{"ltoken":"V1"}}"""), "LOCAL",
        ))
    }

    @Test
    fun `续期 Cookie 始终为五字段 且不收网页 Cookie 冒充`() {
        assertEquals(
            "stoken=S; mid=M; account_mid_v2=M; stuid=1; account_id=1",
            buildRenewalStokenCookie(null, "S", "ltoken=WEB; mid=M", "1"),
        )
        assertEquals(
            "stoken=S; mid=M; account_mid_v2=M; stuid=2; account_id=2",
            buildRenewalStokenCookie("stoken=OLD; mid=M; stuid=1", "S", null, "2"),
        )
        assertNull(buildRenewalStokenCookie(null, "S", "ltoken=WEB", "1"))
        assertNull(buildRenewalStokenCookie(null, null, "stoken=WEB; mid=M; stuid=1", null))
    }

    @Test
    fun `角色发现只接受完整配对的 V1 或 V2 Cookie`() {
        assertTrue(isValidRoleDiscoveryCookie("ltoken=V1; ltuid=1"))
        assertTrue(isValidRoleDiscoveryCookie("ltoken_v2=V2; ltmid_v2=M"))
        assertFalse(isValidRoleDiscoveryCookie("ltoken_v2=V2; ltuid=1"))
        assertFalse(isValidRoleDiscoveryCookie("stoken=S; mid=M; stuid=1"))
    }

    private fun json(text: String): JsonObject =
        Json.parseToJsonElement(text) as JsonObject

    private fun md5(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
