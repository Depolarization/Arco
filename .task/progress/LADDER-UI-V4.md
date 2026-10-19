# LADDER-UI-V4 探针

status: done


## 改前闸门
- `git status --porcelain -- LadderScreen.kt LadderViewModel.kt` → 空输出，exit=0 ⇒ **放行**。
- 2026-10-19 13:55:15

## 独占文件（只动了这两个）
- `shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderScreen.kt`
- `shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderViewModel.kt`
- 未碰 strings.xml / MyScreen.kt / AppGate.kt / 任何 .sql / app/build.gradle.kts。
- （`MyScreen.kt`、`SyncContract.kt` 的改动是**别的子代理**的，本代理未 stage、未 commit。）

## A 行版式重做（D1）— done 2026-10-19 14:01:24
- `LadderRowItem` 改为左→右：**名次（28.dp 居中，前三 `primary`+Bold，其余 `onSurfaceVariant`）· 头像(40dp)
  · Column[第一行 ID/昵称 `bodyLarge`（自己是自己是 SemiBold，**无「我」标签**） / 第二行 `UID %s` `bodySmall`+`tabularNumbers`+`onSurfaceVariant`]
  · Row[RankBadge(20.dp) + 段位名星数 `bodySmall`，间距 `ArcoSpacing.xs`]**。
- 删除：分数列 Text、`updatedAtText()` 函数（整个删）+ 其调用、`ladder_my_row` 使用。
- `LadderRow.score` / `updatedAtIso` 字段**保留**在 data class（本页不渲染）。
- 新增常量 `LADDER_TIER_BADGE_SIZE = 20.dp`。

## B 背景色满屏宽（D2）— done 2026-10-19 14:01:24
- **选「纯底色」，不选 ripple**。理由：本页行的 `clickable` 没有任何行为（进不了详情、没有下拉菜单），
  画一个按下去什么都不发生的波纹 = **骗用户点击**。故行只挂 `Modifier.background(...)`，不加 `clickable`。
- 实现：`LazyColumn.contentPadding` **去掉水平项**（只留 top/bottom）⇒ 行本身 `fillMaxWidth()` 后
  直接 `background(mine ? primaryContainer.copy(0.35f) : surface)`，再 `.padding(horizontal = lg, vertical = md)`，
  水平留白下放到行内部 ⇒ 底色/未来热区横贯整屏。
- 空态/错误态/加载态**各自补**水平内边距（否则文字贴屏边）。
- `HorizontalDivider` 左缩进改用新常量 `LADDER_DIVIDER_INSET = lg + 28.dp + md + 40.dp + md`，与行内文字起点对齐。
- ⚠️ 宽屏（≥600dp）仍受 `centeredMaxWidth()` 封顶 600dp —— 「同宽」= 与榜单容器同宽，与头部卡口径一致。

## C 赛季对话框（D3）— done 2026-10-19 14:01:24
- 弹层 label **去掉** `ladder_season_ended_suffix`。
- 弹层赛季**按时间倒序**：`sortedWith(compareByDescending(nullsLast()) { wholeStartSec ?: playStartSec })`，
  最新在最上、越早越靠下；边界全缺（null）沉底。
- 🔴 **只改展示顺序**：`LadderViewModel.selectedSeason` 默认选中逻辑（一律 `currentSeasonOf`）**没动**。
- **裁决：顶部 `SeasonHeaderCard` 保留「（已结束）」**。理由：弹层是「选」的入口，列表里靠倒序 + 区间文字即可辨认；
  但头部卡是「当前正在看哪一榜」的**唯一常驻指示**，选到历史赛季时不标会让玩家把旧榜误读成当前榜
  （信息不对称，必须在主位补回来）。

## D 懒加载修复（B2）— done 2026-10-19 14:01:24
- 删 `MAX_LADDER_PROFILE_FETCHES = 20`（含引用）⇒ **不再有家数上限**，26 人榜后 6 人不再永远解析不到。
- 改「**分批 + 有限并发**」：批大小 `LADDER_PROFILE_BATCH_SIZE = 10`，批内并发 `LADDER_PROFILE_CONCURRENCY = 4`
  （`chunked(10)` 外层 + `chunked(4)` 内层 `async{} + awaitAll`，`coroutineScope` 挂父作用域，取消可传播）。
  旧串行 ≈26s → 现在 ≈2s/批。
- **每批一次** `_rows.update` + `localRepo.insertPeerProfiles`（旧实现每个 uid 更新一次状态 ⇒ 反复重组整张榜）。
- 新增 `fun ensureProfiles()`：单飞闸 `AtomicBoolean profileRoundRunning`（`compareAndSet` 抢占、finally 必释放）
  + **幂等**（目标只取 `_rows` 里仍 `!hasNickname` 的人；上一轮补到的已进 `_rows` 且已落本地缓存，不再打网络）。
  `LadderScreen` 用 `rememberLazyListState` + `snapshotFlow{ layoutInfo }` 在**距底部 ≤3 行**时调用（兜底轮）。
- 🔴 **保留**「只有当前选中赛季才写 `_rows`」守卫（`if (_selectedSeason.value != seasonKey) continue`）。
- 单 uid 失败静默跳过（`homeInfo` 内部已吞成 null），**不中断整轮**；`homeInfo` 的 `CancellationException` 重抛不变。

## 验收
1. `./gradlew --offline :shared:compileKotlinDesktop` → **BUILD SUCCESSFUL** ✅（只有 3 条既有文件的无关告警）
2. `./gradlew --offline :shared:desktopTest` → **BUILD SUCCESSFUL** ✅
3. grep 自检（两个文件）：
   - `updatedAtText` → **0 命中**（函数 + 调用已整个删除，无残留）
   - `ladder_my_row` → **0 命中**（本页不再使用；strings.xml 里仍留着，属别的资源，**未改**）
   - `PODIUM_RANK` → 2 命中（LadderScreen.kt:104 定义 / :425 `rank <= PODIUM_RANK`）⇒ **仍有调用方，保留**
   - `MAX_LADDER_PROFILE_FETCHES` → **0 命中**（常量与引用已删，无死常量）
   - （附带查）`ladder_season_ended_suffix` → 1 命中，LadderScreen.kt:272 = `SeasonHeaderCard`，**裁决保留**；弹层已无
4. 版本号：`app/build.gradle.kts` L44 `versionCode = 5` / L45 `versionName = "1.0.2"` ⇒ **未被改动** ✅

## 提交（严格两个路径，无 `git add -A`）
1. 行版式 A/B/C → 只 `add LadderScreen.kt` → `commit -- LadderScreen.kt`
2. 懒加载 D → 只 `add LadderViewModel.kt` → `commit -- LadderViewModel.kt`

（探针文件本身按约定不纳入这两个提交。）

## commits
- `8ae0f79` ladder(ui): v4 行版式重做 + 满屏宽底色 + 赛季弹层去已结束改倒序（仅 LadderScreen.kt）
- `b83fd6b` ladder(vm): 资料补拉改分批+并发4，新增幂等 ensureProfiles 兜底轮（仅 LadderViewModel.kt）
- 提交前敏感自检 `git status --porcelain | grep -Ei "session.json|device_id|qr.|keystore|.jks|.apk|.aab|.log$"` → **空** ✅
