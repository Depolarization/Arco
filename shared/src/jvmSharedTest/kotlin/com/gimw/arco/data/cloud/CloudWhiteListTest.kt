package com.gimw.arco.data.cloud

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §4.2.1 上行白名单：命中即拒（IllegalStateException），普通字段放行。
 * 🔴 这些字段名在这里是**被测数据**，不是文案；别处描述它们请引用 §4.2.1。
 */
class CloudWhiteListTest {

    private fun forbiddenKeys() = listOf(
        "stoken", "cookie_token", "cookietoken", "ltoken", "authkey", "auth_key",
        "ugc_token", "ugctoken", "device_id", "deviceid", "password", "ticket",
        "STOKEN", "My_PassWord", "x_ticket_y",
    )

    @Test
    fun forbiddenKeys_allRejected_mapForm() {
        forbiddenKeys().forEach { key ->
            val e = assertThrows("命中黑名单却不抛：$key", IllegalStateException::class.java) {
                assertNoCredential("arco_accounts", mapOf(key to "whatever", "gameUid" to "1"))
            }
            assertTrue("消息必须点出被拒字段：${e.message}", e.message!!.contains(key))
        }
    }

    @Test
    fun ordinaryKeys_pass() {
        assertNoCredential(
            "arco_matches",
            mapOf(
                "kill" to 3, "playAt" to 1_730_000_000L, "source" to "official",
                "gameUid" to "261958214", "cloudUid" to "u-1", "schemaVersion" to 2,
            ),
        )
    }

    @Test
    fun jsonForm_isAlsoGated() {
        val doc = buildJsonObject {
            put("gameUid", "261958214")
            put("ticket", "should-not-leave-device")
        }
        assertThrows(IllegalStateException::class.java) { assertNoCredential("arco_matches", doc) }
        // 大小写不敏感 + 子串命中
        assertTrue(isForbiddenKey("Ugc_TOKEN"))
        assertTrue(isForbiddenKey("auth_key_v2"))
    }

    @Test
    fun batchForm_rejectsIfAnyDocHits() {
        val bad = buildJsonObject { put("ltoken", "x") }
        val good = buildJsonObject { put("kill", 1) }
        assertThrows(IllegalStateException::class.java) {
            assertDocsNoCredential("arco_matches", listOf(good, bad))
        }
        assertDocsNoCredential("arco_matches", listOf(good, good))
    }
}
