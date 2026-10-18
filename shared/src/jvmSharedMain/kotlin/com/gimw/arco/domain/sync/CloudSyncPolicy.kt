package com.gimw.arco.domain.sync

// 🔴 零 Android 依赖：与 [decideFullSync] 同层，云端同步的唯一判据集中在本文件。
//
// 设计（spec §1「全自动同步策略」，2026-10-18 用户决策）：
//   「频率概念彻底消失」——不再有 1/3/7/永不 四档，取而代之的是三个写死常量：
//     · 事件冷却 [EVENT_SYNC_COOLDOWN_MS]  只挡获焦/resume，启动与账号激活永远放行；
//     · 合并上行窗口 [MERGE_UPLOAD_WINDOW_MS] 多次变化合并成一次上行；
//     · 下行恢复节流 [RESTORE_MIN_INTERVAL_MS] ≥12h/设备/账号，首启与换号必做。
//   唯一的用户控件是「云端备份 开/关」= [backupEnabledFromLegacyInterval] 迁移过来的总闸。

// ── 写死常量（spec §1.3）──

/**
 * 获焦 / resume 事件的最小间隔（10 分钟）。
 *
 * 🔴 **只挡事件路径**：启动（AppGate `LaunchedEffect(Unit)`）与账号激活走 `autoSync(fromEvent = false)`，
 * 不受本常量约束——这是 2026-10-17 修掉的体感问题（切回来被节流挡回 ⇒ 用户以为没同步）。
 */
const val EVENT_SYNC_COOLDOWN_MS = 10L * 60L * 1000L

/**
 * 合并上行窗口（10 分钟，spec 允许 5–10）。
 *
 * 窗口内产生的新数据合并成**一次**上行：上限 ≤6 次/小时，且只在真有 pending 数据时发出。
 * 🔴 只做合并与串行，不做重试——失败由调用方 best-effort 处理并记 `CloudResultStore`。
 */
const val MERGE_UPLOAD_WINDOW_MS = 10L * 60L * 1000L

/**
 * 下行恢复的最小间隔（12 小时/设备/账号）。
 *
 * 🔴 与本地层的 12h 全量兜底 `SYNC_MIN_INTERVAL_MS` 是**两件事**：那个防米哈游漏判，
 *    这个防云端下行过频（12h 节流 ⇒ ≤0.25 次/小时）。
 */
const val RESTORE_MIN_INTERVAL_MS = 12L * 60L * 60L * 1000L

/**
 * 获焦 / resume 事件本轮是否放行一次同步。
 *
 * 判据（先命中先返回）：
 * 1. [lastEventSyncAtMs] == null（从未因事件同步过）⇒ true —— 首次事件必须放行；
 * 2. 墙钟回拨（上次时刻落在 [nowMs] 之后）⇒ true —— 防时钟异常导致此后永久不再同步；
 * 3. 距上次 ≥ [EVENT_SYNC_COOLDOWN_MS] ⇒ true。
 *
 * 🔴 全部用 epoch 毫秒做减法，不做任何墙上时间 / 时区换算。
 * 🔴 调用方在放行时**必须**回写时间戳，否则冷却形同虚设。
 */
fun shouldTriggerEventSync(lastEventSyncAtMs: Long?, nowMs: Long): Boolean {
    if (lastEventSyncAtMs == null) return true
    val elapsed = nowMs - lastEventSyncAtMs
    if (elapsed < 0) return true
    return elapsed >= EVENT_SYNC_COOLDOWN_MS
}

/**
 * 下行恢复本轮是否放行（须同时满足总闸与 12h 节流）。
 *
 * 判据（先命中先返回）：
 * 1. [backupEnabled] == false（「云端备份」关闭）⇒ **false**，最高优先级，force 也不得绕过；
 * 2. [lastRestoreAtMs] == null（本设备/账号从未恢复过）⇒ true —— 首启与换号必做；
 * 3. 墙钟回拨 ⇒ true —— 防永久停摆；
 * 4. 距上次 ≥ [RESTORE_MIN_INTERVAL_MS] ⇒ true。
 */
fun shouldRestoreFromCloud(
    backupEnabled: Boolean,
    lastRestoreAtMs: Long?,
    nowMs: Long,
): Boolean {
    if (!backupEnabled) return false
    if (lastRestoreAtMs == null) return true
    val elapsed = nowMs - lastRestoreAtMs
    if (elapsed < 0) return true
    return elapsed >= RESTORE_MIN_INTERVAL_MS
}

/**
 * 存量偏好迁移（spec §1.6 硬要求）：老 `cloud_sync_interval_days` ⇒ 「云端备份 开/关」。
 *
 * - [storedDays] == null（新装 / 从未写过旧键）⇒ **true** —— 默认开，零设置的老用户直接受保护；
 * - > 0（1 / 3 / 7 / 20 天等任何旧档）⇒ **true** —— 档位已废，一律归一为「开」；
 * - == 0（旧「永不」）⇒ false —— 用户当初的关闭意图必须被尊重。
 *
 * 🔴 **未知值（负数 / 未来新增的整数 / 损坏写入）一律按 true（开）处理**，理由：
 *    这是迁移期的 **fail-open** 选择。「永不」的唯一来源是 0；任何非 0 值都只能来自
 *    曾经的「某个天数」或损坏数据，把它们解释成「用户想要关」等于让一条垃圾值静默
 *    剥夺用户的云备份——而备份缺失是不可逆的（数据丢在别处），错过一次同步可被下轮补上。
 *    误开备份的代价（多一次上行）远小于误关（丢数据），故取开。
 */
fun backupEnabledFromLegacyInterval(storedDays: Int?): Boolean {
    if (storedDays == null) return true
    return storedDays != 0
}

/** 一天毫秒数；仅本文件与单测使用（天→毫秒换算的唯一出口）。 */
internal const val CLOUD_DAY_MS = 24L * 60L * 60L * 1000L

// ── 以下为 S1-UI 撤掉「我的」页旧控件前的过渡保留物 ─────────────────────────────

/** 云端同步间隔（天）。[NEVER] = 0 = 永不（彻底禁用云端）。 */
@Deprecated("S1-UI 移除 UI 后删除；本期保留仅为 MyScreen 编译通过")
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

/**
 * 本轮是否要走云端（第二层）——**档位判据，已被新策略取代**。
 *
 * 🔴 新策略下生产代码不再调用：上行改走 [MERGE_UPLOAD_WINDOW_MS] 合并窗口 +「云端备份」总闸，
 *    下行走 [shouldRestoreFromCloud]。本函数保留仅为过渡期编译通过。
 *
 * @param intervalDays 用户选择的间隔天；<= 0 表示「永不」
 * @param lastAtMs 该账号上次**云端**同步成功的墙钟；null = 从未同步过
 * @param nowMs 本次墙钟
 * @param force 手动立即同步；🔴 不是「米哈游层的 force」，两者互不传导
 */
@Deprecated("S1-UI 移除 UI 后删除；档位已废，请用 shouldRestoreFromCloud + cloudBackupEnabled")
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
 * 手动「立即同步」本轮是否放行**云上行**——**按钮随 S1-UI 下架后一并删除**。
 *
 * 🔴 只作用于手动按钮，与 [shouldSyncCloud]（自动档位判定）互不影响：
 * 档位判定管「到期没到期」，本函数管「按钮按得太密」。
 */
@Deprecated("S1-UI 移除「立即同步」按钮后删除；本期保留仅为 MyScreen 编译通过")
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
