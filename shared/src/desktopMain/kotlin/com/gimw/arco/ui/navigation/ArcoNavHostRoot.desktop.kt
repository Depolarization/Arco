// 桌面导航壳（W7d 方案 C 的桌面 actual）。
// 🔴 为什么桌面要自己写这一层：androidx navigation-compose 2.9.8 在 desktop 类路径上只有 jvmstubs 桩，
//    `rememberNavController` 首帧即抛 NotImplementedError（举证见 W7c 探针「导航阻塞」）⇒ 路由层无法共享。
//    桌面**只重写路由**：state 选页 + material3 Scaffold / NavigationRail / NavigationBar，
//    页面本体仍是 jvmSharedMain 的共享 Screen 原件 —— 本文件不含任何 Screen/ViewModel/数据逻辑（门槛⑦）。
// 与 Android 原件（androidMain/ArcoNavHost.kt）的可见行为对齐：五 Tab、≥840dp 换 rail、
// 二级页（about/seasons）隐藏导航条 + 返回箭头、起点记在 key() 之外（换账号后仍停在最近停留的 tab）。
// 🔴 切 Tab 保状态（硬要求）：Android 靠 NavGraph 的 saveState/restoreState；桌面没有 NavGraph，改成
//    「首访后不销毁」——已访问的一级页始终留在组合里，切 tab 只切换谁在台上（不可见页 alpha=0、仍按满尺寸
//    布局），所以各页 ViewModel、LazyList 滚动位、输入态都是活的，不会被重置；未访问过的页不提前组合
//    （与 Android 懒建 BackStackEntry 同形）。
package com.gimw.arco.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.about.AboutScreen
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
import com.gimw.arco.ui.screens.home.HomeScreen
import com.gimw.arco.ui.screens.ladder.LadderRefreshBus
import com.gimw.arco.ui.screens.ladder.LadderScreen
import com.gimw.arco.ui.screens.my.MyScreen
import com.gimw.arco.ui.screens.rank.RankScreen
import com.gimw.arco.ui.screens.records.RecordsScreen
import com.gimw.arco.ui.screens.season.SeasonScreen
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val ROUTE_HOME = "home"
private const val ROUTE_RECORDS = "records"
private const val ROUTE_RANK = "rank"
private const val ROUTE_LADDER = "ladder"
private const val ROUTE_MY = "my"
private const val ROUTE_SEASONS = "seasons"
private const val ROUTE_ABOUT = "about"

private data class DesktopDestination(
    val route: String,
    val icon: ImageVector,
    val labelRes: StringResource,
)

// 🔴 拓展位与 Android 原件同一张表：加页只改这里 + DesktopTabPage 的 when 分支。
private val desktopDestinations = listOf(
    DesktopDestination(ROUTE_HOME, Icons.Outlined.QueryStats, Res.string.nav_home),
    DesktopDestination(ROUTE_RECORDS, Icons.Outlined.ReceiptLong, Res.string.nav_records),
    DesktopDestination(ROUTE_RANK, Icons.Outlined.WorkspacePremium, Res.string.nav_rank),
    DesktopDestination(ROUTE_LADDER, Icons.Outlined.Leaderboard, Res.string.nav_ladder),
    DesktopDestination(ROUTE_MY, Icons.Outlined.Person, Res.string.nav_my),
)

private val RAIL_BREAKPOINT = 840.dp
private val RAIL_WIDTH = 80.dp
private val SEPARATOR_WIDTH = 1.dp

/** 「最近一次停留的一级 tab」纯记录盒（与 Android 原件的 TabMemory 同语义：非 State、只记账不重组）。 */
private class DesktopTabMemory(var route: String = ROUTE_HOME)

@Composable
internal actual fun ArcoNavHostRoot() {
    val accounts = LocalAccounts.current
    val currentUid = accounts.firstOrNull { it.isCurrent }?.gameUid
    val tabMemory = remember { DesktopTabMemory() }

    // 换账号 ⇒ key 变 ⇒ 整套路由重建，起点取 key() 外的那次快照（停在原页），与 Android V39-C 同一处理。
    key(currentUid) {
        DesktopNavShell(initialTab = tabMemory.route, onTabChanged = { tabMemory.route = it })
    }
}

/**
 * 桌面导航壳根。
 *
 * @param initialTab 起始一级 tab；运行期由 [ArcoNavHostRoot] 传「最近停留的那一页」，
 *   离屏截图 harness 用它直达指定 tab 取证（门槛⑤）。非法值回落 [ROUTE_HOME]。
 * @param startSecondary 起始直接盖上的二级页（about/seasons）；**默认 null = 无**，
 *   生产调用点（[ArcoNavHostRoot]）不传 ⇒ 行为逐字不变。仅供离屏截图 harness 直达二级页取证，
 *   与 [initialTab] 同一「harness 直达」模式。非法值同样回落 null（等同未传）。
 * @param onTabChanged 记账回调（换账号重建后仍能停在原页）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DesktopNavShell(
    initialTab: String = ROUTE_HOME,
    onTabChanged: (String) -> Unit = {},
    startSecondary: String? = null,
) {
    var currentTab by remember {
        mutableStateOf(if (desktopDestinations.any { it.route == initialTab }) initialTab else ROUTE_HOME)
    }
    var visitedTabs by remember { mutableStateOf(setOf(currentTab)) }
    // 二级页（about/seasons）盖在一级页台上；null = 当前在一级 tab。
    var secondaryRoute by remember {
        mutableStateOf(if (startSecondary == ROUTE_SEASONS || startSecondary == ROUTE_ABOUT) startSecondary else null)
    }

    fun selectTab(route: String) {
        currentTab = route
        visitedTabs = visitedTabs + route
        secondaryRoute = null
        onTabChanged(route)
    }

    val isTopLevel = secondaryRoute == null
    val activeRoute = secondaryRoute ?: currentTab

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= RAIL_BREAKPOINT

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        val labelRes = when (activeRoute) {
                            ROUTE_SEASONS -> Res.string.season_screen_title
                            ROUTE_ABOUT -> Res.string.about_screen_title
                            else -> desktopDestinations.firstOrNull { it.route == activeRoute }?.labelRes
                        }
                        Text(
                            stringResource(labelRes ?: Res.string.app_name),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (secondaryRoute != null) {
                            IconButton(onClick = { secondaryRoute = null }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(Res.string.action_back),
                                )
                            }
                        }
                    },
                    actions = {
                        // 🔴 2026-10-17 用户实测：首页「下拉刷新」不可达 —— 桌面端鼠标滚轮产生不了过滚，
                        //    PullToRefreshBox 的手势永远触发不到。这里给恒在的刷新入口（与 Android 同一份行为）。
                        if (activeRoute == ROUTE_HOME) {
                            val syncActions = LocalSyncActions.current
                            val syncState = LocalSyncState.current
                            IconButton(
                                onClick = { syncActions.syncNow() },
                                enabled = syncState !is SyncUiState.Running,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(Res.string.home_action_refresh),
                                )
                            }
                        }
                        // 🔴 天梯页没有全局 running 态可读，不加 enabled；重复点击由 VM 的 loading 单飞吸收。
                        if (activeRoute == ROUTE_LADDER) {
                            IconButton(onClick = { LadderRefreshBus.fire() }) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = stringResource(Res.string.home_action_refresh),
                                )
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (!useRail && isTopLevel) {
                    NavigationBar {
                        desktopDestinations.forEach { dest ->
                            val selected = currentTab == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { selectTab(dest.route) },
                                icon = { Icon(dest.icon, contentDescription = stringResource(dest.labelRes)) },
                                label = {
                                    Text(
                                        stringResource(dest.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                alwaysShowLabel = true,
                                modifier = Modifier.semantics {
                                    role = Role.Tab
                                    this.selected = selected
                                },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
                if (useRail && isTopLevel) {
                    // 🔴 桌面显式钉 80dp：CMP 1.8.2 用的 material3 fork 里 NavigationRail 是 wrap 宽的 Column，
                    //    头部那个 fillMaxWidth 的 Box 会把整条 rail 撑到全宽（Android 的 material3 1.4 自带 80dp
                    //    固定宽 ⇒ 同一份写法两端表现不同）。宽度取 material3 规范值 NavigationRailWidth=80dp。
                    NavigationRail(modifier = Modifier.width(RAIL_WIDTH)) {
                        // 🔴 2026-10-17 用户裁决:移除原 header 槽里的 QueryStats 图标（与「游玩」tab 同图标、不可点、无标签）。
                        //    注：原注释说「头部 fillMaxWidth 的 Box 会把 rail 撑到全宽」——Box 已删，但 RAIL_WIDTH 仍显式钉住，
                        //    保持两端宽度一致，不动这条约束。
                        desktopDestinations.forEach { dest ->
                            val selected = currentTab == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { selectTab(dest.route) },
                                icon = { Icon(dest.icon, contentDescription = stringResource(dest.labelRes)) },
                                label = {
                                    Text(
                                        stringResource(dest.labelRes),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.semantics {
                                    role = Role.Tab
                                    this.selected = selected
                                },
                            )
                        }
                    }
                    // rail 与内容之间的 1dp 竖分隔线。
                    // 🔴 桌面不照抄 Android 的 `HorizontalDivider(Modifier.fillMaxHeight())`：CMP 1.8.2 的
                    //    material3 fork 里 HorizontalDivider 内部带 fillMaxWidth()，放进 Row 会把整行宽度吃光
                    //    ⇒ 后面的 weight(1f) 内容区被压成 0 宽（离屏截图实测：rail 出来了、内容全空）。
                    //    这里用等价的显式 1dp 竖线，视觉与 Android 意图一致（hairline 分隔）。
                    Box(
                        modifier = Modifier
                            .width(SEPARATOR_WIDTH)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant),
                    )
                }
                Box(modifier = Modifier.fillMaxSize().weight(1f)) {
                    desktopDestinations.forEach { dest ->
                        if (dest.route in visitedTabs) {
                            val onStage = isTopLevel && dest.route == currentTab
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zIndex(if (onStage) 1f else 0f)
                                    .graphicsLayer { alpha = if (onStage) 1f else 0f },
                            ) {
                                DesktopTabPage(dest.route, onAbout = { secondaryRoute = ROUTE_ABOUT })
                            }
                        }
                    }
                    val secondary = secondaryRoute
                    if (secondary != null) {
                        Box(modifier = Modifier.fillMaxSize().zIndex(2f)) {
                            DesktopSecondaryPage(secondary, onBack = { secondaryRoute = null })
                        }
                    }
                }
            }
        }
    }
}

/** 一级页路由：只决定「哪个共享 Screen 上台」，页面本体全是共享原件。 */
@Composable
private fun DesktopTabPage(route: String, onAbout: () -> Unit) {
    when (route) {
        // 奇域详情页按 2026-10-16 用户裁决暂不移植：Android 原件里该路由同样停用、入口也已隐藏 ⇒ 桌面给 no-op。
        ROUTE_HOME -> HomeScreen(onOpenDetail = {})
        ROUTE_RECORDS -> RecordsScreen()
        ROUTE_RANK -> RankScreen()
        ROUTE_LADDER -> LadderScreen()
        ROUTE_MY -> MyScreen(onAbout = onAbout)
    }
}

/** 二级页路由（§8.5.1）：与 Android 原件同集（seasons / about）。 */
@Composable
private fun DesktopSecondaryPage(route: String, onBack: () -> Unit) {
    when (route) {
        ROUTE_SEASONS -> SeasonScreen(onBack = onBack)
        ROUTE_ABOUT -> AboutScreen()
    }
}
