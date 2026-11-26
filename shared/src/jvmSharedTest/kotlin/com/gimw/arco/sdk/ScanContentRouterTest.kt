package com.gimw.arco.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 扫码内容路由(2026-11-01):零信任输入,只可能落 LoginConfirm/Authorize/Invalid 三路。 */
class ScanContentRouterTest {

    /** 10-08 实拍的真实登录码原文(格式逐字)。 */
    private val realLoginQr =
        "https://user.mihoyo.com/login-platform/mobile.html" +
            "?expire=1793743200&tk=4468c969-7714-46ca-bf9d-21fe8660a0ad&token_types=1#/login/qr"

    @Test
    fun `真实登录码解析出ticket与expire`() {
        val r = ScanContentRouter.route(realLoginQr) as ScanRoute.LoginConfirm
        assertEquals("4468c969-7714-46ca-bf9d-21fe8660a0ad", r.ticket)
        assertEquals(1793743200L, r.expireSec)
        // token_types 必须原样带给确认调用（官方按它决定发哪类票据）
        assertEquals(1, r.tokenTypes)
    }

    @Test
    fun `缺token_types时留空由调用方兜底`() {
        val r = ScanContentRouter.route(
            "https://user.mihoyo.com/login-platform/mobile.html?expire=1793743200&tk=t1#/login/qr",
        ) as ScanRoute.LoginConfirm
        assertEquals(null, r.tokenTypes)
    }

    @Test
    fun `授权请求码解析出nonce并归一`() {
        val r = ScanContentRouter.route("arco-broker:v1?n=" + "A3f09c8b77164d2e9988776655443322")
            as ScanRoute.Authorize
        assertEquals("a3f09c8b77164d2e9988776655443322", r.nonce)
    }

    @Test
    fun `非官方域与其它路径拒绝`() {
        assertTrue(ScanContentRouter.route("https://evil.com/login-platform/mobile.html?tk=x") is ScanRoute.Invalid)
        assertTrue(ScanContentRouter.route("https://user.mihoyo.com.evil.com/login-platform/mobile.html?tk=x") is ScanRoute.Invalid)
        assertTrue(ScanContentRouter.route("https://user.mihoyo.com/other/path?tk=x") is ScanRoute.Invalid)
        assertTrue(ScanContentRouter.route("http://user.mihoyo.com/login-platform/mobile.html?tk=x") is ScanRoute.Invalid)
    }

    @Test
    fun `缺tk与畸形nonce与空串拒绝`() {
        assertTrue(ScanContentRouter.route("https://user.mihoyo.com/login-platform/mobile.html?expire=1#/login/qr") is ScanRoute.Invalid)
        assertTrue(ScanContentRouter.route("arco-broker:v1?n=short") is ScanRoute.Invalid)
        assertTrue(ScanContentRouter.route("arco-broker:v1?n=" + "g3f09c8b77164d2e998877665544332".replace("g", "g")) is ScanRoute.Invalid)
        assertTrue(ScanContentRouter.route("") is ScanRoute.Invalid)
    }

    @Test
    fun `userinfo与端口伪装被剥离后仍按host判定`() {
        // host 段带 userinfo/端口的伪装形状:剥离后 host 相同 ⇒ 放行(严格 host 判定,而非字符串前缀)。
        val r = ScanContentRouter.route("https://user.mihoyo.com:443/login-platform/mobile.html?tk=t1#/login/qr")
        assertTrue(r is ScanRoute.LoginConfirm)
        // userinfo 形态:剥离后 host 仍为官方域 ⇒ 放行(与真实浏览器语义一致)。
        val r2 = ScanContentRouter.route("https://x@user.mihoyo.com/login-platform/mobile.html?tk=t1#/login/qr")
        assertTrue(r2 is ScanRoute.LoginConfirm)
    }
}
