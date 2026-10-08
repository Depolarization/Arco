# T9c 探针：P2 图表重设计 + P3 趋势/节奏 UI

状态：✅ 主代理复算通过（141 用例全绿）

## 主代理修复（子代理代码未编译，其「核验代理」结论失实）
- ArcoCharts：6 处 Float/Int 与 Dp 混用编译错误（labelReserve 转 px、10f.dp×rows）
- ChartMathTest：assertNotNull 返回 Unit 的写法 ×3
- 期望值勘误：n=1 Wilson 端点本为 0/1；翻转用例窗口提前一天（[0,2]/[1,1]）；400 天月桶实为 15 个（2025-01 起）

## Commit

| hash | 内容 |
|---|---|
| 64519a9 | ChartMath.kt + ChartMathTest.kt（niceTicks 1/2/5×10^k、wilsonBounds z=1.959964） |
| 887e02b | ArcoCharts.kt 重写（ChartFrame 统一骨架、LineChart 新签名 + Wilson 带、ActivityHoursChart hourLabels、ResultFlow 替代 ResultTimeline） |
| 37342df | HomeContract（TrendBucket win/loseCount + boundaryHour 分桶）+ TrendBucketsTest + HomeViewModel 透传 + HomeScreen TrendSection/RhythmSection 拆两卡 + strings home_hour_label |

## 改动文件（全部在允许清单内）

- 新建：domain/util/ChartMath.kt、test ChartMathTest.kt、test TrendBucketsTest.kt
- 修改：ui/components/ArcoCharts.kt、home/HomeContract.kt、home/HomeViewModel.kt、home/HomeScreen.kt、values/strings.xml
- 未碰：OverviewSection、section_d、AboutScreen、MyScreen

## 要点

- niceTicks 浮点尾数：k×step 累积 + round(1e10) + BigDecimal 清洗，(0,1.5)→[0,0.5,1,1.5] 精确相等断言。
- LineChart：fixedMin/fixedMax 优先、yTicks 次之、否则 niceTicks(present.min,max)；xLabels.size==data.size require 断言；置信带=相邻非空带桶闭合多边形 + 端点竖封边，单点带退化竖条；每非空点 3dp 圆点。
- ResultFlow：N=floor(maxWidth/8dp)≥1、块宽=(宽−(N−1)·2dp)/N 每行铺满、末行左对齐、行=块10dp+间距2dp。
- buildTrendBuckets：桶 TimeWindow 带 boundaryHour（端点按游戏天取 epoch），周/月锚点仍日历周一/1 日。
- RhythmSection：拆「活跃时段」「对局走势」两 SectionCard；走势卡含 ResultFlow + 四态图例（resultColor 同源）+ 共 N 局；StreakCell×3 暂留卡二底部。

## 遗留（→ T9d / P8）

1. 未跑 gradlew（闸门）：需主代理全量单测 + 编译验证；ChartMathTest/TrendBucketsTest 共 14 个新用例。
2. home_section_rhythm（「节奏」）与 ResultTimeline 旧注释/引用：strings 键成孤儿（本轮只允许动 home_hour_label），P8 清理。
3. StreakCell×3 仍在对局走势卡底部，T9d 迁入总览后删除。
4. 图表渲染效果（网格线、Wilson 带、流式色块）留待 P3 门真机亮/暗截图。
5. BarChart Y 轴标签走组件内 fmtTick（整数刻度 %.{0,1}g 风格），未开放 yLabel 参数（签名按任务书保持不变）。
