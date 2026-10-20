package com.gimw.arco.domain

import java.time.ZoneId

// 🔴 全部魔数只允许定义在这一处（规格 §12.8）。
object ArcoConstants {
    // ── 业务标识 ──
    const val LEVEL_ID = "7027512957"                 // 猛弓；本期唯一关卡（§1.2）
    const val PLAYER_REGION = "cn_gf01"               // 官服；不做渠道服（§1.4）

    // ── 端点 ──
    const val UGC_API_HOST = "https://ugc-api.mihoyo.com"
    const val UGC_API_PREFIX = "/ugc_gateway/v1"
    const val AVATAR_CDN = "https://cngf01-picture-download.yuanshen.com"   // 自定义头像（§2.7）
    // 占位图不入网络请求，直接用 R.drawable（§8.4.1）

    // ── 时间 ──
    val ZONE: ZoneId = ZoneId.of("Asia/Shanghai")     // 🔴 全工程唯一时区（§6）
    const val SYNC_MIN_INTERVAL_MS = 12 * 60 * 60 * 1000L   // 全量兜底间隔 12h（D-05）
    // 探测自身最小间隔（数据文档 §10.2）：防前后台切来切去造成探测风暴；只挡探测，
    // 不挡 force=true 的手动同步，也不挡本地判据（90s 内强制条件仍由缓存快照抓到）。
    const val PROBE_MIN_INTERVAL_MS = 90_000L
    const val STALE_REMIND_DAYS = 21                  // ≥21 天未同步 → 应用内状态条（自检 D-06）
    const val WINDOW_ENGINEERING_DAYS = 30            // 官方留存窗口工程取值（§2.2）
    const val UNKNOWN_STATUS_WARN_DAYS = 31           // 状态条判"可能过期"的上限

    // ── 语义映射（§4.3，schemaVersion 改这里要同步 +1）──
    const val MAPPING_SCHEMA_VERSION = 2

    // ── 云（Supabase，T17 阶段 3 换库）──
    const val SUPABASE_URL = "https://auvlvmmvelfdovwbhlvv.supabase.co"
    // 🔴 publishable key 是**公开键**（前端可分发、RLS 照样生效），故可入 git；私钥/凭据一律不入库。
    const val SUPABASE_ANON_KEY = "sb_publishable_r5EaKDOYUWZA2dwdvqxnxw_tML4tfkG"
    const val SUPABASE_REST_PREFIX = "/rest/v1"                   // PostgREST：{SUPABASE_URL}{prefix}/{table}
    const val ARCO_AUTH_FN = "/functions/v1/arco-auth"            // Edge Function：换 ES256 JWT
    const val CLOUD_USERNAME_PREFIX = "u"                   // u<gameUid>（§4.2）

    // ── 更新清单签名 ──
    // 🔴 **可公开材料**：这里只有公钥（DER SPKI 的 base64），公钥本来就是发出去的、可进 APK 的；
    //    **私钥只在发版机**（不入 git、不进 APK）。算法 ECDSA P-256 / SHA-256，签名走分离文件
    //    `arco-update.json.sig`（base64 的 DER 签名），清单本体字节不动——四个镜像对同一份 JSON
    //    的空白/字段序不保证一致，把签名塞进 JSON 里必然验不过。
    /** keyId → 公钥；验签时逐个尝试，任一通过即接受，再回查清单里的 keyId 与命中公钥是否一致。 */
    val UPDATE_PUBKEYS: Map<String, String> = mapOf(
        "k1" to "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEaxO78ObBUpRsgbJs74P7+KKu/4bQ7Tfr38UixcHx/FmviuBGQ9DMBHeRNnR6PYM0t4FuD5kfDMDKEob7Z0LZwg==",
    )
    const val UPDATE_DEFAULT_KEY_ID = "k1"

    /**
     * 关于页「下载新版」的**直链**（platform → 标签 → URL）。
     *
     * 🔴 2026-10-20 用户反馈：下载要反复重试、速度慢。实测（4.3MB APK）：
     *    gh-proxy.com **2.35MB/s 满速** > ghfast.top 67KB/s > ghproxy.net 12KB/s，
     *    而**官方直链在国内经常直接不通**（curl 实测 HTTP 000）。⇒ 顺序按实测速度排。
     * 🔴 发布新版本时必须同步更新这里的 tag 与文件名；本页不走 update.json，
     *    因为「已是最新」时客户端拿不到 links（见 UpdateApi.evaluateMirrorResult）。
     */
    val UPDATE_DOWNLOAD_LINKS: Map<String, List<Pair<String, String>>> = mapOf(
        "android" to listOf(
            "镜像一（快）" to "https://gh-proxy.com/https://github.com/Depolarization/Arco/releases/download/v1.0.1/Arco-1.0.1.apk",
            "镜像二" to "https://ghfast.top/https://github.com/Depolarization/Arco/releases/download/v1.0.1/Arco-1.0.1.apk",
            "镜像三" to "https://ghproxy.net/https://github.com/Depolarization/Arco/releases/download/v1.0.1/Arco-1.0.1.apk",
        ),
        "windows" to listOf(
            "镜像一（快）" to "https://gh-proxy.com/https://github.com/Depolarization/Arco/releases/download/v1.0.1/Arco-1.0.1-windows-x64.zip",
            "镜像二" to "https://ghfast.top/https://github.com/Depolarization/Arco/releases/download/v1.0.1/Arco-1.0.1-windows-x64.zip",
            "镜像三" to "https://ghproxy.net/https://github.com/Depolarization/Arco/releases/download/v1.0.1/Arco-1.0.1-windows-x64.zip",
        ),
    )

    // ── 关于页（D-10）──
    const val FEEDBACK_URL = "https://space.bilibili.com/560719483"   // 用户 B 站主页，ACTION_VIEW 打开

    // ── 保留策略（§4.2 / §4.1）──
    const val LOCAL_SYNC_LOG_KEEP = 500
    const val CLOUD_LEVEL_STATS_KEEP = 180
    const val CLOUD_SYNC_LOG_KEEP_DAYS = 90
}
