# R5 · 数据管理按钮横排 + 趋势三图拆三卡（执行计划 · 待审批）

> 2026-10-13 ｜ 主代理 ｜ 状态：**待用户审批，未改任何代码**
> 调查依据：MyScreen.kt DataCard（L474-503）、HomeScreen.kt TrendSection（L618-706）、HomeContract.kt L43、ArcoCharts.kt LineChart 签名、strings.xml L115/131-133/207-220 全文 grep 引用面。
> 关联：R4（`.agent_work/R4-CHART-GEOMETRY.md`）——本轮任务 B 将**作废** R4 §2.3 中「三图 plotL 绝对相等」的取舍讨论（详见 §2.5）。

---

## 1. 任务 A：数据管理按钮改为横排短文本

### 1.1 现状（代码实读）

```kotlin
SectionCard(title = R.string.my_section_data) {
    Column(...) {
        OutlinedButton(fillMaxWidth) { Text(R.string.my_export_title) }   // 「导出数据到文件」
        Text(R.string.my_export_desc, labelSmall, onSurfaceVariant)        // 「备份本机全部账号的战绩与段位记录」
        OutlinedButton(fillMaxWidth) { Text(R.string.my_import_title) }   // 「从文件导入数据」
        Text(R.string.my_import_desc, labelSmall, onSurfaceVariant)        // 「合并其它设备的备份，不重复不遗漏」
    }
}
```

### 1.2 目标形态

```
┌─ 数据管理 ──────────────────────────────┐
│  [  导出  ]        [  导入  ]           │   ← Row, 两按钮各 weight(1f), 间距 ArcoSpacing.sm
└────────────────────────────────────────┘
```

### 1.3 改动清单

| 文件 | 改动 |
|---|---|
| `MyScreen.kt` | DataCard 内 `Column` → `Row(horizontalArrangement = spacedBy(ArcoSpacing.sm))`；两个 `OutlinedButton(Modifier.weight(1f))`；**删除两行说明 Text**；onClick 逻辑一字不动 |
| `strings.xml` | **新增** `my_export_action`=导出、`my_import_action`=导入；**删除** 4 条已无引用者：`my_export_title` / `my_export_desc` / `my_import_title` / `my_import_desc`（已 grep 确认仅 DataCard 使用） |

**不动**：Snackbar 文案（`my_export_success` / `my_import_success` / `my_share` / 失败文案）、确认对话框全部文案、`my_section_data`（卡片标题保留）。

### 1.4 风险与验收

- 风险：极低（纯布局替换 + 文案增删，已确认无外部引用）
- 验收：`assembleRelease` 通过 + 真机截图（我的页底部：卡片内一行两按钮，无说明文字）

---

## 2. 任务 B：趋势三图独立为三个卡片

### 2.1 现状与问题（用户诊断正确，代码核实）

| 项 | 现状 |
|---|---|
| 容器 | 单张 `SectionCard(R.string.home_section_trend)` 包住三图 |
| 切换 | `SingleChoiceSegmentedButtonRow` 三 tab + `rememberSaveable selectedIndex` |
| **几何耦合** | `gutterMeasurer` 按 `WIN_RATE_TICK_LABELS = ["0%","25%","50%","75%","100%"]` 测最宽（**"100%" = 4 字符**）⇒ `yGutterFloorPx` **同时传给胜率与 KDA** ⇒ KDA 被迫用 4 字符宽左沟 |
| 小标题 | 无（只有卡片标题「趋势」+ tab 文本） |

⇒ 你的判断成立：KDA 纵轴只需 2 字符宽（如 "15"），与场次（"40"）同档；只有胜率需要 4 字符（"100%"）。**共容器是唯一根因**。

### 2.2 目标形态

```
┌─ 场次 ──────────────┐   ┌─ 胜率 ──────────────┐   ┌─ KDA ──────────────┐
│   [柱图]            │   │   [折线+置信带]      │   │   [折线]            │
└────────────────────┘   └────────────────────┘   └────────────────────┘
   小标题=场次              小标题=胜率              小标题=KDA
```
无「趋势」卡片标题、无 SegmentedButton。

### 2.3 改动清单

| 文件 | 改动 | 量 |
|---|---|---|
| `HomeScreen.kt` | `TrendSection` 重写为三个 `SectionCard`（标题复用 `home_metric_counts` / `home_metric_win_rate` / `home_metric_kda`，文案已是「场次」「胜率」「KDA」）；**删除** SegmentedButton / `selectedIndex` / `metrics` 遍历 / `gutterMeasurer` / `yGutterFloorPx` / `WIN_RATE_TICK_LABELS` / `metricLabelRes`；各图 `contentDescription` 改用自己的小标题；三图参数（域、刻度、Wilson 带、baseline）逐字保留 | 中（约 -60/+45 行） |
| `HomeContract.kt` | 删除 `enum class TrendMetric`（grep 确认仅 HomeScreen 使用） | 1 行 |
| `ArcoCharts.kt` | `LineChart` 删除 `yGutterFloorPx` 参数（拆分后无调用方 ⇒ 避免死参数）；`plotLpx` 回归纯自测 `yLabelWidth + labelGap` | 小 |
| `strings.xml` | 删除 `home_section_trend`（「趋势」，grep 确认无其它引用） | 1 行 |
| `.agent_work/R4-CHART-GEOMETRY.md` | **作废标注**：§2.3「若要求三图 plotL 绝对相等 ⇒ 固定 gutter 常量」的讨论与 §4-B 备选，因用户裁决「各自自测」而作废（留档防后人复活） | 注释 |

### 2.4 可行性评估（用户点名要评估）

**结论：完全可行，且是净简化。** 五条依据：

| 维度 | 评估 |
|---|---|
| 代码风险 | **低**——改动是「删共享状态 + 拆包」，不是新增机制；三图的域/刻度/带参数原样搬运；无新依赖、无 schema、无数据层 |
| 几何正确性 | **结构性改善**——`LineChart` 现有 `plotLpx = max(自测, floor)` 在无 floor 时退化为 `自测`，正是场次图已验收的形态（R4 §2.3 表：场次自测 ≈25px）。KDA（"15"）与场次同档，胜率（"100%"）最宽 |
| 视觉一致性 | 三图左缘将**不再对齐**——这是本任务的**目标**而非缺陷（每图自身几何标准：刻度骑线、间距等距、标签贴轴） |
| 性能 | 无变化（三图本来各自 `Canvas` + `rememberTextMeasurer`；原先只有选中项被组合，拆分后三个都组合 ⇒ 首屏多两次文本测量，量级可忽略） |
| 无障碍 | 改善——每图有独立小标题作 `contentDescription`，替代原「趋势」 |

**唯一副作用**：页面高度增加约 2×(卡片头+间距) ≈ 300–370px（滚动更长）。可接受；若不接受需回头讨论「同卡分节」（与你的诉求矛盾，不推荐）。

### 2.5 与 R4 的关系（作废留档）

R4 §2.3 结论「若要三图 plotL 绝对相等，唯一数学出路是固定 gutter 常量（备选 B）」**因用户 2026-10-13 裁决而作废**——用户明确要求各图按自身 Y 标签宽度自测（KDA 应像场次）。R4 §4-B 备选一并作废。**R1/R2/R3/R4 四条几何规则（骑线/预留/零 inset/桶心锚点）不受影响，继续有效。**

### 2.6 验收判据（装机像素级）

1. 三张卡依次为「场次」「胜率」「KDA」，**无「趋势」标题、无 tab 行**
2. KDA 图：Y 标签（"0"/"5"/"10"/"15"）右缘→plotL ≈ 16px，且**左沟宽度与场次图同档**（差 ≤ 8px）
3. 胜率图：左沟明显宽于 KDA（"100%" vs "15"，差 ≥ 40px）——证明 floor 已解除
4. 三图各自保持 R1（刻度骑线）/ R3（标签等距）/ R4（桶心锚点）
5. 空态：某图无数据时仅该图显示空态，不影响另两图
6. `testDebugUnitTest` 全绿（ChartGeometryTest 7 项不受影响）+ `assembleRelease` 通过

---

## 3. 执行切分（审批后派子代理）

**两棒串行**（唯一冲突点：`strings.xml` 两棒都要改 ⇒ 不能并行）：

| 棒次 | 独占文件 | 内容 |
|---|---|---|
| R5-A | `MyScreen.kt` + `strings.xml` | 任务 A 全部（按钮横排 + 文案增删） |
| R5-B | `HomeScreen.kt` + `HomeContract.kt` + `ArcoCharts.kt` + `strings.xml` + R4 文档 | 任务 B 全部（拆三卡 + 参数/枚举/文案清理 + 作废标注） |

每棒沿用既有纪律：改前闸门（含 strings.xml 对 HEAD 干净检查）、探针增量落盘、只 add 独占文件、提交前敏感自检、`assembleRelease` 退出码 0 为权威判据。两棒完成后由主代理装机做 §2.6 六条判据 + 任务 A 截图复核。

工作量：R5-A ≈ 0.5h，R5-B ≈ 1h，验收 ≈ 0.5h。

---

## 4. 用户裁决（2026-10-13，已批准执行）

1. **按钮顺序**：✅ **「导出 ｜ 导入」**——用户裁决理由「按 Material3 语义，空间顺序遵循时间顺序」（导出在前）。
2. **三卡顺序**：✅ **「场次 → 胜率 → KDA」**。
3. **清理力度**：✅ **同意删除** `home_section_trend` 与 `TrendMetric` enum（及 §2.3 列出的其余死代码）。

执行中：R5-A（MyScreen + strings）→ R5-B（HomeScreen + HomeContract + ArcoCharts + strings + R4 作废标注）。
