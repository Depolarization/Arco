package com.gimw.arco.data.update

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * F5 闸一：**下载 host 白名单**（`ARCO-发版与分发标准流程.md` §5.5，2026-10-31 接线）。
 *
 * 口径：更新链路**只会信任**这些 host 的下载地址。白名单外的 URL 一律不作为可点外链/下载入口
 * （由 [UpdateChecker] 收口后降级为「纯文本提示」）。
 *
 * 🔴 加 host 的程序：**先改 runbook §5.5 文档，再改这里**——[UpdateUrlPolicyTest] 有「文档口径」
 *    精确断言，白名单变了测试必挂，强制补文档。
 * 🔴 2026-11-16 扩容（T36 §5.4，镜像测速 2026-10-27 实测）：`githubproxy.cc`（≈200KB/s）与
 *    `ghfast.top`（ZIP ≈270KB/s）转正为可点下载入口——此前镜像直链对用户**永远不可点**
 *    （1.0.4/1.0.5 全代客户端），用户实际只能点 github.com 官方直链（国内最差链路）。
 *    `gh-proxy.com`（中速）与 `ghproxy.net`（6-10KB/s，已弃）**不进**，控制信任面。
 *    信任面论证：代理可在 github.com 之外换包 ⇒ Android 由「同签名才能覆盖安装」兜底（换包
 *    装不上，残余风险=全新安装场景，与从第三方站点装 APK 同级）；真根治=应用内下载+sha256
 *    校验（立项待批；清单 `assets[].sha256` 字段已就位：[UpdateAsset]）。
 */
object UpdateUrlPolicy {

    /** 可信下载 host，**全小写**（[isTrustedDownloadUrl] 用解析出的 host 做精确比对）。 */
    val TRUSTED_DOWNLOAD_HOSTS: Set<String> = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "codeload.github.com",
        "githubproxy.cc",
        "ghfast.top",
    )

    /**
     * 该下载 URL 是否可信：https 且**解析出的** host 命中白名单。
     *
     * 🔴 用 OkHttp 的 `HttpUrl`（WHATWG 口径，与浏览器一致）解析后再比对，绝不 `startsWith`/`contains`：
     * - `github.com.evil.com` → host 是 `github.com.evil.com`（后缀伪装）；
     * - `https://github.com@evil.com/a.apk` → host 是 `evil.com`（user@host 伪装）；
     * - `HTTPS://GitHub.COM:443/a.apk` → host 归一化为 `github.com`（大小写、默认端口不误伤）；
     * - 非 https（明文可被中间人换包）、相对路径、`file:`/`jar:` 等解析不出来的一律不可信。
     */
    fun isTrustedDownloadUrl(raw: String): Boolean {
        val url = raw.trim().toHttpUrlOrNull() ?: return false
        if (url.scheme != HTTPS_SCHEME) return false
        return url.host in TRUSTED_DOWNLOAD_HOSTS
    }

    /** 只保留白名单内的条目 ⇒ 调用方拿到的每条链接都可以直接交给 `openUrl`。 */
    fun keepTrusted(links: List<UpdateLink>): List<UpdateLink> =
        links.filter { isTrustedDownloadUrl(it.url) }

    private const val HTTPS_SCHEME = "https"
}
