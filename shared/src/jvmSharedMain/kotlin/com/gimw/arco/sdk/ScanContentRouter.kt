package com.gimw.arco.sdk

/**
 * 扫码内容路由(2026-11-01 扫码授权):把解码出的二维码文本严格分流到受控流程。
 *
 * 🔴 图片是**零信任输入**(相册/文件里任何来源的图):本路由只可能给出三种结果,
 *    除此之外一律 Invalid——不存在「解析出什么就执行什么」的面。
 *
 * - **LoginConfirm**:米哈游通行证登录码(官方域+路径+tk/expire 参数,严格白名单)。
 *   走「确认接力」:Arco 以当前登录身份确认票据,兄弟应用完成自身登录。**不经过 SDK**。
 * - **Authorize**:`arco-broker:v1?n=<32位hex>`(消费方 authorize 返回 needs_consent 后
 *   展示的请求码,nonce 即查找键)。走「凭据授权」:按 nonce 定位中枢 vault 里的待授权请求,
 *   用户同意后兄弟应用轮询 authorize 取票。**QR 零信任、零机密**——它只是查找键,
 *   身份由签名门(Binder)+ 用户同意承担;伪造/转手的码只可能「查无」或「显示真实请求内容」。
 */
sealed interface ScanRoute {
    /**
     * 米哈游登录码：确认后 [ticket] 的出码方登录为 Arco 当前账号。
     *
     * [tokenTypes] 是出码方二维码 URL 里声明的 `token_types`（确认调用必须原样带上，
     * 官方按它决定发哪类票据；缺省 null ⇒ 由调用方按 1=stoken 兜底）。
     */
    data class LoginConfirm(
        val ticket: String,
        val expireSec: Long?,
        val tokenTypes: Int? = null,
    ) : ScanRoute

    /** SDK 授权请求码:按 [nonce] 定位中枢待授权请求。 */
    data class Authorize(val nonce: String) : ScanRoute

    data class Invalid(val reason: String) : ScanRoute
}

object ScanContentRouter {

    /** 形态 B 授权请求码前缀(带版本,防误扫/防 future 格式混淆)。 */
    const val BROKER_SCHEME = "arco-broker:v1?n="

    /** 登录码的官方域与路径(严格相等,不接受子域/其它路径)。 */
    private const val LOGIN_HOST = "user.mihoyo.com"
    private const val LOGIN_PATH = "/login-platform/mobile.html"

    fun route(text: String): ScanRoute {
        val t = text.trim()
        if (t.isEmpty()) return ScanRoute.Invalid("empty")
        if (t.startsWith(BROKER_SCHEME)) {
            val nonce = t.removePrefix(BROKER_SCHEME).trim().lowercase()
            val hexOk = nonce.length == 32 && nonce.all { it in '0'..'9' || it in 'a'..'f' }
            if (!hexOk) return ScanRoute.Invalid("nonce malformed")
            return ScanRoute.Authorize(nonce.lowercase())
        }
        return routeLoginUrl(t)
    }

    private fun routeLoginUrl(t: String): ScanRoute {
        // 不引 HttpUrl:严格手工解析(避免对 URL 解析器宽松性的依赖;JVM/Android 同源)。
        val schemeEnd = t.indexOf("://")
        if (schemeEnd <= 0) return ScanRoute.Invalid("not a url")
        if (t.substring(0, schemeEnd) != "https") return ScanRoute.Invalid("scheme not https")
        val rest = t.substring(schemeEnd + 3)
        val slash = rest.indexOf('/')
        if (slash < 0) return ScanRoute.Invalid("path not allowlisted")
        // host 段剥离 userinfo(@)与端口(:),再严格比对。
        val host = rest.substring(0, slash).substringAfter('@').substringBefore(':')
        if (host != LOGIN_HOST) return ScanRoute.Invalid("host not allowlisted")
        val afterHost = rest.substring(slash)
        val path = afterHost.substringBefore('?').substringBefore('#')
        if (path != LOGIN_PATH) return ScanRoute.Invalid("path not allowlisted")
        val query = afterHost.substringBefore('#').substringAfter('?', "")
        fun param(name: String): String? =
            query.split('&').firstOrNull { it.substringBefore('=') == name }
                ?.substringAfter('=', "")?.takeIf { it.isNotEmpty() }
        val ticket = param("tk")?.trim().orEmpty()
        if (ticket.isEmpty()) return ScanRoute.Invalid("login qr missing tk")
        val expire = param("expire")?.toLongOrNull()
        val tokenTypes = param("token_types")?.toIntOrNull()
        return ScanRoute.LoginConfirm(ticket = ticket, expireSec = expire, tokenTypes = tokenTypes)
    }
}
