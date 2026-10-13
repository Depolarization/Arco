# FIX-C 施工棒 — 令牌统一 + 无障碍语义 + 反馈统一 + 死资源清理

status: done
updated: 2026-10-12 10:32（开工）／收工时间见下
updated: 2026-10-12 11:05

## 范围（🔴 只改这 7 个文件，均已改）
- ui/screens/my/MyScreen.kt
- ui/screens/season/SeasonScreen.kt
- ui/login/LoginScreen.kt
- ui/navigation/ArcoNavHost.kt
- ui/about/AboutScreen.kt
- ui/update/UpdateDialogs.kt
- app/src/main/res/values/strings.xml

未跑 gradle、未做 git 写操作（仅 `git diff` 只读自查）。

---

## 卡间距规格依据（改动2 唯一允许的值变化）
`ARCO-产品设计规格.md` §8.0.2 间距令牌（:1081-1090）：
- :1084 `space.xs = 4 · sm = 8 · md = 12 · lg = 16 · xl = 24 · xxl = 32`
- :1087 **「卡片之间垂直间距 = 12dp」**（:1086 页面水平边距 16dp、:1088 卡内 padding 16dp）

⇒ MyScreen LazyColumn `verticalArrangement = Arrangement.spacedBy(16.dp)`（原 :84）作用于 SectionCard 之间，
即卡间距 ⇒ **改 `ArcoSpacing.md`(12dp)**。这是本次**唯一**数值变化（16dp → 12dp），其余替换全部等值。

令牌定义复核（`ui/components/Modifiers.kt:10-22`）：xs=4 / sm=8 / md=12 / lg=16 / xl=24 / xxl=32；`ArcoShapes.card = 12.dp`。等值成立。

---

## 改动点行号清单（收工后实测行号）

### 改动1 MyScreen 开关行无障碍语义
- :43-46 + :47 新增 import：`semantics.Role` / `semantics.role` / `semantics.semantics` / `semantics.toggleableState` / `state.ToggleableState`
- 自启行：:116 `val autostartEnabled = LocalAutostartEnabled.current`（提到 modifier 外，供 semantics 捕获 + 复用给 Switch）
  :120-123 `.semantics { role = Role.Switch; toggleableState = if (autostartEnabled) On else Off }`
  :135 `Switch(checked = autostartEnabled, onCheckedChange = null)`（onCheckedChange 保持 null）
- 忽略完成行：:172-175 同构 semantics（`if (ignoreFinished)`），:190 `Switch(checked = ignoreFinished, onCheckedChange = null)`
- 说明：`.clickable{}` 未传 role（默认 null，不写 Role.Button），故显式 `role = Role.Switch` 无冲突且优先级更高（更靠近 content）。
- API 存在性已核实（compose-ui 1.9.1 aar 反查）：`SemanticsPropertiesKt` 含 `toggleableState`、`Role.Switch`、`state/ToggleableState.class` 均在。

### 改动2 MyScreen 令牌统一
- 原 :66 `private val MyRowHorizontalPadding = 16.dp` **已删**；11 处调用点 → `ArcoSpacing.lg`（:124 / :140 / :176 / :261 / :297 / :314 / :340 / :371 / :388 / :427 / :449）。全文残留 `MyRowHorizontalPadding` = 0。
- :90 `contentPadding = PaddingValues(ArcoSpacing.lg)`
- :91 `verticalArrangement = Arrangement.spacedBy(ArcoSpacing.md)` ← 卡间距 12dp（见上）
- HorizontalDivider `vertical = ArcoSpacing.xs` ×5：:102 / :137 / :166 / :292 / :309
- :362-364 `SectionCard` 的 `Card(..., shape = RoundedCornerShape(ArcoShapes.card))`
- :468-472 `AboutEntryRow` 的 `Card(..., shape = RoundedCornerShape(ArcoShapes.card))` + `Column(padding = ArcoSpacing.lg)`
- :15 / :59-60 新增 import `RoundedCornerShape` / `ArcoShapes` / `ArcoSpacing`
- 残留裸值核查：全文 `16.dp` = 0、`4.dp` = 0（`12.dp`/`8.dp`/`10.dp`/`48.dp` 不在派单清单内，未动）

### 改动3 SeasonScreen
- :40 新增 import `ArcoShapes`
- :149 `EmptySection`、:177 `SeasonCard`：`Card(shape = RoundedCornerShape(ArcoShapes.card))`（12dp 等值）

### 改动4 LoginScreen
- :58 新增 import `ArcoSpacing`
- :123 `padding(ArcoSpacing.xl)`（原 24.dp）／:125 `spacedBy(ArcoSpacing.xl)`／:158 `padding(ArcoSpacing.lg)`／:178 `spacedBy(ArcoSpacing.md)`／:256 `spacedBy(ArcoSpacing.sm)`
- 未动：:152 `RoundedCornerShape(16.dp)`、:200/:203/:260 尺寸类裸 dp（不在清单内）

### 改动5 ArcoNavHost
- :61 新增 import `ArcoSpacing`；:191 `.padding(top = ArcoSpacing.md, bottom = ArcoSpacing.md)`（原 12/12dp）

### 改动6 AboutScreen
- :32 新增 import `ArcoSpacing`
- :61 / :81 / :101 `.padding(horizontal = ArcoSpacing.lg, vertical = ArcoSpacing.md)`（原 16/12dp）
- :122 SnackbarHost `.padding(ArcoSpacing.lg)`（原 16.dp）

### 改动7 UpdateDialogs（Toast → Snackbar）
- Toast：import 已删，`openBrowser` 的 catch 分支只剩 `false`（:109-118），纯返回 Boolean
- :34-107 `UpdateDialogHost`：`Box(Modifier.fillMaxSize())` + `SnackbarHost(... .align(Alignment.BottomCenter).padding(ArcoSpacing.lg))`（:100-105）
- 两处失败反馈：:63-70（RELEASES_URL）、:77-84（link.url）→ `if (!openBrowser(...)) scope.launch { snackbarHostState.showSnackbar(context.getString(R.string.about_no_browser)) }`
- 文案复用既有 `about_no_browser`（strings.xml:81），🔴 零新增文案
- 🔴 结构偏离 1 处（已在文件注释里写明原因）：派单原话是 `state as? Available ?: return` 式提前返回。实测不可行——`onClose()` 把状态打回 Idle 后，`rememberCoroutineScope` 与 `SnackbarHost` 会**同帧销毁**，挂起中的 `showSnackbar` 一帧都显示不出来（比 Toast 更差）。故改为 `val available = ...` + `if (available != null) { AlertDialog(...) }`，Box/SnackbarHost 常驻。视觉与弹层行为不变（空 Box 不消费触点）。
- Box 加 `fillMaxSize()`：调用点 AppGate.kt:422 是 `Box(Modifier.fillMaxSize())`、:478 为其末个子节点，`align(BottomCenter)` 需要宿主有尺寸才能落到底部。

### 改动8 strings.xml 死资源（7 项全删，零新增、零改值）
| key | 原行号 |
|---|---|
| home_window_confirm | 54 |
| my_section_about | 76 |
| home_section_rhythm | 118 |
| home_legend_count | 133 |
| weekday_short（string-array + 7 个 item + 其专属注释行） | 159-169 |
| rank_metric_streak | 202 |
| rank_metric_streak_value | 203 |

weekday_short 上方注释「周一..周日（下标 = DayOfWeek.value - 1）」只描述该数组，随之删除（属删除、不属改动其它 string）。

---

## 死 key grep 证据（删前 + 删后）
删前（`grep -rn "R\.string\.<key>" app/src/main` 及 `grep -rn <key> app/src --include=*.kt --include=*.xml`，含 test/androidTest）：
```
=== home_window_confirm  → 仅 app/src/main/res/values/strings.xml:54（自身定义）
=== home_section_rhythm  → 仅 strings.xml:118
=== home_legend_count    → 仅 strings.xml:133
=== rank_metric_streak   → 仅 strings.xml:202
=== rank_metric_streak_value → 仅 strings.xml:203
=== my_section_about     → 仅 strings.xml:76
=== weekday_short        → 仅 strings.xml:160（无 R.array 调用方）
```
即 `R.string.<key>` / `R.array.<key>` 代码引用数 = **0**（`rank_metric_streak\b` 用词边界排除 `_value`，两条独立判定）。

删后复核（含 tools/ supabase/ 根目录 *.md，非 build 产物）：7 个 key 命中数全部 = **0**。
`about_no_browser` 仍有 3 处引用（AboutScreen:43、UpdateDialogs:68/:82）⇒ 未误删。

## 其它自检
- strings.xml 良构：`System.Xml.XmlDocument.Load` → **XML_OK**（首次用 Get-Content -Raw 报 FAIL 是 PowerShell 把 UTF-8 读成 ANSI 的假阳性）
- 6 个 Kotlin 文件花括号/圆括号配平检查：全部相等
- 无 ktlint/spotless/detekt 配置（build.gradle.kts 内 0 命中），import 顺序不门禁
- 未编译验证（红线 2）：`toggleableState` / `Role.Switch` / `SnackbarHostState.showSnackbar` 签名按 aar 反查与关于页既有范式对齐，仍请主代理跑 gradle + 单测确认

## 疑义（供主代理裁决）
1. UpdateDialogs 的 `if (available != null)` 取代提前 return（理由见改动7 末），否则 F-C 项7 的目标（Snackbar 反馈可见）落空。
2. MyScreen 行内 `vertical = 12.dp`、`padding(top = 8.dp)`、`10.dp`、`48.dp`、LoginScreen `RoundedCornerShape(16.dp)` 等裸值不在派单清单内，**未动**；若要一并收令牌，请追加派单。
