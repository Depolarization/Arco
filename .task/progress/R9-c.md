# R9-c · 冷启动个人信息卡恒渲染（等高骨架占位）+ profileCard 时序排查

状态：done
日期：2026-10-13
依据：`.agent_work/R9-RECORDS-HOME-FIX.md` §三（根因链）+ §五-4（用户裁决：方案 A + 顺带排查时序）

## 授权与闸门
- 独占文件：`ui/screens/home/HomeScreen.kt`、`ui/screens/home/HomeContract.kt`
- `git diff --quiet` 两文件（开工前）⇒ exit=0 ✅
- 禁区零改动：HomeViewModel.kt 只读；RecordsScreen / AboutScreen / strings.xml / 依赖 / item 顺序均未碰

## 步骤
1. ✅ 调用点改恒渲染（HomeScreen.kt:157-163）：`item(key = "profile_card") { if (card != null) ProfileCard(card) else ProfileCardSkeleton() }`
   - 证据：diff `- state.profileCard?.let { ... }` ⇒ 首帧 `profile_card` 一定进 LazyColumn，`window_bar` 不再顶成首项
2. ✅ 新增私有 `ProfileCardSkeleton()`（HomeScreen.kt:322-383，全 private，不改 ProfileCard 本体）
   - 逐层复刻：`Card(fillMaxWidth, RoundedCornerShape(ArcoShapes.card))` → `Column(padding lg)` → `Row(centerVertically)`{头像位 56dp CircleShape · `Column(weight(1f).padding(start md))` 两灰条 · `Row(centerVertically)`{36dp 圆角方块 · `Spacer(width sm)` · `Column(Start)` 两灰条}} → `HorizontalDivider(padding vertical md)` → `Row(fillMaxWidth)`{两个 `SkeletonStat(weight(1f))`}
   - 证据：与 ProfileCard 同一组尺寸常量（`ProfileAvatarSize`/`ProfileBadgeSize`）、同一 spacing 令牌、同一 divider
3. ✅ 等高口径（🔴 关键约束）：灰条 = `SkeletonBar`，用**与真实文本同款 style** 的单行不可见 `Text`（`color = Color.Transparent`，占位串 = 4 个 U+3000 全角空格）撑高
   - 为什么不用 `lineHeight` 常量：M3 style 的 `lineHeight` 可能为 Unspecified（自定义字体会退回字体行高），写死 dp 会漂；同款 style 的单行 Text 与同款 style 的单行真实文本**天然等高**（maxLines=1 保证都是 1 行）
   - 推演行高：首行 = max(56 头像, 28+16 文本堆, 36 段位堆) = 56；分隔线 = 1 + 12×2 = 25；底部 stat = 16 + 4 + 28 = 48；卡内容 = 56+25+48 = 129（+ Column padding 16×2）⇒ 骨架与真实卡逐层同值
   - 灰条底色统一 `onSurfaceVariant.copy(alpha = 0.12f)` + `RoundedCornerShape(4.dp)`；宽度按语义（昵称 40%、UID 30%、段位名 64dp、分数 52dp、stat label/value 35%/25% 与 30%/22%）
   - 注释已写明「骨架与真实卡等高，防数据到达跳变」
4. ✅ HomeContract.kt 仅改 1 行过期注释（:219「此时整卡不画」⇒「画等高骨架占位」）；**未**新增数据类/字段
5. ✅ 未动任何文案 / strings / 其它 item 顺序

## profileCard 数据时序排查结论（只读 HomeViewModel.kt，未改）
- 链路：`uiState = windowFlow.flatMapLatest { plan -> combine(observeMatchesWindow, earliestFlow, profileBitsFlow) { buildState } }.stateIn(initialValue = …)`（:151-181）
- `buildProfileCard(gameUid, bits.profile, bits.latestStat, tierScore)` 四入参来源：
  - `gameUid` = VM 构造参数（恒定，不是 Flow）
  - `bits.profile` ← `localRepo.observeProfile(gameUid)`、`bits.latestStat` ← `observeLatestLevelStat(gameUid)`、`bits.tierScores` ← `observeTierScores(gameUid)`，三者先被 `profileBitsFlow = combine(...)` 合成一个 `ProfileBits`（:76-80）
  - `tierScore` = `buildState` 内用 `currentSeasonOf(plan.seasons, now)` 在 `bits.tierScores` 里取当前赛季 `endScore`（:123-126）；赛季表来自 `windowFlow`（plan），派生分本身仍来自同一个 profileBitsFlow
- **判定：同一个 combine ⇒ 同批到达，不存在「profileCard 晚于总览」。** profileCard 与 `summary / records / buckets / hasAnyLocalRecord` 是 `buildState` 一次调用产出的**同一个 HomeUiState 对象**，combine 三个上游（窗口记录、earliest、profileBits）都到齐才发射，发射即同时有 summary 与 profileCard。
- 因此 `profileCard == null` 只可能是 `stateIn` 的 `initialValue` 那一帧（`ready=false`、`summary=null`，:166-181）。此时页面其余部分本就是空态：`!state.ready` ⇒ 走 `first_load` `FullscreenLoading`（HomeScreen.kt:187-189），所以「首帧缺顶卡」与「首帧整页 loading」是同一时刻——现象成因确实是**首项没渲染**，不是数据慢。
- 最慢的上游是谁：三源都是本地 Room Flow，首次发射取决于查库；`observeTierScores` / `observeLatestLevelStat` 表行数通常多于 `observeProfile`，但它们在同一个 `profileBitsFlow` 内，再与窗口记录同批 ⇒ 单独提速任何一个都不会让 profileCard 早到，只会让整批一起早到。
- **结论：无需（也不授权）改 HomeViewModel / 数据层。** 骨架只覆盖「initialValue → combine 首发射」这一段（正常一帧到几十毫秒），体验最优解已由方案 A 达成。⇒ 无 blocked。

## 验收
- `JAVA_HOME=/c/Users/oscur/.jdks/ms-21.0.12.1 ./gradlew testDebugUnitTest assembleRelease --console=plain` ⇒ **BUILD SUCCESSFUL**，管道退出码 **0**
- 单测聚合：37 个 XML，**tests=330 failures=0 errors=0 skipped=0**
- 踩坑记录：前两次 `minifyReleaseWithR8` 报 `base.jar: 另一个程序正在使用此文件`（Windows 文件占用，非编译错误）；清掉 `app/build/intermediates/merged_java_res/release/minifyReleaseWithR8/` 下的残留 jar 后同命令即绿。
- 敏感自检：`git diff` 内 grep `TODO|secret|password|token|api key|http(s)://` ⇒ 空
- `git show --stat HEAD` ⇒ 只含 2 个独占文件
- 未做真机截图（本棒无 adb 设备PATH；等高性由「同款 style 单行 Text 撑高」结构性保证，若 R9 终验要连续 dump bounds，可在有设备时补测）

## files
- `app/src/main/java/com/gimw/arco/ui/screens/home/HomeScreen.kt`（+3 imports，调用点恒渲染，新增 ProfileCardSkeleton / SkeletonStat / SkeletonBar / SkeletonBarColor / SkeletonPlaceholderText）
- `app/src/main/java/com/gimw/arco/ui/screens/home/HomeContract.kt`（1 行注释）

## summary
冷启动个人信息卡改为恒渲染 + 等高骨架占位，消除「window_bar 顶成首项」；时序排查确认 profileCard 与总览同批（同一 combine 的一次发射），null 仅存在于 `stateIn` 初值一帧，数据层无需改动。

## commit
`4d9f17f` ｜ 2 files changed, 111 insertions(+), 4 deletions(-)（只含两独占文件；同工作树里 R9-a/R9-d 的 RecordsScreen/AboutScreen/strings.xml 改动未误带入）
