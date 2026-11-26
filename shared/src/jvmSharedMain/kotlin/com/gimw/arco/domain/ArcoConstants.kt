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
    /**
     * `matches.syncedAt` 的**唯一口径**：epoch **毫秒**。
     *
     * 2026-11-16（T25）统一：历史上 peer 占位行曾写秒，`ReplicaMatchRepairPolicy.isReplicaCopy`
     * 用它判「谁先落库」⇒ 毫秒行与秒行同框时判据必然失真（可整账号误删）。
     * 本常量 = 「秒/毫秒」分界：epoch 秒在可预见未来恒 < 1e11，epoch 毫秒恒 ≥ 1e11。
     * 只用于**混口径防御**（迁移已把存量行 ×1000），不得用于业务时间比较。
     */
    const val EPOCH_SECONDS_CEILING = 100_000_000_000L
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
    /**
     * 🔴 gameUid 的**唯一**形状口径：6–12 位纯数字。三处硬校验一律从这里取，不许各写各的——
     * 换票请求体（`ScanCredential.isValid`）、公开行落库闸（`isPlausiblePublicRow`）、
     * 服务端天梯入口（`arco_submit_ladder_score` 的 `v_uid !~ '^[0-9]{6,12}$'`，2026-10-31 加固 B1.5）。
     * 曾因「客户端写死 9 位」差点在号段变化时把整页合法同玩行静默丢掉（且日志按纪律只打条数、不打 uid）。
     */
    val GAME_UID_PATTERN = Regex("\\d{6,12}")

    /**
     * 🔴 对局时刻允许领先本地时钟的秒数——**与服务端 RLS 同口径**（2026-10-31 加固 B3b：
     * `arco_matches_insert_own` 的 WITH CHECK 加了 `play_at <= now() + 86400`，只拦未来、不拦历史）。
     * 客户端必须在**组装上行批次时**先把越界行剔出去：上行按批 all-or-nothing，
     * 一条未来行会让该账号整批存量永久卡在云外（毒丸），而它的来源恰恰是「用户手工导入的备份」。
     * 剔除不等于丢弃：这些行保持 `cloudSynced=false`，真实时间过去 24h 后自然回到窗口内、照常补传。
     */
    const val CLOUD_PLAY_AT_FUTURE_TOLERANCE_SEC = 86400L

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
     * Releases 页面（关于页「下载」入口的唯一链接）。
     * 🔴 2026-10-20 用户裁决：**指向 release 页而不是资产直链**。
     *    硬编码直链的代价：不能检查更新的旧版拿不到新地址，逐级升级链条直接断掉。
     *    release 页天然带最新版本与全部历史资产，任何版本都能自己找到对应平台的包。
     */
    const val ARCO_RELEASES_URL = "https://github.com/Depolarization/Arco/releases"

    // ── 关于页（D-10）──
    const val FEEDBACK_URL = "https://space.bilibili.com/560719483"   // 用户 B 站主页，ACTION_VIEW 打开

    // ── 保留策略（§4.2 / §4.1）──
    const val LOCAL_SYNC_LOG_KEEP = 500
    const val CLOUD_LEVEL_STATS_KEEP = 180
    const val CLOUD_SYNC_LOG_KEEP_DAYS = 90
}
