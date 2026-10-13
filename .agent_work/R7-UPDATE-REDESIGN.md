# R7 · 检查更新：逻辑与 UI 重设计（规划 · 待批准）

> 2026-10-13 ｜ 主代理 ｜ 状态：**待用户批准（对话框交互设计需逐项批准）**
> 依据：用户实测反馈（抖动 + 结果不可见）+ **GIGI 参考实现**（`D:\AndroidStudioProjects\GIGI`：`ui/about/UpdateState.kt` / `ui/dialogs/about/AboutDialog.kt` / `data/github/UpdateChecker.kt`）+ Arco 现状代码实读。

---

## 1. 现状问题（代码级定位）

| # | 问题 | 根因（file:line） |
|---|---|---|
| P1 | **「检查中…」撑高行导致下方文本抖动** | `AboutScreen.kt:118-125`：Checking 时在「检查更新」行 Column 内**插入** `Spacer(4dp)+Text` ⇒ Row 高度 +~20dp ⇒ 下方全部下移，结束又上移 |
| P2 | **检查结果不可见** | UpToDate/Failed → Snackbar（4s 自动消失，易错过）；Available → `UpdateDialogHost` 弹窗 ⇒ **三条路径呈现方式不一致**，且与「关于」页其它交互不同源 |
| P3 | **断网时点击"无任何反馈"** | `UpdateApi.kt:37-39` 缺 `callTimeout`（工程其它 3 个 HTTP 客户端都有 30s）⇒ 请求挂数分钟 ⇒ `runUpdateCheck` 的 `if (Checking) return` 静默挡掉后续点击 |
| P4 | 检查中无「防重复触发」的视觉反馈 | 点击后按钮无变化（只有 P1 那行插入文本），用户不知是否在跑 |

**远端现状（curl 实测）**：`update.json` = `versionName 0.1.0 / versionCode 1`（与本地相同）⇒ 当前检查**必然返回 UpToDate**；GitHub releases 为 404（无 release）⇒ 镜像全失败时回落 API 也失败 ⇒ `NoSource`。

## 2. GIGI 参考设计（逐条评估可移植性）

| GIGI 做法 | 位置 | 移植 | 理由 |
|---|---|---|---|
| `UpdateState = Idle/Checking/UpToDate(source)/Available(info)/Failed(message)` | `ui/about/UpdateState.kt` | ✅ | Arco 已有同构状态机（R6 补齐 Failed），仅差 `isCheckFinished` 扩展 |
| **`isCheckFinished` 扩展**（终态判定） | 同上 | ✅ | 语义清晰，供"结果弹窗"触发条件 |
| **Checking 期按钮文字换「检查中…」+ `enabled = !checking`** | `AboutDialog.kt:93-103` | ✅ | **零抖动**（文字替换不改变尺寸）+ 防重复触发（治 P1/P4） |
| **结果整体换弹窗（互斥，不叠加）** | `AboutDialog.kt:69-84` | ✅ | UpToDate/Failed 也走对话框 ⇒ 治 P2；`pendingResult` + `checkRequested` 标记 |
| **`checkRequested` 标记**：只有"用户点过"才弹结果 | 同上 | ✅ | 关键——**自动检查静默**（UpToDate/Failed 不打扰），手动检查才弹 |
| 关于页 = AlertDialog（非独立页面） | `AboutDialog.kt:63` | ❌ **不移植** | Arco 的「关于」是导航页面（`ROUTE_ABOUT`），改弹窗会动导航结构；收益不足 |
| Available 弹窗含**版本对比行**「当前 x → 最新 y」+ release notes + 来源 | `AboutDialog.kt:143-175` | ✅ | Arco 现弹窗缺版本对比行与来源 |
| 下载走**系统下载器 + 运行时权限 + 回落浏览器** | `AboutDialog.kt:120-180` | ⚠️ **暂不移植** | Arco 现行为「开浏览器到 releases 页」，无权限复杂度；如你要系统下载器请指明 |
| `Failed(message)` 带技术细节 | `UpdateState.kt` | ⚠️ 简化 | Arco 建议只显示友好文案（不暴露技术细节给最终用户） |

## 3. 新设计

### 3.1 数据层（P3，必修）
```kotlin
// UpdateApi.kt:37
private val client: OkHttpClient = http.newBuilder()
    .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .callTimeout(30, TimeUnit.SECONDS)      // ← 新增：总时限，对齐 AuthHttp/CloudBaseHttp/GatewayClient
    .build()
```

### 3.2 状态机
- 保留 R6 的 `Failed`；新增 `val UpdateUiState.isCheckFinished: Boolean`（UpToDate/Available/Failed 为 true）
- `UpToDate` 建议补 `source` 字段（GIGI 有此设计，排障用；Arco 现在只有 versionName）

### 3.3 「检查更新」行（治抖动 P1）——**零抖动方案**
```
┌───────────────────────────────────────────────┐
│  检查更新                                       │   titleMedium
│  版本 0.1.0                       检查中…       │   bodySmall + labelSmall(右侧)
└───────────────────────────────────────────────┘
```
- 版本行改 `Row`：左「版本 x.y.z」`weight(1f)`，右侧状态槽**固定 `minWidth`**（如 64dp）
- 状态槽内容：Idle → 空；Checking → 「检查中…」；终态 → 空（结果走弹窗）
- 行高由 titleMedium+bodySmall 决定 ⇒ **插入/移除状态文字不改变行高** ⇒ 无抖动
- 「检查更新」行整体 `clickable`，Checking 期**不响应**（等效 `enabled=false`）

### 3.4 结果呈现（统一对话框，照 GIGI）
| 状态 | 呈现 | 触发条件 |
|---|---|---|
| `Available` | **更新对话框**（现有 `UpdateDialogHost` 增强） | 自动检查**也弹**（有新版必须告知） |
| `UpToDate` | **结果对话框**「已是最新」 | **仅手动检查**（自动检查静默） |
| `Failed` | **结果对话框**「检查失败」 | **仅手动检查**（自动检查静默） |
| `Checking` | 行内状态槽「检查中…」（不弹窗、不遮罩） | — |

实现要点（照 GIGI `checkRequested` 语义）：`AboutScreen` 内 `var checkRequested by remember`，`Checking` 时置 true，终态且 `checkRequested` 时弹结果；消费后复位 ⇒ **自动检查（启动时）不会弹 UpToDate/Failed 结果窗**。

### 3.5 对话框交互设计（🔴 需你逐项批准）

**① 已是最新（UpToDate）**
```
标题：检查更新
正文：当前已是最新版本（0.1.0）
按钮：[确定]
```

**② 检查失败（Failed）**
```
标题：检查更新
正文：检查更新失败，请检查网络后重试
按钮：[确定]
```
（不显示技术细节；如需排障信息可加一行灰色小字，请指明）

**③ 发现新版本（Available）**
```
标题：发现新版本
正文：┌ 版本 0.1.0 → 0.2.0            （titleSmall，版本对比）
      ├ release notes（可滚动，若有）
      └ 来源：jsDelivr               （bodySmall，灰色）
按钮：[前往下载] [稍后]
      ↑ 打开浏览器到 releases 页（沿用现行为）  ↑ 关闭
```
（GIGI 是 `[下载] [关闭]`；Arco 现行为是"按平台列链接按钮"——**请裁决**：A 单一「前往下载」按钮 / B 保留按平台分列）

**④ 检查中**：不弹任何窗；行内状态槽显示「检查中…」；「检查更新」行点击无效

**⑤ 自动检查（启动后）**：`Available` 弹窗；`UpToDate`/`Failed` **完全静默**（无弹窗、无 Snackbar、无抖动）

## 4. 「有更新」条件的构造（测试用）

| 方案 | 做法 | 优点 | 风险 |
|---|---|---|---|
| **A（推荐）** | 临时改 `app/build.gradle.kts`：`versionName = "0.0.9"`、`versionCode = 0` ⇒ 远端 0.1.0 > 0.0.9 ⇒ **Available** | 不动线上仓库；走**完全真实的链路**（真请求 + 真比较） | 需重建装机；验完必须改回 |
| B | 改线上仓库 `update.json` 版本号为 0.2.0 | 更贴近"真发新版" | 需动线上仓库 + 验完回滚；且 jsDelivr 有缓存延迟 |
| C | mock 服务器（adb reverse + 改 URL） | 完全可控 | 要改码 + HTTPS 证书，成本高，不推荐 |

## 5. 测试矩阵（装机实测）

| # | 场景 | 构造 | 期望 |
|---|---|---|---|
| T1 | 启动后自动检查 · 已最新 | 正常版本（0.1.0） | **静默**：无弹窗、无 Snackbar、无抖动 |
| T2 | 启动后自动检查 · 有新版 | 方案 A 降版本 | 启动后**弹「发现新版本」** |
| T3 | 关于页手动 · 已最新 | 正常版本 | 弹「已是最新」；**全程无抖动** |
| T4 | 关于页手动 · 有新版 | 方案 A 降版本 | 弹「发现新版本」 |
| T5 | 关于页手动 · 断网 | 关网 | **≤30s** 弹「检查失败」（callTimeout 生效） |
| T6 | 检查中反馈 | 点击瞬间录屏/高频 dump | 行尾「检查中…」出现与消失**不引起下方位移**；重复点击无效 |

## 6. 改动清单与切分

| 文件 | 改动 |
|---|---|
| `data/update/UpdateApi.kt` | +`callTimeout(30s)` |
| `ui/update/UpdateContract.kt` | +`isCheckFinished` 扩展（+UpToDate 补 source 可选） |
| `ui/screens/about/AboutScreen.kt` | 检查更新行改固定高（状态槽）；结果弹窗接线（`checkRequested` + `pendingResult`）；移除行内插入式 Checking 文本；移除 UpToDate/Failed 的 Snackbar 路径 |
| `ui/update/UpdateDialogs.kt` | +`UpdateResultDialog`（UpToDate/Failed 两态）+ Available 增强（版本对比行 + 来源） |
| `ui/login/AppGate.kt` | 确认自动检查静默语义（`manual=false` 时 UpToDate/Failed 不产生 UI 状态） |
| `res/values/strings.xml` | +若干文案（见 §3.5） |

**切分建议**：单棒 R7（6 文件，同源）。工作量 ≈ 2–3h + 真机 6 场景验收。

## 7. 待你批准/裁决

1. **§3.5 三个对话框的文案与按钮**（①已最新 ②失败 ③发现新版本）——尤其 ③ 的按钮方案 A/B
2. **「有更新」构造方式**：方案 A（本地降版本，推荐）还是 B（改线上 update.json）
3. **自动检查有新版时弹窗**（T2）是否符合预期？
4. 是否要 GIGI 的「系统下载器 + 权限」路径（我建议暂不，保持开浏览器）
5. 你提到"结合我的补充"——若还有未写出的补充点，请一并说明
