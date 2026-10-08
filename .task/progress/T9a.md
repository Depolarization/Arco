# T9a 探针：P0 domain 游戏天基础

状态：✅ 收工 done（6 文件交付，工作树 app/src 干净）

- commit：967cfa6（实现 GameDay.kt / TimeWindow.kt / MatchStats.kt）、c2e6822（测试 GameDayTest.kt / MatchStatsEdgeCasesTest.kt / GameRecordsAcceptanceTest.kt）
- 完成项：gameDay/dayBoundsEpoch/windowOfEndpoints 公式逐字对齐派单；TimeWindow +boundaryHour（b=0 与旧实现逐秒等价）；MatchOutcome 四态、else→FINISHED（D9）、unknown 字段与计数删除、activeDays 走游戏天；派单外的计划要求（T9-实施计划.md:39「activeDays 跨 4 点用例」）已补 activeDaysUsesGameDayBoundary 判别性用例（b=4 两局 → activeDays=1，自然日口径会得 2）
- 🔴 遗留（需主代理裁决，本任务禁改该文件）：HomeScreen.kt:575 `summary.unknown`、:815 `MatchOutcome.UNKNOWN` 仍引用已删符号 → compileDebugKotlin 必失败，单测因依赖 main 源集同样跑不起来。最小热修 = 删 573-578 整个「未知」Text 块 + 815 那一行 when 分支（删后对余下 4 常量仍穷尽，无需补 else；84 行 import 保留）。选项 B：把 UNKNOWN 删除推迟到 P3/G4 同一提交。
- 其余 P3/G4 连带措辞（本阶段范围外，仅登记）：Match.kt:3/15 仍写「null=未知」、ResultTag.kt:1/40 与 ArcoCharts.kt:293 仍写「五态/UNKNOWN」、strings.xml result_unknown 热修后将无引用、HomeContract.kt:119 分桶窗口未透传 boundaryHour（启用 4 点后桶边界漂移，属 P3）
- 命名统一待办：计划写 ofEpochEndpoints、派单写 windowOfEndpoints（已按派单实现），回写计划以免 P1 引用错名
- 验证：3 个独立核验代理（派单符合性 / 数值复算 / 全仓编译风险）确认 6 文件内容与断言全部正确；构建由主代理串行执行，本任务未跑任何 gradlew
