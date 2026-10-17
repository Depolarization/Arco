package com.gimw.arco.desktop

import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import kotlinx.coroutines.runBlocking

/**
 * 🔴 同步直通诊断器（**取证/复测专用**，不进运行期路径）。
 *
 * 背景：用户报「我的 → 立即同步」出加载视图但没同步、无报错。UI 层（AppGate.launchSync）当时的
 * catch 吞异常零日志、云端卡对 Failed 态零呈现 ⇒ 故障完全静默。本工具**绕过 UI** 直跑同一
 * [SyncOrchestrator] 栈（真实 DB / DPAPI 凭据 / 网络），把 outcome 或异常完整打 stdout：
 *   • 这里成功 ⇒ Orchestrator 层没问题，问题在 UI 层（Running 守卫 / 节流 / 状态呈现）
 *   • 这里抛/失败 ⇒ 拿到第一手异常与栈，就是根因
 *
 * 用法：`Arco.exe --sync-now [forceCloud]`（forceCloud 缺省 true）
 */
fun runSyncProbe(forceCloud: Boolean) {
    ArcoRuntime.install(DesktopPlatformEnv())
    ArcoLog.i("ArcoSyncProbe", "开始：force=true forceCloud=$forceCloud（同一 SyncOrchestrator 栈，真实凭据/DB/网络）")
    val outcome = runBlocking {
        try {
            SyncOrchestrator.get().sync(force = true, forceCloud = forceCloud) { restored, total ->
                ArcoLog.i("ArcoSyncProbe", "云恢复进度 $restored/$total")
            }
        } catch (t: Throwable) {
            ArcoLog.e("ArcoSyncProbe", "🔴 sync 抛出: $t")
            t.printStackTrace()
            null
        }
    }
    ArcoLog.i("ArcoSyncProbe", "outcome = $outcome")
    ArcoLog.i("ArcoSyncProbe", "完成")
}
