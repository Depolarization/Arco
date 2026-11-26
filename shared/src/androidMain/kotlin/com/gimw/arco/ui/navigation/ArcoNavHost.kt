// 导航骨架（规格 §8.1，照抄 GIGI）：Scaffold + CenterAlignedTopAppBar（居中标题）+ NavigationBar，
// 宽屏 ≥840dp 换 NavigationRail。一级页由下面的 destinations 表驱动，加页只改那一张表（拓展位）。
//
// 🔴 V39-C 教训（GIGI 实证，原样保留）：`NavHost(startDestination=…)` 必须在**一张图的生命周期内恒定**，
// 只有换账号（key 变）才允许换新起点。navigation-compose 2.9.8 的 NavHostKt 里图是
// `remember(navController, startDestination, route) { NavGraphBuilder(...).build() }` —— 记忆键**不含 builder**。
// 所以若把实时变量喂进 startDestination，每点一次底部导航都等于重建整张 NavGraph ⇒ setGraph ⇒
// 全部 NavBackStackEntry 连同各自 ViewModelStore 销毁重建 ⇒ 每次切页数据重填、页面重转菊花。
// 现在起点由 key() 作用域内的一次 remember 快照给出，TabMemory（普通类、非 State）只记账不进重组。
// 后人若图省事把 startDestination 改回实时变量，等于把这个 bug 原样放回。
package com.gimw.arco.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncUiState
// import com.gimw.arco.ui.screens.detail.StageDetailScreen   // 暂不移植见下方路由注释
import com.gimw.arco.ui.screens.home.HomeScreen
import com.gimw.arco.ui.screens.ladder.LadderRefreshBus
import com.gimw.arco.ui.screens.ladder.LadderScreen
import com.gimw.arco.ui.screens.records.RecordsScreen
import com.gimw.arco.ui.about.AboutScreen
import com.gimw.arco.ui.screens.my.MyScreen
import com.gimw.arco.ui.screens.rank.RankScreen
import com.gimw.arco.ui.screens.season.SeasonScreen

private const val ROUTE_HOME = "home"
private const val ROUTE_RECORDS = "records"
private const val ROUTE_RANK = "rank"
private const val ROUTE_LADDER = "ladder"
private const val ROUTE_MY = "my"

/** 二级页路由（§8.5.1）：🔴 不进 destinations，也因此永远不可能成为 startDestination。 */
private const val ROUTE_SEASONS = "seasons"
private const val ROUTE_ABOUT = "about"

/** 奇域详情页（T5）：带 levelId 参数（本期官方只认猛弓一个关卡，参数为后续扩展留位）。 */
// private const val ROUTE_DETAIL = "detail/{levelId}"  // 暂不移植（奇域详情页，见下方路由注释）

private data class ArcoDestination(
    val route: String,
    val icon: ImageVector,
    val labelRes: StringResource,
)

// 🔴 拓展位：destination 列表驱动，加页只改这一处（规格 §8.1）
private val destinations = listOf(
    ArcoDestination(ROUTE_HOME, Icons.Outlined.QueryStats, Res.string.nav_home),
    ArcoDestination(ROUTE_RECORDS, Icons.Outlined.ReceiptLong, Res.string.nav_records),
    ArcoDestination(ROUTE_RANK, Icons.Outlined.WorkspacePremium, Res.string.nav_rank),
    ArcoDestination(ROUTE_LADDER, Icons.Outlined.Leaderboard, Res.string.nav_ladder),
    ArcoDestination(ROUTE_MY, Icons.Outlined.Person, Res.string.nav_my),
)

private val RAIL_BREAKPOINT = 840.dp

/**
 * 「最近一次停留的一级 tab」的纯记录盒 —— 🔴 故意不用 mutableStateOf（V39-C）：
 * 它唯一的用途是换账号触发 key() 重建时给新图当起点（重建后停在原页）。
 * 用 State 的话每次换 tab 的写入都带着整棵壳重组，并把新值喂进 NavHost ⇒ 重建整张 NavGraph。
 * 普通 class 的写入不进快照比较 ⇒ 换 tab 只记账、不重组、不动图。
 */
private class TabMemory(var route: String = ROUTE_HOME)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArcoNavHost() {
    // 🔴 2026-10-19（用户 Windows/真机复测）：**不再按账号 key 重建整棵导航子树**。
    //    原先这里套了 `key(currentUid) { ... }`，换账号会把 navController / 返回栈 / 滚动位置 /
    //    所有 remember 一起丢掉（表现：整页重构、底部导航重新选中、列表滚回顶部）。
    //    各页 ViewModel 本来就按 `key = "<page>_${uid}"` 分实例 ⇒ 换号时 VM 自然换新，
    //    不需要在导航层重建。壳保持常驻，只换数据。
    val tabMemory = remember { TabMemory() }

    // 🔴 本张图的起点：整壳只快照一次。换 tab 只写 tabMemory.route，这里不重算
    // ⇒ startDestination 恒定 ⇒ NavGraph 不重建。
    val graphStartDestination = remember { tabMemory.route }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val baseRoute = currentRoute?.substringBefore('/')

    LaunchedEffect(baseRoute) {
        if (baseRoute != null && destinations.any { it.route == baseRoute }) {
            tabMemory.route = baseRoute
        }
    }

    BoxWithConstraints {
        val useRail = maxWidth >= RAIL_BREAKPOINT
        // 二级页（baseRoute 不在 destinations 里）⇒ 底栏/侧栏整体隐藏，避免出现「无选中项」的导航条。
        // baseRoute 还没解析出来的首帧按一级页处理，导航条不做「闪一下再出现」的抖动。
        val isTopLevel = baseRoute == null || destinations.any { it.route == baseRoute }

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        val labelRes = when (baseRoute) {
                            ROUTE_SEASONS -> Res.string.season_screen_title
                            ROUTE_ABOUT -> Res.string.about_screen_title
                            else -> destinations.firstOrNull { it.route == baseRoute }?.labelRes
                        }
                        Text(
                            stringResource(labelRes ?: Res.string.app_name),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (baseRoute == ROUTE_SEASONS || baseRoute == ROUTE_ABOUT) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(Res.string.action_back),
                                )
                            }
                        }
                    },
                    actions = {
                        // 🔴 2026-10-17 用户实测：首页「下拉刷新」不可达。
                        //    根因：PullToRefreshBox 依赖拖拽/过滚手势，桌面端鼠标滚轮产生不了过滚 ⇒ 手势失效。
                        //    这里给一个**恒在**的刷新入口（两端行为一致），下拉手势仍保留给触屏。
                        if (baseRoute == ROUTE_HOME) {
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
                        // 扫码授权入口(2026-11-01):我的页标题栏最右侧,进入本地二维码文件扫码流程。
                        if (baseRoute == ROUTE_MY) {
                            val ctx = LocalContext.current
                            IconButton(
                                onClick = {
                                    ctx.startActivity(
                                        Intent(ctx, com.gimw.arco.ui.broker.ScanEntryActivity::class.java)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.QrCodeScanner,
                                    contentDescription = stringResource(Res.string.action_scan),
                                )
                            }
                        }
                        // 🔴 天梯页没有全局 running 态可读，不加 enabled；重复点击由 VM 的 loading 单飞吸收。
                        if (baseRoute == ROUTE_LADDER) {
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
                        destinations.forEach { dest ->
                            val selected = baseRoute == dest.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navController.navigateToTab(dest.route) },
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
                    NavigationRail {
                        // 🔴 2026-10-17 用户裁决:移除原 header 槽里的 QueryStats 图标 ——
                        //    它与「游玩」tab 同一个图标、不可点、无标签,读起来像「一个没有文字的重复 tab」。
                        destinations.forEach { dest ->
                            val selected = baseRoute == dest.route
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navController.navigateToTab(dest.route) },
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
                    HorizontalDivider(
                        modifier = Modifier.fillMaxHeight(),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                NavHost(
                    navController = navController,
                    startDestination = graphStartDestination,
                    modifier = Modifier.fillMaxSize().weight(1f),
                ) {
                    composable(ROUTE_HOME) { HomeScreen(onOpenDetail = { navController.navigate("detail/${ArcoConstants.LEVEL_ID}") }) }
                    composable(ROUTE_RECORDS) { RecordsScreen() }
                    composable(ROUTE_RANK) { RankScreen() }
                    composable(ROUTE_LADDER) { LadderScreen() }
                    composable(ROUTE_MY) {
                        // 函数类型不能具名传参 ⇒ 位置实参（语义仍是「打开关于页」的动作）。
                        MyScreen { navController.navigate(ROUTE_ABOUT) }
                    }
                    // 🔴 2026-10-16 用户裁决：奇域详情页**暂不移植到 Windows 版**
                    //    ⇒ `ui/screens/detail/**`、`data/detail/**`、
                    //       `data/gateway/{CommentClient,StageDetailClient}.kt`、
                    //       `DetailEntryRow` 全部**保留在 :app（不删、不入 shared）**，
                    //       本路由随之停用（Android 端入口此前已隐藏，此处无可达路径）。
                    // 🔴 2026-11-04 用户裁决「Windows 版补齐热度卡片」：热度这一支已**单独**下沉
                    //    （`data/heat/**` + `data/gateway/LevelHeatClient.kt` + `ui/screens/home/HeatTrendCards.kt`
                    //     → `jvmSharedMain`，桌面组合根 `DesktopAppRoot` 注入 `LocalHeatCard`），
                    //    详情页仍**不移植**（本路由继续停用）。
                    // 🔴 死代码纪律：上述**详情页**文件一律不得移除；将来要补详情页时，
                    //    把剩余文件移入 shared 源集 + 取消本注释 + 取消 HomeScreen/MyScreen 的入口注释即可。
                    // composable(ROUTE_DETAIL) { entry ->
                    //     StageDetailScreen(
                    //         levelId = entry.arguments?.getString("levelId") ?: ArcoConstants.LEVEL_ID,
                    //         onBack = { navController.popBackStack() },
                    //     )
                    // }
                    composable(ROUTE_SEASONS) {
                        SeasonScreen(onBack = { navController.popBackStack() })
                    }
                    composable(ROUTE_ABOUT) {
                        AboutScreen()
                    }
                }
            }
        }
    }
}

// 切 tab 保存/恢复各自 back stack（§4.2 语义）：页面筛选与滚动状态不丢
private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
