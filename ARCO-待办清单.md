# Arco · 待办清单

> **唯一待办台账。** 新增事项先写进来再动手；做完移到底部「已完成」并注明版本/日期（**不写 commit**，本工程禁提交）。
> 优先级：🔴 必修（影响可用性/数据正确） · 🟠 该修（体验/健壮性） · 🟢 可选（打磨）
> 维护纪律：**不做口头待办**——没写进这里的等于不存在。
>
> 🟢 **当前状态：已解冻**（用户 2026-10-22 17:03「解冻。加载技能qoder-cli-ops，开始派单执行代办清单」）。
> 解冻后：本清单的条目**可以落 `.kt`**、可以编译/跑单测、可以**本地** `git add`/`commit`。
> 🔴 **仍然绝对禁止**：`git push`、建 tag 到 GitHub、任何把源码送公网的路径（闭源红线，与冻结期无关）。
> 冻结期口径留档：用户 2026-10-20 22:00 宣布进入冻结期，期间客户端改动只写本文件、不编译不 commit。
> 授权边界与事故档案见 `ARCO-接手必读-红线与事故档案.md`。

---

## 🔴 必修

### T1 · 登录加固：凭据解密失败不得静默删除
- **现状**：`AppGate.refreshAccounts()` 对每个账号逐个 `loadCredential(k)`，任一失败该账号**静默从列表消失**；
  Android 实现遇到「Keystore 密钥不存在 / 明文负载解析不出」会**直接删除该账号密文**（`deleteEntries`）。
  一次 Keystore 异常即可让某账号永久消失，且用户完全无感。
- **影响**：多账号用户可能「少了一个号」，且无法自查、无法恢复。
- **改法（建议）**：
  1. 解密失败时**保留密文**，只把该账号标记为「需重新登录」并在列表里显示为灰色 + 提示；
  2. 账号列表区分三态：正常 / 需重新登录 / 已登出；
  3. 切号失败时给出**具体原因**（凭据缺失 / 云端 401 / 网络），不要统一成「登录失效」。
- **验证**：造一个 Keystore 密钥缺失的账号 → 列表仍显示该账号（灰色）→ 点击提示重新扫码，而不是消失。
- **状态**：✅ **已完成（2026-10-22，数据层 commit 6b55aee / db50b78，UI 见下方「UI 半边」）**：
  `CredentialState` 三态（Ok / Unreadable / Absent）；密钥缺失、payload 损坏、解密异常**一律不再删密文**；
  新增明文索引 `accountKey -> gameUid`（**只存 gameUid，绝不存 token**），使凭据不可读时仍能列出账号；
  `refreshAccounts` 改为遍历 `savedAccountKeys()` 全集，读不出的账号保留在列表、`loggedIn=false`。
  ✅ **UI 半边也已完成（2026-10-22）**：`MyScreen.AccountRow` 对 `loggedIn=false` 的账号
  降级昵称颜色 + 追加一行错误色提示 + 不显示「当前」对勾，且**点击仍可用**
  ⇒ 走 `switchAccount` ⇒ AppGate 置 `reactivateUid` 引导重新扫码，**绝不删密文、绝不抹账号**。
  🔴 提示文案**复用既有** `login_expired_notice`（「登录已失效，请重新扫码」），**未新增用户可见文案**
  （避免绕过文案审批纪律）。

### T5 · 陈旧的「云端同步失败」被永久钉在 UI 上，被用户读成「登录失效」
- **现状**：`CloudResultStore`（SharedPreferences 表 `arco_cloud_result`）按 gameUid 持久化**上一次**上行的
  成败；`SyncOrchestrator` 只在上行「真跑了」时才用 `ok=true` 覆盖它。若某账号失败过一次、之后一直
  没有新数据要传（`uploadNew` 返回 `NOTHING_TO_UPLOAD`），那条失败**永远不会被清掉**。
  My 页两处消费同一份记录：`CloudSyncCard` 常驻状态行 + 首次进入的 Snackbar ⇒ 每次切到该账号都复现。
- **实证（2026-10-20 21:32 湖北 IP 事件）**：`arco_usage_daily` 显示 13:32 UTC 有 4 个不同账号掩码
  依次换票成功、`arco-auth` 零非 2xx；而当日最后一次真失败在 12:49 UTC（20:49 CST）。
  ⇒ **20:49 真失败一次 → 21:32 重新鉴权已成功 → 但失败留痕没被覆盖 → 用户仍看到旧错误**
  ⇒ 用户判断「还是不行」，服务端与登录态其实都已经正常。
- **影响**：用户误以为账号登录态坏了、去反复重扫/重装；实际数据同步是好的。多账号用户尤其明显
  （大号有成功记录就不显示，只有「上次失败过且之后没新数据」的那个号显示）。
- **已做（源码）**：`SyncOrchestrator` 上行无失败时若发现陈旧失败记录即覆盖为 `ok=true`；
  `skipped_never` / `skipped_not_due`（按设置没走云端，不是失败）保持原样。
- **待做（UI）**：失败文案带**时间**（「上次同步失败 · 3 天前」），让「历史失败」不可能再被读成当前故障。
- **验证**：让该账号失败一次（关网同步）→ 再打一局并同步成功 → My 页警告行消失。
- **状态**：✅ **已完成（2026-10-22，commit 74ad47f / ae71d96）**：
  `CloudResultStore` 记录增加失败时刻与原因分类，My 页两处呈现（常驻状态行 + Snackbar）
  文案改为「上次同步失败 · <相对时间>」⇒ 历史失败不会再被读成当前故障。
  （2026-10-20 的未授权改动已在解冻基线 commit 9c181d5 正式入库。）

---

## 🟠 该修

### T6 · `CloudAccess` 失败冷却跨账号串扰（源码已修，待发版）
- **现状**：失败冷却 `negative` 是**单个全局字段**，不是按 `gameUid` 分区 ⇒ B 账号换票失败的冷却会
  原样回放给 A 账号：A 一个请求都没发、服务端日志全 200，UI 却显示 B 那条「云登录凭据无效」/
  「云请求失败」。同理 `recordFailure` 会把别的账号后台失败写成当前账号的「通道不可用」。
- **改法**：`negativesByUid: ConcurrentHashMap<String, Negative>` 按 UID 分区；`probe()` 认领
  `probedUid`，`availability` 只允许被「当前被探测的账号」改写。
- **验证**：单测见 `CloudAccessTest`；真机：A 正常、B 造一次失败 → 切回 A 仍应可用。
- **状态**：✅ **已入库并核对通过（2026-10-22，commit 9c181d5）**：
  `negativesByUid` / `probedUid` / `publishAvailability` 均在位，全局单字段 `negative` 已无残留。

### T2 · `fetchLadderRanking` 吞异常成空列表（🔴 升级：它让所有榜单故障都长得像「没人上榜」）
- **现状**：`CloudBaseGateway.fetchLadderRanking` 的 catch 一律 `emptyList()` ⇒ 真失败（断网/500）也显示「空榜」。
  更糟的是它**不抛异常** ⇒ `LadderViewModel.fetch` 的 `_error = true` 分支形同虚设 ⇒
  `LadderScreen` 的 `error -> ErrorBody(重试)` 永远走不到，只剩 `rows.isEmpty() -> EmptyBody`。
- **影响**：故障被伪装成「没人上榜」，排查困难（本次「天梯空榜」事故就是这样被掩盖的）。
  用户描述的「无法拉取排行榜、刷新无效、一直显示本赛季暂无排名数据」= 这一个缺陷的典型症状。
- **改法**：区分「请求失败」与「确实为空」——失败要**抛**（或返回带错误态的结果），
  由 ViewModel 置 `_error`，UI 显示可重试的错误态；保留 `NoSource` 语义。
- **验证**：断网进天梯页 ⇒ 必须显示错误态 + 重试按钮，而不是「本赛季暂无排名数据」。
- **状态**：✅ **已完成（2026-10-22，commit 00e9ae6）**：
  `fetchLadderRanking` 失败一律抛出（`Transport(null)`），非数组响应抛 `ProtocolChanged("ladder_ranking")`，
  不再返回空列表 ⇒ `LadderViewModel._error` 真正可达，UI 走 `ErrorBody`（可重试）。
  单测：原 2 条「吞成空榜」用例改写为断言抛出，另新增 6 条。

### T9 · 天梯页在「本地无赛季数据」时不发请求、也无可用提示（🔴 新增）
- **现状**：`LadderViewModel` 的拉取路径是 `if (key != null) fetch(key)`，而 `key` 来自
  `currentSeasonOf(本地 seasons 表)`。本地 seasons 为空 ⇒ `key = null` ⇒ **一个请求都不发**，
  页面直接空态；`refresh()` 只 bump `_refreshTicks`，`key` 仍是 null ⇒ **刷新完全无效**。
- **影响**：新装/同步失败/首次抓取失败的玩家永远看不到榜单，且没有任何提示指向原因。
- **改法**：
  1. 本地无赛季时，先用**服务端当前赛季**兜底 —— 服务端已提供 `arco_ladder_season_status` 的
     `current_season_key`（`7.1` 霄练赛季），客户端调一次即可拿到；
  2. 确实拿不到赛季时，空态文案改成「还没有赛季数据，请先同步战绩」而不是「本赛季暂无排名数据」；
  3. 天梯页不应依赖本地战绩同步是否成功才能看公共榜单。
- **验证**：清空本地 seasons 表 → 进天梯页 ⇒ 要么能拉到榜单，要么给出「先同步」提示，绝不显示「暂无排名数据」。
- **状态**：✅ **已完成（2026-10-22，commit 00e9ae6 / cb5621c）**：
  本地无赛季时调一次 `fetchLadderSeasonStatus(null)`，用 `current_season_key` 兜底选榜；
  本地已有赛季时**零额外请求**（不阻塞首屏）。顺带修掉「无赛季 ⇒ 页面永远转圈」。
  探针失败返回 null（永不抛），不影响主链路。

### T10 · 天梯查询键与服务端赛季键不一致时，服务端返回 200 + 空数组（客户端与服务端语义缺口）
- **现状**：`arco_ladder_ranking` 对未知赛季键返回 **200 + []**（实测 `p_season='7.2'` → 0 行；
  `p_season='7.1-霄练赛季'` → 28 行，说明归一化生效）。客户端据此显示「空榜」，
  与「这个赛季真没人上榜」**在协议层不可区分**。
- **风险来源**：客户端的赛季键来自「版本更新说明」公告里的版本号（`SeasonCapture`：`seasonKey = versionLabel`），
  服务端的键来自 `arco_seasons`（每日 `arco-season-sync` workflow 同步）。
  两者来源不同、刷新节奏不同 ⇒ 短窗口内可能对不上（本次排查未发现实例，窗口报错都是 7.1 旧键）。
- **✅ 服务端部分已完成（2026-10-20）**：新增只读 RPC **`arco_ladder_season_status(p_season text)`**，
  固定返回 1 行：`requested_key / season_found / season_name / season_is_ongoing / visible_players /
  current_season_key / current_season_name`；anon/authenticated 可调（已 `revoke from public` 后按角色显式授权，
  `has_function_privilege` 复测通过）。匿名实测：`7.1`→found=true/28 人；`7.2`→found=false/0 人；`null`→found=false
  且仍给出 `current_season_key=7.1`。
  🔴 **老的 `arco_ladder_ranking` 一字未改**（改返回列要 DROP+CREATE，会丢权限并留窗口期，收益不抵风险）。
- ~~**待做（客户端，解冻后）**~~（**已于 2026-10-22 完成，见下方状态**）：榜单为空时调一次 status → `season_found=false` 显示「该赛季榜单尚未同步」，
  `season_found=true` 才显示「本赛季暂无排名数据」；`current_season_key` 兼作 T9 的兜底赛季。
- **状态**：✅ **服务端 + 客户端均已完成**（客户端 2026-10-22，commit cb5621c + ceb789e）：
  空榜按 `EmptyReason` 三分类 —— `NoSeasonData` / `SeasonNotSynced` / `ReallyEmpty`；
  `strings.xml` 新增 `ladder_empty_no_season(_body)` 与 `ladder_empty_not_synced(_body)`，
  三种「空」各用各的文案，不再共用「本赛季暂无排名数据」。

### T11 · 网络不通时后台同步**静默失败**，用户全程无感（🔴 升级：本条是 2026-10-21 客诉的真根因）
- **实测案例（2026-10-20 23:50 ~ 2026-10-21，UID 282381192，1.0.1，OPPO Find X8 Ultra / ColorOS 16）**：
  症状 = 端外天梯一直「本赛季暂无排名数据」，刷新无效，重登+重装无效。
  玩家的「切换赛季」对话框**一条都没有** ⇒ 本地 `seasons` 表 0 行 ⇒ `_selectedSeason=null`
  ⇒ `if (key != null) fetch(key)` **一个请求都不发** ⇒ 服务端侧零请求、云端零记录、34 小时内从未换票成功。
  **最终定性（用户实测）**：挂**日本东京节点代理** + 首页下拉刷新 ⇒ 同步成功 ⇒ 玩家当即出现在排行榜上。
  ⇒ **根因 = 网络不通；放大器 = 客户端把失败静默吞掉**。
- **为什么必须改（这是我们的锅，不是玩家的）**：
  1. 同步在后台失败**没有任何提示**，用户看到的是「没数据」而不是「网络不通」；
  2. 玩家为修这个问题**重登 + 重装**（两件事都无效，还把本地库清空 ⇒ 反而更稳定地落在空榜状态）；
  3. 客户端不落日志文件（安卓侧只走 logcat），远程玩家给不了日志 ⇒ 我们只能靠「服务端有没有流量」反推，
     这次排查从 23:24 到 00:20 才定性。
- **加固内容（解冻后实施）**：
  1. **后台自动同步失败要可见**：首页/「我的」页给明确状态（网络不可达 / 凭据失效 / 服务端异常），不再静默；
  2. **手动下拉刷新要给出结果**：跑完必须回执「已同步 / 同步失败（原因）」，并给一个「重试」出口
     （玩家已验证「开代理 + 首页下拉刷新」是有效解法，但**必须让他知道这次有没有成功**）；
  3. **云通道连通性自检**：进天梯页/「我的」页时探一次，失败直接显示「云服务暂时不可达」；
  4. **空榜/失败时把诊断信息上报服务端**（是否有本地赛季、请求发没发、HTTP 状态、失败分类），
     这样下次远程客诉能**直接查**，不用再靠「服务端有没有流量」反推；
  5. **端外天梯页在本地无赛季时给明确提示**（见 T9），别再显示「本赛季暂无排名数据」；
  6. **关于页写明网络要求**（见 T12），给用户自助路径。
- **状态**：✅ **已完成（2026-10-22）** —— 6 项逐条落地情况：
  | # | 项 | 结果 |
  |---|---|---|
  | 1 | 后台自动同步失败要可见 | ✅ `CloudResultStore` 记失败时刻+原因分类，My 页常驻状态行显示「上次同步失败 · 相对时间」（`74ad47f` `ae71d96`） |
  | 2 | 手动下拉刷新要给回执 | ✅ 已具备：`HomeScreen` 态 5 `SyncFailedCard(kind, onRetry)`（原因+重试）；下拉已接 `syncNow()`（`ceb789e`） |
  | 3 | 云通道连通性自检 | ✅ **本次落地**：赛季状态探针失败语义修订（见下） |
  | 4 | 诊断信息上报服务端 | ⛔ **用户 2026-10-22 决定不做**（需改 `arco_usage_daily` 的 kind CHECK 或新建表 = 服务端 schema 变更） |
  | 5 | 天梯页无赛季时给明确提示 | ✅ 三分类空态（`cb5621c` `ceb789e`） |
  | 6 | 关于页写明网络要求 | ✅ T12（`01e1043`） |

  **第 3 项的关键修订**：`fetchLadderSeasonStatus` 原设计「任何失败返回 null、绝不抛」
  ⇒ 「云服务连不上」与「服务端没有这个赛季」**不可区分** ⇒ 故障再次伪装成空态（T2 的老毛病）。
  现改为：`null` 只表示「RPC 成功但没有行」；网络/HTTP/协议失败一律抛 `CloudException`（与 `fetchLadderRanking` 一致）。
  `LadderViewModel` 兜底路径据此分流 —— 探针失败 ⇒ `_error = true` 走既有 `ErrorBody`（「同步失败，请稍后重试」+ [重试]）；
  探针成功但无赛季 ⇒ `NoSeasonData`。🔴 **零新增用户可见文案**（复用已批准的 `sync_failed_retry` / `home_action_retry`）。
  单测同步改写：原「500 返回 null 且不抛」改为「500 必须抛 Transport」；非数组改抛 `ProtocolChanged`，`[]` 仍返回 null。

### T12 · 关于页「云端数据说明」新增网络要求小节（🔴 新增）
- **背景**：2026-10-21 客诉闭环的关键一步 —— 玩家自助是靠「开代理 + 首页下拉刷新」；
  这条知识**目前只存在于客服口头**，关于页没有 ⇒ 新玩家遇到同类问题只能来问。
- **要做什么**：在关于页 →「云端数据说明」分区（现有 `about_cloud_note_*` 那一组）末尾新增小节
  「网络要求」+ 正文，说明：① 云同步依赖米哈游官方接口与本应用云端；② 网络不通时后台同步会失败且不打断使用；
  ③ 症状（看不到新战绩 / 榜上没有你）→ 处置（确认网络可用，必要时开代理 → 首页下拉刷新同步一次）。
- **文案**：已起草在 **`ARCO-新增文案-待审批清单-2026-10-21.md`**（D1/D2，另有可选加强项 D3），
  **待用户逐条批准**；批准后逐字写入 `ARCO-文案审批记录-2026-10-21.md`（授权证据）。
- **实施约束**：客户端冻结期内不落 `strings.xml`（已于 2026-10-22 解冻，约束解除）。
- **状态**：✅ **已完成（2026-10-22，commit `01e1043`）**
  用户原话「文案批准，开始推进」⇒ D1/D2 逐字落地：
  `strings.xml` 新增 `about_cloud_note_network_title` / `about_cloud_note_network_body`；
  `AboutScreen` 在「云同步触发方式」小节**之后**渲染，版式与同区一致。
  授权证据：`ARCO-文案审批记录-2026-10-22.md`。
  ⏸ **D3（可选加强项）未采纳** —— 原文标注「要不要加你定」且我提示了副作用
  （会让普通用户以为这是设计缺陷）；按「文案必须逐字批准」纪律不擅自扩大范围，待用户单独裁决。

### T13 · 切号竞态：目标 uid 与「活跃账号」错配 ⇒ 云侧被判「未启用」而非「凭据失效」（🔴 新增）
- **机制**（2026-10-21 只读排查定位）：
  `CloudAccess.token(gameUid)` → `credentialSource(gameUid)` = `credentialSourceFromAuth(auth)`，
  它取的是 `auth.creatorCallCredential()` —— **活跃账号**（`currentRecord()`）的凭据；
  若 `credential.gameUid != gameUid` ⇒ 返回 **null** ⇒ 抛 `CloudException.Disabled`（文案「云同步未启用」）。
- **为什么会被触发**：切号是**异步**的 —— `AppGate.switchAccount` → `authManager.switchAccount` →
  `refreshAccounts()` → `probeCloudChannel()` → `launchSync(force=false)`。
  若同步在「活跃键已落盘、内存凭据尚未刷新」的窗口里启动，就会**拿旧账号的凭据去换新账号的票**。
  同类风险：`reportLadderScores(gameUid)` → `submitLadderScore(gameUid)` → `call(gameUid)` → 同一路径。
  （`setLadderVisibility` 已有「串味闸」：活跃 uid 不符就丢弃 —— **报分这条路径没有同款闸**。）
- **要做什么**：
  1. `credentialSourceFromAuth` 改为**按目标 uid 定向取凭据**（`auth.loadCredential` 遍历或按 accountKey 索引），
     不再依赖「当前活跃账号」；
  2. 或给 `reportLadderScores` 补上与 `setLadderVisibility` 同款的「串味闸」；
  3. `Disabled` 与「凭据无效」在 UI 上分开（现在 `Disabled` 也可能被读成「登录坏了」）。
- **验证**：切号瞬间连点天梯/刷新；断言报分用的凭据属于目标账号；A 切 B 后 A 的失败不落到 B 头上。
- **状态**：✅ **已完成（2026-10-22，commit `b8f662b`）**
  `AuthManager` 新增 `creatorCallCredentialFor(accountKey)`（**只新增 20 行、零删除**，不改既有方法体、
  不动 recordCache、不切活跃账号）；`credentialSourceFromAuth` 改为遍历 `savedAccountKeys()` 按目标
  gameUid 定向取凭据 ⇒ 切号竞态不再串号。
  🔴 关键前提（已核实）：`creatorCenterCookie(record)` **自包含** —— 入参即 record，派生缓存按
  `record.stokenCookie` 作键（换登录自动失效），不依赖活跃账号、不读 recordCache。
  ⏳ 真机验证待做（需点名设备）。

### T14 · 手动下拉刷新不立即上行：`UploadMerger.flushNow` 生产零调用（🔴 新增）
- **现状**：`UploadMerger.schedule` 是 **10 分钟 debounce**（`MERGE_UPLOAD_WINDOW_MS`），
  每次 schedule 都 `cancel` 重启 delay ⇒ **持续刷新 = 永远不传**。
  🔴 `flushNow` 在**生产代码里零调用方**（只出现在单测）⇒ 手动下拉刷新也只排窗口，不立即上行。
- **用户症状**：「反复刷新，但数据直至一段时间后的重试才成功」——「一段时间」= debounce 窗口到期。
- **要做什么**：手动刷新路径改走 `UploadMerger.flushNow`（立即执行并取消待执行窗口）；
  事件驱动路径保留 debounce 合并。
- **验证**：下拉刷新后 3 秒内 `arco_matches` 出现新行；连续刷新 5 次仍只发 1 次上行（不风暴）。
- **状态**：✅ **已完成（2026-10-22，commit 839d83e / 900f8d5 / ceb789e）**：
  `UploadMerger` 新增无参 `flushNow()`（取消合并窗口 + 立即执行已排队闭包）；
  `SyncOrchestrator.syncNow()` 在 sync 之后立即 flushNow；
  `AppGate.launchSync` 的 `force=true`（手动下拉刷新）改走 `syncNow()`，
  事件驱动（`force=false`）仍走 `sync()` 保留 10 分钟 debounce 合并 ⇒ 不产生上行风暴。
  ⏳ 真机验证待做（需点名设备）。

### T15 · `launchSync` 的 `Running` 闸静默丢弃重复刷新请求（🟠 新增）
- **现状**：`AppGate.launchSync` 首行 `if (_syncState.value is SyncUiState.Running) return` ⇒
  同步进行中时用户再点刷新，**请求被静默丢弃且无任何提示**。
- **要做什么**：改为排队合并（同一轮跑完后补跑一次）或给 UI「正在同步，请稍候」提示，不要静默 return。
- **状态**：✅ **已完成（2026-10-22，commit db50b78）**：
  `pendingSyncRequested` / `pendingSyncForce` / `pendingRestoreRequested` 合并挂起请求，
  `finally { drainPendingSync() }` 收尾补跑，且**先清标志再起新一轮** ⇒ 最多补跑一次、不可能自激循环；
  云端恢复优先于普通刷新（反向等于丢请求）。`is SyncUiState.Running) return` 已全部消除。

### T16 · `arco-auth` 的**失败防重放缓存**把一次上游抖动钉住 60 秒（🟠 新增 · 服务端可做）
- **现状**（线上 v5 源码核实）：`cacheSet(ck, { kind: "err", code })` —— **失败结果也进 60s 防重放缓存**。
  而 `ERR_VERIFY_FAILED` 这个码**同时覆盖**「网络错误 / 上游非 2xx / JSON 解析失败 / retcode≠0」四类。
  ⇒ 一次**上游网络抖动**（与凭据无关）会把该账号 60 秒内的所有重试**全部挡回同一个错误**。
- **实测影响**（2026-10-20 湖北 IP）：7 次 401 全部在 v5 部署前；
  v5 后超时改走 `mihoyo_upstream_timeout`（503）**且不写缓存** —— 方向已经对了，
  但「上游非 2xx / retcode≠0」这类仍会走 `ERR_VERIFY_FAILED` ⇒ **仍被缓存 60 秒**。
- **要做什么**：区分「上游明确拒绝」（retcode≠0 ⇒ 凭据/权限问题，**可以**缓存）
  与「上游不可达/异常」（网络错误 / 非 2xx / 解析失败 ⇒ **不缓存**，让下次重试真正打上游）。
- **验证**：造一次上游失败 → 立刻重试 → 断言第二次**真的又打了上游**（而不是 60 秒内直接返回缓存的错）。
- **状态**：✅ **已上线（线上 version 7）** —— `isCacheableFailure` 只缓存
  `mihoyo_credentials_rejected` / `game_uid_not_owned`，网络/超时/5xx/坏响应一律不缓存。
  2026-10-21 17:12 部署成功（ACTIVE），生产实测：假凭据触发上游超时 ⇒
  返回 **503 `mihoyo_upstream_timeout`（13.91s）** 且**未进缓存** ⇒ 瞬时故障可重试。

### T17 · `mihoyo_verify_failed` 四合一，掩盖了上游真实原因（🟠 新增 · 服务端可做）
- **现状**：同一个短码覆盖四种完全不同的事实：① 网络/DNS 失败 ② 上游非 2xx ③ 响应体解析失败
  ④ 上游 `retcode≠0`（凭据被拒）。客户端只能据此统一显示「云登录凭据无效（需重新扫码登录）」。
- **实测**（2026-10-20 湖北 IP，v5 部署前）：**7 次 401 全部耗时 5.3~6.4 秒**（200 只要 0.6~1.7 秒）
  ⇒ 这些「凭据失效」**绝大多数是上游超时**，不是凭据问题。
  7 个失败账号**全部在 1~6 分钟内成功换票**，无一持续失效 ⇒ 「登录凭据并非真正失效」成立。
- **要做什么**：细分短码，例如 `mihoyo_upstream_unreachable`（网络/非 2xx）/ `mihoyo_retcode_error`（retcode≠0），
  客户端按短码分流文案（配合 T3）。🔴 老短码 `mihoyo_verify_failed` **必须保留兼容**（已有客户端在解析）。
- **验证**：三类上游故障各造一次 → 断言返回不同短码；老客户端仍能正确处理。
- **状态**：✅ **已上线（线上 version 7）** —— 短码表：
  `mihoyo_credentials_rejected`=401 / `game_uid_not_owned`=403 / `mihoyo_upstream_timeout`=503 /
  `mihoyo_upstream_unavailable`=503 / `mihoyo_upstream_bad_payload`=503。
  2026-10-21 生产实测：假凭据 → **401 `mihoyo_credentials_rejected`**（新短码已生效）。
  🔴 **注意**：v6 弃用了 `mihoyo_verify_failed`（它已被上面 5 个短码取代）；
  客户端只按 **HTTP 状态码**分类（`ArcoAuthClient.fetchJwt`），不解析短码 ⇒ **老客户端不受影响**；
  但若将来要按短码分流（T3），需在客户端保留对 `mihoyo_verify_failed` 的兜底映射。

### T18 · `arco-auth` 的上游预算 22s **超过客户端 readTimeout 20s**，503 永远送不到客户端（🔴 新增 · 服务端可做）
- **现状**（线上 v5 源码核实）：`UPSTREAM_TIMEOUT_MS = 12_000` + `UPSTREAM_RETRY_TIMEOUT_MS = 10_000`
  ⇒ 上游最坏耗时 **22 秒**；而客户端 `CloudBaseHttp` 的 `readTimeout = 20s`（`callTimeout = 30s`）。
  ⇒ **服务端即使成功返回 503，客户端也已经先断开了** —— 拿到的只是 `Transport(null)`（「云请求失败」无 HTTP 码）。
- **实测印证**（2026-10-21）：`upstream timeout` 在 `function_logs` 里出现 **3 次**
  （UID 318557423，11:31/11:33/11:34），但 `function_edge_logs` 里**一条 503 记录都没有**，
  且该时段全库只有 200/401/400 ⇒ **请求在 Edge 网关层就被掐断，从未形成 HTTP 响应**。
- **要做什么**：把上游总预算压到 **< 20s**（v6 用 8s + 5s = **13s**，留足余量）。
  ⚠️ 客户端 `readTimeout` 是**客户端改动**（冻结期不能动），所以这是服务端单方面必须迁就的硬约束。
- **验证**：部署后造一次上游超时 → 断言 `function_edge_logs` 里**能看到 503 记录**（此前永远看不到）。
- **状态**：✅ **已上线并被生产实测证实**（v6: `8_000` + `5_000`）。
  2026-10-21 17:12 实测：上游超时场景返回 **503 `mihoyo_upstream_timeout`，耗时 13.91s**
  （= 8s + 5s + 开销），且**客户端能收到这个 503**
  （v5 的 22s 会超客户端 readTimeout 20s 而永远送不到）。

### T19 · 【已并入 T7】`arco_usage_daily` 的 `auth_fail` 行 `uid_hash` 为空（避免与 T7 重复）
- 与 **T7** 是同一件事，**本条作废**，实现与验证口径统一看 T7。

### T20 · 线上 `arco-auth` 的 `import_map_path` 被固化成 v5 的**临时绝对路径**（🔴 新增 · 部署必踩）
- **现状**（2026-10-21 部署 v6 时由 Supabase 报错暴露）：
  `import map path does not exist - /tmp/user_fn_auvlvmmvelfdovwbhlvv_..._5/source/file:///tmp/user_fn_auvlvmmvelfdovwbhlvv_..._5/source/deno.json`
  ⇒ 线上 v5 的 `import_map_path` 被写成了 **v5 那次部署的临时绝对路径**（`file:///tmp/...`），
  而 `/tmp/...` 是**一次性构建目录**，下次部署必然指向不存在的路径。
  ⇒ **不显式传 `import_map_path` 的任何部署都会失败**（且失败信息极具误导性：看着像路径拼接 bug）。
- **根因**：v5 部署时传了绝对路径的 `import_map_path`（或工具把它写成了绝对 URL）。
- **要做什么**：本次部署 v6 时**显式传 `import_map_path: 'deno.json'`（相对路径）**，
  并在 `files` 里**同时带上 `deno.json`**。验证：读回线上 `import_map_path` 必须是相对路径。
- **验证**：`mcp__supabase__get_edge_function` 回读，`import_map_path` 应为 `deno.json` 而非 `file:///tmp/...`。
- **状态**：✅ **已修复**（2026-10-21 17:12 部署后复核）：
  线上 `import_map_path` = `file:///tmp/.../user_fn_..._7/source/supabase/functions/arco-auth/deno.json`
  ⇒ **指向当次构建目录**（`_7/source`），不再指向 v5 的失效目录（`_5/source`）。
  🔴 仍是绝对路径（Supabase 每次部署都会重写为当次构建目录），但**不会再指向历史版本**
  ⇒ 部署时必须带 `deno.json` + 显式 `--import-map`（用 Supabase CLI 即可，见部署说明 §三）。

### T21 · `arco-auth` 的部署通道不稳（🟠 · 工具层问题，非工程问题）
- **现状**（2026-10-21）：MCP 工具 `mcp__supabase__deploy_edge_function` 的 `files` 数组参数**间歇性失效** ——
  同一 payload（`files: [{"name":"probe.ts","content":"export const x = 1;\n"}]`）**成功过 1 次**
  （返回的是 Supabase 服务端错误，说明参数确实过了宿主校验），之后连续 10+ 次恒报
  `/files: must be array`（宿主侧校验文案，与内容无关）。
  ⇒ 判定为**宿主代理对嵌套数组的序列化缺陷**，不是 payload 问题。
- **影响**：T16/T17/T18/T19/T20 五项修复全部卡在部署这一步（源码均已写好并离线验证通过）。
- **备用通道（已备好）**：
  1. **Supabase Management API**（需 Personal Access Token `sbp_`）：脚本 `D:/Agent/tmp/deploy_arco_auth.py`，
     PAT 只从环境变量 `SUPABASE_ACCESS_TOKEN` 读，不落盘/不入库/不打印；
  2. **GitHub Actions 部署**（需在仓库 secret 加 `SUPABASE_ACCESS_TOKEN`）——
     运维线 `main` 本就只放 workflow 与更新清单，**不涉及客户端闭源源码**。
- **状态**：✅ **已绕过**（2026-10-21 17:12）—— 最终用 **Supabase CLI** 部署成功：
  `npx --yes supabase@latest functions deploy arco-auth --project-ref <ref> --use-api \
       --import-map supabase/functions/arco-auth/deno.json --no-verify-jwt`
  （PAT 只从环境变量 `SUPABASE_ACCESS_TOKEN` 读；`--use-api` 免 Docker，秒级完成。）
  ⚠️ 后续部署**一律用 CLI**，不要再用 MCP 的 `deploy_edge_function`（files 数组参数不稳）。

### T3 · 关于页「检查更新」对非 200 一律显示「登录失效」
- **现状**：客户端把任何非 200 都当鉴权失败，导致超时/503 也显示「登录失效」，误导用户去扫码。
- **改法**：按 `error` 短码分流文案（`mihoyo_upstream_timeout` → 「服务暂时不可用，请重试」等）。
- **补充（2026-10-21）**：同款错误分类问题也存在于**云侧换票**（`ArcoAuthClient.fetchJwt`）：
  非 2xx 时只有 `status in 500..599` 或 `errorCode ∈ {server_config_missing, internal}` 才判「云请求失败」，
  **其余一切 4xx 一律判「云登录凭据无效」** ⇒ 上游超时若被 Edge Function 映射成 4xx，UI 就会说「凭据失效」。
  改法应同时覆盖这两处：4xx 按 `error` 短码分流，不要一律当凭据失效。
- **补充（2026-10-21 第二轮）**：实测发现**上游超时的请求根本没有进入 `function_edge_logs`**（全库零 503）
  ⇒ 客户端实际拿到的是**连接被重置 / 读取超时**，不是 HTTP 503 ⇒ 走 `Transport(null)`（文案「云请求失败」无 HTTP 码）。
  ⇒ 两条路径（503 vs 连接中断）文案不一致，客户端需统一为「上游暂时不可用，请稍后重试」。
- **状态**：✅ **已完成（2026-10-22，commit `7b854ab` + `e2ea9ba`）**
  · 云侧换票（`ArcoAuthClient`）：短码优先 —— `mihoyo_upstream_timeout` / `_unavailable` / `_bad_payload`
    即便状态码是 4xx 也判 `Transport`；`game_uid_not_owned` 与其余 4xx（含 `mihoyo_credentials_rejected`）
    仍判 `InvalidCredentials`；老短码 `mihoyo_verify_failed` 无新分支（兼容行为不变）。新增 5 个用例。
  · 检查更新：`UpdateResult` 拆出 `NetworkFailure` / `SignatureFailure` / `NoSource`，
    `UpdateUiState.Failed(reason: UpdateFailReason)`，对话框按原因给不同正文。
    ⚠️ 三条正文文案**仍是占位**，已写 `TODO(i18n)` 注释待统一落 `strings.xml`。

### T22 · 一次瞬时上行失败被永久钉在 UI 上：`UpToDate` 提前返回跳过了清失败代码（🔴 新增 · 2026-10-22 用户实测）
- **现象（用户原话）**：「切账号这行字就会出现」（My 页「参与端外天梯」下方显示
  「同步失败，请稍后重试（云请求失败）· N 分钟前」），且**不会自己消失**。
- **根因（已在真机 `2162f16c` 复现并定位到代码）**：
  1. `SyncOrchestrator.syncInternal` 的「无变化 ⇒ `return SyncOutcome.UpToDate`」**提前返回**，
     永远到不了 `runOnce`；
  2. 而「清陈旧失败」的代码（`cloudResult.message != MESSAGE_NOTHING_TO_UPLOAD || staleFailure`
     ⇒ `record(ok=true)`）在 `runOnce` 里，且还在 `UploadMerger` 的 **10 分钟合并窗口闭包内**；
  3. ⇒ 切号走 `launchSync(force=false)` ⇒ 探测无变化 ⇒ `UpToDate` ⇒ **清失败代码一次都没跑**；
  4. ⇒ 手动下拉刷新走 `syncNow()`（`force=true`）⇒ 绕过探测进 `runOnce` ⇒ `flushNow()` 立即跑闭包 ⇒ 才清掉。
     **这就是用户说的「刷新后才会正常」的机械解释。**
- **实测证据（2026-10-22 21:21，设备 2162f16c）**：
  `arco_cloud_result.xml` 里 `277195128#ok=false msg=云请求失败 at=20:55:00`，
  而切到该账号的同步日志只有 `launchSync → token 失效自愈 → 换票成功 → outcome=G`（1.57s），
  **没有任何 upload / restore 日志**，失败记录 `at` 时间戳始终不变 ⇒ 清失败代码从未执行。
- **要做什么**：在 `UpToDate` 提前返回**之前**也清一次陈旧失败，
  但**必须先证明云通道是通的**（复用切号时那次 `CloudAccess.probe`，JWT 命中缓存时零请求）；
  证不明就不清，**绝不把真故障抹成正常**。
- **状态**：✅ **已修复并在真机验证通过（2026-10-22 21:45，设备 `2162f16c`）**
  改法：`SyncOrchestrator` 新增 `clearStaleCloudFailureIfChannelOk(gameUid)`，
  在 `syncInternal` 的 `UpToDate` 提前返回**之前**调用。
  门控链：`cloudBackupEnabled` ⇒ 记录确实是失败（排除 `skipped_never`/`skipped_not_due`）
  ⇒ **`cloudChannelAvailable()` 探测通过**才 `record(ok=true)`；探测不过 ⇒ 保留，绝不抹真故障。
  **真机证据**：
  · 修复前 `arco_cloud_result.xml`：`277195128#ok=false msg=云请求失败 at=20:55:00`（钉了 50 分钟）；
  · 修复后（同账号、重启 App）：`277195128#ok=true`，`at` 更新为 21:45，`#msg` 条目消失；
  · logcat：`launchSync: force=false` →（无 upload/restore/probe-full 日志，确证走 UpToDate 分支）
    → `ArcoSync: 陈旧云失败已清除：通道可用` → `outcome`，**全程 3.8 秒**；
  · 截图：游玩页该账号数据完整展示，无错误态。
  验证：双端编译 EXIT=0；`desktopTest` 461 项 0 失败。

### T23 · 湖北 IP 事件（T5+T6）的两处同族残留修复（🔴 新增 · 2026-10-22 审计发现）
- **背景**：T22 修完后，用户要求核对「湖北 IP 报告的问题是否完整修复」。审计发现两条根因
  （T6 全局失败冷却串号 / T5 失败留痕永久钉住）**都已修好**，但各留一处同族残留：
- **残留 1（已修）**：`SettingsPreferences` 的 `cloudBackupEnabled` / `ladderVisible` 对
  「per-uid 键缺失」是**永久**回退到旧全局键 ⇒ 从旧版本升级后**新加**的账号会继承旧账号那两个开关的值。
  **修法**：新增一次性消费标记 `legacy_global_consumed`；`AppGate` 启动时对**全部已保存账号**调
  `claimLegacyGlobalForAll(uids)` 把值搬进各自自己的键并置位；两个 setter 也置位。
  置位后全球键永久退出兜底，但**不清除全局键本身**（回滚老版本仍要能读出用户原档位）。
  🔴 **必须覆盖全部账号**：第一版只搬活跃账号，真机 `strings` 发现非活跃账号（Oscuro）没有自己的
  `cloud_backup_enabled_<uid>` 键，标记一置位它的设置就从「继承全局值」掉到「默认值」= 新回归。
  已改为全账号迁移。判读：`backupEnabledFromLegacyInterval(null)` = true，与全局值一致 ⇒ 本机无可见变化。
- **残留 2（已修）**：`shouldAnnounceCloudFailure` 的语义是「atMs 不同就提示」，注释明写
  「换账号仍照常提示」⇒ 切号瞬间会闪一条「云端同步失败 · N 分钟前」（T22 之后记录 ~4s 被清，
  但 Snackbar 已经弹了）。**修法**：新增 `sessionStartedAtMs` 闸，**只提示本进程内新发生的失败**；
  历史失败交给卡片内常驻状态行承载。`CLOUD_SESSION_STARTED_AT_MS` 为进程级常量。
- **状态**：✅ **代码已完成**；双端编译 + 单测见提交记录。
  ⏳ 真机复验待做（连切 4 个号，确认既无状态行残留、也无 Snackbar 一闪）。

---

## 🟢 可选

### T8 · 【已作废】周报 B1 兜底：`creator/home_info` 现拉 + 另存 stoken
- **结论作废（2026-10-20 22:45）**：原计划让周报侧自己持有一份 stoken、复刻 `genAuthKey → ugc_token → home_info`
  链路来补昵称缺口。**用户否决**，理由充分：① 多一份登录凭据，安全面变大；② stoken 会过期，可用性差；
  ③ 桌面版登录态由 `AuthManager.ensureFreshToken` 自动续签、始终 usable，本来就能自己补。
- **替代方案（已落地）**：缺口交给桌面版自己填 —— 打开天梯榜页（`LadderViewModel.resolveMissingProfiles`）
  / 逐局记录翻到某天（`PeerRepository.fetchAndStore`）。**实测 26/28 → 28/28 自动补齐，周报侧零凭据。**
- **留档理由**：若将来又要「无人值守全自动」，不要重新走「存 stoken」这条老路；
  正确顺序是先看桌面版能不能自己补，再看要不要给桌面版加一个只读 dump 入口（那要动客户端，需解冻）。
- **状态**：作废（不再实现）

---

### T24 · 导入账号对应性闸：未登录的 uid 一律拒绝导入（🔴 新增 · 2026-10-23 专项排查）
- **发现**：专项排查「导入导出是否可靠」时确认 —— `BackupRepository.merge` 按 `gameUid` 主键
  IGNORE 合并，**完全不看当前登录账号**；而账号列表**只来自凭据**
  （`AppGate.refreshAccounts` 不再并入 `profiles.keys`）。
  ⇒ 导入一个本机未登录的账号数据，数据会落库但 **UI 没有任何入口**，
  用户看到「导入成功」却找不到那批数据，会以为导入丢了。
  确认对话框也只给「N 个账号 · M 局 · 时间范围」，不列 uid、不比对当前账号。
- **用户裁决（原话）**：「新增代码会增加维护成本，最简解法：未登录某账号而导入数据时，
  **拒绝导入**，用 snackbar 告知用户需要扫码登录该数据对应的 UID。你的三条修复建议都不需要做」。
- **实现**：`MyScreen.DataCard` 的 `importLauncher` 内，`inspect()` 成功后、弹确认框**之前**加闸：
  文件 uid 集合 − 已登录 uid 集合，差集非空 ⇒ `return@onSuccess` + Snackbar(Long)。
  新文案 `my_import_need_login`（见 `ARCO-文案审批记录-2026-10-23.md` F1）。
  🔴 不动 `BackupRepository`：隔离纪律由 `BackupIsolationTest` 静态守护，
  账号对应性属 UI 层关注点，只在 UI 层挡，账号概念不泄进 data 层。
  🔴 `loggedIn=false`（凭据解密失败）的账号**算已对应**：它仍在列表里、有「需重新登录」可见提示，
  重新扫码后数据即见；真正无入口的是「列表里完全没有」的账号。
- **状态**：✅ **代码已完成**；双端编译 EXIT=0 + `desktopTest` 462 项 0 失败。
  ⏳ 真机复验待做（造一个未登录 uid 的备份 → 导入 → 应被拒并提示 UID）。

---

### T4 · 客户端侧天梯分数与服务端一致性提示
- 段位页（本地现算）与天梯榜（云端已上传）之间存在「一个同步间隔」的差；
  可在天梯页标注「数据截至 X」，避免用户以为数据错了。
- **状态**：待做

### T7 · `arco-auth` 失败统计缺 `uid_hash`，无法按账号归因（🟠 · 服务端可做）
- **现状**：`bumpUsage("auth_fail", "", version, platform)` 传空串，`arco_usage_daily` 里所有
  `auth_fail` 行的 `uid_hash` 都是 `''` ⇒ 只知道「今天失败了 20 次」，不知道是**哪个账号**在失败。
  本次多账号事故排查就是因为这一条卡住：无法证明「B 账号是否真的失败」。
- **改法**（v6 已写好，待部署）：
  1. 失败分支改为 `bumpUsage('auth_fail', uidHash, ...)`，uid_hash 用线上 `ARCO_USAGE_SALT` 算；
  2. 失败日志**同时打两个掩码**：`uid=<sha256前8>` 与 `hash=<HMAC前16>`
     ⇒ 建立两者映射后，本地可用 sha256 反查到账号、再用该账号换算 HMAC 对上 usage 行；
  3. （可选）把盐配到本机环境变量，让本地直接可算 HMAC
     （注：本机 `ARCO_CLOUD_SALT` 与线上 `ARCO_USAGE_SALT` **不是同一个**，实测全量反查命中 0）。
- **验证**：造一次失败 → `arco_usage_daily` 出现该账号的 `auth_fail` 行（uid_hash 非空）。
- **状态**：✅ **已上线（线上 version 7）** —— 失败分支传真实 uid_hash + 日志双掩码。
  🔴 仍需注意：本机 `ARCO_CLOUD_SALT` 与线上 `ARCO_USAGE_SALT` **不是同一个**（全量反查命中 0）⇒
  本地要用 `uid=sha256前8` → `hash=HMAC前16` 的映射来反查，**不能直接用本机盐算 HMAC**。
  📌 2026-10-21 另开过一条 T19 记同一件事，**已并入本条**，T19 作废。

---

## 已完成

| 日期 | 事项 | 结果 |
|---|---|---|
| 2026-10-20 | `ensureRanksComputed` 早退导致旧键段位行永不清除 | 源码已修（`rows.any { it.seasonKey.contains('-') }` 时强制重算），随下一版发布 |
| 2026-10-20 | `arco_seasons` 只收短键 ⇒ 1.0.0 客户端上传旧键 400 ⇒ 切号「登录失效」 | 服务端已修：放宽约束 + 守卫内归一化 |
| 2026-10-20 | `arco-auth` 上游 5s 超时被当验证失败（401） | 已部署 v5：12s + 超时重试一次 + 区分 503 |
| 2026-10-20 | 天梯 RPC 缺账号映射 ⇒ 403「云请求失败」 | 已修：从 JWT sub 自愈补 `arco_accounts` |
| 2026-10-20 | 已结束赛季分数可被低分覆盖 | 已修：`v_ended` 时取 `greatest` |
| 2026-10-20 | 钳位上限用「已上传场次」导致真实分被压 | 已修：改用「赛季天数 × 60」与已上传场次取大 |
| 2026-10-20 | 切赛季不回顶 | 已修：`selectSeason` 清空 rows（旧数据是重锚定的前提） |
| 2026-10-20 | 上榜开关回读竞态（Windows 复测） | 已修：读前快照 + 网络回来后比对，变了就放弃覆盖 |
| 2026-10-21 | `arco-auth` 上游预算 22s ＞ 客户端 readTimeout 20s ⇒ 503 送不到客户端 | **已上线 v6/v7（线上 version 7）**：预算 13s（8+5）；实测 503 `mihoyo_upstream_timeout` 13.91s 且客户端收到 |
| 2026-10-21 | 上游网络/超时被归为「凭据失效」⇒ 误导用户重扫码 | **已上线 v6/v7**：错误码按「谁能修」分层，上游故障→503，只有上游真拒绝才 401 |
| 2026-10-21 | 一次上游抖动把该账号 60 秒内所有重试挡回同一个错 | **已上线 v6/v7**：只缓存确定性拒绝，瞬时故障不缓存 |
| 2026-10-21 | `auth_fail` 统计 `uid_hash` 为空 ⇒ 无法按账号归因 | **已上线 v6/v7**：失败带真实 uid_hash + 日志双掩码（`uid=sha256前8` / `hash=HMAC前16`） |
| 2026-10-21 | 线上 `import_map_path` 指向失效的 v5 构建目录 ⇒ 后续部署必失败 | **已修复**：重新部署后指向当次构建目录；部署须显式给 `--import-map` |
