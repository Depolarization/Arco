package com.gimw.arco.domain.sync

// 🔴 零 Android 依赖：与 [decideFullSync] 同层，云端同步频率的唯一判据集中在本文件。
//
// 本工程的「同步」是两层（设计规格 §8.5.2），本文件【只】控第二层：
//   ① 米哈游网关拉战绩落本地 —— 核心功能，无论本文件返回什么都照常跑；
//   ② 云端数据库上传 / 下载 —— 备份 + 换机，本文件决定这一层跑不跑。
// ⇒ 「永不」不会让 App 变瞎，只是不再有云备份；这正是「软件可免数据库使用」的落点。

/** 云端同步间隔（天）。[NEVER] = 0 = 永不（彻底禁用云端）。 */
object CloudSyncInterval {
    const val NEVER = 0
    const val ONE_DAY = 1
    const val THREE_DAYS = 3
    const val SEVEN_DAYS = 7

    /**
     * 🔴 已从 UI 移除（用户 2026-10-17 裁决：去掉 20 天档，改为 1 天档）。
     * 常量保留**仅为读取存量偏好**（老用户可能存着 20），
     * 读出来后必须经 [normalizeIntervalDays] 归一，否则分段控件会没有任何一项高亮。
     */
    @Deprecated("已从 UI 移除；存量值请用 normalizeIntervalDays 归一")
    const val TWENTY_DAYS = 20

    /** 默认档（用户裁决：7 天）。 */
    const val DEFAULT = SEVEN_DAYS

    /** UI 四档的呈现顺序：1 天 / 3 天 / 7 天 / 永不。 */
    val OPTIONS: List<Int> = listOf(ONE_DAY, THREE_DAYS, SEVEN_DAYS, NEVER)

    /** 是否开启云端；[NEVER] 下 UI 不再显示云入口（用户裁决：等同解绑）。 */
    fun isEnabled(intervalDays: Int): Boolean = intervalDays > 0

    /**
     * 存量偏好归一：不在 [OPTIONS] 里的旧值（如已下线的 20 天）一律回落到 [DEFAULT]。
     * 🔴 不归一 ⇒ `SegmentedButton` 一个都不选中，用户会以为设置坏了。
     */
    fun normalizeIntervalDays(stored: Int): Int = if (stored in OPTIONS) stored else DEFAULT
}

/** 一天毫秒数；仅本文件与单测使用（天→毫秒换算的唯一出口）。 */
internal const val CLOUD_DAY_MS = 24L * 60L * 60L * 1000L

/**
 * 本轮是否要走云端（第二层）。
 *
 * 按优先级先命中先返回：
 * 1. [intervalDays] <= 0（永不）⇒ **false**，[force] 也不得绕过 —— 否则「彻底禁用」形同虚设；
 * 2. [force]（手动 [立即同步]）⇒ true；
 * 3. [lastAtMs] == null（从未同步过）⇒ true —— 新账号首次备份 / 新设备首次下行恢复，
 *    规格 §5.6「跨设备自动同步」的硬要求，不设这一条则换机后永远拉不回来；
 * 4. 墙钟回拨（[lastAtMs] 落在 [nowMs] 之后）⇒ true —— 防时钟异常导致此后永久不再同步；
 * 5. 否则：距上次 ≥ [intervalDays] 天 ⇒ true。
 *
 * 🔴 全部用 epoch 毫秒做减法，不做任何墙上时间 / 时区换算（时区只影响展示，不影响判据）。
 *
 * @param intervalDays 用户选择的间隔天；<= 0 表示「永不」
 * @param lastAtMs 该账号上次**云端**同步成功的墙钟；null = 从未同步过
 * @param nowMs 本次墙钟
 * @param force 手动立即同步；🔴 不是「米哈游层的 force」，两者互不传导
 */
fun shouldSyncCloud(
    intervalDays: Int,
    lastAtMs: Long?,
    nowMs: Long,
    force: Boolean,
): Boolean {
    if (intervalDays <= 0) return false
    if (force) return true
    if (lastAtMs == null) return true
    val elapsed = nowMs - lastAtMs
    if (elapsed < 0) return true
    return elapsed >= intervalDays.toLong() * CLOUD_DAY_MS
}

/** 手动「立即同步」的云上行节流窗口：1 小时。 */
internal const val MANUAL_CLOUD_SYNC_THROTTLE_MS = 60L * 60L * 1000L

/**
 * 手动「立即同步」本轮是否放行**云上行**。
 *
 * 🔴 只作用于手动按钮，与 [shouldSyncCloud]（自动档位判定）互不影响：
 * 档位判定管「到期没到期」，本函数管「按钮按得太密」。
 *
 * 判据（先命中先返回）：
 * 1. [intervalDays] <= 0（永不）⇒ false —— 「彻底禁用」对手动同样成立；
 * 2. [lastCloudAtMs] == null（该账号从未云上行成功过）⇒ true —— 首次备份不能被节流挡死；
 * 3. 墙钟回拨（上次成功时刻落在 [nowMs] 之后）⇒ true —— 与 [shouldSyncCloud] 同口径，防永久停摆；
 * 4. 否则：距上次云上行成功 ≥ [throttleMs] ⇒ true。
 */
fun shouldAllowManualCloudSync(
    intervalDays: Int,
    lastCloudAtMs: Long?,
    nowMs: Long,
    throttleMs: Long = MANUAL_CLOUD_SYNC_THROTTLE_MS,
): Boolean {
    if (intervalDays <= 0) return false
    if (lastCloudAtMs == null) return true
    val elapsed = nowMs - lastCloudAtMs
    if (elapsed < 0) return true
    return elapsed >= throttleMs
}
