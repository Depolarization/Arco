# M3-REVIEW 探针

status: done
updated: 2026-10-12 09:51:59
owner: M3-REVIEW 审查子代理

## 改前闸门 (git status --porcelain)
工作区非干净：records/RecordsContract.kt、RecordsScreen.kt、RecordsViewModel.kt 与 res/values/strings.xml 有未提交改动（records 表格重构 in-flight）；另有未跟踪的 domain/rank/ScoreAfterMatch.kt 与若干测试/.agent_work 产物。本次全程只读、未改动任何工程源文件、无 git 写操作。

## 进度
- [x] theme/ — 合规；色值均在 theme/ 内(WCAG 有据)；Type=M3 默认；tabularNumbers 走 Modifiers.kt:27；shapes 未接 MaterialTheme → P2-1
- [x] components/ — 无硬编码色；令牌齐；P1-1 图表无 cd、P1-2 折线右缘截断(F7-②)、P2-2 徽章 cd=null
- [x] home — P1-3 StaleSyncCard 魔数、P1-4 SheetRow 无语义、P1-5 WindowSheet 不滚动、P2-3 防抖；6 态齐(§8.3)
- [x] my — P1-6 整页弃用令牌、P1-7 数值缺 tnum、P1-8 开关行无 toggle 语义、P2-4 切号残留
- [x] rank — P1-9 英雄区星数缺 tnum；tierColorOf(:73-90) 为已批准例外；loading/empty 齐
- [x] records — P1-10 从不读 state.ready（唯一真实三态缺口，最接近 P0）、P1-11 palette 选日无语义、P1-12 完成/未完成仅明度区分、P2-5 detail 非 saveable+日期缺 tnum
- [x] season — P1-13 两张卡 RoundedCornerShape(12.dp) 漏令牌、P2-6 时间戳/annId 缺 tnum；retry 防抖正确(:88)
- [x] strings.xml — 引用 key 全存在；P2-8 死文案（含 weekday_short 数组，星期实际由 RecordsContract.kt:110 硬编码，文件首行注明派单§6例外）
- [x] I F7 复核 ①已修复(动态 plotL) ②部分存在=P1-2(drawFrame 无右缘 clamp) ③组件层无残留态(纯参数驱动，若真见错乱查调用方)
- [x] ① 三态缺口汇总表 ② 已确认符合规范项 ③ 未覆盖项 全部填入
- [x] 自检：乱码=0、总行数 96≤450、重复行仅 3 张表共用表头/分隔行（结构，非内容重复）

## 产物
- 报告：D:/AndroidStudioProjects/Arco/.agent_work/M3-REVIEW.md（96 行，P0×0 / P1×13 / P2×8）
- 证据：每条问题带真实 file:line；已抽查 RecordsScreen:241/370、SegmentedBar:39、RecordsContract:110、SeasonViewModel:88 命中
- 摘要：色彩/令牌/排版/状态纪律整体高度合规；缺口集中在 (a) 自造 clickable/toggle/selectable 行缺 semantics（Home P1-4 / My P1-8 / Records P1-11 系统性）、(b) records 页无 loading/empty 三态（P1-10 最高优先，待 F8 裁决）、(c) 三处令牌/tnum 漏点。无 P0。
