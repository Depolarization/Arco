# R3 调查棒 · 首页统计图对齐机制分析（🔴 只读，2026-10-12）

范围：`ui/components/ArcoCharts.kt`（BarChart / LineChart / ActivityHoursChart / ResultFlow + ChartFrame / drawFrame / sampleLabelIndices / yAxisOf）+ `ui/screens/home/HomeScreen.kt` 图表区块。
调用方确认：全工程 grep `BarChart|LineChart|ActivityHoursChart|ResultFlow|ChartFrame` 仅命中 **HomeScreen.kt + ArcoCharts.kt**（ChartMath.kt 只有注释提及），即图表只被首页「趋势分区 B / 节奏分区 C」使用，无其他页面。

几何前提（推演用）：图表画布宽 W = 屏宽 S − 列表 contentPadding 16dp×2（HomeScreen.kt:157）− SectionCard Column padding 16dp×2（HomeScreen.kt:833-834）= **S − 64dp**。
Y 标签宽度按 labelSmall(11sp) tnum 估：数字≈6dp/字符。

---

## ① 对齐是怎么实现的（逐量清单，标注 动态测量 / 硬编码常量）

### 共享坐标骨架 ChartFrame（BarChart / LineChart）

| 量 | 值/算法 | 性质 | 出处 |
|---|---|---|---|
| `plotL` 左距 | `yLabelWidth + labelGap`；yLabelWidth = 所有 tick 标签 `measurer.measure(...).size.width` 取 max，每帧 DrawScope 内实测 | 🔴 动态测量 | ArcoCharts.kt:161-163（Bar）、236-238（Line） |
| `labelGap` | 6dp | 硬编码 | :161, :236 |
| `plotR` 右界 | `size.width − 6dp` | 6dp 硬编码，其余动态 | :164, :239 |
| `plotT` 顶界 | `2.dp.toPx()` | 硬编码 | :168, :243 |
| `plotB` 底界 | `size.height − labelReserve` | 依赖常量 | :169, :244 |
| `labelReserve` X 标签预留带 | **18dp**（val 私有顶层） | 硬编码 | :132 |
| 图表总高 | Bar/Line **160dp**、ActivityHours **96dp** | 硬编码 | :149/:160, :224/:235, :352/:362 |
| Y 值映射 `yOf` | `plotT + plotH*(1 − (v−lo)/(hi−lo))`，hi≤lo 时双向撑开 ±0.5 防除零 | 纯算法（动态） | :68-69, :88-90 |
| Y 取域 | fixedMin/Max > yTicks > `niceTicks(min,max)`（1/2/5×10^k，targetCount=4） | 算法 | :75-93, ChartMath.kt:17-27 |
| 网格线/轴线 | tick 处横线（idx>0），宽 1dp，outlineVariant α0.5；标签与线同帧同 `yOf` 计算 | 1dp/α 硬编码，位置动态 | :107-117 |
| Y 标签定位 | `(plotL − m.width − 6dp, yOf(t) − m.height/2)` — 右对齐、垂直居中于 tick | 动态测量 | :114-115 |
| X 标签定位 | `xLabelAt`：Bar=槽中心 `plotL + slotW*(i+0.5)`；Line=点位 `xAt(i)`；水平居中 + clamp | 动态 | :194, :248-250, :123-127 |
| **maxLabels** | `(plotW / 40.dp.toPx()).toInt().coerceAtLeast(1)` — **plotW 动态 ÷ 40dp 估算槽宽硬编码** | ⚠ 混合 | :120 |
| X 抽样 | `sampleLabelIndices`：count≤maxLabels 全显；否则 `stride=ceil((count−1)/(maxLabels−1))`，首标必显、末标强制加入 | 算法 | :40-53 |
| 边缘 clamp | 标签 x `coerceIn(0f, size.width − m.width)` | 动态测量 | :126 |
| 柱槽宽 | `slot = plotW / count` | 动态 | :109, :174 |
| **柱宽** | BarChart 固定 **8dp**（不随 slot 缩）；圆角 **4dp** | 硬编码 | :177, :182 |

### ActivityHoursChart（:329-390）

| 量 | 值 | 性质 |
|---|---|---|
| 槽宽 | `slot = size.width / 24`，柱宽 = `(slot − 2dp).coerceAtLeast(1f)`，圆角 2dp | 动态 + 2dp 硬编码（:365-367, :375） |
| 锚点 | `HOUR_ANCHORS = [0,4,8,12,16,20]`，无 24 避免右缘重叠（注释 :331） | 硬编码（:332） |
| 锚点标签 | 实测宽居中于 `slot*h`，clamp 到 `[0, width−m.width]`；y = `plotB + 2dp` | 动态（:381-387） |
| 标签文案 | `"%1$d 时"`（strings.xml:139）— 中文字符宽度随 locale/字体缩放变化 | — |
| 无 Y 轴 | plotL=0 起点即全宽，左右不留 Y 标签位 | — |

### ResultFlow（:392-430）

| 量 | 值 | 性质 |
|---|---|---|
| 每行块数 | `perRow = floor(maxWidth / 8.dp)`（块 6+缝 2） | 8dp 硬编码除数，maxWidth 动态（:410） |
| 块宽 | `(width − (perRow−1)·2dp) / perRow` 等宽铺满 | 动态（:415） |
| 行高/间距/圆角 | 10dp / 2dp / 2dp | 硬编码（:412, :416-417） |
| 行数 | `ceil(size/perRow)`，总高随之伸展，无固定高 | 动态（:411-412） |

### 其他硬编码常量（对齐无关但影响视觉密度）
- 折线 2dp Stroke / 点半径 3dp（:302-303, :321）；置信带 primary α0.12、带宽 1dp（:253-254）。
- **虚线 dash `floatArrayOf(6f, 6f)` 是原始像素而非 dp**（:284）— 不同 dpi 下虚线疏密观感不一致（密度相关缺陷，不影响对齐）。

---

## ② 对齐可靠性判据（何时错位/失真）

1. **Y 标签位数变化（1 位→4 位）**：`plotL` 每帧由 `ticks.maxOf(measure)` 现测（:162/:237），且 drawFrame 内标签用同一 measurer 同帧重测（:114）。→ **自适应、不会错位**；代价是换窗口/换指标时绘图区左右平移（跳变观感，非错位）。5 位以上（如场次 12345，≈30dp）时 plotL≈36dp，最宽 Y 标签左缘落到 x=0，贴画布边但被卡片 16dp padding 兜住。fmtTick 对非整数走 `%g`（:447-448），可能出现 `6e+07` 之类超宽标签 → plotL 暴涨挤压 plotW（大数据下 niceTicks 若产生非整 tick 才会触发，实际 BarChart tick 恒为 0/nice 整数，风险低）。
2. **X 标签变长（yyyy-MM / 中文「N 时」）**：抽样预算 `plotW/40dp`（:120）假设标签 ≤40dp。`"yyyy-MM"`（月桶，HomeContract.kt:55）实测 ≈40-42dp ≥ 预算 → 相邻标签可贴边/轻叠；且首末 clamp（:126）把越界标签向内推离中心，进一步压缩与邻标的间距 → **月粒度 + 窄屏是首要错位场景**。ActivityHours 的「20 时」在字体 1.5×+ 且 320dp 屏时（锚点间距 4×slot≈42dp）同样可重叠。
3. **屏幕变窄/变宽**：水平量全部相对 size 计算，无绝对定位 → 结构性安全；风险集中在 40dp 槽宽启发式与 8dp 固定柱宽（见 §③）。
4. **系统字体缩放**：measurer 实测使**标签宽度自适应**（好），但 **maxLabels 的 40dp 除数、18dp labelReserve、160dp 总高不随 fontScale 变**（坏）。fontScale≥1.5 时：X 标签实际宽 > 40dp 槽宽 → 重叠；标签行高（labelSmall 16dp×1.5=24dp）垂直居中于 `plotB+9dp` → 下缘 = 9+12=21dp > 18dp 预留 → **底轴标签被画布裁切**（Canvas 裁剪越界绘制）。
5. **顶端 Y 标签裁切（与屏幕/主题无关的固有几何问题）**：最上 tick `y=plotT=2dp`，标签垂直居中 → 上缘 ≈ `2dp − 行高/2 ≈ −6dp`，超出画布顶被裁。任何 tick 位于 hi 时（BarChart/LineChart 恒含首末 tick），**顶格 Y 标签上半约 5-6dp 被切**。
6. **深色/浅色**：仅影响配色（outlineVariant/primary），所有几何量与颜色无关 → 无对齐影响（非风险项）。

---

## ③ 不同屏幕比例稳定性推演（fontScale=1；W=S−64，plotL≈30dp 典型）

| 屏宽 | 画布 W | plotW | maxLabels=⌊plotW/40⌋ | 推演结论 |
|---|---|---|---|---|
| **320dp**（NARROWEST_SCREEN_DP，RecordsScreen.kt:359） | 256 | ≈220 | **5** | ① 日粒度 60 桶：slot=220/60≈**3.7dp < 固定柱宽 8dp** → 柱与柱完全叠成实心带（BarChart 唯一不随 slot 缩的硬编码，:177）。② X 抽样 5 个、槽距 44dp，「MM-dd」30dp 安全；「yyyy-MM」≈40dp 贴边。③ 首标 clamp 距离 plotL−w/2≈15dp 不触发。④ ActivityHours slot≈10.7dp、柱 8.7dp 正常。⑤ ResultFlow perRow=floor(256/8)=32 正常。**评级：可接受但柱图密集档失真明显** |
| **360dp** | 296 | ≈260 | **6** | 60 桶 slot≈4.3dp，柱重叠仍在；周粒度（≤53 桶）抽样后正常；其余同上。风险档同 320。 |
| **411dp**（常见 Pixel） | 347 | ≈311 | **7** | 60 桶 slot≈5.2dp 仍 <8dp 重叠；「yyyy-MM」槽距≈44dp 轻贴边。日粒度 ≤20 天、周、月常规使用全部稳定。**主力机型安全** |
| **600dp**（小折叠/平板竖宽） | 536 | ≈500 | **12** | 60 桶 slot≈8.3dp ≈ 柱宽 → 恰无重叠但零缝隙，视觉上连成色带（边界态）；X 标签间距充裕。留白正常。 |
| **800dp+**（横屏/平板） | 736+ | ≈700+ | **17+** | 柱 8dp 对 slot≈11.6dp+ 显得细瘦稀疏（观感问题非错位）；ResultFlow perRow=92，块宽回到 6dp 标称 ✓；X 标签充裕无重叠。⚠ 折线图点距拉大后 `dashPathEffect` 像素常量使虚线相对变密（:284）。 |

各档汇总：**X 标签重叠** — 仅「月粒度/日粒度大桶数 + fontScale>1」组合触发；**右端标签被裁** — 被 `coerceIn(0, width−m.width)` 结构性杜绝（:126），代价是末标偏离数据点中心；**Y 标签压绘图区** — 被动态 plotL 结构性杜绝，但顶端标签自裁 ≈5dp（§②-5）；**留白过大** — 大屏仅柱稀疏；**柱过细/过粗** — 小屏 60 桶重叠、大屏偏瘦。

---

## ④ 逐条可靠性评级

| # | 机制 | 评级 | 依据（file:line） |
|---|---|---|---|
| 1 | Y 轴左距动态实测（plotL = max标签宽 + 6dp） | **可靠** | ArcoCharts.kt:161-164, 236-239, 114-115；位数变化自适应，最宽标签左缘恒 ≥0 |
| 2 | Y 值↔像素映射 yOf + hi≤lo 防除零 | **可靠** | :68-69, 88-90；标签/网格/数据同一映射，同帧计算无漂移 |
| 3 | 顶端 tick 标签垂直居中于 plotT=2dp | **脆弱** | :168/:243 + :115：上缘出画布 ~5-6dp，顶格 Y 标签被裁半 |
| 4 | X 抽样 maxLabels = plotW/40dp + stride 首末必显 | **有条件可靠** | :120, :40-53：40dp 为未随 fontScale/实际标签宽调整的启发式；「yyyy-MM」(HomeContract.kt:55) ≈40dp 临界；fontScale≥1.5 直接失守 |
| 5 | X 标签 clamp coerceIn(0, width−m.width) | **可靠（防裁）/有条件（偏心）** | :126：杜绝左右裁切，但首末标签可脱离数据点中心，窄屏长标签时产生最多 w/2 的位移误导 |
| 6 | labelReserve=18dp 固定底带 + 160dp 固定高 | **有条件可靠** | :132, :149：fontScale=1 容纳 labelSmall(16dp 行高)富余 <1dp；fontScale>1.15 起底标签下缘出画布 |
| 7 | BarChart 固定 8dp 柱宽 vs 动态 slot=plotW/count | **脆弱** | :174-177：≤60 天窗口日粒度 HomeContract.kt:48-50 可达 60 桶，320-411dp 全档 slot<8dp → 柱体重叠成实心带，高矮差异被淹没 |
| 8 | LineChart xAt（含单点居中） | **可靠** | :248-250：点位数与 require 校验 :232 保证 xLabels 对齐 |
| 9 | ActivityHours 锚点+全宽 slot | **可靠（窄屏字体放大除外）** | :365-387：锚点避开 24 防右缘；320dp+fontScale≥1.5 时「N 时」标签可互触 |
| 10 | ResultFlow perRow=floor(W/8dp)、块宽动态均分 | **可靠** | :410-415：全档屏宽自适应、块宽回绕到 6dp 标称，末行左对齐由行列取模天然保证 |
| 11 | 虚线 dash 6f/6f 像素常量 | **脆弱（观感）** | :284：跨 dpi 密度不一致，与对齐无关 |
| 12 | niceTicks 刻度美观化 | **可靠** | ChartMath.kt:17-30：1/2/5 步进 + BigDecimal 去尾数，fmtTick(:447) 整数路径稳定；仅极端大数走 `%g` 可能变宽（被 #1 吸收） |

## 结论（最脆弱两点）
1. **BarChart 固定 8dp 柱宽不随槽宽收缩**（:177）：320-411dp 主力机型 + ≤60 天窗口按天分桶（最多 60 桶）时 slot<8dp，柱体互相压盖，趋势高低失真。
2. **顶端 Y 标签被画布裁切 ~5-6dp**（plotT=2dp 硬编码 :168/:243 + 居中绘制 :115）：凡 hi 落在 tick 上（三张趋势图恒成立）即发生；40dp/18dp 两个不随 fontScale 缩放的常量（:120/:132）为次级风险。
