package com.gimw.arco.ui.login

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import com.gimw.arco.data.heat.createHeatRepository
import com.gimw.arco.data.window.WindowSelection
import com.gimw.arco.domain.model.TimeWindow
import com.gimw.arco.ui.screens.home.HeatCard
import com.gimw.arco.ui.screens.home.HeatCardKind
import com.gimw.arco.ui.screens.home.LocalHeatCard
import com.gimw.arco.ui.screens.home.RateCard

/**
 * 桌面组合根（W7c）：补齐 `viewModel()` / `collectAsStateWithLifecycle()` 运行期需要的两个 owner，
 * 注入游玩页的官方指标卡（热度趋势 / 推荐率），然后渲染**与 [com.gimw.arco.MainActivity]
 * 完全相同的组合树** `AppGate()` —— 壳里零 UI/业务代码复制。
 *
 * 🔴 为什么放在 shared/desktopMain 而非 :desktop：`viewModel()` 在无 owner 的桌面会直接抛
 * "No ViewModelStoreOwner was provided"（MainActivity 靠 ComponentActivity 隐式提供，桌面没有 Activity）。
 * 提供 owner 要引用 `androidx.lifecycle.*`，而这些在 shared 里是 **implementation**（不外露给 :desktop 的
 * 编译类路径）⇒ 只能在本模块内装配。这里只做「装 owner + 注入数据层实例」这两件平台装配的事，
 * 不触碰任何 UI/业务逻辑。
 *
 * 🔴 2026-11-04 用户裁决「Windows 版补齐热度卡片」：热度数据层与卡片已下沉到 `jvmSharedMain`，
 *    本处按与 `MainActivity` 完全同构的方式注入 —— 仓库 `remember` 一次、两张卡共用，
 *    槽值同样 `remember(heatRepo)`，避免每次重组生成新 lambda。此前 Windows 不显示这两张卡，
 *    是因为当时数据层留在 `:app` 且桌面没有等价实现（2026-10-16 裁决，仅就热度作废）。
 */
@Composable
fun DesktopAppRoot() {
    // 🔴 必须在组合根创建一次：两张卡共用一个 HeatRepository ⇒ 一次云端刷新、一个 Room 实例。
    //    `ArcoDatabase.getInstance()` 的 desktop actual 忽略 Context，只按 ArcoRuntime 装的路径建库；
    //    Main.kt 的 `ArcoRuntime.install(DesktopPlatformEnv())` 早于 application{}，此处时序安全。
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
        DesktopOwners { AppGate() }
    }
}

/**
 * 桌面 owner 宿主：给 [content] 提供 ViewModelStore + 恒 RESUMED 的 Lifecycle。
 * 组合根与离屏截图 harness 共用同一份装配，避免 owner 逻辑两处复制。
 */
@Composable
fun DesktopOwners(content: @Composable () -> Unit) {
    val storeOwner = remember { DesktopViewModelStoreOwner() }
    val lifecycleOwner = remember { DesktopLifecycleOwner() }
    DisposableEffect(storeOwner) {
        onDispose { storeOwner.viewModelStore.clear() }
    }
    CompositionLocalProvider(
        LocalViewModelStoreOwner provides storeOwner,
        LocalLifecycleOwner provides lifecycleOwner,
    ) {
        content()
    }
}

/** 桌面 ViewModelStore 宿主：存活期与窗口一致，窗口关闭时 onDispose 清仓。 */
private class DesktopViewModelStoreOwner : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()
}

/**
 * 桌面 LifecycleOwner：窗口存活 ⇒ 恒 RESUMED。
 * `collectAsStateWithLifecycle` 只在 ≥STARTED 收集 ⇒ 置 RESUMED 让组合树始终活跃（无系统级暂停态）。
 *
 * 用 [LifecycleRegistry.createUnsafe]：本 owner 只在构造那一刻置一次 RESUMED、此后不再变更，
 * 无需主线程串行化。真实窗口在 EDT 组合、离屏截图 harness 在非 EDT 线程组合，unsafe 版让二者都成立。
 */
private class DesktopLifecycleOwner : LifecycleOwner {
    private val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry

    init {
        registry.currentState = Lifecycle.State.RESUMED
    }
}
