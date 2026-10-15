# T3-DETAIL-DATA 探针

状态：done（2026-10-15 收工）
开始：2026-10-15

## 任务
奇域详情页数据层：StageDetailInfo / UpdateEntry / StageComment / DetailParser / StageDetailClient / CommentClient / DetailRepository + DetailParserTest。

## 进度日志
- [x] 改前闸门：git status --porcelain 独占路径无 M/D，干净。
- [x] 只读参照 T1：HeatParser.kt（kotlinx.serialization，非 org.json）、LevelHeatClient.kt（信封/头/best-effort 模式）。
- [x] 核对证据 JSON 字段面：level_info 全字段确认；developer update_list 5 条全 content=""；reply_stat.like_count/reply_count 实测为**字符串数字**（"1"/"35"），floor_id/created_at 为数字；cursor={next:"20",has_more:true}。
- [x] DetailParser + 三个 data class。
- [x] StageDetailClient + CommentClient。
- [x] DetailRepository。
- [x] DetailParserTest（java.io.File 读 .agent_work/evidence/heat_probe 下 fixture）。
- [x] 验收：compileDebugKotlin ✅ / testDebugUnitTest 6 例全 PASS ✅ / grep 门槛 ✅ / IP 关键字 0 ✅。
- [x] 分步提交（解析层→客户端→仓库→探针）。

## 踩坑记录
- KDoc 里写路径 `heat_probe/*.json` 时 `/*` 触发 Kotlin 嵌套块注释未闭合 → 单测编译挂；措辞绕开。
- 验收 grep "client_ip" 会命中注释 ⇒ 代码/注释中不出现该字面量，只描述「IP 归属地串」。
- 实测 reply_stat.like_count/reply_count 为**字符串数字**；floor_id/created_at 为数字——混型按 str→toIntOrNull 统一收。
- 实测主帖 avatar 全部非空，"" 只出现在楼中楼子回复（18 处）——断言按实测分层写。

## 决策记录
- content 空串处理：**保留原样 ""**（JsonNull/缺键才为 null）——"" 与缺失是两种官方状态，UI 均可显示为空；单测断言 content=="" 不崩。
- 评论绝不落 Room（他人 PII），只内存持有；client_ip / r_user / self_operation 一律不取。
- StageDetailInfo 携带 updates: List<UpdateEntry>（默认 emptyList），Repository.loadDetail 用 copy 合并一次请求的两段解析。
- like_count/reply_count 为字符串数字 ⇒ toIntOrNull，非纯数字/缺失 ⇒ null（不补 0）。

## 建议（不在本任务做）
- UI 层 sub_replies 须标「非全量楼中楼预览」。
