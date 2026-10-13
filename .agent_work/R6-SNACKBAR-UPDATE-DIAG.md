# R6 · Snackbar 行为 + 关于页更新反馈 —— 诊断与修复方案（待审批）

> 2026-10-13 ｜ 主代理 ｜ 状态：**待审批，未改码**
> 证据级别：M3 1.3.2 **字节码反汇编**（javap）+ 工程源码实读 + 用户实测现象 + 我的 F4 E2E 实录。

---

## 1. 导出 Snackbar 不自动消失 —— ✅ 真 bug（字节码级根因）

**根因**：`SnackbarHostState.showSnackbar` 的 `duration` 默认值是**条件式**的——

```kotlin
// material3 1.3.2 SnackbarHostState.showSnackbar 签名（javap 反汇编 showSnackbar$default）
23: ifeq       41                      // duration 参数未显式提供
27: ifnonnull  36                      // actionLabel != null ?
30: getstatic  SnackbarDuration.Short       // ← actionLabel == null ⇒ Short(4s)
36: getstatic  SnackbarDuration.Indefinite  // ← actionLabel != null ⇒ Indefinite(永不自动消失)
```

即：**带 actionLabel 且不传 duration ⇒ Indefinite**。MyScreen 导出调用传了 `actionLabel = 分享`、未传 duration ⇒ 永不自动消失，只能点 X 或点 action。

**现象实录佐证**：F4 E2E 时导出 Snackbar 自 19:17 常驻到 19:20（>3 分钟，我手动点 X 才关），当时误判为"Snackbar 队列阻塞"——真正原因是 Indefinite。

**修复**：显式 `duration = SnackbarDuration.Long`（10s，留出点"分享"的时间窗）+ 按你的要求 `withDismissAction = false`（移除 X 按钮）。导入 Snackbar（无 actionLabel ⇒ 默认 Short）也显式写 `duration = SnackbarDuration.Short` 使意图自明。

## 2. 动画"生硬" —— ⛔ 属 M3 官方实现，按你的话「忽略该请求」

`javap` 反汇编 `SnackbarHostKt`：只引用 `FadeInFadeOutWithScale` / `FadeInFadeOutAnimationItem` / `FadeInFadeOutState`，**`slideIn` 零引用** ⇒ Compose M3 官方 SnackbarHost 的进入/退出就是 **fade + scale**（淡入淡出 + 轻微缩放），不是平移动画。

你提到的 CoordinatorLayout 方案属 **View 体系**（`com.google.android.material.snackbar.Snackbar` 才走 slide-up）；本工程根布局是纯 Compose（`ArcoNavHost` 的 Scaffold），要在其中挂 CoordinatorLayout 必须走 `AndroidView` 互操作——是官方明确不推荐的反模式，且会与 Compose 的测量/主题/无障碍体系割裂。

⇒ **结论：非自造、符合 M3 规范，保留官方实现。** 若你仍要平移观感，正确做法是用 Compose 自定义 host（`SnackbarHost(hostState) { data -> ... }` 内换 transition），约 20 行——但那会**偏离官方实现**，需你明确裁决（默认不做）。

## 3. 边距 16dp 偏大 —— ✅ 成立（规范建议 8dp）

三处 host 均加了 `padding(ArcoSpacing.lg)` = **16dp** 四周（MyScreen:206 / AboutScreen:134 / UpdateDialogs:103）。M3 规范建议 Snackbar 距屏幕边缘 **8dp**。⇒ 统一改为 8dp（左右 + 下）。

## 4. 关于页「检查更新」失败零反馈 —— ✅ 真 bug

```
UpdateChecker.check()  catch (_: Throwable) -> UpdateResult.NoSource     // 所有异常统一出口
                       catch (_: Throwable) -> UpdateResult.NoSource     // 镜像+Release 两级都失败
runUpdateCheck(manual=true):  UpdateResult.NoSource -> _updateState.value = Idle   // ← 静默
UpdateUiState = { Idle, Checking, UpToDate, Available }                   // ← 无失败态
AboutScreen:  仅处理 UpToDate（弹「已是最新」Snackbar）
```

⇒ **网络失败 / 更新源不可达 / 解析失败，全部静默回 Idle，用户零反馈**（正是你观察到的现象）。另外 `Checking` 期间也无任何 UI 提示。

**修复**：
- `UpdateUiState` 新增 `data object Failed`（语义：检查失败，含网络/源/解析）
- `runUpdateCheck`：`NoSource -> if (manual) Failed else Idle`（自动检查保持静默，不打扰）
- `AboutScreen`：`LaunchedEffect` 增加 Failed 分支 → `consumeFailed()` + Snackbar「检查更新失败，请检查网络后重试」（新 strings `about_check_update_failed`）
- 可选（建议）：`Checking` 时在「检查更新」行右侧显示「检查中…」（labelSmall，不引入进度圈），避免点击后到结果之间的空窗

## 5. 关于页 Snackbar 与导入导出是否同款 —— ✅ 同组件同样式，行为差异 100% 来自参数

| 页面 | host 写法 | 渲染 | 行为 |
|---|---|---|---|
| 我的（数据管理） | `SnackbarHost(hostState, align(BottomCenter)+padding(lg))` | M3 默认 | 有 actionLabel ⇒ **Indefinite**（bug） |
| 关于 | **逐字相同** | M3 默认 | 无 actionLabel ⇒ **Short 自动消失** |
| 更新弹窗 | **逐字相同** | M3 默认 | 无 actionLabel ⇒ Short |
| 登录 | Scaffold 槽 + 显式四色槽（= M3 默认值，防回落） | 等价 | — |

⇒ 同一组件、同一视觉；**唯一行为差异来自 actionLabel 的有无**（即 §1 的 bug）。修复 §1 后两者行为也统一（都自动消失）。

**验证方式**（装机）：关于页点「检查更新」→ 弹「已是最新」Snackbar（4s 自动消失）vs 我的页导出 Snackbar（修复后 10s 自动消失）——同款式、可对比截图。

---

## 6. 修复方案与切分（待审批）

| 优先级 | 项 | 文件 |
|---|---|---|
| **P0** | Snackbar duration 显式化 + 移除 X（`withDismissAction=false`） | MyScreen.kt |
| **P0** | 关于页失败反馈（Failed 态 + 文案 + 可选"检查中"） | UpdateContract.kt / AppGate.kt / AboutScreen.kt / strings.xml |
| **P1** | 边距 16dp → 8dp（三处统一） | MyScreen / AboutScreen / UpdateDialogs |
| **P1** | **抽公共 `ui/components/ArcoSnackbarHost.kt`**（8dp padding + 显式四色槽 + 固定 duration 约定），四处复用 | 新建 + 四处调用点 |
| **P2** | 动画自定义平移（默认**不做**，符合规范；要则另议） | — |

**切分**：**单棒 R6**（6 文件：MyScreen / AboutScreen / UpdateDialogs / AppGate / UpdateContract / strings + 1 新建公共组件）。理由：全部同源（Snackbar + 更新反馈），改动小且互相牵连（公共组件要一次性替换四处），分棒反而多一次闸门开销。沿用既有纪律（闸门/探针/独占文件/提交自检/`assembleRelease` 退出码 0）。

**验收**：① 导出 Snackbar 10s 自动消失、无 X；② 导入 Snackbar 自动消失；③ 断网后关于页点「检查更新」→ 弹失败 Snackbar；④ 有网时关于页弹「已是最新」且 4s 消失；⑤ 四处 Snackbar 边距 8dp 且同款（截图对比）；⑥ 单测 + 构建全绿。

## 7. 用户裁决（2026-10-13，已批准执行）

1. **动画**：✅ 保留 M3 官方 fade+scale（**不做**自定义平移）。
2. **时长**：✅ 导出 Snackbar 用 `SnackbarDuration.Long`(10s)；纯提示类显式 `Short`(4s)。
3. **公共组件**：✅ 抽 `ui/components/ArcoSnackbarHost.kt`（8dp 边距 + 显式四色槽 + duration 约定），四处复用。

**执行中：单棒 R6**（7 文件 + 1 新建）。
