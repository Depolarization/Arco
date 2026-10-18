package com.gimw.arco.data.sync

import com.gimw.arco.data.settings.SettingsPreferences
import com.gimw.arco.domain.sync.shouldTriggerEventSync
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.flow.first

/**
 * 事件路径同步入口（spec §1.2「触发点（双端）」的**共享实现**）。
 *
 * 🔴 只服务「获焦 / resume 事件」这一条路径：桌面 `addWindowFocusListener` 的 `focusGained`
 *    与安卓 `ON_RESUME` 两端壳各 3 行调用 [fromEvent]，**不必接触 [com.gimw.arco.ui.login.GateViewModel]**
 *    （壳层拿不到 VM，也不该拿）。启动与账号激活走 `GateViewModel.autoSync(fromEvent = false)`，
 *    永远放行、**不经过本类**——那两条路径不受 10min 事件冷却约束。
 *
 * 行为契约（与 S1-MECH 原 `autoSync(fromEvent = true)` 分支一致）：
 * 1. 距上次事件同步不足 [com.gimw.arco.domain.sync.EVENT_SYNC_COOLDOWN_MS] ⇒ **静默返回**
 *    （不改 UI 状态、不记同步状态，只在 stdout 留一行）；
 * 2. 放行 ⇒ **先落时间戳再同步**——即便随后被 `SyncOrchestrator` 的 Running 守卫挡回，
 *    这次事件也算用掉了冷却，否则连点会无限放大请求。
 *
 * 未登录时不在本类里挡：`SyncOrchestrator` 自身会回 [SyncOutcome.ReloginRequired]，
 * 代价是这次事件把冷却用掉了（无实际损失：登录路径走 `autoSync`，不受冷却约束）。
 *
 * 无参构造：Android 侧经 `appContextOf` 兜底、桌面侧允许 null，两端同一份代码。
 */
object EventSyncTrigger {

    private const val TAG = "ArcoEventSync"

    /**
     * 事件触发一次同步（不强制全量：`force = false` ⇒ 走「廉价探测 + 有变化才全量」的两段式）。
     *
     * 冷却是**纯本地**的（`last_event_sync_at` 单键，不分账号），与账号无关：
     * 切号后第一次事件也会被冷却挡一次，属可接受的既定行为（换号/首登路径本身走 `autoSync`，不受此限）。
     */
    suspend fun fromEvent() {
        val settings = SettingsPreferences()
        val nowMs = System.currentTimeMillis()
        val lastEventMs = settings.lastEventSyncAtMs.first()
        if (!shouldTriggerEventSync(lastEventMs, nowMs)) {
            ArcoLog.i(TAG, "event sync suppressed: within cooldown")
            return
        }
        settings.setLastEventSyncAtMs(nowMs)
        SyncOrchestrator.get().sync(force = false)
    }
}