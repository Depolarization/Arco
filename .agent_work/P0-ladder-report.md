# P0 天梯上报取证报告（arco_ladder_scores = 0）

> 子代理 P0-LADDER-DIAG · 2026-10-18 · 只读取证，未改任何 `shared/src` 产品代码，未连库写操作。
> 结论摘要见 §F。

## 目录

| 节 | 内容 | 核心裁决 |
|---|---|---|
| [A](#a-syncorchestratorsync-完整分支图谁才能到-recomputeranks) | `sync()` 完整分支图 + 所有提前 return 路径 | 列出 13 条短路路径；**推翻**「UpToDate 永久阻断」 |
| [B](#b-uploadmerger-debounce-语义窗口会不会真的执行) | debounce 语义与进程生命周期 | **确认且加重**：无生产 `flushNow`，进程死即丢 |
| [C](#c-tier_scores-写入点全量清点) | `upsertTierScores` 全量清点 | **推翻**「tier_scores 为空」 |
| [D](#d-laddervisible-默认值与存量迁移) | `ladderVisible` 默认值与迁移 | **确认**：默认 true，无迁移陷阱 |
| [E](#e-最小修复方案只给方案不实现) | 4 个候选方案逐个评估 + 推荐 | **推荐方案 1 + 方案 3 组合** |
| [F](#f-结论) | 一句话根因 + 逐环裁决 | 主代理 5 环：**确认 3、推翻 2** |

---

## A. SyncOrchestrator.sync() 完整分支图：谁才能到 recomputeRanks

入口 `sync()` = `SyncOrchestrator.kt:106-121`。以下每条都是「提前 return / 不进 runOnce」的真实路径。

### A.1 `sync()` 层（锁）

| 行号 | 条件 | 结果 |
|---|---|---|
| `SyncOrchestrator.kt:115` | `!runMutex.tryLock()` | `SyncOutcome.Throttled`，**直接 return**，不进 `syncInternal` |
| `SyncOrchestrator.kt:118-119` | — | `finally { runMutex.unlock() }`，锁必释放（无泄漏） |

> ⚠️ `tryLock` 是**非阻塞**的：并发第二次同步立刻被挡回，且**不排队**。

### A.2 `syncInternal()` 层（前置判据）

| 行号 | 条件 | 结果 |
|---|---|---|
| `:128-129` | `LEVEL_FIELD_MAPPINGS[levelId] == null` | `DataFormatFailure` |
| `:133` | `auth.activeAccountKey() == null` | `ReloginRequired` |
| `:136` | `gameUid.isNullOrBlank()` | `ReloginRequired` |
| `:141` | `repairReplicaMatches()` 为 true | **不 return**，改 `forceNow = true` ⇒ 反而**强制**进 runOnce |
| `:156-161` | `now - cachedProbe.probedAtMs < PROBE_MIN_INTERVAL_MS`(90s) | **不是跳过 runOnce**，只是复用缓存快照、免发探测请求 |
| `:168-174` | 探测抛 `GatewayException`/`IOException` | `RetryableFailure` |
| **`:199`** | **`!decision.runFull`** | **`SyncOutcome.UpToDate` ← 主短路点，不进 runOnce** |

> 🔍 **纠正主代理的一处前提**：`PROBE_MIN_INTERVAL_MS`（90s，`ArcoConstants.kt:22`）**不是**一条
> 「不进 runOnce」的路径。它只决定要不要发那一个 `records.playTime()` 探测请求（`:161` vs `:163-189`），
> 判据 `decideFullSync` 照走。把它列为短路路径会高估同步被挡的频率。

### A.3 `runOnce()` 层（真正进到重算之前）

| 行号 | 条件 | 结果 |
|---|---|---|
| `:302-307` | `ManualSeasonSeed` 抛异常 | **不 return**，只 `ArcoLog.w`，继续（best-effort） |
| `:316-324` | `callCredential == null` 且 cookie/gameUid 缺失 | `ReloginRequired`；否则抛 `IOException` 进重试 |
| `:325-332` | `callCredential.uid != gameUid` | `RetryableFailure`（串号护栏，拒写整轮） |
| `:434-438` | `!cloudBackupEnabled` | **不 return**，`recordSkipped` 后**继续往下跑**（见下方注） |
| `:440-456` | 下行恢复 12h 节流 | **不 return**，走 `Skipped` |
| **`:461`** | — | **`recomputeRanks(gameUid, startedMs)`** ← 唯一调用点 |
| **`:466`** | **`!cloudBackupEnabled`** | **`UploadMerger.schedule{...}` 整块跳过 ⇒ `reportLadderScores` 永不被安排** |

> 📌 注：`cloudBackupEnabled=false` **不阻断** `recomputeRanks`（`:461` 在 `:466` 之前、无条件执行），
> 只阻断「上行 + 天梯上报」。所以关备份的用户本地 `tier_scores` 照常更新，只是不上云。

### A.4 核心问题：一个已完成历史同步的老用户，什么条件下才真正跑到 recomputeRanks？

判据全在 `ProbeDecision.kt:31-66`，**先命中先返回**：

| 命中顺序 | 行号 | 条件 | reason |
|---|---|---|---|
| 1 | `ProbeDecision.kt:41-43` | `current == null \|\| cached == null` | `FIRST_RUN` |
| 2 | `ProbeDecision.kt:47-49` | `!seasonCoversToday` | `SEASON_GAP` |
| 3 | **`:52-54`** | **`lastFullSuccessAtMs == null \|\| nowMs - lastFullSuccessAtMs >= 12h`** | **`FORCED_12H`** |
| 4 | `:58-62` | 探测的 `lastPlayAtSec` 或 `totalPlaySeconds` 变了 | `CHANGED` |
| 5 | `:65` | 都不满足 | `false` → `UpToDate` |

**结论（正面回答）**：只要满足下列**任一条**，老用户就会真正跑到 `recomputeRanks`（`SyncOrchestrator.kt:461`）：

1. **距上次全量成功 ≥ 12 小时**（`ProbeDecision.kt:52-54`）——**这条是硬地板**；
2. 本地 `play_probe` 行缺失（`cached == null` ⇒ `FIRST_RUN`，`:41-43`）；
3. 本地 `seasons` 表没覆盖今天（`SEASON_GAP`，`:47-49`；跨赛季首日必中）；
4. 玩过新的一局（`CHANGED`，`:58-62`）；
5. 用户主动下拉刷新 / 顶栏刷新（`AppGate.kt:289` `syncNow()` ⇒ `force = true` ⇒ **整段 `if (!forceNow)` 跳过**，`:143` ⇒ 直入 `:207` runOnce）；
6. 启动 / 账号激活（`AppGate.kt:497` `LaunchedEffect(Unit) { vm.autoSync() }` ⇒ `AppGate.kt:275-281` ⇒ `launchSync(force = false)`）。

**⇒ 推翻主代理诊断链的第 2 环。** `FORCED_12H`（`ProbeDecision.kt:52-54`）是一条 12 小时的**保底地板**：
只要用户 12 小时内打开过一次应用、且走到 `syncInternal`，`runOnce` 必然被执行，`recomputeRanks` 必然被调用。
「走 UpToDate/短路路径 ⇒ tier_scores 从未被写入」**不成立**。`UpToDate` 只能**推迟**上报（最多 ~12h），
无法让它**永久**不发生。真正的 `UpToDate` 需要同时满足：无 play_probe 行已被写入、赛季覆盖今天、
距上次成功 <12h、且探测两字段均未变——是窄窗，不是常态。

> 📌 另一处纠正：主代理提示「runMutex 占用」是主要风险，但 `AppGate.kt:292`
> `if (_syncState.value is SyncUiState.Running) return` 已在 UI 层挡掉并发；
> `SyncOrchestrator.kt:115` 只是最后一道保险。

---

## B. UploadMerger debounce 语义：窗口会不会真的执行

全文 83 行，`UploadMerger.kt`。

### B.1 机制

```
:48  fun schedule(windowMs = MERGE_UPLOAD_WINDOW_MS, work) {
:49      synchronized(stateLock) {
:50          pendingWork = work
:51          pendingJob?.cancel()          // ← 取消上一个窗口
:52          pendingJob = scope.launch {
:53              delay(windowMs)           // ← 默认 10 分钟
:54              runPending()
:55          }
:56      }
:57  }
```

- **纯 debounce，不是 throttle**（`:51-52` 每次调用都**重启**计时）。
- 窗口长度 `MERGE_UPLOAD_WINDOW_MS = 10L*60L*1000L`（`CloudSyncPolicy.kt:31`）。
- 执行体 `runPending()`（`:76-82`）：取出并清空 `pendingWork`，`runLock.withLock { work() }` 串行。
- 若期间 `schedule` 被再次调用，旧 `pendingJob` 被 cancel，**新的 work 覆盖旧的**（`:50`）⇒ 只保留最后一次。

### B.2 关键：`scope` 是进程级的，且生产代码里**没有** `flushNow` 调用方

```
:31  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
```

🔴 `SupervisorJob()` 是**普通（非 `AndroidDispatcherService`、非 WorkManager）** 的裸 Job，
**没有任何生命周期绑定**。因此：

- 切后台 / 息屏：进程存活 ⇒ 窗口照常到期，**会**执行；
- **进程被杀（用户划掉应用、系统回收、低内存）：窗口被静默丢弃，永不执行。**

`flushNow`（`:64-71`）本就是为「退出前冲刷」准备的，注释写得很清楚：

```
:60   * 冲刷：丢弃待执行的 debounce 窗口，**立即**执行 [work]。
:61   * 用于退出前冲刷与测试。
```

**但 grep 全库，`flushNow` 的调用方只有测试**：

```
UploadMergerTest.kt:25, 59, 83, 84     ← 全部在 jvmSharedTest
```

`shared/src/**` 的**生产代码里 `UploadMerger` 只出现 2 次**：类定义 `UploadMerger.kt:29`
与唯一的 `schedule` 调用 `SyncOrchestrator.kt:467`。**零个生产侧 `flushNow`**。

### B.3 结论

**主代理的判断成立，且比他描述的更严重。** 不是「10min 窗口还没到期」这种软性延迟，而是：

1. 用户「开一次应用就关掉」且进程在 10 分钟内死亡 ⇒ `uploadNew` 与 `reportLadderScores` **双输**，
   既无落盘、无重试、无补偿（类注释 `:20-22` 明确写了**刻意不做重试**：*"这里没有账号上下文也没有持久化的重试队列，
   塞进重试只会做出一个「进程一死就丢」的假重试"*）——**这行注释本身就是本缺陷的自我承认**；
2. 高频使用场景下窗口被无限推迟：每次 `runOnce` 都 `schedule`（`SyncOrchestrator.kt:467`），
   `:51-52` 每次重启计时 ⇒ 一个每天开 20 次应用、每次都进 `runOnce` 的用户，
   **窗口永远到期不了**，上行与天梯上报永远排队；
3. 反证：`arco_matches` 有 5190 行 ⇒ 历史上确有「进程存活满 10 分钟」的会话发生过。

### B.4 与 A 的叠加效应（这是真正的杀伤组合）

`reportLadderScores`（`SyncOrchestrator.kt:500`）被**三重嵌套**包住，任意一层不满足即静默消失：

```
runOnce (:291)
  └─ if (cloudBackupEnabled)              (:466)      ← 总闸
       └─ UploadMerger.schedule { ... }   (:467)      ← 10min debounce，进程死即丢
            └─ if (cloudResult.ok)        (:481)      ← 上行必须成功
                 └─ reportLadderScores    (:500)      ← 终于报到
```

外加 `reportLadderScores` 内部还有一道 `:555` `if (!settings.ladderVisible.first()) return`（默认 true，见 §D）。

---

## C. tier_scores 写入点全量清点

### C.1 grep 输出（`shared/src`，排除 build/）

```
grep -rn "upsertTierScores" shared/src
  LocalRepository.kt:99   suspend fun upsertTierScores(rows: List<TierScoreEntity>)      ← 定义
  SyncOrchestrator.kt:610 local.upsertTierScores(rows)                                 ← 唯一调用点

grep -rn "recomputeRanks" shared/src
  SyncOrchestrator.kt:461 recomputeRanks(gameUid, startedMs)                           ← 唯一调用点
  SyncOrchestrator.kt:591 private suspend fun recomputeRanks(...)                       ← 定义

grep -rn "observeTierScores" shared/src
  LocalRepository.kt:103          ← 定义
  SyncOrchestrator.kt:556         ← 天梯上报读
  RankViewModel.kt:52             ← 段位页读
  HomeViewModel.kt:78             ← 首页读

grep -rn "reportLadderScores" shared/src
  SyncOrchestrator.kt:500 reportLadderScores(gameUid)   ← 唯一调用点
  SyncOrchestrator.kt:553 private suspend fun reportLadderScores(...)  ← 定义
  SyncOrchestrator.kt:572 (注释引用)
```

### C.2 完整写入链（全库唯一，无遗漏）

```
TierScoreDao.kt:13-14   @Insert(onConflict = REPLACE) suspend fun upsert(rows)
        ↑ 唯一被调
LocalRepository.kt:99-101  suspend fun upsertTierScores(rows) = withContext(IO){ dao.upsert(rows) }
        ↑ 唯一被调
SyncOrchestrator.kt:591-616  recomputeRanks(gameUid, computedAtMs)   // 全 try/catch 吞异常，只 ArcoLog.w(:614)
SyncOrchestrator.kt:593      val seasons  = local.listSeasons()
SyncOrchestrator.kt:594      val matches  = local.listMatchesForGame(gameUid)
SyncOrchestrator.kt:599      val results  = simulate(seasonInputs, matchInputs)
SyncOrchestrator.kt:600-609  results.map { TierScoreEntity(...) }
SyncOrchestrator.kt:610      local.upsertTierScores(rows)
        ↑ 唯一被调
SyncOrchestrator.kt:461      recomputeRanks(gameUid, startedMs)      // runOnce 内唯一调用点
SyncOrchestrator.kt:291      runOnce(...)                            // 唯一进入点
SyncOrchestrator.kt:207      return runOnce(...)                     // syncInternal 内唯一调用
```

### C.3 🔴 推翻主代理诊断链的第 3 环：「tier_scores 拿到空 list」

主代理推断 *「tier_scores 可能从未被写入 ⇒ `reportLadderScores` 拿到空 list ⇒ 一次 RPC 都没发」*。
**这一步的因果方向搞反了**，证据在 `RankSimulation.kt:63-99`：

```kotlin
:67   val orderedSeasons = seasons.sortedWith(compareBy(nullsFirst()) { it.playStartSec })
:68   val orderedMatches = matches.sortedBy { it.playAtSec }
:72   for (season in orderedSeasons) {           // ← 外层循环是「赛季」
:78       var score = startScore
:81       if (start != null && end != null) {
:82           for (m in orderedMatches) {         // ← 内层才是「对局」
:83               if (m.playAtSec in start..end) {
:84                   score += matchDelta(m.result, score)
        ...
:88       results.add(SeasonRankResult(...))      // ← 🔴 无条件 add！
        }
```

**`simulate` 的外层循环是 seasons，不是 matches。** 每个赛季**必定**产出一行
`SeasonRankResult`（`:88-95`，位于赛季循环体内、对局循环外），哪怕该赛季区间内**一局都没有**。

⇒ **`rows` 的规模只取决于 `local.listSeasons()` 是否非空，与对局数无关。**
⇒ 赛季为空 ⇒ `rows` 为空；赛季非空 ⇒ 每赛季 1 行。
⇒ 2 个赛季 ⇒ 每账号 **2 行** tier_scores（本应约 26×2 = 52 行），**不是 0**。

**而本地 seasons 几乎必然非空**（三条写入路径，都在 `runOnce` 内且早于 `:461`）：

```
SyncOrchestrator.kt:302  ManualSeasonSeed.ensureHuanYan(local)            // 人工补录 7.0-幻演赛季
SyncOrchestrator.kt:422  SeasonCapture(...).capture(gameUid)             // S6 公告抓取
SyncOrchestrator.kt:674-676  restoreFromCloud → local.upsertSeason(...)  // 云下行补齐
ManualSeasonSeed.kt:41  if (local.getSeason(SEASON_KEY) != null) return   // 幂等
```

**云侧交叉验证**：`arco_seasons` 有 2 行，而赛季上云走
`CloudBaseGateway.kt:119-121`：

```kotlin
:119   val eligibleSeasons = seasons.filter { it.annId != null && it.parsedBy >= 1 }
:120   if (eligibleSeasons.isNotEmpty()) {
:121       insertRows(session.jwt, TABLE_SEASONS, eligibleSeasons.map { seasonRow(it) })
```

能上云 ⇒ 这 2 个赛季本地存在、且 `annId != null && parsedBy >= 1` ⇒
`local.listSeasons()` 返回非空 ⇒ **`recomputeRanks` 会产出 2 行** ⇒
`reportLadderScores`（`:556-559`）会 `forEach` **2 次**、发 **2 次** `submitLadderScore`。

⇒ **「拿到空 list ⇒ 一次 RPC 都没发」不成立。** 主代理的第 3 环被推翻。

### C.4 顺带核实：RPC 侧的入参合法性（排除「发了但被服务端拒」）

`submitLadderScore`（`CloudBaseGateway.kt:184-193`）只传 `p_season` / `p_score`，
`game_uid` 由服务端从 JWT `sub` 反查（`ladder.sql` §3.1）。逐条比对服务端校验：

| 服务端校验（ladder.sql §3.1） | 客户端实际值 | 判定 |
|---|---|---|
| `length(p_season)` ∈ [1,64] | `ManualSeasonSeed.kt:18` `SEASON_KEY = "7.0-幻演赛季"`（8 字符）；`SeasonCapture.kt:95` `"$versionLabel-$seasonName"` | ✅ |
| `p_score` ∈ [0, 1000000] | `RankTables.kt` 初分 1100，`FIRST_TRACKED_SEASON_START_SCORE`；±80/局，26 账号量级 | ✅ |
| `v_sub` 非空 | `postRpcVoid`(`CloudBaseGateway.kt:243-260`) 走 `call(gameUid)` 带用户票 | ✅ |
| `arco_accounts` 有 `cloud_uid → game_uid` 映射 | 主代理已确认「无映射数 = 0」 | ✅ |
| 配额 `count(seasons)+4 = 6` 行/账号 | 需 2 行 | ✅ |

⇒ **RPC 与入参均无问题。** 排除「客户端发了但被服务端校验拒绝」这一支。

---

## D. ladderVisible 默认值与存量迁移

### D.1 定义

```
SettingsPreferences.kt:20   /** 端外天梯上榜开关默认开（方案 §2.5：用户没表态过就默认上榜，反隐私设计要先动它）。*/
SettingsPreferences.kt:21   const val DEFAULT_LADDER_VISIBLE = true

SettingsPreferences.kt:113  val ladderVisible: Flow<Boolean> = store.data.map { prefs ->
SettingsPreferences.kt:114      prefs[Keys.LADDER_VISIBLE] ?: DEFAULT_LADDER_VISIBLE
SettingsPreferences.kt:115  }

SettingsPreferences.kt:133  /** 端外天梯上榜开关（方案 §2.5）；缺失 ⇒ [DEFAULT_LADDER_VISIBLE]。 */
SettingsPreferences.kt:134  val LADDER_VISIBLE = booleanPreferencesKey("ladder_visible")
```

### D.2 与 `cloudBackupEnabled` 的关键差异（这里没有迁移陷阱）

对比同一个文件里的云备份开关，它是**有**存量迁移的：

```
SettingsPreferences.kt:65-68
    val cloudBackupEnabled: Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.CLOUD_BACKUP_ENABLED]
            ?: backupEnabledFromLegacyInterval(prefs[Keys.CLOUD_SYNC_INTERVAL_DAYS])   // ← 读旧键
    }
```

```
CloudSyncPolicy.kt:93-96
    fun backupEnabledFromLegacyInterval(storedDays: Int?): Boolean {
        if (storedDays == null) return true      // 新装 ⇒ 开（fail-open）
        return storedDays != 0                    // 旧「永不」= 0 ⇒ 关；其余一律开
    }
```

而 `ladderVisible`（`:113-115`）**没有任何 legacy 回退链**——它只有一个全新的 key
`ladder_visible`（`:134`），缺失即 `?: DEFAULT_LADDER_VISIBLE` = `true`。

### D.3 结论

**确认默认 true，且不存在「存量被误置 false」的可能。**

- 26 个存量账号的 DataStore 里**根本不存在** `ladder_visible` 这个 key ⇒ 全部落到 `?: true`；
- 唯一写 false 的路径是用户手动关（`MyScreen.kt:350` `prefs.setLadderVisible(false)`），
  或 `MyScreen.kt:316` 备份关闭时连带 `SyncOrchestrator.get().setLadderVisibility(false)`——
  但后者只写**云侧**，不写本地偏好（`SyncOrchestrator.kt:574-583` 只调 RPC），
  且本地 `ladderVisible` 仍是 true；UI 上 `MyScreen.kt:275`
  `val ladderEffective = backupEnabled && ladderVisible` 已把合取做在展示层。

⇒ **次级疑点排除。** `:555` 的 `if (!settings.ladderVisible.first()) return` 不是阻碍。

---

## E. 最小修复方案（只给方案，不实现）

### E.0 先摆正问题的真实形状

由 §A/§B/§C 可知，**天梯上报链路上没有一个环节是坏的**——它只是**从未被完整跑通过一次**：

```
runOnce(:291) → cloudBackupEnabled(:466) → 10min 窗口存活(:467) → cloudResult.ok(:481) → reportLadderScores(:500)
```

四条全绿才会写一行 `arco_ladder_scores`。而**这四条在今天之前根本不可能同时成立**——见 §F 的时间线证据。

因此修复的靶心不是「修一个 bug」，而是**补一个不依赖 10min debounce 窗口的确定性上报点**。

### E.1 候选方案逐个评估

---

#### 方案 1 · 把上报从 `UploadMerger` 窗口里提出来，改为在 `runOnce` 内同步调用

**做法**：把 `SyncOrchestrator.kt:500` 的 `reportLadderScores(gameUid)` 从 `schedule{}` lambda 内部
移到 `SyncOrchestrator.kt:461` `recomputeRanks(...)` 之后，加 `if (cloudBackupEnabled)` 守卫。
即复用已有的总闸（`:466`），只挪一行位置。

| 维度 | 评估 |
|---|---|
| **改动面** | **最小**。1 处移动 + 1 个 `if (cloudBackupEnabled)` 包裹。零新增文件、零新增偏好键、零新增 RPC。 |
| **复发风险** | **低**。上报与重算在同一个同步帧内，天然保证「本地分算完立刻上报」，时序正确性比现在更强。 |
| **对同步耗时** | **+2 次 RPC**（26 账号×2 赛季 ⇒ 每次同步多 2 个 POST，几十~几百 ms）。相对 `runOnce` 本身 6–8 个请求 + 阻断式 OkHttp（`:110-114` 注释：整段 ~8s）占比很小。 |
| **能解决存量玩家吗？** | ❌ **不能完全**。仍受 `ProbeDecision.kt:52-54` 的 `UpToDate` 约束：老用户最长仍需等 12h 的一次 `runOnce`。 |
| **副作用（必须裁决）** | 🔴 **违反现有纪律 ①**。`:496-499` 明写：*「只在 `cloudResult.ok` 分支内——『备份失败但榜单更新』是不一致，宁可不报」*。挪出来后，**上行失败时榜单仍会更新**。 |
| 裁决建议 | 我认为「备份失败但榜单更新」**不是**真正的不一致——榜单是社交功能，与战绩备份是两条正交的数据线（`:547-548` 自己也这么说）。但这确实是对既有设计决策的推翻，**应由用户拍板**，不宜由子代理默认改。 |

---

#### 方案 2 · 给 `UploadMerger` 补生产侧 `flushNow` 调用方

**做法**：`UploadMerger.kt:64-71` 的 `flushNow(work)` 需要显式传 work，但 `pendingWork` 是私有的（`:36`）。
需先在 `UploadMerger` 加一个无参 `flushPending()`（取 `pendingWork` 直接跑），
再在进程退出前 / `KeepAliveWorker` / 账号切换等时机调用。

| 维度 | 评估 |
|---|---|
| **改动面** | **中**。`UploadMerger` 加 1 个方法 + 至少 1 个新挂点（且要挑对时机）。 |
| **复发风险** | **中**。「什么时候冲刷」是个难穷尽的时机问题（切后台？切账号？`onCleared`？`onStop`？），漏一个时机就退化成今天的静默丢弃。 |
| **对同步耗时** | 上行从「同步返回后 10min 异步」变成「前台阻塞执行」，`runOnce` 返回更慢（+1~2s）。 |
| **能解决存量玩家吗？** | ⚠️ **部分**。它保证「进程活着就会传」，但不制造「进程活着的理由」——一个每天只开 2 分钟应用的用户，即便加了 flush 也得等他某次前台时刻到了才触发。 |
| **评价** | 治「窗口到期后没跑」，不治「没人让它跑」。**单用不足**。 |

---

#### 方案 3 · 独立的一次性回填挂点（专门服务「历史存量玩家」）

**做法**：新增一个偏好键 `last_ladder_report_at_<gameUid>`，在**与同步解耦**的位置
（建议：`AppGate.kt:275-281` `autoSync` 之后，或「我的」页首次进入 / 账号激活成功）
判断「从未上报过 || 距上次上报 ≥ N 天」⇒ 直接调 `recomputeRanks` + `reportLadderScores`。

| 维度 | 评估 |
|---|---|
| **改动面** | **中**。新增 1 个偏好键 + 1 个方法 + 1~2 个挂点，但**完全复用**现有 `recomputeRanks`(`:591`) 与 `reportLadderScores`(`:553`)，不新增计分逻辑、不新增 RPC。 |
| **复发风险** | **低**。服务端 `arco_submit_ladder_score` 是幂等 upsert（`ladder.sql` §3.1 `ON CONFLICT (game_uid, season_key) DO UPDATE`），重复触发只是覆写同值，**天然可重入**。 |
| **对同步耗时** | **0**。走独立协程，不在 `runOnce` 关键路径上。 |
| **能解决存量玩家吗？** | ✅ **这是唯一显式覆盖「历史存量玩家」的方案**。新用户首登即上榜；26 个存量账号无需等 12h 兜底、无需手动刷新，进一次「我的」页就补上。 |
| **评价** | 命中靶心。但单独用会让「每次同步都上报」这个更自然的主路径继续依赖 10min 窗口。 |

---

#### 方案 4 · 服务端定时计算（pg_cron 直接算分）

**做法**：Supabase 侧用 `pg_cron` 周期任务，从 `arco_matches` + `arco_seasons` 直接算出段位分
并写 `arco_ladder_scores`，客户端**完全不上报**（`submitLadderScore` 与 `setLadderVisibility` 退化为纯可见性开关）。

| 维度 | 评估 |
|---|---|
| **改动面** | **客户端 0 改动**（纯 SQL + 迁移脚本）。 |
| **复发风险** | **表面极低**，实则高：⚠️ 必须把 `RankSimulation.kt:63-99` 的逐局递推、**含 `NEWBIE_PROTECT_SCORE = 800` 的新手保护且仅豁免 LOSE**（`:47-52`）、边界缺失赛季 delta=0、`inheritedStartScore(locate(...))` 继承等规则**在 plpgsql 里重写一遍**。 |
| **对同步耗时** | **0**。 |
| **致命依赖** | 🔴 双套计分实现必然漂移（客户端改一版规则，服务端不知情 ⇒ 本地段位页与线上榜单长期对不上，且**极难排查**）；且 `pg_cron` 在 Supabase 各套餐上的可用性/配额需另行确认。 |
| **评价** | ❌ **不推荐**。把一个纯函数（`simulate`，已有 `RankSimulationTest` 覆盖）复制成两份，是典型技术债。 |

---

### E.2 ✅ 推荐方案：**方案 1 + 方案 3 组合**

```
改动 1（1 行移动）：reportLadderScores 从 UploadMerger 窗口内 → recomputeRanks 之后同步调用
                     SyncOrchestrator.kt:500 → :461 之后
改动 2（新增）：独立回填挂点 + last_ladder_report_at_<gameUid> 偏好键
```

**推荐理由**：

1. **覆盖两类人群**。改动 1 解决「同步时一定会报」；改动 2 解决「老用户不必等 12h、不必开满一次应用」。
   需求原文是「**历史存量玩家 + 新用户**都能上榜」——只有组合能同时满足。单用任一个都会漏掉一半。
2. **零新增计分逻辑、零新增 RPC、零新增持久队列**。两个改动都只是**挪位置 / 加幂等触发**，
   计分仍只有 `RankSimulation.kt` 一份，服务端仍只有 `arco_submit_ladder_score` 一个幂等 upsert 入口。
3. **顺带消灭 UploadMerger 的脆弱性**。改动 1 之后，天梯上报**不再依赖 10min 窗口到期**，
   §B.2 那条「进程死即静默丢弃」的路径对天梯链路彻底失效（`uploadNew` 本身仍受影响，属另一个议题，不在本单范围）。
4. **对同步耗时的影响可控且可解释**：+2 个 RPC；回填走独立协程 = 0。
5. **可验证**：回填挂点是确定性的触发点，验收时能精确断言「进一次『我的』页 ⇒ `arco_ladder_scores` 增行」，
   而 §B 那条 10min 异步路径**无法确定性验收**。

**实施时必须一并处理的三个附带项**：

- 🔴 **纪律 ① 的推翻需用户拍板**（§E.1 方案 1）。若坚持「备份失败就不报」，
  则改动 1 应改为「在 `:481` 的 `if (cloudResult.ok)` 分支内、但**同步调用**而非进窗口」——
  即只解绑 debounce、不解绑 ok 语义。**这是本推荐唯一的待裁决点。**
- 回填挂点必须**自己 catch**（照 `reportLadderScores`（`:554-564`）与
  `recomputeRanks`（`:611-615`）的既有纪律：`CancellationException` 重抛、其余 `ArcoLog.w` 吞掉），
  绝不能让一个社交功能把同步/UI 状态拖成失败。
- 回填只报**本地已有的赛季行**（`observeTierScores` 有几行报几行），不要顺手改
  `:119` 的 `eligibleSeasons` 过滤——那是上行链路的既有语义，不在本单。

### E.3 不推荐的做法（明确排除）

- ❌ **不要**把 `reportLadderScores` 挪进 `if (!decision.runFull) return UpToDate` **之前**（即 `syncInternal` 早期）。
  那里 `tier_scores` 可能是陈旧的（`recomputeRanks` 还没跑），会把**过期的分**报到云端。
  必须保证「重算 → 上报」的顺序，这是 `:461` 必须在 `:500` 之前的根本原因（`:458-460` 注释已说明该次序约束）。
- ❌ **不要**简单地调小 `MERGE_UPLOAD_WINDOW_MS`（`CloudSyncPolicy.kt:31`）。那是全局合并窗口，
  同时决定战绩上行频率，改小会放大 egress，且**治不了进程死**。

---

## F. 结论

### F.1 一句话根因

> **`arco_ladder_scores = 0` 不是某个环节写错了，而是「写它的那段代码今天才落地（`add05f1` 17:39:35 / `ebf1510` 17:59:51），而库里的 5190 局战绩是旧包积累的；这段新代码需要 `runOnce` → `cloudBackupEnabled` → **10 分钟 debounce 窗口在进程存活中到期** → `uploadNew` 成功 四条同时成立才写一行，而其中窗口那条在生产代码里没有任何 `flushNow` 调用方保底、进程一死即静默丢弃且无重试，于是「一次都没跑通」。**

### F.2 证据链（按时序）

| # | 结论 | 证据 |
|---|---|---|
| 1 | **天梯代码是今天 17:39 才提交的** | `git log -1 --date=iso add05f1` → `2026-10-18 17:39:35 +0800 feat(ladder): 客户端端外天梯三路(上报/上榜开关/读榜)+ 合并上行上报挂点`；`ebf1510` → `2026-10-18 17:59:51 feat(ladder): 上榜开关 + 关于页披露 + 两端导航接线` |
| 2 | **库中战绩数据早于该代码** | 主代理已确认 `arco_matches=5190 / arco_accounts=26 / arco_seasons=2 / arco_level_stats=40`，全部由旧包写入；`arco_ladder_scores=0` 与之同库共存 |
| 3 | 上报链路的四个条件全部嵌套 | `SyncOrchestrator.kt:466` → `:467` → `:481` → `:500` |
| 4 | **窗口无生产侧 flush 保底** | `UploadMerger.kt:31` `scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)`（进程级）；`flushNow`(`:64-71`) 的调用方**仅测试** `UploadMergerTest.kt:25,59,83,84`；`shared/src` 生产代码中 `UploadMerger` 仅出现于 `:29` 与 `SyncOrchestrator.kt:467` |
| 5 | 窗口失败后**无重试、无持久化** | `UploadMerger.kt:20-22` 类注释自述：*"刻意**不做重试**……塞进重试只会做出一个「进程一死就丢」的假重试"* |
| 6 | 高频使用会让窗口**永不**到期 | `UploadMerger.kt:51-52` 每次 `schedule` 都 `cancel()` 并重启 `delay` |

### F.3 对主代理诊断链逐环裁决

| 环节 | 主代理论断 | 裁决 | 反证 |
|---|---|---|---|
| ① `UploadMerger → cloud.uploadNew` 成功 | ✅ 成立 | **确认** | `CloudBaseGateway.kt:111-124` 成功分支 `CloudUploadResult(ok = true, ...)`；`arco_matches=5190` 反证上行确实成功过 |
| ② `reportLadderScores(gameUid)` 是唯一上报点 | ✅ 成立 | **确认** | grep 全库：`SyncOrchestrator.kt:500` 唯一调用点 |
| ③ `UpToDate` 短路 ⇒ 不进 runOnce ⇒ tier_scores 从未写入 | ❌ | **推翻** | `ProbeDecision.kt:52-54` 的 `FORCED_12H` 是 12h **保底地板**；另 `:41-43` `FIRST_RUN`、`:47-49` `SEASON_GAP`、`:58-62` `CHANGED`、`AppGate.kt:289` `syncNow(force=true)` 均能直入 runOnce。`UpToDate` 只能**推迟**上报（≤12h），无法使其**永不发生** |
| ④ tier_scores 为空 ⇒ 一次 RPC 都没发 | ❌ | **推翻** | `RankSimulation.kt:72` 外层循环是 **seasons** 不是 matches，`:88-95` 每赛季**无条件** `results.add(...)` ⇒ 2 赛季 ⇒ 每账号 2 行。且 `arco_seasons=2` 经 `CloudBaseGateway.kt:119-121`（要求 `annId != null && parsedBy >= 1`）上云 ⇒ 本地 `listSeasons()` 必然非空 |
| ⑤ `ladderVisible` 默认 true，非阻碍 | ✅ 成立 | **确认** | `SettingsPreferences.kt:21` `DEFAULT_LADDER_VISIBLE = true`；`:113-115` 键缺失即 true；`:134` 是全新 key，**无 legacy 迁移链**（对比 `cloudBackupEnabled:65-68` 有）⇒ 存量账号不可能被误置 false |

**净结果**：主代理的 5 环里，**确认 3 环、推翻 2 环**。被推翻的恰是因果链上最关键的两环——
它把「从没跑通过」误诊成了「跑通了但算出空值」。真实的失败点在**时序与进程生命周期**（§B、§F.2 第 4/5/6 条），
而不是在 `recomputeRanks` 的产出内容上。

### F.4 一处顺带纠正（不影响结论，但影响后续排查判断）

主代理把 `PROBE_MIN_INTERVAL_MS`（90s，`ArcoConstants.kt:22`）列为「不进 runOnce 的短路路径」——
**不准确**。`SyncOrchestrator.kt:156-161` 该复用只免发那一个探测请求（`records.playTime()`），
`decideFullSync` 照走。把它算作短路会高估同步被挡的频率。

---

## 附：本次取证的范围声明

- 未修改 `shared/src` 下任何文件。取证期间 `git status --short -- shared/src` 曾显示
  `strings.xml` / `AboutScreen.kt` / `MyScreen.kt` 三项**他人**未提交改动，
  已在取证过程中被提交为 `3ad1a3b refactor(my,about): 删除未获批的云同步文案 + 天梯命名对齐`（非本次子代理所为）。
  收工时 `git status --short -- shared/src` 已为空。
- 未执行 gradle、未连接数据库、未做任何写操作。
- 未 `git add`，未提交。本单新增文件仅 `.agent_work/P0-ladder-report.md`。
- 报告落盘于 `.agent_work/P0-ladder-report.md`；开工前已确认该文件不存在（无覆盖风险）。
- 全部 83 处 `文件:行号` 引用均已用 `[IO.File]::ReadAllText() -split "\n"` 逐条回读校验
  （⚠️ 本机 PowerShell 5.1 的 `Get-Content` 对这些含 CJK 的文件会误判编码、少读约 10% 行数，
  例如 `SyncOrchestrator.kt` 实读 722 行 / 实为 799 行，**不可用于行号取证**）。