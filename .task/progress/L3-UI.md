# L3-UI 探针 · 端外天梯展示页与上榜开关（LadderScreen / LadderViewModel / MyScreen 开关行 / AboutScreen 披露 / 两端导航 / 文案 / SyncOrchestrator 委托）

- 状态：**done**
- 开工时间：2026-10-18
- 派单：对话派发（探针文件本单新建）
- 设计权威：`ARCO-跨窗口同步与端外天梯-设计方案-2026-10-18.md` §2.2（展示页）/ §2.5（开关+披露）
- 上游已完成：L1-CLOUD（表+3 RPC）、L3-CLOUD（`CloudGateway.fetchLadderRanking/submitLadderScore/setLadderVisibility` + `SettingsPreferences.ladderVisible`）

## 改前闸门
- `git diff --quiet -- <八个文件>` = **GATE_CLEAN**（工作树仅 `.agent_work/kv_capture/stoken_watch.md` 有开工前既有改动，不在本单范围）

## 独占文件
1. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderScreen.kt`（新建）
2. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderViewModel.kt`（新建）
3. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/my/MyScreen.kt`（只加「上榜」开关行）
4. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/about/AboutScreen.kt`（只加披露段）
5. `shared/src/androidMain/kotlin/com/gimw/arco/ui/navigation/ArcoNavHost.kt`
6. `shared/src/desktopMain/kotlin/com/gimw/arco/ui/navigation/ArcoNavHostRoot.desktop.kt`
7. `shared/src/commonMain/composeResources/values/strings.xml`
8. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/SyncOrchestrator.kt`（只加一个委托方法）

## 已核对的既有事实（读源码确认）
- `LadderRow(gameUid, score, updatedAtIso)`（CloudGateway.kt:41）— 🔴 无昵称字段，天然满足「不显示昵称」
- `fetchLadderRanking(seasonKey, limit, beforeScore, beforeUid, includeUid)` 失败返回 **emptyList 不抛** ⇒ 上层无法直接区分「空榜」与「失败」
- 段位页「当前赛季」判据 = `RankContract.currentSeasonOf(seasons, nowSec)`（同文件已有，公开）⇒ 直接复用，不另写
- `LocalRepository.observeSeasons(): Flow<List<SeasonEntity>>` / `listSeasons()`
- `domain.rank.locate(score)` + `ui.components.tierNameOf(tier)` + `RankBadge(tier, size)`（段位页既有）
- 相对时间：`ui.login.syncAge(nowMs, lastMs)` + `account_last_sync_*` 四条文案（MyScreen.kt:576 同一用法）⇒ 复用
- 错误态范式：`HomeScreen.SyncFailedCard`（`sync_failed_retry` + `home_action_retry` 全宽 Button）
- 空态范式：`RankScreen.EmptyBody`（48dp outline 图标 + title）
- `SettingsPreferences.ladderVisible: Flow<Boolean>`（默认 true）+ `setLadderVisible(value)`；**耦合判定刻意不在该 Flow 内**（SettingsPreferences.kt:105 注释明示）⇒ 由 UI 做 `cloudBackupEnabled && ladderVisible` 合取
- `SyncOrchestrator.get()` / `auth.activeAccountKey()` / `auth.loadCredential(key)?.gameUid`（:86 已有同款取法）
- 桌面图标：desktop 的 material-icons 子集是**扫字节码引用自动裁剪**，无手工清单 ⇒ 新图标零成本跟进
- `MyScreen.CloudSyncCard` 里「云端备份」行（:304-329）整行 clickable + `Role.Switch` + `Switch(onCheckedChange=null)` 范式

## 作业记录
- [x] 读探针/设计 §2.2 §2.5/上游 L3-CLOUD 产物
- [x] 改前闸门 GATE_CLEAN
- [x] A+B LadderViewModel + LadderScreen
- [x] C+D SyncOrchestrator 委托 + MyScreen 上榜开关行（含关备份补撤榜 RPC）
- [x] E+F+G AboutScreen 披露 + 两端导航 + 文案
- [x] 自检
- [x] 两条 commit + 收工

## 交付摘要
| commit | 内容 |
|---|---|
| `b7a814f` | 新建 `LadderScreen.kt` + `LadderViewModel.kt`（页面+VM） |
| `ebf1510` | MyScreen 上榜开关 / SyncOrchestrator 委托 / AboutScreen 披露 / 两端导航 / strings.xml |

## 自检输出（验收门槛）
```
1) ROUTE_LADDER 计数（常量 + destination + composable/when）
   ArcoNavHost.kt             = 3   ✅ ≥3
   ArcoNavHostRoot.desktop.kt = 3   ✅ ≥3

2) 四处接线（grep ladderVisible|setLadderVisibility）
   MyScreen.kt:274  val ladderVisible by prefs.ladderVisible.collectAsStateWithLifecycle(true)
   MyScreen.kt:275  val ladderEffective = backupEnabled && ladderVisible      // 有效值合取
   MyScreen.kt:316  if (!next) SyncOrchestrator.get().setLadderVisibility(false)  // 关备份⇒撤榜
   MyScreen.kt:349-351  setLadderVisible(next) + setLadderVisibility(next)         // 切换
   MyScreen.kt:356/381  semantics ToggleableState + Switch(enabled = backupEnabled) // 置灰
   SyncOrchestrator.kt:574  suspend fun setLadderVisibility(visible: Boolean)     // 委托方法

3) 10 个新增文案键逐个有使用处（无死键）
   nav_ladder              → ArcoNavHost.kt:103 / ArcoNavHostRoot.desktop.kt:95
   ladder_title            → LadderScreen.kt:149
   ladder_season_ended_suffix → LadderScreen.kt:191
   ladder_empty            → LadderScreen.kt:290
   ladder_my_row           → LadderScreen.kt:235
   my_ladder_visible_title → MyScreen.kt:364
   my_ladder_visible_summary / my_ladder_blocked_summary → MyScreen.kt:374-375
   about_ladder_note_title / _body → AboutScreen.kt:231/236

4) git diff --stat（提交前）= 本单六文件 + 两个新文件，零越界
   .agent_work/kv_capture/stoken_watch.md 为**开工前既有**改动，未纳入本单任何 commit

5) git log --oneline -2
   ebf1510 feat(ladder): 上榜开关 + 关于页披露 + 两端导航接线
   b7a814f feat(ladder): 端外天梯展示页与 ViewModel
```

## ⚠️ 留给主代理
- **本单未跑 gradle**（派单明令）：`:shared` 编译、桌面图标子集重建（新增 `Icons.Outlined.Leaderboard`）、
  以及 834 用例回归都需主代理统一跑。
- **`fetchLadderRanking` 的失败语义**（失败=空榜，本单不可改）是 UI 上「断网也显示空态」的直接成因，
  若主代理希望断网与空榜可区分，需要在 L3-CLOUD 侧改网关契约（另开单）。

## 关键实现决策
1. **当前赛季判据不重写**：直接复用 `ui.screens.rank.currentSeasonOf`（RankContract 里的公开顶层函数），
   与段位页同判据；「已结束」另判 `playEnd != null && now > playEnd`（边界缺失一律当作未结束，不编造）。
2. **榜单失败态只能覆盖「抛异常」**：`CloudGateway.fetchLadderRanking` 把一切失败吞成 **emptyList**
   （L3-CLOUD 已定稿的失败语义，本单不得改该文件）⇒ 网络/协议失败呈现的是**空态**不是错误态。
   本页保留 error 通道（异常兜底 + ArcoLog.w），错误卡照抄首页 `SyncFailedCard`。已在代码注释写明。
3. **拉取只有一条路径**：`combine(selectedSeason, refreshTicks).collectLatest { fetch(key) }`。
   首帧 / 切榜 / 下拉刷新共用它，collectLatest 取消在飞请求 ⇒ 旧榜绝不会盖掉新榜（不用 Mutex 也不分叉两条路）。
4. **VM 自建网关**：`CloudBaseGateway(CloudBaseHttpImpl())` 直接在 jvmSharedMain 构造（两平台都在该源集，
   读榜是 anon 路不碰 token 缓存）；`SyncOrchestrator` 那边**只**加派单要求的 `setLadderVisibility` 一个委托方法。
5. **`CancellationException` 显式重抛**：派单给的 `runCatching` 样板会吞取消；照 L3-CLOUD 的既定纪律改为
   try/catch + 重抛（`reportLadderScores` 就在隔壁，同一写法）。
6. **底栏第 5 项标签**：用 `nav_ladder`＝「端外天梯」四字（与 `ladder_title` 同文案），**不**改成「天梯」——
   底栏 NavigationBarItem 是等分 + maxLines=1 ellipsis，四字在常见宽度下放得下；真放不下时靠既有省略号兜底，
   底栏布局算法一字未动。图标两端统一 `Icons.Outlined.Leaderboard`（桌面图标子集是**扫字节码引用自动裁剪**，
   desktop/build.gradle.kts 的 subsetMaterialIconsJar 无手工清单 ⇒ 新图标零成本跟进）。
7. **相对时间复用** `ui.login.syncAge` + `account_last_sync_*` 四条文案（「我的」页账号行同款），
   ISO 解析失败落「—」。
8. **刷新入口**额外给了一枚 `IconButton(Refresh)`：桌面端下拉手势不可达（鼠标滚轮无过滚，两端导航壳有注释），
   与首页顶栏那枚刷新同一处置。

## 🔴 硬性禁止（自检复查项）
- 不跑 gradle · 不改 CloudGateway/CloudBaseGateway/SettingsPreferences · 不改 HomeScreen/RecordsScreen
- 不动底栏布局算法 · 不显示昵称 · 不加分页加载 · 不 `git add -A`

