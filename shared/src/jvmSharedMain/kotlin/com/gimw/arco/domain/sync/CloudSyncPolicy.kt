package com.gimw.arco.domain.sync

// 🔴 零 Android 依赖：与 [decideFullSync] 同层，云端同步的唯一判据集中在本文件。
//
// 设计（spec §1「全自动同步策略」，2026-10-18 用户决策）：
//   「频率概念彻底消失」——不再有 1/3/7/永不 四档，取而代之的是三个写死常量：
//     · 事件冷却 [EVENT_SYNC_COOLDOWN_MS]  只挡获焦/resume，启动与账号激活永远放行；
//     · 合并上行窗口 [MERGE_UPLOAD_WINDOW_MS] 多次变化合并成一次上行；
//     · 下行恢复节流 [RESTORE_MIN_INTERVAL_MS] ≥12h/设备/账号，首启与换号必做。
//   唯一的用户控件是「云端备份 开/关」，由 [backupEnabledFromLegacyInterval] 从旧档位迁移而来。
//
// 🔴 本文件**不得**再出现「天数/档位/手动节流」概念：旧档位只以**原始 int 值**的形式
//    从 DataStore 读进 [backupEnabledFromLegacyInterval]，归一后全工程只剩一个布尔。

// ── 写死常量（spec §1.3）──

/**
 * 获焦 / resume 事件的最小间隔（10 分钟）。
 *
 * 🔴 **只挡事件路径**：启动（AppGate `LaunchedEffect(Unit)`）与账号激活走 `autoSync(fromEvent = false)`，
 * 不受本常量约束——这是 2026-10-17 修掉的体感问题（切回来被节流挡回 ⇒ 用户以为没同步）。
 * 🔴 冷却时间戳 **按账号独立**（2026-11-14 P0-2，per-uid DataStore 键）：A 账号的事件
 * 不再吞掉 B 账号 10min 内的回前台同步（旧全局单键的跨账号互吞已废）。
 */
const val EVENT_SYNC_COOLDOWN_MS = 10L * 60L * 1000L

/**
 * 合并上行窗口（10 分钟，spec 允许 5–10）。
 *
 * 窗口内产生的新数据合并成**一次**上行：每账号上限 ≤6 次/小时，且只在真有 pending 数据时发出。
 * 🔴 槽按账号分区（2026-11-14 P0-3）：同账号互相合并，跨账号互不取消；
 *    手动刷新（`syncNow`）走 `flushNow()` 立即冲刷全部账号的待上行。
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

/**
 * 由「抓取前的本机最新对局时刻」推导本次云端下行水位。
 *
 * @param watermarkBeforeFetch **必须在任何本地写入之前**快照的 `local.maxOwnPlayAt(gameUid)`
 *   （`source <> 'peer'` 的本人行；同玩占位行不参与）：
 *   - `null` ⇒ 本次同步开始时本机**没有本人行**（重装 / 换机 / 新账号 / 只有 peer 行）⇒ 返回 `null` = **全量**；
 *   - 非 `null` ⇒ 返回 `watermark − overlapSec` = **增量**（含一段重叠窗，容忍另一设备补传略早的对局）。
 *
 * 🔴 **为什么这个函数必须存在、且参数必须叫「抓取前」**（2026-10-18 事故，规格 §5.6）：
 *    同步主链路的顺序是「抓逐局 → 落库 → 云端恢复」，若在恢复时才现算 `local.maxPlayAt()`，
 *    刚抓到的行（服务端一次最多回 300 条）已经把水位顶到最新 ⇒ 水位恒非空 ⇒
 *    「本机无数据 ⇒ 全量」这条分支**永远不可达**。实测后果：重装后云端 10/01–10/17 的
 *    86 局从未回补，天梯分按 300 局重算 7740 → 5740（名次第 8 → 第 13）。
 *
 * 本函数是**纯函数**，回归闸见 `CloudSyncPolicyTest.restoreSince*`。
 */
fun restoreSinceOf(watermarkBeforeFetch: Long?, overlapSec: Long): Long? {
    if (watermarkBeforeFetch == null) return null
    return watermarkBeforeFetch - overlapSec
}

/**
 * 本轮是否应该走**全量**云恢复（2026-10-25 审计 C2 的判定纯函数，回归闸见 `CloudSyncPolicyTest`）。
 *
 * 三个来源任一成立即全量：
 * 1. [localEmpty] —— 抓取前水位为 null（重装 / 换机 / 新账号），2026-10-19 既有裁决；
 * 2. [fullRestorePending] —— **上次全量恢复失败过**（持久标记）。没有这条，官方抓取会把本地水位
 *    顶高 ⇒ 之后每轮都只是「max−1 天」增量 ⇒ 云端更早历史**永久漏拉**（重装一次分数掉一截的同族事故）；
 * 3. [throttleDue] —— 12h 节流到期（`shouldRestoreFromCloud` 的结论）。
 *
 * 全量与增量的分工见 `SyncOrchestrator` 恢复分支：全量 ⇒ `since=null`。
 */
fun fullRestoreDue(localEmpty: Boolean, fullRestorePending: Boolean, throttleDue: Boolean): Boolean =
    localEmpty || fullRestorePending || throttleDue
