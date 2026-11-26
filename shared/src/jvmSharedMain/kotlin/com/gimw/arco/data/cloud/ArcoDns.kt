package com.gimw.arco.data.cloud

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 云端专用 DoH 解析（2026-11-15 加固，见《ARCO-云通道可用性取证与加固-2026-11-15》§5.2-C）。
 *
 * 背景：大陆部分 ISP 对 `*.supabase.co` 存在 **DNS 污染**（解析层劫持）——换成加密解析即可绕过；
 * 若用户属 SNI/IP 级阻断则 DoH 无效（此时只能回落系统解析，行为与旧版一致）。
 *
 * 解析顺序：**AliDNS DoH → DNSPod DoH → 系统 DNS**（两级国内加密解析 + 兜底）。
 * 结果缓存 5 分钟（进程内），DoH 查询 6s 超时、失败即降级，**绝不阻塞主链路超过一次系统解析的成本**。
 *
 * 🔴 只装在云端 HTTP 客户端（[CloudBaseHttpImpl.defaultClient]）；游戏数据同步（米哈游直连）
 *    与更新检查不经过它——后者有自己的镜像域名面，语义不同。
 * 🔴 本机/回环/IP 字面量直接走系统解析：单测 MockWebServer（127.0.0.1）零开销。
 */
object ArcoDns : Dns {

    private const val CACHE_TTL_MS = 5 * 60_000L

    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    /** AliDNS DoH：IP 直连 URL（其证书含 223.5.5.5 的 IP SAN），失败不影响主链路。 */
    private val aliDns: Dns by lazy {
        DnsOverHttps.Builder().client(dohClient)
            .url("https://223.5.5.5/dns-query".toHttpUrl())
            .bootstrapDnsHosts(inet("223.5.5.5"), inet("223.6.6.6"))
            .build()
    }

    /** DNSPod DoH：doh.pub 需经 bootstrap IP 解析自身。 */
    private val dnsPod: Dns by lazy {
        DnsOverHttps.Builder().client(dohClient)
            .url("https://doh.pub/dns-query".toHttpUrl())
            .bootstrapDnsHosts(inet("1.12.12.12"), inet("120.53.53.53"))
            .build()
    }

    private data class CacheEntry(val ips: List<InetAddress>, val expireAtMs: Long)

    override fun lookup(hostname: String): List<InetAddress> {
        if (isLocalOrIpLiteral(hostname)) return Dns.SYSTEM.lookup(hostname)

        val now = System.currentTimeMillis()
        cache[hostname]?.takeIf { now < it.expireAtMs }?.let { return it.ips }

        val resolved = tryDns(aliDns, hostname)
            ?: tryDns(dnsPod, hostname)
            ?: Dns.SYSTEM.lookup(hostname)
        if (resolved.isNotEmpty()) {
            cache[hostname] = CacheEntry(resolved, now + CACHE_TTL_MS)
        }
        return resolved
    }

    /** 任何一层失败（网络/超时/证书）都只降级，不抛出。 */
    private fun tryDns(dns: Dns, hostname: String): List<InetAddress>? = try {
        dns.lookup(hostname).takeIf { it.isNotEmpty() }
    } catch (_: Exception) {
        null
    }

    private fun isLocalOrIpLiteral(hostname: String): Boolean {
        if (hostname == "localhost" || hostname == "127.0.0.1" || hostname == "::1") return true
        if (hostname.endsWith(".localhost") || hostname.endsWith(".local")) return true
        // IPv4 / IPv6 字面量（InetAddress.getByName 对 IP 字面量不做 DNS 查询）
        val first = hostname.firstOrNull() ?: return false
        if (first.isDigit() || hostname.contains(':')) {
            runCatching { InetAddress.getByName(hostname) }.getOrNull()?.let { return true }
        }
        return false
    }

    private fun inet(literal: String): InetAddress = InetAddress.getByName(literal)
}
