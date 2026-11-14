package com.gimw.arco.data.sync

import com.gimw.arco.domain.sync.MERGE_UPLOAD_WINDOW_MS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 云端上行合并器（spec §1.2「云端层：本地层产出新数据 → 5–10min 合并窗口 → 一次批量上行」）。
 *
 * 语义 = **debounce**（不是 throttle）：
 * - [schedule] 在窗口内被调用 N 次 ⇒ 只保留最后一次 work，窗口关闸后**只执行一次**；
 * - 每次 schedule 都会把窗口从当前时刻重新计时 ⇒ 持续高频变化下退化为「安静 10 分钟后传一次」。
 *
 * 🔴 只做**合并与串行**，刻意**不做重试**：重试策略（退避次数、可重试错误码）由 work 的调用方
 *    best-effort 决定，失败一律记 [com.gimw.arco.data.cloud.CloudResultStore]。理由：这里没有
 *    账号上下文也没有持久化的重试队列，塞进重试只会做出一个「进程一死就丢」的假重试。
 *
 * 🔴 串行保证：[runLock] 是普通 `Mutex`（不可重入）⇒ work 永不并发（跨账号也不并发）；
 *    work 内部再调 [schedule] 不会自锁，只会把当前待执行槽换成下一轮。
 *
 * 🔴 **槽按账号（gameUid）分区**（2026-11-14 P0-3，用户批准「放宽限流」）：
 *    旧实现是进程级**单槽**——每次 schedule 都 `cancel` 上一个未 flush 的窗口任务，
 *    且闭包捕获 schedule 时刻的活跃账号 ⇒ 多账号来回切换时 A 的待上行被 B 的 schedule
 *    **反复取消推迟**（2026-10-19 已查明留档：「A/B 频繁来回切会互相取消导致上传延迟」）。
 *    现在每个账号一条独立的 debounce 窗口，互不取消；手动冲刷 [flushNow()] 一次带走全部账号。
 *    压力量级不变：事件路径每账号仍 ≤6 次窗口/小时，总量 = 账号数 × 6（个位数账号，可忽略）。
 */
object UploadMerger {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 保护 [slots] 内槽字段的可见性；只做极短临界区，不跨挂起点。 */
    private val stateLock = Any()

    /** 每个账号一条待执行槽（work + 窗口 job）。 */
    private class Slot {
        var work: (suspend () -> Unit)? = null
        var job: Job? = null
    }

    private val slots = HashMap<String, Slot>()

    /** 保证 work 自身不并发（不可重入的 Mutex，跨账号共享——work 永不并发）。 */
    private val runLock = Mutex()

    /**
     * 请求一次「窗口关闸后」的上行。
     *
     * @param key 账号维度（gameUid）。同 key 的多次 schedule 互相合并（debounce）；
     *   不同 key 各自独立计时、互不取消（2026-11-14 P0-3）。
     * @param windowMs 合并窗口；默认 [MERGE_UPLOAD_WINDOW_MS]。测试可注入小值。
     * @param work 真正上行的动作（读 pending → uploadNew → 回写标记）。
     */
    fun schedule(key: String, windowMs: Long = MERGE_UPLOAD_WINDOW_MS, work: suspend () -> Unit) {
        synchronized(stateLock) {
            val slot = slots.getOrPut(key) { Slot() }
            slot.work = work
            slot.job?.cancel()
            slot.job = scope.launch {
                delay(windowMs)
                runPending(key)
            }
        }
    }

    /**
     * 冲刷指定账号：丢弃该账号的待执行窗口，**立即**执行其 work；无 pending ⇒ 空操作。
     *
     * 执行前会取消窗口 job，保证不会在同一时刻再跑一次 pending。
     */
    suspend fun flushNow(key: String) {
        val work = synchronized(stateLock) {
            val slot = slots[key] ?: return
            slot.job?.cancel()
            slot.job = null
            slot.work.also { slot.work = null }
        } ?: return
        runLock.withLock { work() }
    }

    /**
     * 手动冲刷（T14）：取消**全部账号**的待执行窗口并逐一立即执行（按 key 字母序，确定性顺序）；
     * 无任何 pending ⇒ 空操作。
     *
     * 与 [flushNow] 带 work 的重载不同：本重载不注入新 work，只提前引爆**已排进窗口**的那些
     * （即 [com.gimw.arco.data.sync.SyncOrchestrator.syncNow] 里刚由 [schedule] 排入的上行闭包），
     * 语义 = 「用户显式要求 ⇒ 不等 10 分钟，现在传」。
     * 🔴 2026-11-14 P0-3：从「只冲当前单槽」改为**冲全部账号**——切号后被推迟的旧账号待上行
     *    也一起带走（正是多账号用户「分数迟迟不上榜」的解药之一）；槽已按账号分区，互不覆盖。
     * 🔴 事件驱动路径（[schedule]）的 debounce 合并语义不变，不许改成每次立即上行。
     */
    suspend fun flushNow() {
        val keys = synchronized(stateLock) {
            slots.entries.filter { it.value.work != null }.map { it.key }.sorted()
        }
        for (key in keys) {
            flushNow(key)
        }
    }

    /**
     * 冲刷并替换（测试/退出收尾用）：**丢弃全部账号**的待执行窗口，立即执行注入的 [work]。
     */
    suspend fun flushNow(work: suspend () -> Unit) {
        synchronized(stateLock) {
            for (slot in slots.values) {
                slot.job?.cancel()
                slot.job = null
                slot.work = null
            }
        }
        runLock.withLock { work() }
    }

    /** 仅供测试/诊断：当前是否还有未执行的窗口（任意账号）。 */
    fun hasPending(): Boolean = synchronized(stateLock) { slots.values.any { it.work != null } }

    private suspend fun runPending(key: String) {
        val work = synchronized(stateLock) {
            val slot = slots[key] ?: return
            slot.job = null
            slot.work.also { slot.work = null }
        } ?: return
        runLock.withLock { work() }
    }
}
