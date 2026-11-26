package com.gimw.arco.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F5 闸一（下载 host 白名单）的纯函数用例。
 *
 * 🔴 每条「拒绝」用例都对应一种真实绕过手法（后缀伪装 / user@host 伪装 / 明文 / 相对路径），
 *    而不是只测好写的字符串比对 —— 所以断言一律打在**解析出的 host** 上。
 */
class UpdateUrlPolicyTest {

    @Test
    fun `whitelist is exactly the documented hosts`() {
        // 文档口径（发版流程 §5.5）：加 host 要先改文档，本断言强制这一步不被跳过。
        // 2026-11-16（T36 §5.4）扩容：实测最快两镜像 githubproxy.cc / ghfast.top 转正为可点下载入口。
        assertEquals(
            setOf(
                "github.com",
                "objects.githubusercontent.com",
                "codeload.github.com",
                "githubproxy.cc",
                "ghfast.top",
            ),
            UpdateUrlPolicy.TRUSTED_DOWNLOAD_HOSTS,
        )
    }

    @Test
    fun `whitelisted hosts are accepted`() {
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://github.com/Depolarization/Arco/releases/download/v1.0.0/Arco-1.0.0.apk"))
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://objects.githubusercontent.com/releases/assets/1234"))
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://codeload.github.com/Depolarization/Arco/zip/refs/tags/v1.0.0"))
    }

    @Test
    fun `promoted mirror hosts are trusted by T36 expansion`() {
        // 转正的两个镜像 = 2026-10-27 实测最快（githubproxy.cc ≈200KB/s、ghfast.top ZIP ≈270KB/s）。
        // 此前镜像直链对所有已发布客户端**永远不可点**（降级纯文本），用户只能点官方直链（国内最差）。
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://githubproxy.cc/https://github.com/Depolarization/Arco/releases/download/v1.0.5/Arco-1.0.5.apk"))
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://ghfast.top/https://github.com/Depolarization/Arco/releases/download/v1.0.5/Arco-1.0.5.apk"))
    }

    @Test
    fun `legit host with uppercase or explicit port is accepted`() {
        // 大小写与端口不得误伤：host 是解析后比对（OkHttp 已归一化为小写、默认端口不残留在 host 里）。
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("HTTPS://GitHub.COM:443/Depolarization/Arco/releases"))
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://OBJECTS.GITHUBUSERCONTENT.COM/assets/1"))
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("https://github.com:8443/a/b.apk"))
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl("  https://github.com/a.apk  "))
    }

    @Test
    fun `suffix spoofing is rejected`() {
        // 典型绕过：白名单项当**前缀**。startsWith/contains 会放行，精确比对不会。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://github.com.evil.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://github.comx/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://notgithub.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://codeload.github.com.evil.com/a.zip"))
        // 新转正的镜像 host 同样防后缀/user@host 伪装。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://githubproxy.cc.evil.com/a.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://ghfast.top@evil.com/a.apk"))
        // 反方向：白名单 host 只出现在路径里。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://evil.com/github.com/Arco.apk"))
    }

    @Test
    fun `userinfo spoofing is rejected`() {
        // 典型绕过：`https://可信host@真实host/` —— 浏览器与 OkHttp 都把 '@' 之后当 host。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://github.com@evil.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://github.com:evil.com@attacker.tld/a.apk"))
    }

    @Test
    fun `non-https and unparseable urls are rejected`() {
        // 明文下载可被中间人换包；解析不出 host 的一律按不可信处理。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("http://github.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("ftp://github.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("file:///C:/Arco/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("github.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("//github.com/Arco.apk"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("javascript:alert(1)"))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl(""))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("   "))
        // 同形异体（IDN 伪装）：host 归一化成 punycode 后与白名单不相等。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl("https://gıthub.com/Arco.apk"))
    }

    @Test
    fun `unpromoted mirror hosts remain untrusted download hosts`() {
        // 未转正的镜像 host（jsDelivr=清单通道、ghproxy.net=已弃慢速、gh-proxy.com=中速不进）
        // 仍不得当下载地址；ghfast.top / githubproxy.cc 已转正（见 whitelist exactly 测试）。
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl(UpdateMirror.ghProxyNet("Arco-1.0.0.apk")))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl(UpdateMirror.jsDelivr("Arco-1.0.0.apk")))
        assertFalse(UpdateUrlPolicy.isTrustedDownloadUrl(UpdateMirror.ghProxy("Arco-1.0.0.apk")))
    }

    @Test
    fun `keepTrusted drops every untrusted entry and preserves order`() {
        val links = listOf(
            UpdateLink(platform = "android", label = "镜像", url = "https://ghproxy.net/https://github.com/a.apk"),
            UpdateLink(platform = "android", label = "官方", url = "https://github.com/Depolarization/Arco/releases/download/v1.0.0/Arco-1.0.0.apk"),
            UpdateLink(platform = "android", label = "伪装", url = "https://github.com.evil.com/a.apk"),
            UpdateLink(platform = "android", label = "空", url = ""),
        )
        val kept = UpdateUrlPolicy.keepTrusted(links)
        assertEquals("只应剩下白名单内的一条", 1, kept.size)
        assertEquals("https://github.com/Depolarization/Arco/releases/download/v1.0.0/Arco-1.0.0.apk", kept[0].url)
        assertTrue(UpdateUrlPolicy.keepTrusted(emptyList()).isEmpty())
    }
}
