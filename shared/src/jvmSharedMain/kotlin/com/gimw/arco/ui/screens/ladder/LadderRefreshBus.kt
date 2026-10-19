package com.gimw.arco.ui.screens.ladder

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * 顶栏刷新按钮 → 天梯页刷新 的最小单向信号通道。
 *
 * 🔴 为什么需要它：用户要求刷新按钮放在**导航壳的顶栏**（`CenterAlignedTopAppBar` 的 actions，
 *    与「游玩」页那颗同位置），而 `LadderViewModel` 归 `LadderScreen` 所有 ——
 *    顶栏在 `Scaffold` 的 topBar 里，页面在 content 里，两者不在同一棵子树，
 *    `CompositionLocal` 传不进去（向下才能传）。所以用一个极薄的进程内信号桥接。
 *
 * 🔴 只传「按了一下」这个事实，**不持有任何业务状态**；不缓存、不去重（去重由 VM 的 loading 单飞负责）。
 * 🔴 `ticks` 从 0 起、每次 +1；页面侧必须 `drop(1)` 跳过初值，否则每次进页面都会多刷一次。
 */
object LadderRefreshBus {
    private val _ticks = MutableStateFlow(0)
    val ticks: StateFlow<Int> = _ticks.asStateFlow()

    fun fire() {
        _ticks.update { it + 1 }
    }
}
