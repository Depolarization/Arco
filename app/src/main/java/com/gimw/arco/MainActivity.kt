package com.gimw.arco

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.gimw.arco.data.sync.EventSyncTrigger
import com.gimw.arco.ui.login.AppGate
import com.gimw.arco.ui.theme.ArcoTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ArcoTheme {
                // 🔴 W5e：MyScreen 已在共享层，ArcoNavHost 直接引用 ⇒ W5d 的「我的」页注入槽删除。
                AppGate()
            }
        }

        // 🔴 L2「回前台」事件同步钩子（spec §1.2 触发点之安卓侧）：
        //    **是什么**：ON_RESUME（从后台/锁屏/切任务卡回前台，或首帧冷启动）时唤醒一次同步检查，
        //        走共享入口 EventSyncTrigger.fromEvent()（force = false ⇒ 廉价探测 + 有变化才全量）。
        //    **为什么**：壳层拿不到 GateViewModel，也不该拿；本钩子是壳与「事件路径同步」之间唯一的桥，
        //        3~5 行即完成，不向壳泄漏任何同步策略。
        //    **与冷却的关系**：10min 事件冷却由 EventSyncTrigger 内部统一裁决——冷却未过时静默 return，
        //        所以频繁切前后台不会放大请求；冷启动首帧也会走一次 ON_RESUME，此时与启动路径
        //        （GateViewModel.autoSync(fromEvent = false)，永远放行）撞车，但同步请求本身经
        //        SyncOrchestrator 的 runMutex 单飞 + Running 守卫去重 ⇒ 不会产生双重同步。
        lifecycle.addObserver(LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                lifecycleScope.launch { EventSyncTrigger.fromEvent() }
            }
        })
    }
}
