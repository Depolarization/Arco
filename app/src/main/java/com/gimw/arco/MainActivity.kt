package com.gimw.arco

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.lifecycleScope
import com.gimw.arco.data.heat.createHeatRepository
import com.gimw.arco.data.sync.EventSyncTrigger
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.ui.login.AppGate
import com.gimw.arco.ui.screens.home.HeatCard
import com.gimw.arco.ui.screens.home.HeatCardKind
import com.gimw.arco.ui.screens.home.LocalHeatCard
import com.gimw.arco.ui.screens.home.RateCard
import com.gimw.arco.ui.theme.ArcoTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            ArcoTheme {
                // 🔴 W5e：MyScreen 已在共享层，ArcoNavHost 直接引用 ⇒ W5d 的「我的」页注入槽删除。
                // 🔴 2026-11-03：两张官方指标卡（热度趋势 / 推荐率）由本层注入。已从「我的」页迁到
                //    **游玩页最下方**。
                // 🔴 2026-11-04：卡片与数据层下沉到 jvmSharedMain（Windows 版补齐同一组卡）⇒
                //    这里只剩「创建实例 + 注入槽」。工厂无参：ArcoDatabase 的 android actual 已对
                //    null Context 容错（退化到 ArcoApp 的 applicationContext），与 DesktopAppRoot 同签名。
                //    · 仓库在这里创建一次，两张卡共用 ⇒ 不会各自建库、也不会重复拉云端。
                //    · 槽带 (kind, selection, window)：kind 决定画哪张，后两者决定横轴与摘要措辞。
                //    · remember 让槽值跨重组保持同一实例，避免 HomeScreen 每次重组都收到新 lambda。
                val heatRepo = remember { createHeatRepository() }
                val heatCard: @Composable (HeatCardKind, WindowSelection, TimeWindow) -> Unit =
                    remember(heatRepo) {
                        { kind, selection, window ->
                            when (kind) {
                                HeatCardKind.TREND -> HeatCard(heatRepo, selection, window)
                                HeatCardKind.RATE -> RateCard(heatRepo, selection, window)
                            }
                        }
                    }
                CompositionLocalProvider(LocalHeatCard provides heatCard) {
                    AppGate()
                }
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
