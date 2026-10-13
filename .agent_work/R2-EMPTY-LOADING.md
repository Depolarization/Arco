# R2 调查棒 — 空态 / 加载态普查 + GIGI 方案对比

> 🔴 只读产物。未修改任何工程文件，未跑 git / gradle。
> 日期：2026-10-12　范围：`app/src/main/java/com/gimw/arco/ui/**`（+ `res/values/strings.xml`）
> 对比源：`D:\AndroidStudioProjects\GIGI\app\src\main\java\com\gigi\tcg\ui\components\StateViews.kt`

---

## 0. 一句话结论

Arco 全应用 **没有任何一个共享的空态/加载态组件**（`ui/components/` 七个文件里零命中），
现存 **9 个 `private` 页内状态组件 + 若干静默分支**，是同一套骨架的 5 份复制品，
在**图标尺寸/着色、指示器类型、是否带操作按钮、垂直居中方式、ready 闸门口径**五个维度上互相漂移。
GIGI 已有现成答案：`ui/components/StateViews.kt` 一个文件、四个公共件（`LoadingView` / `EmptyState` / `ErrorState` / `CenteredScrollableContainer`），全应用 20+ 调用点共用。

**令牌基准**（`ui/components/Modifiers.kt:10-17`）：`ArcoSpacing` xs=4 / sm=8 / md=12 / lg=16 / xl=24 / xxl=32 dp；`ArcoShapes.card` = 12dp。
**文案基准**：`res/values/strings.xml` 唯一，**无 `values-en` 及任何语言变体**（`res/` 下仅 values / values-night / values-v31 / values-night-v31 / xml）。

---

## 1. 现状对比表

### 1.A 页面级状态机（loading → empty → content）

| 要素 | HOME | RANK | RECORDS | SEASON | MY | LOGIN | ABOUT / UPDATE |
|---|---|---|---|---|---|---|---|
| **组件名** | `FullscreenLoading` `HomeScreen.kt:854`<br>`EmptyStateBody` `:806` | `LoadingBody` `RankScreen.kt:387`<br>`EmptyBody` `:366` | `RecordsLoading` `RecordsScreen.kt:269`<br>`RecordsEmpty` `:293` | `EmptySection` `SeasonScreen.kt:148`<br>（**无加载态组件**） | — 无页面级组件 | — 内联 `when` | — 无 |
| **可见性** | `private` 页内 | `private` 页内 | `private` 页内 | `private` 页内 | — | — | — |
| **触发闸门** | `!state.ready \|\| (summary!=null && !hasAnyLocalRecord && running)` `:188-192` | `!state.ready` `:133-135` | `!state.ready` `:252` | `state.ready && state.seasons.isEmpty()` `:90` | `syncState is Running` `MyScreen.kt:310` | `qr==null && failed==null`（`Checking`/`Finalizing`/`LoggedIn`）`LoginScreen.kt:169` | `links` 过滤后为空 `UpdateDialogs.kt:58-61` |
| **空态触发** | ① 从未同步 `!hasAnyLocalRecord` `:195`<br>② 窗口无数据 `summary.matchCount==0` `:200` | `ready && !hasRecord` `:137-138` | `ready && days.isEmpty()` `:253` | `ready && seasons.isEmpty()` `:90` | 字段级「从未」 `:349` | 无此概念 | 空链接列表 `:61` |
| **呈现位置** | LazyColumn 的 `item{}` 行（**列表内，顶部偏移、非居中**） | 同 HOME（列表内 item 行） | `Box(modifier=fillMaxSize+bodyPadding, contentAlignment=Center)`（**视口几何居中**） | Card 包成的 `item{}` 行（列表内） | 行内 Row 尾部 | Card 内 `Box(fillMaxSize+padding16, Center)` | AlertDialog 按钮槽 |
| **进度条类型** | **双模**：`running`→`Circular`，否则→**`Linear`** `:860` | 仅 `CircularProgressIndicator()`（默认）`:393` | 仅 `CircularProgressIndicator()`（默认）`:281` | `CircularProgressIndicator(16dp, strokeWidth 2dp, onPrimary)` **在 Button 内** `:121-125` | `CircularProgressIndicator(18dp, 2dp, primary)` `:323` | 默认 `Circular`（卡片中）`:169`；保存按钮内 `18dp/2dp` `:199` | 无 |
| **图标 / 尺寸 / 着色** | `Inbox` / `CalendarMonth`，**默认 24dp**，`tint=primary` `:818` | `WorkspacePremium`，**48dp**，`tint=outlineVariant` `:372-377` | `Inbox`，**默认 24dp**，`tint=primary` `:306-308` | **无图标** `:148-168` | — | — | — |
| **标题样式** | `titleMedium` + Center `:819` | `titleMedium` + Center `:378` | `titleMedium` + Center `:310` | `titleMedium`（无 textAlign）`:154` | — | — | — |
| **正文样式** | `bodySmall`**.tabularNumbers()** / onSurfaceVariant `:820-825` | **无正文** | `bodySmall`（**丢了 tnum**）/ onSurfaceVariant `:315-320` | `bodySmall`/onSurfaceVariant，**仅 `lastSuccessAtMs!=null` 才渲染** `:158` | — | 状态行在**卡片下方**：`bodySmall` `LoginScreen.kt:220-230` | — |
| **操作按钮** | **有**：`OutlinedButton`（非 fillMaxWidth）`:826` | **无** | **无**（`:291` 注释「避免引入 syncActions 依赖」） | **有**：`OutlinedButton`**`fillMaxWidth`**「重新抓取」`:165-167` | — | 「刷新」`OutlinedButton` 在卡片外 | `TextButton`「下载页面」 |
| **内边距** | `padding(top = xxl)`（loading）/ `padding(vertical = xxl)`（empty）；`spacedBy(md)` | 同 HOME | 同 HOME（32dp / 12dp） | `Card` + `padding(lg=16)`，`spacedBy(sm=8)` | — | `padding(lg=16)` | — |
| **文案 key（中文值）** | loading：`home_loading_local`「正在读取本地数据…」/ `sync_running`「正在同步…」<br>empty①：`home_empty_never_title`「还没有数据」+ `home_empty_never_body`「首次同步会拉取最近约 30 天的战绩」+ `sync_button`「立即同步」<br>empty②：`home_empty_window_title`「这段时间没有游玩记录」+ `home_window_range`「%1$s - %2$s」+ `home_action_change_range`「换个时间范围」 | loading：**`home_loading_local`**「正在读取本地数据…」<br>empty：`rank_empty_no_record`「尚无游玩记录」 | loading：**`home_loading_local`**「正在读取本地数据…」<br>empty：**`home_empty_never_title`**「还没有数据」+ **`home_empty_never_body`**「首次同步会拉取最近约 30 天的战绩」 | `season_empty_title`「尚未捕获到赛季」+ `season_empty_last_success`「上次成功抓取：%1$s」+ `season_retry_again`「重新抓取」；抓取中 `season_capturing`「正在抓取赛季…」；失败 `season_capture_failed`「赛季抓取失败，请稍后重试」；按钮 `season_retry`「重新抓取赛季」 | `my_cloud_sync_never_synced`「从未」 | `login_status_generating`「正在生成二维码…」/ `login_status_finalizing`「正在登录…」/ `login_status_waiting` / `login_status_scanned` / `login_failed_generic`「登录失败，请重试」 | `update_download_page`「下载页面」 |

### 1.B 局部 / 组件内 / 字段级（第二层，页面表覆盖不到）

| # | file:line | 类型 | 触发 | 位置 | 元素 | 文案 |
|---|---|---|---|---|---|---|
| B1 | `HomeScreen.kt:843`（`ChartEmpty`，注入 `ArcoCharts.kt:150/225/353`） | empty | 图表 `isEmpty`：Bar `data.isEmpty()\|\|all{<=0}` `:143`；Line `present.isEmpty()` `:217`；Hours `all{<=0}` `:346` | **图表固定高度 Box 内**（Bar/Line 160dp、Hours 96dp），局部 | 仅 `Text`，`bodySmall`/onSurfaceVariant，Center，`padding(vertical=xl)`。无图标/按钮 | `home_chart_empty`「这段时间没有记录」 |
| B2 | `ArcoCharts.kt:401`（`ResultFlow`） | empty **静默** | `results.isEmpty() → return` | 卡片内，**标题/图例/「共 N 局」仍渲染**，中间留空 | 无 | — |
| B3 | `SegmentedBar.kt:33` | empty **静默** | `total<=0 → return@Canvas` | 12dp Canvas 空白 | 无（头注释 `:2`「空态交调用方处理」） | — |
| B4 | `KpiTile.kt` | 无 empty 分支 | 永远渲染 label+value | 卡片格子 | 「无数据」靠调用方传 `EM_DASH`「—」 | — |
| B5 | `ArcoAvatar.kt:48-58` | **loading（资源级）** | 有 `avatarThumbKey` → Coil `AsyncImage.placeholder(...)` | 圆形 40dp Box 内 | `R.drawable.avatar_placeholder_default`（error 同一张），`crossfade(true)`，1dp `outlineVariant` 描边。无进度环 | — |
| B6 | 4 页重复：`HomeScreen.kt:116`、`RankScreen.kt:105`、`RecordsScreen.kt:83`、`SeasonScreen.kt:64` | loading/blank | `LocalAccounts.current.firstOrNull{it.isCurrent} == null` | `Box(Modifier.fillMaxSize())` + `return` | **完全空白，零元素、零文案** | — |
| B7 | `RecordsScreen.kt:175` | empty | `selectedDay == null` → `?: ""` | dock 标题栏 48dp Row 中央 | 标题空串；左右箭头 `enabled=false`（`canPrev/canNext` 依赖 `selectedIndex=-1`） | **HARDCODED `""`** |
| B8 | `RecordsScreen.kt:199-200` | empty **静默** | `days` 空 → `items{}` 出 0 行 | 上滑 palette 面板（`height = maxHeight*0.6 - 40`，min 48dp） | 空白板 | — |
| B9 | `RecordsScreen.kt:254-262` | empty **未兜底** | `days` 非空但 `groups` 空 | LazyColumn | 只有 `stickyHeader` 表头 + 零行，无提示 | `records_col_*`「时间/状态/分数/K/D/A」 |
| B10 | `RecordsScreen.kt:464`（`DataCell`）、`RecordsContract.kt:104/107` | empty（cell 级） | `kdaCell/scoreCell` null 或中性局 | 表内列（kda 28dp / score 50dp / result 48dp） | `bodyMedium.tabularNumbers()`, maxLines 1 | **HARDCODED `"/"`**（`RecordsContract.kt:106` 注释自陈与规格 §6.2 的「—」冲突） |
| B11 | `RecordsScreen.kt:498`（`KdaLine`） | empty 静默 | 三值全 null → `return` | 详情对话框 Row | 整段消失（`:495` 注释「『本局无战绩』文案已删」） | 兜底 **HARDCODED `"—"`** |
| B12 | `RecordsScreen.kt:563` | empty 静默 | `group.peers` 空（含 `:122` `runCatching` 静默失败） | 详情对话框列表 | **拉取失败与「真没同玩」UI 完全同形**：无 loading、无错误、无空态 | — |
| B13 | `SeasonScreen.kt:78-106` | **loading 缺失** | `!ready && seasons.isEmpty()`（Room 首帧前） | 列表中段 | **无任何指示器/骨架/文案**，只有顶部按钮 + 底部返回。`ready` 只用来挡空态误报，没配视觉 | — |
| B14 | `SeasonScreen.kt:52/193` | empty（字段级） | `epochSecond==null` / `versionLabel==null` | `SeasonCard` 行内 | `bodyMedium.tabularNumbers()` | **HARDCODED `EM_DASH="—"`**（`:56` private const） |
| B15 | `SeasonScreen.kt:130-142` | loading 文案 | `when(phase)`：Running→正文；Failed→error 色正文；**Idle→`Unit`（不渲染）** | 按钮下方左对齐 | `bodySmall`，Running=onSurfaceVariant / Failed=error。无图标 | `season_capturing` / `season_capture_failed` |
| B16 | `AppGate.kt:85,116-123` | **loading 缺失** | `_gateState` 初值直接 `GateState.Login`，异步 `init` 后切 `Main` | 应用入口 | **无 splash / 无鉴权中转圈**：已登录用户会先闪一下登录二维码页 | — |
| B17 | `UpdateContract.kt:8` + `AppGate.kt:350-355` | **loading 缺失** | `UpdateUiState.Checking` 被设值但 `UpdateDialogHost` `:41` 只认 `Available` | — | 手动「检查更新」**全程零反馈**；`UpToDate`→Toast，`NoSource`→静默回 Idle | `update_up_to_date`「当前已是最新版本」 |
| B18 | `AboutScreen.kt`（整文件） | 无 | — | — | 三行静态列表，**无空态、无加载态、无状态机** | `about_no_browser`「未找到可打开链接的浏览器」 |
| B19 | `LoginScreen.kt:247-274`（`QrFace`） | 覆盖层（非 empty/loading） | `qr.scanned==true` | QR 图内 `Box.matchParentSize().background(surface.copy(alpha=0.92f))` | `Icon(Filled.CheckCircle, 56dp, primary)` + `titleMedium` + `bodyMedium`/onSurfaceVariant | `login_qr_scanned_badge`「已扫描」+ `login_qr_scanned_confirm` |
| B20 | `ArcoNavHost.kt` | 无 | — | — | 无 splash/gate loading；`:8` 注释「页面重转菊花」正是本病症状 | — |
| B21 | `SyncContract.kt` | — | 只有 state model + `compositionLocalOf`，**零 UI 代码** | — | 消费方：Home `:180`、Rank `:123`、My `:310`。`LocalCloudStatus`/`LocalCloudRestoreAction` 在 `AppGate.kt:415-416` 提供但**主源码无 `.current` 消费者** | — |

---

## 2. 不一致清单

### 2.1 样式类

| # | 差异 | 证据 |
|---|---|---|
| S1 | **空态图标尺寸/着色三页三样**：HOME 24dp(默认)+`primary`；RANK 48dp+`outlineVariant`；RECORDS 24dp+`primary`；SEASON **无图标** | `HomeScreen.kt:818` / `RankScreen.kt:372-377` / `RecordsScreen.kt:306-308` / `SeasonScreen.kt:148-168` |
| S2 | **加载指示器类型不统一**：HOME 双模（`Linear` 读本地 / `Circular` 同步中），RANK+RECORDS 只有默认 `Circular`，SEASON/MY 是自定 16-18dp 小环。默认 `CircularProgressIndicator()` 直径 48dp，小环 16dp，同应用 3 个量级 | `HomeScreen.kt:860` / `RankScreen.kt:393` / `RecordsScreen.kt:281` / `SeasonScreen.kt:121` / `MyScreen.kt:323` |
| S3 | **正文 tnum 丢失**：HOME 空态正文 `bodySmall.tabularNumbers()`，RECORDS 同一段文案（含「30 天」数字）没加 → 刷新时宽度跳动，违反 `Modifiers.kt:2` 自陈的 🔴 规矩 | `HomeScreen.kt:822` vs `RecordsScreen.kt:317` |
| S4 | **正文行距/字号分叉**：HOME/RANK/RECORDS 靠 `spacedBy(md=12)`；SEASON 靠 `spacedBy(sm=8)` 且包在 Card 里 → 同语义空态两套留白 | `HomeScreen.kt:816` / `SeasonScreen.kt:151` |
| S5 | **按钮宽度分叉**：HOME `OutlinedButton`（内容宽）vs SEASON `OutlinedButton(fillMaxWidth)`；且 SEASON 的 `Button`(顶) 与 `OutlinedButton`(空态) 同调 `vm::retry`，同页两个重试入口两种样式 | `HomeScreen.kt:826` / `SeasonScreen.kt:165` / `SeasonScreen.kt:117` |
| S6 | **占位符两套并存**：同页 `/`（表格 cell）与 `—`（对话框 KDA / 赛季端点 / KpiTile / RankBadge）。`RecordsContract.kt:106` 已自陈与规格 §6.2 冲突 | `RecordsScreen.kt:464` / `RecordsScreen.kt:503` / `SeasonScreen.kt:56` / `RankBadge.kt:28` |
| S7 | **空态图标 `Icons.Outlined.Inbox` 在 HOME 与 RECORDS 各自硬写**，未定义共享常量；`EM_DASH` 在 `SeasonScreen.kt:56` 又 private 一份 | `RecordsScreen.kt:306` / `SeasonScreen.kt:56` |

### 2.2 出现时机类

| # | 差异 | 证据 |
|---|---|---|
| T1 | **首帧前是否误报空态，口径不统一**：RANK/RECORDS 用 `!ready → Loading` 分支挡住；SEASON 用 `ready && isEmpty` 挡住但**没有 loading 分支**（B13）；HOME 用 `!ready` 挡住。四页四种写法，`ready` 语义各页自定义（`HomeContract.kt:222` 可空字段 vs `RankContract.kt:52` 布尔 vs `SeasonViewModel.kt:70` 独立 MutableStateFlow） | `RankScreen.kt:133` / `RecordsScreen.kt:252` / `SeasonScreen.kt:90` / `HomeScreen.kt:188` |
| T2 | **「刷新中」有三种互不相干的表达**：HOME = `PullToRefreshBox` 圆环 + （空库时）整页 `Circular` `:188-192`；RANK = 仅 `PullToRefreshBox`，`LoadingBody` 只做首帧 `:133-135`；SEASON = 按钮内小环 `:121`；RECORDS = **切日 / peer 拉取 / 开关切换全部零指示**（`ready` 永不复位） | 同左 |
| T3 | **过滤导致的假空态**：RECORDS 开「忽略完成对局」且全为 FINISHED 时 `days` 变空 → 报「还没有数据」，与事实（有数据被滤掉）不符；HOME 的同类情形走的是 `matchCount==0`「这段时间没有游玩记录」分支。同一现象两套口径 | `RecordsViewModel.kt:74-75` + `RecordsContract.kt:54-60` vs `HomeScreen.kt:200` |
| T4 | **错误态是否参与状态机不统一**：HOME `SyncFailedCard` `:184` 与内容**并存**（离线数据继续显示）；SEASON `Failed` 是 `phase` 副文本、**常驻不去清**（只有成功才回 Idle）；RECORDS peer 失败**完全静默**（B12）；UPDATE `Checking` 静默（B17） | `HomeScreen.kt:184-186` / `SeasonScreen.kt:136-140` / `RecordsViewModel.kt:122` / `UpdateDialogs.kt:41` |
| T5 | **缺「重试有意义与否」的判据**：SEASON 空态无条件挂重试按钮；HOME 空态挂的是「立即同步」/「换个时间范围」两个不同动作；RANK/RECORDS 空态干脆不给动作 → 用户在 RECORDS 空态里无法自救 | `SeasonScreen.kt:165` / `HomeScreen.kt:786,801` / `RecordsScreen.kt:291` |

### 2.3 出现位置类

| # | 差异 | 证据 |
|---|---|---|
| P1 | **垂直居中三种做法**：RECORDS/LOGIN 用 `Box(fillMaxSize, contentAlignment=Center)` 真居中；HOME/RANK 把状态组件塞进 `LazyColumn` 的 `item{}`，只有 `padding(top=xxl)` → 顶部偏移、下方大片留白；SEASON 同理但多包一层 Card。`FullscreenLoading` 这个命名（`:854`）与实际「列表内局部块」不符 | `RecordsScreen.kt:270-272` / `HomeScreen.kt:161,190-202` / `RankScreen.kt:135` / `SeasonScreen.kt:91` |
| P2 | **登录失效留白重复 4 份且出口不一致**：`Box(fillMaxSize())` 裸写在 home/rank/records/season 四处；二级页 SEASON 留白时**连「返回」都没有**（`:64` 早于 `item(key="back")` `:98`） | `HomeScreen.kt:116` / `RankScreen.kt:105` / `RecordsScreen.kt:83` / `SeasonScreen.kt:64` |
| P3 | **图表空态是局部、页面空态是全局，两套无衔接**：`ChartEmpty` 只占 160/96dp 固定高，且 `ResultFlow`/`SegmentedBar` 空时什么都不画 → 同一卡片内「有文案的空白」和「无文案的空白」并存 | `HomeScreen.kt:843` / `ArcoCharts.kt:401` / `SegmentedBar.kt:33` |
| P4 | **状态块与周边 chrome 的从属关系不统一**：SEASON 空态在 Card 内、页顶按钮仍在；RECORDS 空态独占视口、dock 48dp 标题栏空串仍在；HOME 空态上方仍有 window-bar | `SeasonScreen.kt:149` / `RecordsScreen.kt:175` / `HomeScreen.kt:155` |
| P5 | **弹层里的状态另起一套**：`GameDetailDialog`（peers 空静默 B12）、`UpdateDialogs`（空链接 → `TextButton` 兜底）、`QrFace`（scanned 覆盖层 alpha 0.92）都不走页面状态机，也无公共件 | `RecordsScreen.kt:563` / `UpdateDialogs.kt:61` / `LoginScreen.kt:247` |

---

## 3. GIGI 的统一方案（提炼）

**单文件四公共件**：`GIGI/app/src/main/java/com/gigi/tcg/ui/components/StateViews.kt`（176 行）。

```kotlin
// StateViews.kt:57  加载态：居中环 + 可选文案
fun LoadingView(modifier: Modifier = Modifier, label: String? = null)
//   Column(modifier.fillMaxWidth().padding(24.dp), CenterHorizontally)
//     CircularProgressIndicator(size 32.dp, strokeWidth 2.dp)            // 颜色走 M3 默认 primary
//     label?.Text(bodyMedium, onSurfaceVariant, padding(top = 12.dp))

// StateViews.kt:81  空态：图标 + 标题 + 可选描述（无 action 槽）
fun EmptyState(modifier: Modifier = Modifier, icon: ImageVector? = null, title: String, message: String? = null)
//   Column(modifier.fillMaxWidth().padding(32.dp), CenterHorizontally)
//     Icon(icon ?: Icons.Outlined.Inbox, size 48.dp, tint = onSurfaceVariant, contentDescription = null)
//     Text(title, titleMedium, padding(top = 12.dp))
//     message?.Text(bodyMedium, onSurfaceVariant, TextAlign.Center, padding(top = 4.dp))

// StateViews.kt:118 错误态：图标固定 + 文案 + 可选重试
fun ErrorState(modifier: Modifier = Modifier, message: String, onRetry: (() -> Unit)? = null)
//   Icon(Icons.Outlined.ErrorOutline, 48.dp, tint = colorScheme.error)
//   Text(message, bodyLarge, TextAlign.Center, padding(top = 12.dp))
//   onRetry?.TextButton(padding(top = 8.dp)) { Text(stringResource(R.string.action_retry)) }   // 重试文案内置

// StateViews.kt:163 页面级三态容器（内容不足一屏整屏居中，超一屏可滚动）
fun CenteredScrollableContainer(content: @Composable BoxScope.() -> Unit)
//   BoxWithConstraints(fillMaxSize) { vh = maxHeight
//     Box(fillMaxWidth → verticalScroll(rememberScrollState()) → heightIn(min = vh), Center) }
```

要点（Arco 可直接照搬的部分）：

1. **参数形态**：文案一律 `String`（调用点 `stringResource(...)` 解析），不是 `@StringRes Int`；action 是**可空 lambda** `(() -> Unit)?`，nullability 兼任「显隐」；没有 data class、没有 composable 插槽（除容器）。
2. **样式规范一张表**：padding 24/32dp、图标 48dp、标题 `titleMedium`、正文 `bodyMedium`+`onSurfaceVariant`+Center、图标下 12dp、正文上 4dp、按钮上 8dp、环 32dp/stroke 2dp。**全应用零漂移**（GIGI `Type.kt:5` 就是 `Typography()` 原厂，不造自定义字号）。
3. **统一状态机顺序：Loading → Error → Empty → Content**（注意 error 在 empty **之前**）。各页 sealed 形态不统一（GIGI 内部也有 `Async<T>`/`AsyncRankList`/布尔三套），但**渲染 if/when 链的形状一致**：
   - `RankRoute.kt:249-296`（`when(list){ Loading,NotLoaded → / Error → / Content{ if empty → EmptyState } }`）
   - `CardStatsRoute.kt:287-302`（四分支 `loading && summary==null` / `error!=null` / `isEmpty` / else）
   - `HomeRoute.kt:143-166`（多块页面**合并成一屏一个视图**，KDoc 记「V36 三态排布统一为整屏一个视图」）
   - `CardWikiRoute.kt:186-208` + `:244-256`（页面级 loading/error 在外、筛选空态在 Pager 每页内，两级分层）
4. **`CenteredScrollableContainer` 是真正的技术贡献**：`PullToRefreshBox` 在 Loading/Error/Empty 三态下收不到 nestedScroll → 下拉刷新失效（GIGI 缺陷 B）。修饰符顺序是承重的，KDoc `:149-161` 逐字解释了为什么 `fillMaxSize` 必须在外层 `BoxWithConstraints`、`verticalScroll` 必须在内层且在 `heightIn` **之前**。Arco 五个页面都套了 `PullToRefreshBox`，**这个坑一模一样**。
5. **`shouldShowBlockingLoading` 防抖动闸**：`CardStatsViewModel.kt:151` / `CardWikiViewModel.kt:105` = `isError || !hasContent`（Home 版 `HomeViewModel.kt:117` = `current is Async.Content`）。**已有可渲染内容时，重新加载静默替换，不闪全屏环**；error 优先（带残留内容也必须拦）。
6. **`refreshing` 与 `loading` 两个独立 StateFlow**（`RankViewModel.kt:54`、`CardStatsViewModel.kt:161`），注释明确：因为 `loading` 默认 true，合并会同时出现两个环。`RankViewModel.kt:43` `shouldClearRefreshing` 处理「刷新中途切走 tab」。
7. **「重试无意义就不给按钮」**：VM 侧 `errorCanRetry = !isRetcode`（业务失败类，`CardStatsViewModel.kt:282`），路由层 `if (canRetry) viewModel::retry else null` → `ErrorState(onRetry = null)` 按钮消失。
8. **My 子页刻意把 loading 并入 empty**（`MyDecksPage.kt:106` 注释「拉取失败 / 0 副 / 尚未回包 —— 统一空态，不给『我的』页制造错误态」）—— 这是 Arco RECORDS/SEASON 想要但没有的那种裁决。
9. **无页面级骨架屏**；shimmer 只在图片层（`AppImage.kt:72-110`，`surfaceVariant` + `onSurface.alpha=0.07` 渐变带，`tween(1200, LinearEasing)`）。状态视图本身**不做淡入动画**。
10. **契约用 JVM 单测钉死**：`StatsLoadingGateTest.kt` / `WikiLoadingGateTest.kt` 一半是行为表（首屏必拦、有内容重入不拦、force 不拦、error 必拦、空结果再拦），一半是**读源码字符串断言旧写法回不来**（`assertFalse(code.contains("copy(loading = true"))`、`assertTrue(contains("shouldShowBlockingLoading("))`、`_refreshing.value = true` 恰好 1 次 / `= false` 恰好 4 次）。
11. **两个已知坑，抄的时候一并修**：① `EmptyState` 内部 `fillMaxWidth().padding()` 挂在调用方 modifier **之后**，吃掉外层 `align(Center)` 的宽度且自己不占垂直空间 → 4 个调用点都得留注释说明、必须外面包 `Box(contentAlignment=Center)`（`MyCardBacksPage.kt:76`、`MyFavoritesPage.kt:122`、`CardStatsRoute.kt:284`）；② `EmptyState` **没有 action 槽**，空态带 CTA 的页（Arco HOME/SEASON 正是）需要扩展组件。

---

## 4. 按 GIGI 方案给出的统一建议（🔴 仅建议，未落地）

### 4.1 落点

新建 **`app/src/main/java/com/gimw/arco/ui/components/StateViews.kt`**（与 `Modifiers.kt`/`ResultTag.kt` 同目录，符合 `Modifiers.kt:2`「哑组件层，不 import 数据源」的定位）。
沿用 GIGI 的**函数名**（`LoadingView` / `EmptyState` / `ErrorState`）以便两工程互读，但做 3 处 Arco 化改造（见 4.2/4.3）。

### 4.2 建议签名

```kotlin
package com.gimw.arco.ui.components   // 🔴 哑组件：只吃 String/ImageVector/lambda，不碰数据源

/** 加载态。GIGI StateViews.kt:57 原样，间距走 ArcoSpacing */
@Composable fun LoadingView(
    modifier: Modifier = Modifier,
    label: String? = null,
)   // Column(fillMaxWidth + padding(xl=24)).CenterHorizontally
    //   CircularProgressIndicator(size = 32.dp, strokeWidth = 2.dp)   ← 全站唯一页面级环规格
    //   label: bodyMedium + onSurfaceVariant + padding(top = md=12)

/** 空态。相比 GIGI 版补 action 槽（HOME/SEASON 刚需），并修 modifier 顺序坑 */
@Composable fun EmptyState(
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,                 // 默认 Icons.Outlined.Inbox，48.dp，tint onSurfaceVariant
    title: String,                             // titleMedium + TextAlign.Center
    message: String? = null,                   // bodySmall.tabularNumbers() + onSurfaceVariant + Center
    actionLabel: String? = null,               // 🔴 Arco 新增：GIGI 无此槽
    onAction: (() -> Unit)? = null,            // OutlinedButton；两者任一为 null 即不渲染
)   // Column(fillMaxWidth + padding(xxl=32)).CenterHorizontally + spacedBy(md=12)

/** 错误态。GIGI StateViews.kt:118 原样（ErrorOutline 48dp / error tint / bodyLarge / TextButton） */
@Composable fun ErrorState(
    modifier: Modifier = Modifier,
    message: String,
    onRetry: (() -> Unit)? = null,             // null = 「重试无意义」，由 VM 侧 canRetry 决定
)

/** 页面级三态容器：内容不足一屏整屏居中、超一屏可滚 —— 保证 PullToRefreshBox 在三态下仍能下拉 */
@Composable fun CenteredScrollableContainer(content: @Composable BoxScope.() -> Unit)
//   BoxWithConstraints(fillMaxSize){ vh = maxHeight; Box(fillMaxWidth→verticalScroll→heightIn(min=vh), Center) }
//   🔴 修饰符顺序承重，把 GIGI StateViews.kt:149-161 的 KDoc 原样搬过来

/** 图表内局部空态：固定高度容器里的最小占位，与页面级 EmptyState 分层 */
@Composable fun ChartEmpty(title: String, modifier: Modifier = Modifier)   // 现 HomeScreen.kt:843 提公

/** 登录失效留白（B6 四处重复） */
@Composable fun AccountMissing(onBack: (() -> Unit)? = null)               // 二级页给出口
```

**必须与 GIGI 不同的 3 处**（GIGI 自己的坑，别一起抄）：
1. `EmptyState` 内部改成 `Column(modifier.padding(...).fillMaxWidth())`，或让调用方直接给 `Modifier.fillMaxSize()`，避免 GIGI 那个「内部 fillMaxWidth 吃掉外层 align(Center)、需 4 处注释补救」的问题。
2. `EmptyState` **加 action 槽**（HOME 两个空态、SEASON 空态都要 CTA，GIGI 版做不到）。
3. `message` 用 **`bodySmall.tabularNumbers()`** 而非 GIGI 的 `bodyMedium` —— 遵守 Arco `Modifiers.kt:2` 的 tnum 硬规矩（空态正文含「30 天」这类数字）。

### 4.3 规格基准（写进 KDoc，全站钉死）

| 项 | 值 | 取代现状 |
|---|---|---|
| 图标 | 48dp，`tint = onSurfaceVariant`；空态默认 `Icons.Outlined.Inbox`、错误态固定 `ErrorOutline`+`error`；两者从 `StateViews.kt` 单点导出 | S1 / S7 |
| 主文字 | `titleMedium` + `TextAlign.Center` | — |
| 次文字 | `bodySmall.tabularNumbers()` + `onSurfaceVariant` + Center | S3 |
| 页面级加载环 | `CircularProgressIndicator(size = 32.dp, strokeWidth = 2.dp)`（默认色 primary） | S2（48/18/16 三量级） |
| 内联小环（按钮/行内，非页面级） | `size = 18.dp, strokeWidth = 2.dp`，`color = 容器反色`（onPrimary / primary） | SEASON 16dp / MY 18dp / LOGIN 18dp 归一 |
| 线性进度 | **只留给一种语义**：首帧读本地。同步中一律用环 | S2 |
| 按钮 | 页面级空态 `OutlinedButton`（内容宽，不 fillMaxWidth）；错误态重试 `TextButton`；页顶主动作 `Button` | S5 |
| 占位符 | 统一 `EM_DASH = "—"`，从 `Modifiers.kt` 单点导出；**废弃 `"/"`**（同步修 `RecordsContract.kt:106` 注释与规格 §6.2） | S6 |
| 间距 | 页面级 `padding(xxl=32)`、图表级 `padding(xl=24)`、行内 `padding(top = md=12)` / `4dp` | S4 |

### 4.4 各页接入方式

| 页 | 现在 | 建议 |
|---|---|---|
| **HOME** `:188-211` | LazyColumn `item{}` + 双模环/线 + 两套空态 | 状态分支包进 `CenteredScrollableContainer`（列表仍在 `PullToRefreshBox` 内）；`LoadingView(label = if(running) sync_running else home_loading_local)`；**但建议改为「首帧=LoadingView，同步中=PullToRefresh 环，不再整页替换」**，与 GIGI「有内容即静默」对齐；两个空态 → `EmptyState(icon=Inbox/CalendarMonth, title, message, actionLabel, onAction)` |
| **RANK** `:133-146` | `LoadingBody` / `EmptyBody`（48dp outlineVariant、无按钮） | `LoadingView` + `EmptyState(title = rank_empty_no_record)`；**补 action**（`sync_button`）与 HOME 同口径 |
| **RECORDS** `:251-264` | `Box(fillMaxSize,Center)` + 无按钮空态 | `CenteredScrollableContainer` 替换手写 Box；`EmptyState(..., actionLabel = sync_button, onAction = syncActions::syncNow)`（补掉 T5「死胡同」）；`RecordsUiState` 增 `isFilteringAwayAll`，把 T3 假空态拆成「本日记录被『忽略完成』隐藏」专属文案 |
| **SEASON** `:78-106` | 空态在 Card 里、首帧零指示、双重试入口 | ① 补 `!ready → LoadingView(label = home_loading_local)`（B13）；② `EmptySection` → `EmptyState(...)`，去掉外层 Card；③ 顶部 `Button` 留作主动作，空态重试降级为 `TextButton` 或删一个入口（S5/T5）；④ `phase==Failed` → `ErrorState(message, onRetry)`，且**成功/离开页时复位**（T4） |
| **MY** `:310,349` | 行内 18dp 环 + 「从未」 | 行内环保留（非页面级，不套 EmptyState），统一到 4.3「内联小环」规格；「从未」属字段级占位，并入 `EM_DASH` 口径裁决 |
| **LOGIN** `:169,199,247` | 默认环 + 按钮内小环 + scanned 覆盖层 | QR 卡中央 → `LoadingView()`（无 label）；按钮内保留内联小环；`QrFace` 不动（非 empty/loading 语义）；`Failed` **建议保持现状**（登录是自动轮询重试，语义与 ErrorState 的手动重试不合） |
| **ABOUT / UPDATE** | `Checking` 全程零反馈（B17） | 「检查更新」行尾补**内联小环**（MY 同款规格），别用 Toast 代替 loading；`UpdateDialogs` 空链接分支继续 `TextButton`，不上 EmptyState（弹层窄容器） |
| **4 页登录失效留白**（B6） | `Box(fillMaxSize())` 裸写 4 遍，SEASON 还吞了返回按钮 | 抽 `AccountMissing(onBack)` 进 `StateViews.kt`，四处调用替换；二级页必传 onBack |
| **图表 / 哑组件** | `emptyContent` 注入槽 | **槽机制别动**（`ArcoCharts.kt` 头注释「组件内不写中文」是对的），只把 HOME 的 `ChartEmpty` 提公供全站复用；建议给 `ResultFlow` / `SegmentedBar` **也加 `emptyContent` 槽**，消掉 B2/B3 的「无文案空白」 |

### 4.5 配套状态机裁决（照 GIGI，建议同批落）

1. **统一分支顺序**：`Loading → Error → Empty → Content`（现在 HOME 把 Error 与 Content 并存、SEASON 把 Error 挂在 phase 副文本，四页四序）。
2. **每个页面 VM 补 `shouldShowBlockingLoading`**（`isError || !hasContent`）+ **拆 `loading` / `refreshing` 两个 StateFlow**。这是 GIGI 防抖动的核心，Arco 完全缺失（HOME 的 `!hasAnyLocalRecord && running` 只是它的退化特例）。
3. **`ready` 语义收敛为一个约定**：`ready = 首帧数据已到达`；禁止 SEASON 那种「独立 MutableStateFlow 只挡空态、不配视觉」的半套实现（B13/T1）。
4. **`canRetry` 进 Contract 层**：区分「可重试（网络类）」与「重试无意义（业务/格式类）」，映射到 `onRetry = null`；HOME 已有 `FailureKind.Retryable/Format`（`HomeScreen.kt:765-768`）是正确雏形，把它推广到 SEASON/RECORDS/UPDATE。
5. **可测性**：仿 `StatsLoadingGateTest` / `WikiLoadingGateTest` 加纯 JVM 单测 —— 行为表（首屏必拦 / 有内容重入不拦 / error 必拦 / 空结果再拦）+ 源码字符串不变量（禁止 `private fun EmptyBody(` / `private fun RecordsLoading(` 等页内复制体再出现）。Arco 现有 293 单测，加这一族成本很低、收益是防回退。
6. **文案层**：新增 `state_*` 前缀 key（GIGI 用 `state_stats_loading` / `state_empty_response`），停止跨页借用 `home_*`；并把 RECORDS 空态那句「首次同步会拉取…」改成本页可执行的动作语义。若打算上多语言，`values-en` 目前完全缺失（`res/` 无该目录）。

---

## 附：Arco 现存 9 个页内状态组件（应被 `StateViews.kt` 取代）

| # | file:line | 名称 |
|---|---|---|
| 1 | `ui/screens/home/HomeScreen.kt:854` | `private fun FullscreenLoading(running: Boolean)` |
| 2 | `ui/screens/home/HomeScreen.kt:806` | `private fun EmptyStateBody(icon, title, body, actionLabel, onAction)` |
| 3 | `ui/screens/home/HomeScreen.kt:843` | `private fun ChartEmpty()` |
| 4 | `ui/screens/rank/RankScreen.kt:387` | `private fun LoadingBody()` |
| 5 | `ui/screens/rank/RankScreen.kt:366` | `private fun EmptyBody()` |
| 6 | `ui/screens/records/RecordsScreen.kt:269` | `private fun RecordsLoading(modifier)` |
| 7 | `ui/screens/records/RecordsScreen.kt:293` | `private fun RecordsEmpty(modifier)` |
| 8 | `ui/screens/season/SeasonScreen.kt:148` | `private fun EmptySection(lastSuccessAtMs, onRetry)` |
| 9 | 内联 `CircularProgressIndicator` 5 处：`SeasonScreen.kt:121`、`MyScreen.kt:323`、`LoginScreen.kt:169`、`LoginScreen.kt:199`（+ `HomeScreen.kt:860` 的双模） | 无组件 |

**跨页借用**：`home_loading_local` 被 RANK `:395` + RECORDS `:283` 复用；`home_empty_never_title/body` 被 RECORDS `:310-320` 复用 —— 但 RECORDS 页**没有同步入口**，「首次同步会拉取…」这句语义悬空（T5）。

**计数**：页面级/组件级**空态 12 处**（HOME 2 + RANK 1 + RECORDS 1 + SEASON 1 + MY 1 + UPDATE 1 + 图表级 4 + 静默留白 1）；**加载态 9 处**（HOME 1 双模 + RANK 1 + RECORDS 1 + SEASON 1 + MY 1 + LOGIN 2 + AVATAR 资源级 1 + 4 页登录失效留白合并计 1）；另有 **4 处「应有而缺失」的加载态**（SEASON 首帧 B13、AppGate 鉴权 B16、Update Checking B17、RECORDS 切日/peer T2）。
