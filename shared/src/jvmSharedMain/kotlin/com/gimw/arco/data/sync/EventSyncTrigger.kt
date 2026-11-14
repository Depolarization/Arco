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
 * 🔴 **冷却按账号独立**（2026-11-14 P0-2，用户批准「放宽限流」）：时间戳从全局单键改为
 *    per-uid 动态键（[SettingsPreferences.lastEventSyncAtMs]）。旧行为：A 账号落过时间戳 ⇒
 *    10min 内切到 B 再回前台，B 的事件同步被静默吞掉（2026-10-19 已查明的跨账号互吞，
 *    旧注释承认「属可接受的既定行为」）——多账号用户的「新账号数据迟迟不来」由此而来。
 *    现在 A 的事件只花 A 的冷却，B 回前台走自己的键（缺失 = 从未 = 放行）。
 *
 * 未登录时不在本类里挡：无账号可标记 ⇒ 不写节流戳直接放行，
 * `SyncOrchestrator` 自身会回 [SyncOutcome.ReloginRequired]（入口即返，零网络请求，无放大风险）。
 *
 * 无参构造：Android 侧经 `appContextOf` 兜底、桌面侧允许 null，两端同一份代码。
 */
object EventSyncTrigger {

    private const val TAG = "ArcoEventSync"

    /**
     * 事件触发一次同步（不强制全量：`force = false` ⇒ 走「廉价探测 + 有变化才全量」的两段式）。
     */
    suspend fun fromEvent() {
        val settings = SettingsPreferences()
        val orchestrator = SyncOrchestrator.get()
        val nowMs = System.currentTimeMillis()
        val gameUid = orchestrator.activeGameUidOrNull()
        if (gameUid == null) {
            ArcoLog.i(TAG, "event sync: no active account, pass through (ReloginRequired path)")
            orchestrator.sync(force = false)
            return
        }
        val lastEventMs = settings.lastEventSyncAtMs(gameUid).first()
        if (!shouldTriggerEventSync(lastEventMs, nowMs)) {
            ArcoLog.i(TAG, "event sync suppressed: within cooldown")
            return
        }
        settings.setLastEventSyncAtMs(gameUid, nowMs)
        orchestrator.sync(force = false)
    }
}
