# T5-DETAIL-UI — 奇域详情页（关卡信息 + 简介 + 更新日志 + 热度 + 玩家评论）

状态：**done**

## 交付（3 commits）
- `05d8632` strings.xml 追加 13 条审批文案（+1 条待追认入口标签）
- `71a47e4` ui/screens/detail/ 新建三件套（contract 103 / VM 111 / screen 544 行）
- `f78c3c1` ArcoNavHost 加 ROUTE_DETAIL + composable；HomeScreen 加一行入口
- 未碰：MyScreen.kt / ui/screens/my/**、data/**、任何测试文件、既有 string 行

## 开工前摸底（2026-10-15）
- `git status --porcelain` ⇒ 仅 `.agent_work/kv_capture/stoken_watch.md`（M，非独占路径）；
  **strings.xml 干净**：T4 的 8 条 heat 文案已随 `c1c108c` / `90b8c13` 提交，我在最新版末尾追加。
- 13 条新键 grep 全部 == 0 ⇒ 无重复键风险。
- 🔴 **派单 [数据面] 与实际模型有偏差**：`StageDetailInfo` 并**没有** `hotScore` / `goodRate` 字段
  （`data/detail/StageDetailInfo.kt` 顶部注释明示「热度/推荐率不在这里，由 T1 提供，勿重复实现」）。
  ⇒ 热度当前值走 `LevelHeatClient.fetchHeat(): HeatSnapshot(hotScore: Int?, goodRatePct: Double?)`
  （= `HeatRepository.fetchOfficial()` 同源），不改 data/**。
- 字段实名：封面是 `coverImgUrl`（非 `coverUrl`）；`createdAt` 单位=**秒**（fixture 1762098123）。
- 评论池：`CommentClient.SORT_HOT` / `SORT_FLOOR_DESC`；fixture 首页 `cursor.next="20"`、`has_more=true`、`total=2257`。

## 步骤
- [x] 摸底
- [x] strings.xml 追加 13 条（逐字，仅追加）+ 1 条待追认（见「遗留」）
- [x] StageDetailContract.kt（UiState / 排序枚举 / 纯函数）
- [x] StageDetailViewModel.kt（并发取数 + 本地重排 + 翻页）
- [x] StageDetailScreen.kt（五分区 + 状态纪律）
- [x] ArcoNavHost.kt（ROUTE_DETAIL 常量 + 一个 composable）
- [x] HomeScreen.kt（一行入口）
- [x] assembleDebug / testDebugUnitTest / 验收 grep

## 验收（2026-10-15）
- ① `:app:assembleDebug` ⇒ BUILD SUCCESSFUL
- ② `:app:testDebugUnitTest` ⇒ **356 tests / 0 failures / 0 skipped**（与 T4 基线一致，无回归）
- ③ 13 条键 grep -c 逐条 == 1 ✓
- ④ detail/ 目录内「作者」只出现在注释（不渲染徽标、无硬编码中文）✓
- ⑤ detail/ 目录内 `uid` 只出现在 contract 头部 PII 纪律注释，UI 零引用 ✓；无 `client_ip`
- ⑥ `detail_error_comments`（首屏失败 + 翻页失败两处）与 `detail_empty_comments`（成功 0 条）分支同时存在、互斥 ✓
- 🔴 **未做真机/模拟器视觉验收**（本机 adb 不在 PATH、无连接设备）⇒ 布局观感待主控或用户跑一次。

## 决策记录
- **排序 = 纯本地**：只拉一池（`SORT_FLOOR_DESC`，楼层倒序），时间/热度两个档都对**已加载集合**重排，
  切档不重新取数 ⇒ 脚注 `detail_comment_sort_note` 始终为真，绝不宣称官方排序。
- **isOwner「作者」徽标：不做**（`detail_comment_owner` 未审批 ⇒ 不硬编码中文，见验收④）。
- **二级页返回**：`ArcoNavHost` 独占范围限定为「常量 + 一个 composable」，故不动 `when(baseRoute)` 标题/箭头机制；
  返回入口由详情页内自带 IconButton 提供，复用**既有**已审批键 `action_back`（不新增文案）。
- **PII**：UI 只渲染 nickname / avatarUrl / createdAt / content / 计数；`uid` 在本包**完全不引用**（验收⑤），
  不落盘、不上传、`Log` 不调用。

## 遗留 / 需裁决
1. 🔴 **入口标签超出审批清单**：派单第 3 项点名「一行入口，如『奇域详情』」，但 21 条审批清单里没有导航标签。
   为不在 Kotlin 里硬编码中文（同 T4 的「作者」红线口径），以资源键 `home_entry_detail = 奇域详情` 追加，
   strings.xml 内已就地标注 **待用户追认**；改名只需替换该行。⇒ 13 条审批文案 + 这 1 条，共 14 行追加。
2. `isRecommend` 官方推荐标记：无审批文案 ⇒ 只画一枚无文字的 `Verified` 图标（`contentDescription = null`）。
   若要说清含义，需审批一条徽标文案（同 `detail_comment_owner` 缺口）。
3. 二级页标题/返回箭头机制未动（`ArcoNavHost` 独占范围限定为「常量 + 一个 composable」）⇒
   顶部栏仍显示 app_name，返回入口由详情页内的箭头提供（复用既有 `action_back`）。
4. 详情段取数失败的提示复用了既有通用句 `heat_load_failed`（读取失败，请稍后重试）——
   审批清单没有「详情读取失败」专用句；若要区分，需新增文案。

## 建议（不擅自执行）
- 入口按派单放 HomeScreen；但更贴切的落点其实是「我的」页或奇域相关列表页（T4 独占 MyScreen，故未动）。
- 后续可把 `detail/{levelId}` 接入 `ArcoNavHost` 的二级页标题+返回箭头统一机制（需先审批页面标题文案）。
- 「热度」档若要真正的官方热评口径，需二池取数（`SORT_HOT`），届时脚注与 partial 提示口径要一并复核。
