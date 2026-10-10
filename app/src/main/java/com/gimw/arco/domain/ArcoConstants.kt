package com.gimw.arco.domain

import java.time.ZoneId

// 🔴 全部魔数只允许定义在这一处（规格 §12.8）。ARCO_CLOUD_SALT 不在此（敏感、不落盘，见 §4.2）。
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

    // ── 云 ──
    const val CLOUD_ENV_ID = "mw-mb1-d0g66zqrs01c46114"     // 原样使用
    const val CLOUD_USERNAME_PREFIX = "u"                   // u<gameUid>（§4.2）

    // ── 关于页（D-10）──
    const val FEEDBACK_URL = "https://space.bilibili.com/560719483"   // 用户 B 站主页，ACTION_VIEW 打开

    // ── 保留策略（§4.2 / §4.1）──
    const val LOCAL_SYNC_LOG_KEEP = 500
    const val CLOUD_LEVEL_STATS_KEEP = 180
    const val CLOUD_SYNC_LOG_KEEP_DAYS = 90
}
