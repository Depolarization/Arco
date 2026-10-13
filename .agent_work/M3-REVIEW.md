# M3-REVIEW — UI 全量 M3 规范 + 交互缺陷静态审查报告

> 性质：只读静态审查。工作区改动见探针闸门（records/* 与 strings.xml 未提交，属 records 表格重构 in-flight）。
> 审查根目录：app/src/main/java/com/gimw/arco/ui/{theme,components,screens}/ + res/values/strings.xml
> 权威参照：ARCO-产品设计规格.md

## 审查清单（应读文件全集）
- theme/：Color.kt, Theme.kt, Type.kt
- components/：ArcoCharts.kt, SegmentedBar.kt, KpiTile.kt, ResultTag.kt, RankBadge.kt, ArcoAvatar.kt, Modifiers.kt
- screens/home：HomeContract.kt, HomeScreen.kt, HomeViewModel.kt
- screens/my：MyScreen.kt（单文件页，无独立 Contract/VM）
- screens/rank：RankContract.kt, RankScreen.kt, RankViewModel.kt
- screens/records：RecordsContract.kt, RecordsScreen.kt, RecordsViewModel.kt
- screens/season：SeasonScreen.kt, SeasonViewModel.kt（无独立 Contract，状态枚举内联于 VM）
- res/values/strings.xml

---

## P0（必修：违反 M3 规范到影响可用性/无障碍，或明确交互缺陷）

| 编号 | file:line | 现状（关键代码引用≤3行） | 违反的规则或缺陷类型 | 严重度 | 建议改法（具体到函数/参数名） | 影响面（哪个界面、什么场景） |
|---|---|---|---|---|---|---|

## P1（应修：规范违反或体验瑕疵）

| 编号 | file:line | 现状（关键代码引用≤3行） | 违反的规则或缺陷类型 | 严重度 | 建议改法（具体到函数/参数名） | 影响面（哪个界面、什么场景） |
|---|---|---|---|---|---|---|
| P1-1 | ui/components/ArcoCharts.kt:142 / :211 / :333 | BarChart/LineChart/ActivityHoursChart 的 Canvas 无 `semantics{}`/`contentDescription`；仅 ResultFlow(:380-388) 有 | 无障碍 F：非装饰性信息图形无读屏标签 | P1 | 三个图表各加 `contentDescription: String?` 参数，外层 Box 照 ResultFlow:385 `.semantics{ this.contentDescription=… }`（内容如「近30天场次柱状图，最高X场」，由调用方传） | rank/season/home 三图，TalkBack 用户只念到坐标轴文字、读不到图表含义 |
| P1-2 | ui/components/ArcoCharts.kt:119-128 vs :366 | drawFrame 内 X 标签 `Offset(cx - m.size.width/2f, …)` 未做右缘 clamp；而 ActivityHoursChart:366 有 `.coerceIn(0f, size.width-m.size.width)`。LineChart xAt(末)=plotR=宽−6dp | 绘制缺陷 = F7-② 部分存在：右端宽标签可溢出 6dp 留白被切 | P1 | 在 drawFrame 采样循环(:124-126)对 `left = (cx - m.size.width/2f).coerceIn(0f, size.width - m.size.width)`（复用 ActivityHours:366 同款夹取） | 折线图(胜率/KDA)切 7/30 天后，最右一个日期标签贴边被截 |
| P1-3 | ui/screens/home/HomeScreen.kt:489-490 | `Card(shape = RoundedCornerShape(12.dp))` + `Modifier.padding(16.dp)`（StaleSyncCard） | 令牌纪律 C / §8.0.2-8.0.3：同文件其余每张卡都用 `ArcoShapes.card`/`ArcoSpacing.lg`，此卡独漏 | P1 | 改 `RoundedCornerShape(ArcoShapes.card)` 与 `padding(ArcoSpacing.lg)` | 首页「同步已 X 天」提醒卡 |
| P1-4 | ui/screens/home/HomeScreen.kt:458-483 | `SheetRow` = 裸 `Row().clickable`(:462)，选中态仅 `Icon(Check, contentDescription=null)`(:479) 表达；单选无 `selected`/`role` 语义 | 组件选型 E + 无障碍 F：自造单选行缺 semantics，读屏不播报「已选」 | P1 | `Modifier.semantics{ selected=isSelected; role=Role.RadioButton }`，或 `ListItem`+`RadioButton` | 首页换范围弹层（今天/昨天/…/各赛季） |
| P1-5 | ui/screens/home/HomeScreen.kt:409-453 | `ModalBottomSheet` 内容 = 无滚动 `Column`(410)：5 固定预设 + `seasons.forEach` 逐赛季行 | 交互缺陷 H：赛季多/屏矮时超出区不可达（Column 未 `verticalScroll`、非 Lazy） | P1 | 合并进 `LazyColumn`，或给该 Column 加 `Modifier.verticalScroll(rememberScrollState())` | 首页换范围弹层，赛季≥5~6 时下半选不到 |
| P1-6 | ui/screens/my/MyScreen.kt:66,83,84,95,346,450（全页） | 整页不引 `ArcoSpacing/ArcoShapes`：自定 `MyRowHorizontalPadding=16.dp`(66)、`PaddingValues(16.dp)`(83)、卡间距 `spacedBy(16.dp)`(84)、Divider `4.dp`(95)、`Card` 省略 `shape`(346/450) | 令牌纪律 C + §8.0.2:1087：卡间距应 12dp，且全页散落魔数 | P1 | 全页换 ArcoSpacing；卡间距改 `ArcoSpacing.md`；两张 `Card` 补 `RoundedCornerShape(ArcoShapes.card)` | 「我的」整页令牌观感与首页/段位页不一致 |
| P1-7 | ui/screens/my/MyScreen.kt:338 / :388 | 云同步时间戳 `SyncTimeRow` value Text、账号 UID Text 均 `bodySmall` 未 `.tabularNumbers()` | 排版 B / §8.0.3:1099「所有数值必须等宽 tnum」（首页 uid:246、range:359 已加） | P1 | 两处 style 改 `bodySmall.tabularNumbers()` | 「我的」页时间戳/UID 刷新数字宽度跳动 |
| P1-8 | ui/screens/my/MyScreen.kt:111 / :159 | 自启/忽略完成 = 整行 `Row().clickable{toggle}`，`Switch(onCheckedChange=null)`(:123/:174)，行无 toggle/selected 语义 | 组件选型 E + 无障碍 F：布尔开关状态读屏感知不到开/关 | P1 | 行加 `semantics{ role=Role.Switch; toggleableState=… }`，或让 `Switch` 自身承载 `onCheckedChange` | 「我的」页两枚设置开关（TalkBack） |
| P1-9 | ui/screens/rank/RankScreen.kt:169-170 | 英雄区 `stringResource(rank_hero_tier_star, tierNameOf(it.tier), it.star)` 用 `titleLarge` 未 `.tabularNumbers()`（同文件 MetricTile:307 的「段位+星」已加） | 排版 B / §8.0.3:1099「所有数值必须等宽」 | P1 | `style = MaterialTheme.typography.titleLarge.tabularNumbers()` | 段位页英雄区星数随同步刷新时宽度跳动 |
| P1-10 | ui/screens/records/RecordsScreen.kt:89-140,240-252 | `RecordsContent` 全程未读 `state.ready`；无 loading、无空态、无「从未同步」提示：ready=false 与「无记录」都只画 `stickyHeader` 空表 + 空 dock（selectedDay=null→标题空串:172） | 状态完备 G：首帧/无数据无用户可见反馈（对照 Home:186/191/192、Rank:135/138 均有 Loading+Empty） | P1 | `when{ !state.ready->Loading; state.days.isEmpty()->无记录 Empty(引导去首页同步); else->表格 }`；dock 标题空串补占位 | 逐局记录页：全新/未同步/首帧用户只见裸表头无提示 |
| P1-11 | ui/screens/records/RecordsScreen.kt:196-207 | palette 日选择 = 裸 `Column().clickable{onSelect}`，选中仅 `background(secondaryContainer)`(:202)，无 `selected`/`role` 语义 | 组件选型 E + 无障碍 F：可选行缺 semantics，读屏不播报「已选日」（与 Home P1-4、My P1-8 同一系统性问题） | P1 | 行加 `Modifier.semantics{ selected=isSel; role=Role.RadioButton }`，或 `ListItem`+选中样式 | 逐局记录 dock palette（选日） |
| P1-12 | ui/screens/records/RecordsScreen.kt:361-363,389,397 | FINISHED/UNFINISHED/Unknown 行：结果列留空 `DataCell("")`(:389)，完成/未完成仅靠右色条 `neutral` 100% vs 50% alpha 区分(:362/363) | 无障碍 F：结果态仅由细条明度传达、无文字/图标；灰度屏/色觉/弱视下两档灰可能不可辨 → 与规格 §8.0.1:1065「颜色不是唯一信息载体」张力 | P1 | 完成/未完成/未知在结果列至少放一个文字或图标（可复用 `ResultTag`），明度作辅助非唯一 | 逐局记录表格：区分「完成/未完成」的局 |
| P1-13 | ui/screens/season/SeasonScreen.kt:148,176 | `EmptySection`/`SeasonCard` 用 `Card(shape = RoundedCornerShape(12.dp))`；本文件 import 了 `ArcoSpacing` 却未 import/用 `ArcoShapes.card`（home/rank 均走令牌） | 令牌纪律 C / §8.0.3「Card=12dp 经令牌」 | P1 | `import …ArcoShapes`；两处改 `RoundedCornerShape(ArcoShapes.card)` | 赛季管理页两张卡：圆角令牌不一致 |

## P2（可选：设计偏好类，须注明「偏好类」）

| 编号 | file:line | 现状（关键代码引用≤3行） | 违反的规则或缺陷类型 | 严重度 | 建议改法（具体到函数/参数名） | 影响面（哪个界面、什么场景） |
|---|---|---|---|---|---|---|
| P2-1 | ui/theme/Theme.kt:47 | `MaterialTheme(colorScheme, typography)` 未传 `shapes`；各卡片手工 `RoundedCornerShape(ArcoShapes.card)`（KpiTile:32、Rank/Home 多处） | 令牌纪律 C：偏好类——未走 MaterialTheme.shapes 通道，靠调用点手工传 shape | P2 偏好类 | 若要单一入口：ArcoTheme 内 `shapes = Shapes(medium = RoundedCornerShape(ArcoShapes.card))`，调用点改用 `MaterialTheme.shapes.medium`。经全工程 grep 未见 `MaterialTheme.shapes` 误用，风险低 | 全工程卡片圆角一致性（当前已统一，仅通道非 idiomatic） |
| P2-2 | ui/components/RankBadge.kt:34 | `Image(..., contentDescription = null)` 徽章图写死不播报 | 无障碍 F：偏好类——徽章为信息图形，安全前提是紧邻档位名文字 | P2 偏好类 | 加 `contentDescription: String? = tierNameOf(tier)` 形参（同文件已导出 tierNameOf:28）；或确认每个调用点旁有 TIER_NAME 文字 | 段位页历届行、首页个人信息卡读屏 |
| P2-3 | ui/screens/home/HomeScreen.kt:169,192,760 | 同步/重试/立即同步按钮均无 `enabled=!running`；对照 MyScreen 云同步行已 `clickable(enabled=!isSyncing)`(297) | 交互 H（防抖）偏好类：依赖 Gate 层单飞互斥（规格「并发只签一次」），非硬缺陷 | P2 偏好类 | 给 syncNow/retry 的 `Button`/`TextButton` 加 `enabled = syncState !is SyncUiState.Running` | 首页同步触发点连点 |
| P2-4 | ui/screens/my/MyScreen.kt:231 | `lastLocalAtMs = remember { mutableStateOf(null) }` 未按 `currentUid` key（云时刻 lastCloudFlow 已 key:224） | 交互 H 偏好类：切号瞬间可能短暂显示上一账号「上次本地同步」时刻 | P2 偏好类 | 改 `remember(currentUid){ mutableStateOf<Long?>(null) }` | 「我的」云端同步卡切号时 |
| P2-5 | ui/screens/records/RecordsScreen.kt:95,173,216 | detail 用 `remember` 非 `rememberSaveable`(:95)；dock 日期 `titleMedium`(:173)、palette 日 `titleSmall`(:216) 未 `.tabularNumbers()` | 交互 H（保态）+ 排版 B（§8.0.3）偏好类：日期显示期观感稳定 | P2 偏好类 | detail 存 playAt 到 `rememberSaveable`；两处日期补 `.tabularNumbers()` | 逐局记录：旋转/主题切换丢弹窗、日期列观感 |
| P2-6 | ui/screens/season/SeasonScreen.kt:159,204 | 空态「上次成功抓取」时间戳、`season_ann_id` 数字均 `bodySmall` 未 `.tabularNumbers()`（同页 ScheduleLine:224 已加） | 排版 B / §8.0.3 偏好类：数值基本静态 | P2 偏好类 | 两处改 `bodySmall.tabularNumbers()` | 赛季页时间戳/公告号观感 |
| P2-7 | ui/screens/rank/RankScreen.kt:129,415；season/SeasonScreen.kt:78,231 | rank/season 正文 `centeredMaxWidth()` 宽屏夹 600dp；home(152)/my(81)/records(131) 用 `fillMaxSize()` 满宽 | 布局一致性 偏好类（J） | P2 偏好类 | 各屏统一套 `centeredMaxWidth()`（或统一不夹） | 宽屏下首页满宽、段位/赛季居中窄栏 |
| P2-8 | res/values/strings.xml:54,118,133,160-168,202-203,76 | 未被 main/java 引用（grep 0 命中）：`home_window_confirm`、`home_section_rhythm`、`home_legend_count`、`rank_metric_streak`/`_streak_value`（连胜卡已删）、`my_section_about`；`weekday_short` 数组亦无引用，星期实际由 RecordsContract.kt:110 硬编码 | 可达性：死文案 + 星期双源 | P2 偏好类 | 删未引用 key；星期二选一 | 资源/维护；星期改动需两处同步 |

---

## ① 三态缺口汇总

| 页面 | loading/首帧 | empty/无数据 | error/失败 | 结论 |
|---|---|---|---|---|
| home | ✅ HomeScreen:186 `ready` 前「正在读取本地数据…」 | ✅ 191 从未同步 + 192 窗口空 + 久未同步 StaleSyncCard | ✅ 192/同步 badge | 三态齐 |
| rank | ✅ RankScreen:135 loading | ✅ :138 `rank_empty_no_record` | 走全局 snackbar（VM 层） | 齐 |
| season | ⚠️ !ready 仅显 Retry+Back（无页内 spinner），可接受 | ✅ ready&&空→EmptySection:141 | ✅ Failed→红字固定文案（reason 只进 Log） | 基本齐 |
| my | 设置页，N/A | N/A | 云同步行 `isSyncing` 禁用 | N/A |
| **records** | ❌ 从不读 `state.ready` | ❌ 无「无记录/从未同步」空态 | ❌ 同玩拉取 best-effort 静默 | **唯一真实缺口 → P1-10，最接近 P0，待 F8 裁决** |

图表空态经调用方 `emptyContent` 回调兜（「这段时间没有记录」），组件本身不画。

## ② 已确认符合规范的项

- **A 颜色**：theme/ 外无裸 `Color(0x…)`/`Red`/`Black`；唯一硬编码色阶 = RankScreen:73-90 `tierColorOf` 段位色（已批准例外）。`.copy(alpha)` 仅作用于 colorScheme 角色（如 SegmentedBar:39、RecordsScreen 右条），非自建色值。
- **B 语义色用途**：win/lose/gold 只作前景与图形填充（ResultTag 文字+图标、FlowLegend/SegmentedBar/ResultFlow 实色 = §8.0.4:1113 图表标记），全库无「色底白字」低对比用法。
- **B 排版**：文字一律走 `MaterialTheme.typography.*`，无裸 `fontSize`/`sp`/`fontWeight`；`tabularNumbers()` 已广泛套用（缺口单列于 P1-7/P1-9/P2-5/P2-6）。
- **C 令牌**：`ArcoSpacing`(xs4..xxl32)/`ArcoShapes.card=12dp` 已定义且 home/rank/records 多数调用点遵循（漏点 P1-3/P1-6/P1-13）。
- **D 触摸目标**：可点行均 ≥48dp——GameCard 高 60dp(:370)、palette 日 ~68dp、SheetRow ~64dp；M3 `IconButton`/`Button` 默认达标。
- **E 组件选型**：全 M3（Card/Button/SegmentedButton/ModalBottomSheet/BottomSheetScaffold/BasicAlertDialog+Surface/Switch），未见 M2 残留 import。唯一缺陷 = 自造 clickable/selectable/toggle 行缺 semantics（P1-4/8/11）。
- **F 无障碍**：`IconButton` 均带 `contentDescription`；`Image` 的 `cd=null`（ArcoAvatar:54/63、RankBadge:34、ProfileCard 头像/徽章）旁恒有等价文字，装饰性判定成立。
- **G 状态流**：各 VM 有 `ready`/`hasRecord` 守卫；SeasonViewModel.retry 防抖正确（:88 `if(phase==Running) return`）且失败只写固定文案不外泄英文异常；Records 选中天不在候选时自动回落最近一天。
- **H 隔离**：全部 VM 以 `key="<页>_$gameUid"` 建号 → 无跨账号残留；RecordsBody `LaunchedEffect(selectedDay){ scrollToItem(0) }`(:241) 切天滚动归零。
- **结构**：RecordsColumnMetrics 列宽单一事实源 + `RecordsColumnMetricsTest` 断言（不靠肉眼截图）。
- **文案**：本次审查各屏引用的 `R.string.*` key 在 strings.xml 全部存在（无缺 key 崩溃）。

## ③ 未覆盖项

- 未 `./gradlew` 构建、未真机运行：运行时对比度、stickyHeader 实际吸顶、BottomSheet 手势冲突需真机复核（静态审查口径）。
- 范围外目录未读：ui/login、about、update、navigation、sync。故 `SyncUiState`/`LocalSyncActions` 内 syncNow 是否自带单飞互斥未核 → P2-3 前提保留。
- RecordsContract.kt:110 硬编码中文星期：判为「派单 §6 决策」，非违反，仅随 P2-8 记双源。
- domain/rank/ScoreAfterMatch.kt（未跟踪新文件）非 UI 范围，未读。
- 范围内 22 个 .kt（theme 3 + components 7 + screens 12：home 3/rank 3/records 3/season 2/my 1）+ strings.xml 已全部通读，无抽样跳过。

## I 已知疑似问题复核（ArcoCharts.kt · F7 三问题）

- **① 坐标轴起点值与首标签重叠**：**已修复**。plotL 左边界随最大 Y 值宽度动态计算（BarChart:155-157 / LineChart:223-225），X 标签按柱槽中心落在 plotL 右侧；ActivityHoursChart:366 另加 `.coerceIn(0f, width-m.size.width)` 且裁掉 24 时(:318)。未发现轴起点压字。
- **② 右侧 X 轴文字被挤/截断**：**部分存在 → P1-2**。`drawFrame`(:119-128) 用 `maxLabels=plotW/40dp` 增密采样控数量，但最右标签仍居中于 `xAt(末)=plotR=宽−6dp`(:157/:235)，无右缘 clamp，宽日期标签可溢出 6dp 留白被切。修法：:124-126 采样循环套用 ActivityHours:366 同款 `coerceIn`。
- **③ 切换时间区间后图表错乱/未重置**：**组件层未发现残留态**。BarChart/LineChart 的 Path 每帧本地新建(:250/:294)，`rememberTextMeasurer` 仅缓存字形测量，Canvas 绘制纯参数驱动、无跨帧状态；换区间靠调用方换数据重绘。若真机仍见错乱，应在调用方数据流（Home/Rank VM 的窗口切换），非本组件。建议真机复测趋势图「今天/近30天/赛季」切换。

