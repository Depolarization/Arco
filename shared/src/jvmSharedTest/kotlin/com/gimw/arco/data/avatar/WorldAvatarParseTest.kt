package com.gimw.arco.data.avatar

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * parseOtherHomePage 四分支（交接文档 §6.4 锚点）+ URL 解析防回归。
 * 判定口径全部来自 2026-10-25 线上实测。
 */
class WorldAvatarParseTest {

    private fun json(s: String): JsonObject = Json.parseToJsonElement(s).jsonObject

    @Test
    fun `retcode 0 且 page_info 有值 → Success（昵称与头像地址透传，字节为空待下载填充）`() {
        val root = json(
            """
            {"retcode":0,"message":"OK","data":{"page_info":{
              "nickname":"旅行者","avatar_url":"https://act-webstatic.mihoyo.com/hk4e/e20200928calculate/item_icon/abc.png"
            }}}
            """.trimIndent(),
        )
        val outcome = parseOtherHomePage(root)
        assertTrue(outcome is WorldAvatarOutcome.Success)
        val success = outcome as WorldAvatarOutcome.Success
        assertEquals("旅行者", success.nickname)
        assertEquals(
            "https://act-webstatic.mihoyo.com/hk4e/e20200928calculate/item_icon/abc.png",
            success.avatarUrl,
        )
        assertEquals(0, success.imageBytes.size)
    }

    @Test
    fun `retcode -500001 → ChannelServer（渠道服，不重试）`() {
        val outcome = parseOtherHomePage(json("""{"retcode":-500001,"message":"error"}"""))
        assertTrue(outcome is WorldAvatarOutcome.ChannelServer)
    }

    @Test
    fun `retcode 0 且 page_info 为 null → PlayerNotFound（查无此玩家，不自动建档）`() {
        val outcome = parseOtherHomePage(json("""{"retcode":0,"message":"OK","data":{"page_info":null}}"""))
        assertTrue(outcome is WorldAvatarOutcome.PlayerNotFound)
    }

    @Test
    fun `未知 retcode → Failed 并保留错误码（供 ehk 重换重试判定）`() {
        val outcome = parseOtherHomePage(json("""{"retcode":9999,"message":"??"}"""))
        assertTrue(outcome is WorldAvatarOutcome.Failed)
        assertEquals(9999, (outcome as WorldAvatarOutcome.Failed).retcode)
    }

    @Test
    fun `ehk 失效类 retcode 也在 Failed 里透传`() {
        // fetchAvatar 靠这个 retcode 判断「清缓存重换一次再试」（实测口径 -100）。
        val outcome = parseOtherHomePage(json("""{"retcode":-100,"message":"not logged in"}"""))
        assertTrue(outcome is WorldAvatarOutcome.Failed)
        assertEquals(-100, (outcome as WorldAvatarOutcome.Failed).retcode)
    }

    @Test
    fun `retcode 0 但缺 data → Failed（协议形态异常，不误报查无）`() {
        val outcome = parseOtherHomePage(json("""{"retcode":0,"message":"OK"}"""))
        assertTrue(outcome is WorldAvatarOutcome.Failed)
    }

    @Test
    fun `page_info 在但无 avatar_url → PlayerNotFound（出不了图与查无同归）`() {
        val outcome = parseOtherHomePage(
            json("""{"retcode":0,"data":{"page_info":{"nickname":"旅行者"}}}"""),
        )
        assertTrue(outcome is WorldAvatarOutcome.PlayerNotFound)
    }

    @Test
    fun `parseHttpsHostPath 拆 host 与 path`() {
        val (host, path) = checkNotNull(
            parseHttpsHostPath("https://act-webstatic.mihoyo.com/hk4e/item_icon/a.png"),
        )
        assertEquals("act-webstatic.mihoyo.com", host)
        assertEquals("/hk4e/item_icon/a.png", path)
    }

    @Test
    fun `parseHttpsHostPath 拒绝非 https 与无 path`() {
        assertNull(parseHttpsHostPath("http://act-webstatic.mihoyo.com/a.png"))
        assertNull(parseHttpsHostPath("https://act-webstatic.mihoyo.com"))
    }
}
