> status: done

# R9-a · 逐局记录 K/D/A 列宽 28dp + 左对齐 + BottomSheet 展开 0.85

独占文件：
- app/src/main/java/com/gimw/arco/ui/screens/records/RecordsScreen.kt
- app/src/test/java/com/gimw/arco/ui/screens/records/RecordsColumnMetricsTest.kt

- [x] 闸门 GATE=0（git diff --quiet 两文件均干净）；必读已读（R9-RECORDS-HOME-FIX §一/§二/§五 用户裁决 1/2/3）
- [x] `kdaWidth` 22 → **28.dp**（RecordsScreen.kt:366）；注释重写为「2×9dp 字宽 + 10dp 余量」+ 明确记录 2026-10-13 用户裁决「改左对齐、放弃『A 列右缘恒贴 16dp 页边距 ⇒ 左右边距严格相等』特性」。证据：diff 仅该行 + 注释，余列宽未动
- [x] K/D/A **表头** 3 处 + **数据** 3 处去掉 `align = TextAlign.End` ⇒ 走 HeaderCell/DataCell 默认 `TextAlign.Start`（:405-407 / :472-474），调用形态与分数列（:404 / :471 scoreCell）逐字同构；**未改** HeaderCell/DataCell 签名（默认值保留）
- [x] BottomSheet 展开高 **0.6f → 0.85f**（:132），保留 `- 24f` 手柄与 `coerceAtLeast(56f)` 下限；注释补「用户裁决 2026-10-13：0.85，一屏多看约 6–7 行（13–14 → ≈20）」；同步修正文件头 :3 的「0.6 展开高系数」陈旧引用
- [x] 单测：新增 **K/D/A 专用** `KDA_MIN_MARGIN_DP = 8f`（RecordsColumnMetricsTest.kt:21），`kdaColumnFitsHeaderAndWidestNumber` 用 8f 独立断言（28 ≥ 18+8）；🔴 全局 `MIN_MARGIN_DP` 保持 4f 未动 ⇒ 状态列/分数列断言不受影响；其余 4 条断言零改动
- [x] 验收：`testDebugUnitTest assembleRelease` ⇒ **BUILD SUCCESSFUL（exit 0）**；RecordsColumnMetricsTest **6/6 全绿**（tests=6 failures=0 errors=0，含 28dp 下总预算 48+50+3×28=182 ≤ 244）；全量单测 **tests=330 failures=0 errors=0**
- [!] 环境坑记录：前 3 次验收失败均**非代码问题**——① `HomeScreen.kt:164 Unresolved reference 'ProfileCardSkeleton'`（R9-c 棒正在改该文件的中途状态）；② ③ `R8: FileSystemException classes.dex 另一个程序正在使用此文件`（并行棒并发 Gradle 争用同一 build 目录）。重试至 attempt=2 exit=0 通过
- [x] 提交前敏感自检输出为空（api[_-]?key/secret/password/token/BEGIN/LTAI 等模式 0 命中）

- 文件：RecordsScreen.kt / RecordsColumnMetricsTest.kt（`git show --stat HEAD` = 2 files changed, 31 insertions(+), 15 deletions(-)，只含这两个独占文件）
- commit：**70402f6**
- 证据：/tmp/r9a_build_1.log（exit 1，dex 锁）· /tmp/r9a_build_2.log（BUILD SUCCESSFUL in 1m 17s）· app/build/test-results/testDebugUnitTest/TEST-...RecordsColumnMetricsTest.xml
- summary: R9-a 三点裁决全部落地——K/D/A 28dp + 表头/数据左对齐（与分数列一致）、sheet 展开 0.85；余量提级走本列专用 8f 常量以不动全局 MIN_MARGIN_DP；HomeScreen/AboutScreen/strings 零触碰。
