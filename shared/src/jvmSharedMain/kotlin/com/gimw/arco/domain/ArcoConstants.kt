package com.gimw.arco.domain

import java.time.ZoneId

// 🔴 全部魔数只允许定义在这一处（规格 §12.8）。
object ArcoConstants {
    // ── 业务标识 ──
    // 🔴 2026-12-13（新关卡迁移）：`7027512957`（元素战争：猛弓）→ `33023432589`（元素战争：猛弓！）。
    //    官方把「猛弓」换成了同名新关卡 ID：逐局记录、`played_cnt`、`levels/play_time` 全部按关卡独立累计，
    //    旧关卡 147 局 / 4320 场 / 1,620,446 秒都不再随新关卡返回。
    //    本地 `matches` / `level_stats` 没有 levelId 列 ⇒ 新旧逐局按 playAt 天然共存（同一玩法连续历史），
    //    这是产品口径，不是合并缺陷；详见 docs/ARCO-元素战争猛弓-新关卡迁移影响评估-2026-12-13.md。
    const val LEVEL_ID = "33023432589"                // 猛弓！；本期唯一关卡（§1.2）
    /** 迁移前的旧关卡 ID：只用于归档文件命名、历史映射与设备取证，**不得再用于任何请求**。 */
    const val LEVEL_ID_LEGACY = "7027512957"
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
    // 🔴 2026-12-13 已删 `PROBE_MIN_INTERVAL_MS`（原 90s 探测缓存窗口）。
    //    原因见 docs/ARCO-元素战争猛弓-新关卡迁移影响评估-2026-12-13.md §3.2：切关后 90s 内
    //    复用 `play_probe` 旧快照会把新关卡首刷判成「无变化」而吞掉；现在每次非 force 同步都实发
    //    一次探测，探测本身仍是 1 个请求换 6–8 个请求的节流器，`play_probe` 表保留。
    //    ⚠️ 不要为了「省请求」把 90s 缓存加回来 —— 要省就在 play_probe 上加 levelId 维度，而不是复用旧关卡快照。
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
