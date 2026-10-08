package com.gimw.arco.data.update

object UpdateMirror {
    const val REPO_OWNER = "Depolarization"
    const val REPO_NAME = "Arco"
    const val DEFAULT_BRANCH = "main"

    const val GITHUB_API_BASE = "https://api.github.com"
    const val RELEASES_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"

    fun jsDelivr(path: String): String =
        "https://cdn.jsdelivr.net/gh/$REPO_OWNER/$REPO_NAME@$DEFAULT_BRANCH/$path"

    fun ghProxy(path: String): String =
        "https://gh-proxy.com/https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$DEFAULT_BRANCH/$path"

    fun ghFastTop(path: String): String =
        "https://ghfast.top/https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$DEFAULT_BRANCH/$path"

    fun ghProxyNet(path: String): String =
        "https://ghproxy.net/https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$DEFAULT_BRANCH/$path"

    fun candidates(path: String): List<String> =
        listOf(jsDelivr(path), ghProxy(path), ghFastTop(path), ghProxyNet(path))

    fun labelOf(url: String): String = when {
        url.startsWith("https://cdn.jsdelivr.net/") -> "jsDelivr"
        url.startsWith("https://gh-proxy.com/") -> "gh-proxy"
        url.startsWith("https://ghfast.top/") -> "ghfast.top"
        url.startsWith("https://ghproxy.net/") -> "ghproxy.net"
        else -> "unknown"
    }
}
