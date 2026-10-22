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
 * 🔴 串行保证：[runLock] 是普通 `Mutex`（不可重入）⇒ work 永不并发；
 *    work 内部再调 [schedule] 不会自锁，只会把当前待执行槽换成下一轮。
 *
 * 对象级状态（单例）：整进程一条上行通道，与云端「≤6 次/小时」的压力量级假设一致。
 */
object UploadMerger {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 保护 [pendingWork] / [pendingJob] 两个字段的可见性；只做极短临界区，不跨挂起点。 */
    private val stateLock = Any()

    private var pendingWork: (suspend () -> Unit)? = null
    private var pendingJob: Job? = null

    /** 保证 work 自身不并发（不可重入的 Mutex）。 */
    private val runLock = Mutex()

    /**
     * 请求一次「窗口关闸后」的上行。
     *
     * @param windowMs 合并窗口；默认 [MERGE_UPLOAD_WINDOW_MS]。测试可注入小值。
     * @param work 真正上行的动作（读 pending → uploadNew → 回写标记）。
     */
    fun schedule(windowMs: Long = MERGE_UPLOAD_WINDOW_MS, work: suspend () -> Unit) {
        synchronized(stateLock) {
            pendingWork = work
            pendingJob?.cancel()
            pendingJob = scope.launch {
                delay(windowMs)
                runPending()
            }
        }
    }

    /**
     * 冲刷：丢弃待执行的 debounce 窗口，**立即**执行 [work]。
     *
     * 用于退出前冲刷与测试。执行前会取消窗口 job，保证不会在同一时刻再跑一次 pending。
     */
    suspend fun flushNow(work: suspend () -> Unit) {
        synchronized(stateLock) {
            pendingWork = null
            pendingJob?.cancel()
            pendingJob = null
        }
        runLock.withLock { work() }
    }

    /**
     * 手动冲刷（T14）：取消待执行的合并窗口，**立即执行当前 pending work**；无 pending ⇒ 空操作。
     *
     * 与 [flushNow] 带 work 的重载不同：本重载不注入新 work，只提前引爆**已排进窗口**的那一次
     * （即 [com.gimw.arco.data.sync.SyncOrchestrator.syncNow] 里刚由 [schedule] 排入的上行闭包），
     * 语义 = 「用户显式要求 ⇒ 不等 10 分钟，现在传」。
     * 🔴 事件驱动路径（[schedule]）的 debounce 合并语义不变，不许改成每次立即上行。
     */
    suspend fun flushNow() {
        val work = synchronized(stateLock) {
            pendingJob?.cancel()
            pendingJob = null
            pendingWork.also { pendingWork = null }
        } ?: return
        runLock.withLock { work() }
    }

    /** 仅供测试/诊断：当前是否还有未执行的窗口。 */
    fun hasPending(): Boolean = synchronized(stateLock) { pendingWork != null }

    private suspend fun runPending() {
        val work = synchronized(stateLock) {
            pendingJob = null
            pendingWork.also { pendingWork = null }
        } ?: return
        runLock.withLock { work() }
    }
}
