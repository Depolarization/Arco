// 端外天梯展示页（设计 §2.2 / 2026-10-18 v3 改版 / 2026-10-19 v4 改版）。
//
// 布局（Material 3）：
//   ① **固定的赛季区间卡**（不随榜单滚动）——照首页 WindowBar 范式：可点、右侧展开箭头、点开走底部弹层选赛季。
//   ② 榜单 = 连续列表行（v8），每行从左到右：
//      **名次数字 · 头像 · 纵向两行(第一行 ID/昵称、第二行 UID) · 段位/分数堆叠 · 段位徽章**。
//
// 🔴 2026-10-18 用户裁决（三条）：
//   · 「天梯显示的都是 UID，没什么信息量」⇒ 行内必须有头像 + 昵称；UID 降为副文本。
//   · 「列表顶部的赛季卡片不要随着列表滚动」⇒ 卡片移出 LazyColumn，做成固定头部。
//   · 「卡片下方不要显示那个类似 chip 一样切换赛季的 row」⇒ 删掉 chip 行，
//     赛季切换收进卡片本身的底部弹层（与首页区间选择卡同款交互）。
//
// 🔴 2026-10-19 用户裁决（v4，参考端外 GIGI 天梯）：
//   · 行内**不显示玩家分数、不显示最后同步时间**（字段仍留在 `LadderRow`，只是本页不渲染）。
//   · 自己是自己是**加粗**即可，不画「我」标签。
//   · 前三名**只给名次数字上色**（主色 + Bold），不用金/银/铜金属色（深浅主题对比度不达标）。
//   · 行的底色与点击热区要**与屏幕同宽** ⇒ LazyColumn 不再留水平 contentPadding，
//     水平内边距下放到行内部（见 [LadderRowItem]）。
//   · 赛季弹层**不标「（已结束）」**，且赛季**按时间倒序**（最新在最上，越早越靠下）。
//
// 🔴 2026-10-19 二次真机复测（v5）四条：
//   · 弹层里「已选中」用**对钩**（与「我的」页账号列表同一图标），不用奖杯（奖杯是赛季语义，不是选中语义）。
//   · **头部卡的赛季名与弹层里的赛季名逐字相同**——去掉「（已结束）」后缀，两处不再一个说一个不说。
//   · **名次数字左右边距相等**：行首留白与「名次→头像」间距都取 `ArcoSpacing.lg`。
//   · 段位徽标放大到**与 ID/UID 两行堆叠等高**（bodyLarge 24 + bodySmall 16 = 40dp），段位名同步升一档；
//     **分隔线满屏宽**（不再左缩进到文字起点）。
//
// 🔴 2026-10-19 三次裁决（v6，仅行内右侧版式）：
//   · **段位名在左、徽标在右**。顺序决定对齐：整块右对齐时只有「固定的那条边」能全列对齐 ——
//     `[徽标][名]` 固定的是名右缘（名越长徽标越靠左，正是用户报的错位）；`[名][徽标]` 固定的是徽标右缘。
//   · 徽标 **40 → 32dp**（v5 的 40dp 是「徽标在文本右侧」时的口径；成为整行最右元素后 40dp 右边缘过重）。
//   · 昵称不会与段位名挤在一起：昵称列 weight(1f) + 省略号，间距恒为 12dp。
//
// 🔴 2026-10-19 v8 用户裁决（只对齐材料布局，不做完整 UI 设计）：
//   · **页面内不要刷新按钮**（按钮归导航壳顶栏）；赛季卡恢复整宽、上下留白相等。
//   · 他人行**不要卡片底色/行间距**，连续成列表；我的行只保留 0.12 主色底，去掉左侧色条。
//   · 名次**不要金/银/铜色块**，只要纯文本数字（前三名主色加粗）。
//   · **不要底部「我的成绩」常驻条**。
//
// 🔴 下拉刷新只重拉榜单（[LadderViewModel.refresh]），**不触发战绩同步**——与首页那枚刷新不是一回事。
// 🔴 段位名与星一律走 `domain/rank.locate` 本地换算，不信服务端文案。
package com.gimw.arco.ui.screens.ladder

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text

import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.data.cloud.LadderRow
import com.gimw.arco.data.local.dao.CoPlayStat
import com.gimw.arco.domain.ArcoConstants
import com.gimw.arco.domain.rank.locate
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.components.ArcoAvatar
import com.gimw.arco.ui.components.ArcoEmptyState
import com.gimw.arco.ui.components.ArcoShapes
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import com.gimw.arco.ui.components.ArcoSpacing
import com.gimw.arco.ui.components.PlayerInfoDialog
import com.gimw.arco.ui.components.RankBadge
import com.gimw.arco.ui.components.tabularNumbers
import com.gimw.arco.ui.components.tierNameOf
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.screens.my.AvatarToolSheet
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.stringResource
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 区间日期格式：与首页 [com.gimw.arco.ui.screens.home.rangeDateFormatter] 同款（全工程唯一区间写法）。 */
private val rangeDateFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.US)

/** 前三名用主色 + 加粗；其余普通文本色。 */
private const val PODIUM_RANK = 3

/** 名次列宽（v8 纯文本）：固定宽度让各位数字居中对齐。 */
private val RANK_COLUMN_WIDTH = 24.dp

/** 榜单头像直径（v7：40 → 44dp）。 */
private val LADDER_AVATAR_SIZE = 44.dp

/** 段位徽标直径（v7：32 → 36dp）。 */
private val LADDER_TIER_BADGE_SIZE = 36.dp

/** 行内上下内边距（行连续排列，间距由 padding 提供）。 */
private val LADDER_CARD_PADDING_V = 10.dp

/**
 * 🔴 对称锚点：`头像 ↔ ID/UID` 与 `段位堆叠 ↔ 段位图标` **必须共用这一个常量**，
 * 否则两处间距会各自漂移、左右不对称。
 */
private val LADDER_SYMMETRIC_GAP = ArcoSpacing.sm

/** 行的水平内容边距（空态/错误态/加载态与榜单行共用）。 */
private val LADDER_ROW_H_PADDING = 12.dp


/** 滚到距底部还有这么多行时触发一轮资料补拉（兜底轮，见 [LadderViewModel.ensureProfiles]）。 */
private const val LADDER_TAIL_TRIGGER_ROWS = 3

@Composable
fun LadderScreen() {
    val current = LocalAccounts.current.firstOrNull { it.isCurrent }
    if (current == null) {
        // 登录失效由 Gate 跳墙，本页只留白（与段位页/赛季页同一处理）
        Box(Modifier.fillMaxSize())
        return
    }
    val vm: LadderViewModel = viewModel(
        key = "ladder_${current.gameUid}",
        factory = LadderViewModel.factory(current.gameUid),
    )
    LadderContent(vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LadderContent(vm: LadderViewModel) {
    val seasons by vm.seasons.collectAsStateWithLifecycle()
    val selected by vm.selectedSeason.collectAsStateWithLifecycle()
    val rows by vm.rows.collectAsStateWithLifecycle()
    val loading by vm.loading.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val emptyReason by vm.emptyReason.collectAsStateWithLifecycle()
    val profilesLoading by vm.profilesLoading.collectAsStateWithLifecycle()

    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    // 玩家详情对话框（2026-10-28）：点他人行打开；同玩与分数均由宿主 composable 供数（见 LadderPlayerInfoDialog）。
    // 🔴 2026-11-03：改存 [LadderPlayerInfoArgs] 而非裸 LadderRow —— 同玩局数与最近战绩在**开窗前**取好，
    //    首帧就带齐行数，消除「最近战绩」行事后 append 造成的对话框抖动。
    var playerDetail by remember { mutableStateOf<LadderPlayerInfoArgs?>(null) }
    // 头像下载（2026-10-29）：对话框点头像 ⇒ 关对话框、开弹层（与「我的」页两段式同构）。
    // 🔴 scope 必须是页面级：AvatarToolSheet 的保存 Snackbar 在弹层关闭后才发（见其 hostScope 注释）。
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    var avatarSheetUid by remember { mutableStateOf<String?>(null) }
    // 🔴 换账号时 vm 换实例、本页不重新挂载（NavHost 按 route 复用）⇒ 浮窗必须主动关：
    //    留着的话旧账号的行会配上新账号的 selfUid 继续查，弹层也仍显示上一个人的头像。
    LaunchedEffect(vm) {
        playerDetail = null
        avatarSheetUid = null
    }
    val selectedSeason = seasons.firstOrNull { it.key == selected }
    // 🔴 2026-10-20 用户四次反馈「切赛季不回顶」。前三次都在「加载完再 scrollToItem(0)」上打转，
    //    真机复测全部无效（切过去仍停在榜第 7 名一带）。根因是 LazyColumn 在 items 变化时会按
    //    item key 重锚定，而两个赛季的榜单**共用大量 uid**，原先可见的那个 key 在新榜里同样存在，
    //    于是被拽回相近下标——不论 scroll 发生在数据前后。
    //    ⇒ 改成**按赛季重建列表状态**：换了榜就是一个全新的 LazyListState，不存在可保留的旧位置。
    //    代价：同一赛季内刷新/补拉资料仍复用同一 state（只有 selected 变才重建），滚动不被重置。
    val listState = remember(selected) { LazyListState() }
    // 🔴 v7：「不重入重拉」——刷新策略改为显式按钮 + 下拉（仅 Android），见 LADDER-VM 单。
    val isAndroid = ArcoRuntime.platform.platformName == "android"

    // 🔴 v8：顶部刷新按钮已移入导航壳顶栏，页面只接信号。
    //    `drop(1)` 跳过 StateFlow 初值，否则每次进入本页都会多刷一次。
    // 🔴 key 必须是 `vm` 而不是 Unit：换账号时本页会拿到新的 ViewModel（key = "ladder_<uid>"），
    //    若这里锁 Unit，闭包仍持有**旧账号的 VM**，点刷新会去刷上一个账号（串味）。
    LaunchedEffect(vm) {
        LadderRefreshBus.ticks.drop(1).collect { vm.refresh() }
    }

    // 🔴 把当前账号交给 VM：两个上榜开关按账号独立，VM 需要 uid 才能读对设置。
    val selfUid = LocalAccounts.current.firstOrNull { it.isCurrent }?.gameUid
    LaunchedEffect(selfUid) { vm.bindSelfUid(selfUid) }

    // 🔴 兜底轮：滑到接近底部再补一轮昵称/头像（补首轮漏掉/超时的人）。
    //    [LadderViewModel.ensureProfiles] 自身单飞 + 幂等，这里只管「什么时候提示一下」。
    LaunchedEffect(listState, vm) {
        snapshotFlow {
            val info = listState.layoutInfo
            if (info.totalItemsCount == 0) {
                false
            } else {
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= info.totalItemsCount - 1 - LADDER_TAIL_TRIGGER_ROWS
            }
        }.collect { nearTail ->
            if (nearTail) vm.ensureProfiles()
        }
    }

    // 头像下载弹层（2026-10-29）的 Snackbar 需要 Box 覆盖层 ⇒ 页面根改 Box 包 Column：
    //   Column 仍是唯一布局（fillMaxSize 两段不变），Snackbar 悬浮在底部不占列表高度。
    Box(modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // ── ① 固定头部：赛季卡（不参与榜单滚动；刷新按钮在导航壳顶栏）──
            // 🔴 上下留白相等：卡片下边距同时充当榜单顶部留白，不再和 contentPadding 叠加。
            Box(
                modifier = Modifier
                    .centeredMaxWidth()
                    .padding(
                        start = ArcoSpacing.lg,
                        end = ArcoSpacing.lg,
                        top = ArcoSpacing.lg,
                        bottom = ArcoSpacing.lg,
                    ),
            ) {
                SeasonHeaderCard(
                    season = selectedSeason,
                    onClick = { if (seasons.isNotEmpty()) sheetOpen = true },
                )
            }

            // ── ② 榜单：卡片行（桌面关下拉，Android 保留）──
            // 🔴 只有「已经在台面上的那一榜」再刷新时才转菊花；首帧/切榜交给页内 loading 态。
            LadderScrollHost(
                isAndroid = isAndroid,
                isRefreshing = loading && rows.isNotEmpty(),
                onRefresh = vm::refresh,
                modifier = Modifier.weight(1f).centeredMaxWidth(),
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    // 🔴 行要满宽，LazyColumn 不留水平 contentPadding；顶部留白已由赛季卡下边距提供。
                    contentPadding = PaddingValues(
                        top = 0.dp,
                        bottom = ArcoSpacing.xl,
                    ),
                    // 🔴 连续行：不加行间距（行内上下 padding 已提供呼吸感）。
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    when {
                        // 拉取中且台面为空 ⇒ 整页 loading（还没到本地赛季时同样落这里）
                        loading && rows.isEmpty() -> item(key = "loading") { LoadingBody() }

                        error -> item(key = "error") {
                            // v9 失败可见化：把异常的动作导向文案（如「云端繁忙，无需重扫」/
                            // 「游戏登录态已失效，请重新扫码」）放进错误态，不再只有一句「稍后重试」。
                            val errorDetail by vm.errorDetail.collectAsStateWithLifecycle()
                            ErrorBody(onRetry = vm::refresh, detail = errorDetail)
                        }

                        rows.isEmpty() -> item(key = "empty") { EmptyBody(emptyReason) }

                        else -> itemsIndexed(rows, key = { _, row -> row.gameUid }) { index, row ->
                            // 🔴 序号 = 返回顺序 +1：服务端把「我的排名」追加在尾部时，这里就是它在榜上的位置。
                            LadderRowItem(
                                rank = index + 1,
                                row = row,
                                mine = row.gameUid == vm.myUid,
                                profilesLoading = profilesLoading,
                                // 🔴 玩家详情对话框入口（2026-10-28）：仅他人行可点（自己行无详情语义）。
                                onClick = if (row.gameUid == vm.myUid) null else {
                                    {
                                        // 🔴 2026-11-03：先取首值再开窗（与记录页同口径），
                                        //    否则对话框先按「无最近战绩行」的高度画完，数据到达再长高 ⇒ 抖动。
                                        scope.launch {
                                            val coPlay = try {
                                                vm.observeCoPlayStat(row.gameUid).first().played
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                ArcoLog.w("ArcoLadder", "coPlay lookup failed: ${e.javaClass.simpleName}")
                                                0
                                            }
                                            val lastPlay = try {
                                                vm.observePeerMaxPlayAt(row.gameUid).first()
                                            } catch (e: kotlinx.coroutines.CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                ArcoLog.w("ArcoLadder", "maxPlay lookup failed: ${e.javaClass.simpleName}")
                                                null
                                            }
                                            // 🔴 2026-11-14（P0-4）：开窗即发起定向自愈（战绩增量；无赛季键 ⇒
                                            //    榜分 Skipped——本页分数=被点的榜行，浏览赛季语义，见 LadderViewModel）。
                                            //    节流/单飞/池内排除/闸全在协调器内，重开对话框 = no-op，零风暴。
                                            vm.refreshPeerInfo(row.gameUid)
                                            playerDetail = LadderPlayerInfoArgs(row, coPlay, lastPlay)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        ArcoSnackbarHostBottom(snackbarHostState)
    }

    if (sheetOpen) {
        SeasonPickerSheet(
            seasons = seasons,
            selected = selected,
            onDismiss = { sheetOpen = false },
            onPick = { key ->
                sheetOpen = false
                vm.selectSeason(key)
            },
        )
    }

    playerDetail?.let { args ->
        LadderPlayerInfoDialog(
            vm = vm,
            args = args,
            onAvatarClick = {
                // 两段式：**先关对话框再开弹层**，不做 AlertDialog + ModalBottomSheet 叠加
                //（桌面端叠层行为未实测，只读报告 §7.3 遗留风险；「我的」页已是同款两段式）。
                avatarSheetUid = args.row.gameUid
                playerDetail = null
            },
            onDismiss = { playerDetail = null },
        )
    }

    avatarSheetUid?.let { uid ->
        AvatarToolSheet(
            uid = uid,
            hostScope = scope,
            snackbarHostState = snackbarHostState,
            onDismiss = { avatarSheetUid = null },
        )
    }
}

/**
 * 天梯页玩家详情参数：行数据 + **开窗前预取**的同玩局数 / 最近战绩。
 *
 * 🔴 2026-11-03 修抖动：这三项原先分别是「直接取行」与「两条 Flow 从 null 起」，
 *    对话框会先按「没有最近战绩行」的高度布局完成，Flow 首发射到达后该行才被 append，
 *    用户看到文本整体跳动。改为开窗前一次性取齐，首帧即定高。
 */
private data class LadderPlayerInfoArgs(
    val row: LadderRow,
    val coPlay: Int,
    val lastPlayAtSec: Long?,
)

/**
 * 端外天梯 · 玩家信息宿主（2026-10-28 三版）：版式本体已抽到 [PlayerInfoDialog]（与逐局记录共用）。
 *
 * 本页只负责供数：分数直接取 `LadderRow.score`（零网络）；同玩局数与最近战绩走 Flow —— 全史补拉落库后
 * 数字自动刷新，不再是一次性 suspend 快照。
 */
@Composable
private fun LadderPlayerInfoDialog(
    vm: LadderViewModel,
    args: LadderPlayerInfoArgs,
    onAvatarClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val row = args.row
    // 🔴 2026-11-01：与记录页同款加固 —— 查询抛异常时不能让 collectAsStateWithLifecycle 把异常
    //    带进组合直接崩；catch 后保持 initialValue，只留日志。
    // 🔴 2026-11-03：initialValue 改为开窗前预取值（不再是 null），首帧即带齐行数 ⇒ 不再抖动。
    val statFlow = remember(vm, row.gameUid) {
        vm.observeCoPlayStat(row.gameUid)
            .catch { e -> ArcoLog.w("ArcoLadder", "coPlayStat failed: ${e.javaClass.simpleName}") }
    }
    val stat by statFlow.collectAsStateWithLifecycle(
        initialValue = CoPlayStat(played = args.coPlay, teammate = 0),
    )
    val maxPlayFlow = remember(vm, row.gameUid) {
        vm.observePeerMaxPlayAt(row.gameUid)
            .catch { e -> ArcoLog.w("ArcoLadder", "peerMaxPlayAt failed: ${e.javaClass.simpleName}") }
    }
    val maxPlay by maxPlayFlow.collectAsStateWithLifecycle(initialValue = args.lastPlayAtSec)
    PlayerInfoDialog(
        nickname = row.nickname,
        avatarType = row.avatarType,
        avatarThumbKey = row.avatarThumbKey,
        gameUid = row.gameUid,
        score = row.score,
        coPlayPlayed = stat.played,
        // 🔴 null = 本地没有他的任何行（榜上对手未必同玩过）⇒ 「最近战绩」整行不渲染，不编日期。
        lastPlayAtSec = maxPlay,
        onAvatarClick = onAvatarClick,
        onDismiss = onDismiss,
    )
}

/**
 * 榜单滚动宿主（v7）：只在这一层按平台分叉，正文的 LazyColumn 保持唯一一份。
 *
 * 🔴 桌面（platformName != "android"）**不挂 [PullToRefreshBox]**：Windows 上滚轮滚到顶
 *    继续滚会被识别成下拉手势，弹出一个没有实际作用的转圈。桌面刷新走导航壳顶栏那枚按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LadderScrollHost(
    isAndroid: Boolean,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    if (isAndroid) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            state = rememberPullToRefreshState(),
            modifier = modifier,
        ) {
            content()
        }
    } else {
        Box(modifier) { content() }
    }
}

// ── ① 赛季区间卡（固定头部；交互与首页 WindowBar 对齐）──────────────
/**
 * 当前选中赛季的时间区间卡。
 *
 * 🔴 **可点击**：点开走 [SeasonPickerSheet] 选赛季（与首页「时间区间选择卡」同款交互）。
 *    2026-10-18 之前赛季切换靠卡片下方那排 chip，已按用户裁决删除。
 */
@Composable
private fun SeasonHeaderCard(season: SeasonRow?, onClick: () -> Unit) {
    val range = season?.let { seasonRangeText(it) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
        shape = RoundedCornerShape(ArcoShapes.card),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(ArcoSpacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.EmojiEvents,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(end = ArcoSpacing.sm),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    // 🔴 2026-10-19 二次裁决：头部卡的赛季名与弹层里的赛季名**逐字相同**（都是 `label`）。
                    //    弹层早已按「时间倒序」表达先后，再在卡片上标「（已结束）」就是同一件事两套说法；
                    //    卡片的责任只是「我在看哪一榜」，把赛季名说清楚就够了。
                    text = season?.label ?: stringResource(Res.string.ladder_title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 🔴 边界缺失就不显示这一行（不是显示「—」）：缺边界时编造一个区间比空着更糟。
                if (range != null) {
                    Text(
                        text = range,
                        style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Icon(
                Icons.Outlined.ExpandMore,
                contentDescription = stringResource(Res.string.ladder_season_sheet_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 赛季选择弹层：照首页 `WindowSheet` 的行形态（标题 + 副标题 = 赛季全程区间 + 选中勾）。
 *
 * 🔴 2026-10-19 用户裁决：
 *   · **不标「（已结束）」**——结束赛季在弹层里不需要额外注脚，时间倒序本身就说明了先后。
 *   · **按时间倒序**：最新的赛季在最上，越早的越靠下（与 ViewModel 里给 `selectedSeason`
 *     用的升序相反）。倒序键与 ViewModel 排序同源：`wholeStartSec ?: playStartSec`，
 *     🔴 只改**展示顺序**，不改默认选中项（默认仍是当前赛季）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeasonPickerSheet(
    seasons: List<SeasonRow>,
    selected: String?,
    onDismiss: () -> Unit,
    onPick: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState()) {
        // 边界全缺（null）的赛季沉到最后，不猜它属于哪一年。
        val ordered = seasons.sortedWith(
            compareByDescending(nullsLast()) { it.wholeStartSec ?: it.playStartSec },
        )
        Column(Modifier.padding(bottom = ArcoSpacing.xl)) {
            Text(
                stringResource(Res.string.ladder_season_sheet_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.sm),
            )
            ordered.forEach { season ->
                SeasonSheetRow(
                    label = season.label,
                    subtitle = seasonRangeText(season),
                    selected = season.key == selected,
                    onClick = { onPick(season.key) },
                )
            }
        }
    }
}

@Composable
private fun SeasonSheetRow(label: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .semantics {
                this.selected = selected
                role = Role.RadioButton
            }
            .padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (selected) {
            // 🔴 2026-10-19 二次裁决：用**对钩**表示「已选中」（与「我的」页账号列表同一个图标）。
            //    此前用的奖杯是**赛季语义**（第一名/冠军），放在「当前看哪一榜」上会读成「这榜的冠军」。
            Icon(
                Icons.Outlined.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 赛季区间文案。
 *
 * 🔴 **一律用「赛季完整阶段」`[wholeStart, wholeEnd]`**（2026-10-18 用户裁决，规格 §2.3.1）。
 *
 * 回落规则（按序）：
 *   ① wholeStart/wholeEnd 都有 ⇒ 用整赛季区间（准备期起 ~ 展示期止）—— **主口径**；
 *   ② 否则 playStart/playEnd 都有 ⇒ 退化用游玩期（老数据未抓全时段时仍能显示）；
 *   ③ 都缺 ⇒ 返回 null，调用方不显示该行。
 *
 * ⚠️ 顺序不可颠倒：游玩期是本季 whole 的**真子集**，优先显示游玩期会让玩家看到
 *    「区间外的对局却计了分」，与算分口径自相矛盾。
 */
@Composable
private fun seasonRangeText(season: SeasonRow): String? {
    val playFrom = season.playStartSec
    val playTo = season.playEndSec
    val wholeFrom = season.wholeStartSec
    val wholeTo = season.wholeEndSec
    val range = when {
        wholeFrom != null && wholeTo != null -> wholeFrom to wholeTo
        playFrom != null && playTo != null -> playFrom to playTo
        else -> return null
    }
    return stringResource(
        Res.string.home_window_range,
        formatRangeDay(range.first),
        formatRangeDay(range.second),
    )
}

private fun formatRangeDay(epochSec: Long): String =
    Instant.ofEpochSecond(epochSec).atZone(ArcoConstants.ZONE).toLocalDate().format(rangeDateFormatter)

// ── ② 榜单行（名次数字 · 头像 · ID/昵称 + UID · 段位/分数 · 徽章）──
/**
 * 一行榜单（v8：只对齐官方材料布局，不做卡片视觉）。
 *
 * 从左到右：
 *   [名次 24dp] 12dp [头像 44dp] 8dp [昵称 / UID] [段位星 / 分数] 8dp [徽章 36dp]
 *
 * 🔴 他人行**无背景、无裁剪**，连续成列表；行距为 0，靠行内上下 padding 分隔。
 * 🔴 本人行：`primary.copy(alpha=0.12f)` 圆角色带（无左侧竖条）。
 * 🔴 间距对称：头像↔文字、文字↔徽章都走 [LADDER_SYMMETRIC_GAP]。
 * 🔴 **行点击（2026-10-28 起）**：他人行点击打开玩家详情对话框（onClick 非空才挂 clickable）；
 *    本人行无详情语义，保持不可点。
 */
@Composable
private fun LadderRowItem(
    rank: Int,
    row: LadderRow,
    mine: Boolean,
    profilesLoading: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val scheme = MaterialTheme.colorScheme
    val located = locate(row.score)
    val cardShape = RoundedCornerShape(ArcoShapes.card)

    // 🔴 本人行：底色**满宽、无圆角**（drawBehind 画 rect），内容列不受影响。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (mine) {
                    // 🔴 2026-10-19 用户裁决：本人行底色**与屏幕同宽、不要圆角**（内缩版观感更差）。
                    Modifier.drawBehind {
                        drawRect(color = scheme.primary.copy(alpha = 0.12f))
                    }
                } else {
                    Modifier
                }
            )
            .clickable(enabled = onClick != null) { onClick?.invoke() },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LADDER_ROW_H_PADDING, vertical = LADDER_CARD_PADDING_V),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LADDER_SYMMETRIC_GAP),
        ) {
            // 名次：纯文本，固定 24dp 宽 + 居中。
            // 🔴 左右视觉对称的等式：行左边缘→数字外侧 = 12dp；数字外侧→头像 = 8dp(Row spacing) + 4dp(end padding) = 12dp。
            //    数字在 24dp 列内居中，两侧各留 (24 - 数字宽)/2，因此总留白都是 12 + (24 - 数字宽)/2。
            //    ⚠️ 不要再改成固定方块/色块，否则这个等式失效。
            Text(
                text = rank.toString(),
                modifier = Modifier
                    // ⚠️ padding 必须在 width 之前：先留 4dp，再固定 24dp 列；反过来会把列压成 20dp 并让数字偏左。
                    .padding(end = 4.dp)
                    .width(RANK_COLUMN_WIDTH),
                style = MaterialTheme.typography.titleSmall.tabularNumbers(),
                fontWeight = if (rank <= PODIUM_RANK) FontWeight.Bold else FontWeight.Normal,
                color = if (rank <= PODIUM_RANK) scheme.primary else scheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )

            // 头像：外圈 2dp 主色描边（不改 ArcoAvatar 本身）。
            Box(
                modifier = Modifier
                    .size(LADDER_AVATAR_SIZE)
                    .border(2.dp, scheme.primary.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                ArcoAvatar(
                    avatarType = row.avatarType,
                    avatarThumbKey = row.avatarThumbKey,
                    size = LADDER_AVATAR_SIZE,
                )
                // 🔴 2026-10-20 用户实测反馈：新设备上占位头像阶段停留过久、且**没有加载动画**，
                //    看起来像「卡住/没数据」。正在补拉资料且这一行还没有昵称 ⇒ 盖一个 loading 指示。
                if (profilesLoading && !row.hasNickname) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(LADDER_AVATAR_SIZE * 0.42f),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Column(Modifier.weight(1f)) {
                // 第一行 = ID（昵称缺省时退回 UID，不编造「玩家1234」这类假名字）。
                Text(
                    text = if (row.hasNickname) row.nickname else row.gameUid,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 第二行 = UID：无论有没有昵称都显示（同名玩家靠它区分）。
                Text(
                    text = stringResource(Res.string.ladder_uid_inline, row.gameUid),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 右侧堆叠：上行段位 + 星，下行分数；徽章固定为整行最右元素。
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = stringResource(Res.string.rank_hero_tier_star, tierNameOf(located.tier), located.star),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = stringResource(Res.string.ladder_score_points, row.score.toString()),
                    style = MaterialTheme.typography.bodySmall.tabularNumbers(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            RankBadge(tier = located.tier, size = LADDER_TIER_BADGE_SIZE)
        }
    }
}

// ── 空态 / 错误态 / 加载态 ───────────────────────────────────────
/**
 * 空榜（T10 三分类）：🔴 三种「空」是三件事，不能再共用一句「本赛季暂无排名数据」——
 * 没赛季可查要去同步战绩、赛季榜还没同步上来、以及真的没人上榜。
 * 失败态不归这里管：网关抛异常走 [ErrorBody]（T2），永远不许伪装成空榜。
 * 🔴 2026-10-20 用户要求：与段位页/首页/逐局记录统一空态版式 ⇒ 走 [ArcoEmptyState]。
 */
@Composable
private fun EmptyBody(reason: EmptyReason) {
    val (title, body) = when (reason) {
        EmptyReason.NoSeasonData ->
            stringResource(Res.string.ladder_empty_no_season) to
                stringResource(Res.string.ladder_empty_no_season_body)

        EmptyReason.SeasonNotSynced ->
            stringResource(Res.string.ladder_empty_not_synced) to
                stringResource(Res.string.ladder_empty_not_synced_body)

        EmptyReason.ReallyEmpty ->
            stringResource(Res.string.ladder_empty) to stringResource(Res.string.ladder_empty_body)
    }
    ArcoEmptyState(
        icon = Icons.Outlined.Leaderboard,
        title = title,
        body = body,
        // LazyColumn 不留水平 contentPadding ⇒ 空态自己补水平留白（否则文字贴屏边）。
        modifier = Modifier.padding(horizontal = LADDER_ROW_H_PADDING),
    )
}

@Composable
private fun ErrorBody(onRetry: () -> Unit, detail: String? = null) {
    Card(
        shape = RoundedCornerShape(ArcoShapes.card),
        modifier = Modifier.fillMaxWidth().padding(horizontal = LADDER_ROW_H_PADDING),
    ) {
        Column(
            modifier = Modifier.padding(ArcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(ArcoSpacing.sm),
        ) {
            Text(
                text = stringResource(Res.string.sync_failed_retry),
                style = MaterialTheme.typography.bodyMedium,
            )
            // v9 失败可见化：具体原因（动作导向文案）紧跟其后；无 detail 时保持原样。
            if (!detail.isNullOrBlank()) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(onClick = onRetry, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(Res.string.home_action_retry))
            }
        }
    }
}

@Composable
private fun LoadingBody() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(240.dp)
            .padding(horizontal = LADDER_ROW_H_PADDING),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator()
        Text(
            text = stringResource(Res.string.ladder_loading),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = ArcoSpacing.md),
        )
    }
}

/** 宽屏（≥600dp）把内容宽度夹到 600dp，窄页满宽（与段位页/赛季页一致）。 */
@Composable
private fun Modifier.centeredMaxWidth(): Modifier {
    val widthDp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (widthDp >= 600.dp) {
        this.fillMaxWidth().widthIn(max = 600.dp)
    } else {
        this.fillMaxWidth()
    }
}
