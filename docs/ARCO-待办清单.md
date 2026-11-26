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

## 🧭 裁决（2026-11-16，用户明示，此后不再讨论）

1. **放弃①类与③类网络用户**：
   - ①类 = `supabase` 整域不可达（net-check B=1 / C=0 / S=0）；
   - ③类 = 服务域被单独阻断（B=1 / C=1 / S=0，含 DNS 污染与 SNI/IP 层阻断）。
   - 处置：**不修、不追、不加机制、不再作为待办**。客户端保留如实文案（检查网络/换网络重试），不做代理、
     不做新域名、不做 CF Worker。②类（B=1/C=1/S=1，服务端上游超时）已由换票下放+三元组绑定治愈，不属本条。
2. **Windows 版终止**：**1.0.5 是最后一个 Windows 版本**。此后不再构建、不再发布、不再验收、不再维护
   Windows 包；`desktop` 源码与版本常量仅保留以维持测试与桌面调试试用，不构成交付承诺。
   打包/发布文档（`ARCO-发版与分发标准流程.md`、`ARCO-版本与发布.md`）同步收敛为 Android 单一平台。
3. **其余遗留项一律关闭**：T30 备份 v2（仅留 Bituin 评估结论）、T31 尾巴（B3b 日闸 / B4a / B5 / F5-UI）、
   T32 复跑、T33-P2、T4、T7 观察等，全部标记「不值得关注」，不排期；
   只有出现**生产实证**（真实数据损坏/真实客诉）才允许单独立项。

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

### T25 · `matches.syncedAt` 单位混用（毫秒 vs 秒）已有害串号自愈判据（🔴 新增 · 2026-10-29 静态审查发现）
- **现状**：同一列 `matches.syncedAt` 有三个写入方、两种口径：
  `SyncOrchestrator` 本人行 = `startedMs`（毫秒）、`CloudDataMapper.matches` 云恢复行 = `nowMs`（毫秒）、
  `PeerRepository.fetchAndStore` 的 peer 占位行 = `nowSec`（**秒**，见该处注释）。
  消费者 `ReplicaMatchRepairPolicy.isReplicaCopy` 用 `minOf { syncedAt }` 判「谁先落库」，
  由 `SyncOrchestrator.repairReplicaMatches` 以 `listMatchesForGame(uid)` 的**全集**喂入。
- **可达路径**：某 uid 先以 peer 身份落了秒口径占位行、之后才进账号池（或 `bind` 时池不完整）
  ⇒ 同一 `gameUid` 混出两种单位 ⇒ `self.min(ms) > other.min(sec)` **恒成立**，时序判据失效。
- **影响**：命中「整账号副本」分支时 `deleteMatches(gameUid)` **整账号删除**；
  云端只有 300 行 / 31 天窗口，删掉的历史战绩拉不回来（数据丢失不可逆）。
- **本轮已做**：仅更正 `PeerRepository` 处那段把口径写成「全库同秒」的误导性注释，
  并立红线「要玩家最新数据时刻一律用 `playAt`」（玩家信息对话框「最近战绩」即按此取数）。
- **待做（行为修复，需单独授权）**：
  1. 三个写入方统一到**毫秒**（或全库统一秒，二选一并写进 `ArcoConstants` 注释作为唯一口径声明）；
  2. 一次性数据迁移：把 `syncedAt < 100_000_000_000L` 的历史行 ×1000（Room 版本号 + migration，
     与 `exportSchema` 一起走）；
  3. `isReplicaCopy` 加防御：两侧单位不同框时（min 差 > 1e11 量级）直接判 false，宁漏修不误删。
     🔴 这道防御**必须永久保留**，不能因为做过一次迁移就撤：`BackupModels.AccountBackup.matches`
     是 `List<MatchEntity>` **逐字段原样**序列化/还原的，导入一份迁移前导出的旧备份
     会把秒口径行**原封不动带回库里**，一次性迁移挡不住这条路；
  4. 补一个混口径不变量单测（`ReplicaMatchRepairPolicyTest`）：self 毫秒行 vs other 秒行 ⇒ 不判副本。
- **验证**：造一个「同一 uid 同时有秒口径占位行与毫秒口径真实行」的库 → 触发一轮同步 →
  日志不出现「串号副本自愈：… 已清除」，行数不减。
- **状态**：✅ **已完成（2026-11-16，DB v7→v8）**：
  1. **口径统一**：`PeerRepository.publicRowToMatchEntity` 的 `syncedAt` 由秒改毫秒；
     `SyncOrchestrator`（startedMs）/ `CloudDataMapper`（nowMs）本就是毫秒 ⇒ 三个写入方同口径。
     唯一口径声明落在 `ArcoConstants.EPOCH_SECONDS_CEILING` 注释（秒 < 1e11 ≤ 毫秒）。
  2. **存量迁移**：`ArcoDatabase` version 7→8，`UPDATE matches SET syncedAt = syncedAt * 1000
     WHERE syncedAt > 0 AND syncedAt < 1e11`（0 不放大；不重建表/不动索引，schema 与 v7 逐字一致）。
  3. **永久防御**：`ReplicaMatchRepairPolicy.isReplicaCopy` 先判两侧口径，一边秒一边毫秒 ⇒ 直接 false
     （宁漏修不误删）；导入迁移前旧备份（BackupModels 逐字段原样还原）不会重新引入误删。
  4. **测试**：`ReplicaMatchRepairPolicyTest` 新增「混口径不可比 / 同毫秒方向判据」两条；
     `PeerRepositoryTest` 改钉毫秒；`ArcoDatabaseDesktopTest` 新增真实迁移用例（秒×1000 / 毫秒不动 / 0 不动）。
     `:shared:desktopTest` 目标类全绿。真机验证待随下一次装机冒烟（迁移只影响本地时间戳，不改展示）。

### T29 · 🔴 新赛季必须**运维手工种子**（2026-10-31 B2 加固引入的新前提）
- **现状**：`arco_seasons` 的客户端写入已被 `arco_seasons_client_skip` BEFORE INSERT 触发器静默丢弃，
  UPDATE/DELETE 与 anon INSERT 已 REVOKE ⇒ **只有 `service_role` 能写赛季**。客户端仍在读（`downloadCloudData` 的 seasons 分支）。
- **影响（两种形状，按生产函数体 `arco_submit_ladder_score` 实测语义，2026-10-31 静态审查复核）**：
  - **漏种**（新 7.2）：天梯上报被 `RAISE 'ladder: unknown season 7.2'` **拒** ⇒ 用户本地段位照常，但**上不了榜**，
    榜单页走 `seasonFound=false` 空态；客户端只留一条 `ArcoLog.w`，UI 看不出来。
  - **种了但窗口错**（`whole_start/whole_end` 没盖住真实对局时刻）：钳位统计的赛季内云端局数恒 0 ⇒
    `v_hi = v_base` ⇒ 云端分**静默钉死在 base**，补报纠正不了、也没有任何报错。🔴 **这条比漏种更危险**，
    种子时必须连窗口一起核。
  两者都是加固换来的必要代价，不是 bug。
- **改法（建议）**：发新赛季时把既有的 `arco_admin_upsert_season` 运维动作写进《发版与分发标准流程》的赛季检查表，
  并在 7.2 开赛前一次性种子；顺手补一条只读巡检 SQL（`SELECT count(*) FROM arco_seasons WHERE whole_end > now`）。
- **验证**：种子后 `arco_ladder_season_status('7.2')` 返回 `season_found=true`；不种子时确认客户端只是不上榜、不崩。
- **🟢 大白话**：加固之后，「新赛季从几点打到几点」这件事**只有你能在云端数据库里改**，玩家 App 说什么都写不进去了。
  所以每次游戏更新赛季，你必须**先手动往云端记一行**，不然：忘了记 ⇒ 玩家段位照算、但榜上没有他；
  记了但时间段写错（比如写成下周才开始）⇒ 更糟，他的云端分数会**一声不响地钉在起点**，界面不报错、日志不报错，
  你只会收到一句「排行榜分数不对」。所以种子的时候**时间段必须一起核**。
- **状态**：✅ **已闭环（2026-11-16 实测核对）**：7.2「覆音赛季」**已在云端正确种子且在赛期内**——
  匿名调 `arco_ladder_season_status('7.2')` 返回 `season_found=true / season_is_ongoing=true /
  visible_players=21 / current_season_key=7.2`；`arco_ladder_ranking('7.2')` 头名 5700 分
  （`updated_at=2026-11-15`），说明窗口正确接收 7.2 对局、钳位在正常放分（若窗口错，分数会被钉在 base 附近）。
  故不存在「漏种」与「窗口错」两种形态。
  - 遗留为**纯运维纪律**（不再作为代码待办）：每次官方开新赛季，发布检查表执行
    `arco_admin_upsert_season` 并核对 `whole_start/whole_end` 覆盖真实对局时刻；
    巡检 SQL：`SELECT count(*) FROM arco_seasons WHERE whole_end > now();`
  - 已写入《发版与分发标准流程》§10 检查清单。

### T30 · F2 备份格式 v2：用户口令 + 随机盐 + AAD + 导入摘要/上限（外部逆向报告的主结论）
- **现状**：v1 是 `ARCOBK01` + 固定盐 + **硬编码口令** + PBKDF2 100k + **无 AAD**；`validateBackupPayload` 只判结构，不判来源 ⇒ 已被外部 PoC 造出可被接受的 `forged.bin`。
- **影响**：伪造备份 → 骗本人导入 → 假对局进**他自己的云账号** → 经公开视图扩散给所有人（B1 关掉跨 uid 直写后，这是剩下的主入口）。
- **改法**：见 `docs/ARCO-逆向评估与前后端加固方案-2026-10-31.md` §8-F2 表格（v2 写、v1 仍可读；标准库 PBKDF2-SHA256 60 万轮，不引 Argon2）。
  导入侧三件：摘要确认（uid/局数/时间跨度）、数量上限（≤20 账号、≤5000 局）、**导入后不自动上传需显式确认**。
- **验证**（负向）：A 用错口令导 v2 ⇒ 失败；A 导无 AAD 匹配的构造文件 ⇒ 失败；v1 老文件仍可导。
- **状态**：🟡 **导入侧三件已落（2026-10-31 第二批）**：摘要确认点名 uid/局数/时间跨度、数量上限
  （≤20 账号 / ≤5000 局，`validateBackupPayload`）、确认框明示「下次同步会把这批数据上传到该账号云端」。
  **备份格式 v2 未做**：它要改加解密格式 + 用户口令交互 + 一条新的用户可见文案链，还要先定
  **密钥从哪来**（用户自填口令 vs 每账号一把云端绑定的 `backup_key`）——两个口径的取舍与建议已写进方案 §8-F2，
  需要单独一轮（含真机导入验证）。v1 仍可读、仍只写 v1。
- **Bituin 容器复用评估（2026-11-16，只读调研）**：
  - Bituin 的 `BTNBK01` 容器 = 64B 明文头（magic/版本/flags/16B 随机 salt/KDF 参数/算法 ID/时间/
    `headerMAC`）+ 字典段 + 分块 AES-256-GCM（nonce 由 salt+块序号派生、末块标记）+ 明文 footer 目录 +
    footer MAC；导入走单写事务、异常整体回滚（`BackupRepository.kt`）。
  - 加密原语**自包含且可直接搬**：`BtnbkCrypto` 内含**手写 PBKDF2-HMAC-SHA256**（Android API 26 才有平台实现，
    本工程 minSdk=24 同样需要）、AES-GCM 封装、header/block 三把子密钥派生（`BtnbkCrypto.kt:45-160`）。
  - **容器本身不建议整体复用**：它是列式 IR + LevelSpec/关卡字典的结构（`BackupIr.kt` / `BtnbkBlockCodec.kt`），
    与 Arco 的 `BackupModels`（账号/对局的 JSON 语义）不同构；强行映射的改造量 > 自建轻量信封。
  - **结论**：T30-v2 若启动，复用 **PBKDF2 手写实现 + 随机容器盐 + header MAC + AES-GCM(带 AAD)**
    四件原语，容器仍用 Arco 自己的「版本化 JSON 信封」；不搬 Bituin 的列式容器。
    Bituin 另有一份 `ArcobkMigration`（ARCOBK01 → BTNBK01）可反向参考 v1 兼容读法。
  - **处置**：按 2026-11-16 裁决，本项**不排期**（属「其余遗留项」）；评估结论留档即可。

### T31 · 加固后移：B3b 成本闸 / B4a 公开面窗口 RPC / B5 速率闸 / B6 导入闸改当前登录账号 / F4 日志脱敏 / F5 更新白名单
- **现状**：方案 §7/§8 的 P1/P2 尾巴，10-31 那轮只落了 B7/B1/B1.5/B3a/B2/B4b + F1/F3。
- **影响**：自涨分仍可能（只是从「一个请求」变成「每天 ≤ 上限、可被异常查询列出」）；公开面仍可整表分页拖；T24 导入闸在多账号机器上等于没闸。
- **改法**：逐条见方案原文，编号不变。
- **验证**：每条自带负向测试要求。
- **状态**：🟡 **2026-10-31 第二批落了四条半**：
  - **B3b 行级时间闸** ✅ 生产已上线（`arco_matches_insert_own` 的 WITH CHECK 追加 `play_at ≤ now+86400`，
    只拦未来不拦历史；上线前只读核实全表 8,106 行、未来行 0 条）+ 客户端上行前同口径滤一行
    （`partitionUploadableMatches`，被滤的行**不写本地状态**、24h 后自然补传，避免一条未来行把整账号钉死）。
  - **B3b 每日 2,000 行硬闸** ⏸ **未做，且不是遗漏**：日窗口计数必须有**服务端落笔时间**，
    表上的 `arco_added_at` 虽有 `DEFAULT now()` 但客户端可在 JSON 里显式覆写 ⇒ 回填日期即可绕过。
    要钉死需 BEFORE INSERT 逐行触发器 + `(cloud_uid, arco_added_at)` 索引 + 新语句级触发器，
    且 `arco_guard_stmt` 被 3 张表共用（加参数要同时重建三个触发器）——**全落在每条上行必经的写热路径上**，
    而本轮不允许真机冒烟。加上日硬闸只把「一个账号能灌多久」变长、**不改天花板**（总量已由
    `arco_guard_stmt` 的 50,000 行/账号 与 `p_score ≤ 1,000,000` 钳住），故留到有 staging 或允许冒烟的窗口。
    现成 SQL（含触发器/索引/函数体）已写在 `.agent_work/hardening-2026-10-31-b3b.sql` 末尾，批了就能执行。
  - **B6 导入闸** ✅ 改判「只认**当前登录**账号」，且同文件其余账号条目**剔除而非整文件拒绝**
    （`selectImportAccounts`）——整文件拒绝会让多账号机器上一次都导不回自产备份，与 2026-10-25 审计 C1 同形。
  - **F4 日志脱敏** ✅ 点名项 `LadderViewModel` 已掩码，另收 3 处（`SyncOrchestrator` 发布方 uid、
    `CloudToken.toString` 的 sub、以及对应负向断言单测）。
  - **F5 更新链路两条闸** ✅ 接线完成（`UpdateUrlPolicy` + `UpdateChecker.buildAvailable()` 唯一出口收口），
    发版口径同步写进《发版与分发标准流程》§5.5：**每平台至少留一条白名单 host 直链**。
    ⏸ 遗留：`UpdateUiState.Available.untrusted` 到 UI 的那一根线（AppGate/UpdateDialogs 只出纯文本弹窗）未接，
    另需一条 `update_untrusted_body` 文案审批；`force=true + untrusted` 要特判。
  - **B7.2（本轮审计新发现，已一并上线）** ✅ `arco_recompute_season_score(text,text)` 是 owner=postgres 的
    SECURITY DEFINER ⇒ **绕过 `arco_ladder_scores` 的 RLS 读任意 uid 的榜分与最后对局时刻，含 `visible=0` 的行**，
    等于从 RPC 侧绕开了 B4b 刚关掉的「隐藏我」读路径；客户端 RPC 白名单里没有它，EXECUTE 却还发给 anon/authenticated。
    已 REVOKE anon/authenticated、只留 service_role/postgres（实测：authenticated ⇒ `42501 permission denied`，
    service_role ⇒ 正常返回）。同批把 B7 点名的触发器函数 `arco_level_stats_retention()` 的 authenticated EXECUTE 也收回。
- 🔴 **2026-11-16 裁决：关闭，不排期。** 依据见文首「裁决」第 3 条：本单全部尾巴（B3b 日闸 / B4a / B5 /
  F5-UI）属「不值得关注」，仅在出现生产实证时重新立项。历史理由与已备 SQL 保留原文供追溯。

  1. **F5 的 UI 那根线**：`UpdateUiState.Available.untrusted` → 对话框文案（要动 3 个 UI 文件 + `update_untrusted_body` 审批），
     以及 `force=true + untrusted` 的特判（现状会回落硬编码 releases 页，不至于只剩一个按钮）。
  2. **B3b 每日 2,000 行硬闸**：SQL 已备在 `.agent_work/hardening-2026-10-31-b3b.sql` 末尾，等允许真机冒烟的窗口。
  3. **B4a 公开面时间窗 RPC**：先定产品口径（「同玩可见」是既有裁决，改读路径要确认不伤它）。
  4. **B5 速率闸**：需部署 Edge Function，本轮不碰部署。
  5. **审查 LOW 项**：`maskUid` 对 6 位 uid 只掩 2 位、白名单只比 host 不比路径、`androidTest` 里第二份 mask 实现
     —— 前两条是有意的取舍，第三条属测试代码重复，都不值得单独一轮。

  ⇒ **上列 1–5 全部关闭，不排期**；本节不再产生待办。

### T32 · B3a 上线后**一周异常复核**（钳位收紧的观测窗口）
- **状态**：✅ **已关闭（2026-11-16）**。观测窗口内出现过的唯一异常（UID183 云端分 1560 = 钳位上界）已于
  v9.2 客户端修好（补报前先 `flushNow` 把登录态落盘），7.2 榜已恢复；按裁决不再单设复核待办。
- **现状**：分数上限已从 `base ± 80×greatest(局数, 天数×60)` 收紧为 `base ± 80×赛季内云端局数`（2026-10-31 生产生效）。
- **影响**：若某账号云端战绩严重滞后（上行一直失败/被节流），其**云端榜分数会被钳低**，而段位页是本地现算 ⇒ 两处不一致。
  纠正机制只有一条：`SyncOrchestrator` 在战绩落云成功后补报一次（2026-10-24 Task 1-B）。
- **改法**：一周内跑方案 §7-B3b 里那条只读异常查询，重点看 `score` 与 `80×n` 的贴边比例、以及 `updated_at` 落后 `max(play_at)` 超过一天的账号。
- **验证**：无异常 ⇒ 关单；有异常 ⇒ 判是「补报链断了」还是「有人在灌行」。
- **🟢 大白话**：10-31 那天云端把「分数最多能涨多少」的上限收紧成**只认已经传到云端的局数**（一局 80 分）。
  好处是刷分不再能一个请求涨十几万；代价是——如果谁的战绩**因为网络/登录问题一直没传上去**，
  云端给他的分就会被**钳在偏低的位置**，于是出现「他自己手机上段位是对的，排行榜里却偏低」。
  正常机制会自动纠正（战绩落云后再补报一次），所以要盯一周确认没人的纠正链断了。
  同时这条查询也能列出**反常的高分账号**（分数涨幅明显超过局数该给的量）——那才是真的在作弊。
  一句话：**这一周是来看「收紧有没有误伤好人」和「有没有抓到坏人」的，不改代码，只跑一条只读 SQL。**
- **状态**：✅ **关单（2026-10-31 用户裁决）**：黑户（含 Supabase 被墙用户）与「关闭云同步」设计等价，不做任何区分处置；
  「小 RPC 过/大上传败 ⇒ 榜上冻结分」的部分可达形态已记档（总报告 v3 §2.3），不观察、不处置、不加机制；
  服务端无日志面（Management API 404），任何巡检都无法转化为行动。原基线记录：**首轮基线已跑（2026-10-31，提前于窗口）**，详见回执 §15。结论：**无人贴上/下界、无人被钳到 0**；
  7.1 窗口（whole 至 2026-11-03T22:00Z）覆盖今天 ⇒ 不存在「窗口写错致 `v_n` 恒 0」；
  滞后 >1 天的 **11 个账号**（最坏 16.3 天）与「零云端行却有榜分」的 **1 个账号**（uid `343564514`，780 分，
  全表 0 行 ⇒ 从未上报过，非窗口问题）已逐一定向查证。
  ⏳ **待办：11-07 用同一条只读查询复跑对比**——滞后账号数收敛 ⇒ 补报链在工作；不收敛 ⇒ 是上不了云的问题（转 T11），
  零云端行账号若仍在则由运维重算/清行，**不放宽钳位**。

---

### T33 · 登录SDK P1（Android 中枢）已落地；P2 Windows 冻结中
- **现状**：2026-10-31 落地 P1 全量（协议/核心/接线/授权页/管理卡/独立消费方 probe），desktopTest 710/0/0（新增 60 项安全性质测试），真机冒烟 10/10 全过（详见总报告 §6），双包已交付。
- **影响**：同签名自家产品可经 `content://com.gimw.arco.broker` 静默取票（四元组/云 JWT/只读身份），根凭据（stoken）永不出中枢；掉登录的修复面收敛为一处。
- **改法（P2，冻结中）**：本地回环 TCP broker + 端口文件 + 指纹清单验签 + 授权 overlay + 文件中转降级；入口 `desktopMain/…/sdk/BrokerAdmin.desktop.kt`（当前返回 null=冻结的代码事实）。
- **验证**：P1 的 58 项单测 + 真机双态交叉冒烟（未登录 probe ↔ 已登录中枢）；P2 需真机 + 独立桌面消费方联调。
- **🟢 大白话**：以前每个自家产品都要自己扫码登录，账号容易被官方风控盯上；现在只有 Arco 扫一次码，别的产品找它"借票"——票是短期的、可撤销的，而且拿不到真正的钥匙。Android 这条路已经修通；Windows 那条路按用户裁决**冻结**，解冻需要明确批准。
- **状态**：🟢 P1 完成（待用户验收报告与安卓包）；P2 ⏸ 冻结；scope=creator 留 P3；文案 15 条待审批。

---

### T34 · peer 信息对话框定向自愈（🔴 2026-11-14 落地，用户批准「完善 peer 信息查询」）

- **背景**：客诉「看其他玩家主页，最近战绩显示三天前或更久（对方昨天同步了昨天的战绩）」。根因评估报告
  （`ARCO-端外天梯限流机制评估-2026-11-14.md`）定位三成分：①我端 24h 全史 TTL + 对话框零网络（可修）；
  ②对方 10min 上行 debounce（结构性上界）；③对方未落云（被墙/关备份/失败，唯一不可修项）。
- **落地内容**（全部为客户端改动，服务端零改动）：
  1. `CloudGateway.fetchPeerGames(gameUid, peerUid, fromSec?, limit)` —— 单 uid 定向拉公开行
     （`game_uid=eq.` 服务端下推；有水位=增量升序，无水位=最新 200 局降序；单请求不翻页）。
  2. `PeerRepository.fetchPeerGames` —— 复用合理性闸/落库/补源管道（池内排除上移到协调器入口）。
  3. `PeerDataCoordinator.ensurePeerFresh(peerUid, seasonKey?)` —— 10min/peer 节流（键**全局不分账号**，
     值=`MERGE_UPLOAD_WINDOW_MS` 与对方上行节奏对齐）+ 单飞 + 成功才推进 + 总闸（备份∧probe）；
     同时点查当前赛季榜分（`fetchLadderRanking(limit=1, includeUid=peer)`，服务端 include 分支显式
     `visible=1` ⇒ 不泄露隐藏行——`.agent_work/ladder-v4-season-key-compat.sql` 核实）。
  4. 记录页对话框分数改「当前赛季 fresh → 缓存回退」三态链（Fresh(null)=不在榜/已隐藏 ⇒ 分数行隐藏）；
     天梯页对话框分数保持被点行值（浏览赛季语义）；最近战绩两页都走 Room Flow 实时回流。
  5. 「对话框零网络」纪律修订：对话框组件仍纯 UI，网络由 VM 经协调器发起。
- **验证**：desktopTest 815/815 全绿（新增 gateway 查询构造 4 + 仓库管道 5 + 协调器 8 条）；真机高压回归
  （高频开窗/切号/事件冷却/未见者首拉/节流计数/crash 空）另录于冒烟记录。
- **遗留**：无（用户裁决：最终版不留尾巴）。既有独立项（T31-B4a 公开面时间窗 RPC、T25 syncedAt 单位）不在本单范围。
- **状态**：✅ 已完成（2026-11-14，versionCode 61）。

---

### T35 · 云通道可用性加固：换票下放 + 三元组绑定 + 失败可见化（🔴 2026-11-15 落地，1.0.5/vc62 试行）

- **背景**：三份 net-check 诊断 + 服务端取证（`ARCO-云通道可用性取证与加固-2026-11-15.md`）定性三层故障：
  ①主根因=arco-auth→米哈游上游晚高峰超时（四窗口 0×401，全部 auth_fail=upstream_timeout，波及面>客诉 5 人）；
  ②真·网络阻断（净检 C=0/S=0 类，服务端零记录）；③凭据类（近期 0 次）。用户四条指令裁决：
  换票下放客户端 + 后端读前端遥测 + 错误如实可见化 + ②类按客户端修复；新增 CF 等域名=下策冻结。
- **落地**：服务端 v9.1（三元组绑定表/遥测表+RPC/usage 带 code/build 闸代码就位未开）；客户端 1.0.5/vc62
  （MihoyoPreflight 预检下放、GameLoginDead/UpdateRequired 异常、Transport 文案分化、短冷却 15s+自动重试、
  ArcoDns DoH、CloudTelemetry/CloudDiagnostics、build 上报、Ladder 错误态动作文案、关于页云端诊断+私密 DNS 指引）。
- **验证**：单测全绿（新增预检门槛/冷却分级/自动重试/build/update_required/诊断环）；真机 `2162f16c`：
  双 mint（首验+**binding 零上游**）、拉榜、断网错误新文案、恢复、关于页诊断区、crash=0；
  **部署后 25 分钟 8 个真实用户自动落绑定**（①类修复对 1.0.4 即时生效）。
- **遗留**：
  1. 🟡 **盐已切版本（2026-11-15 用户批准「自行寻找后恢复」）**：原盐 S0 经全量考古确认不可恢复——
     终局扫描覆盖 git 全部历史对象、工作区、shell 历史、用户级目录共 **965,832 文件 / 158,567 候选，
     零锚点命中**（旧版 APK/函数 bundle 均走 env 不嵌盐）。已生成新盐并经 **写入→运行时连续验证闭环**
     恢复（uid 999999909 连续 2 次一致），新盐登记于 Windows 用户环境变量 `ARCO_USAGE_SALT`
     （不入 git/日志）。新盐时代自 2026-11-15 起；旧窗口归因依赖
     `.agent_work/ops/arco_salt_v1_uid_hash_mapping_snapshot.md`；日级 DAU/版本分布不受影响。
  2. 🔴 **build 闸已开（ARCO_MIN_BUILD=62，2026-11-15 用户批准「开闸」）**：三路验证过
     （无 build/61 → 503 `update_required`；62 → 过闸）+ 设备端到端（`verify ok (binding) build=62`）
     + 生产日志已现旧版 503。🔴 **时间窗口依赖用户**：GitHub 更新清单（arco-update.json）与 1.0.5
     APK 产物由用户自行发布（本轮 git 按兵不动）——发布前旧版用户云功能逐步失效且无更新可取。
  3. ✅ T12 文案（私密 DNS 指引）2026-11-15 用户批准；其余照 §14.4。
- **v9.2 追加修复（2026-11-15 晚，真机客诉「本地 1560 榜上 1100」）**：钳位窗口 = base ± 80×**服务端**该赛季局数，
  账号切换的事件同步把上行排进 10min 窗口、主链路上报先于上行 ⇒ 服务端局数=0 ⇒ hi=lo=继承起点 ⇒ 上报被钳回；
  用户在窗口内杀应用则对局永不上行、钳位永久锁死（UID183 实例：服务端 7.2 局数=0，榜行 1100，显示 patch 1560 排序 1100）。
  修复 = `reportLadderScoresNow` 自愈补报前先 `UploadMerger.flushNow(uid)`（重查 pending，历史积压一起上行，
  闭包内 Task 1-B 补报以新局数上报）。真机闭环：修复包安装后 183/7.2 榜行 1560、12 局上行、榜位第 12 名正确排序。
- **发布（2026-11-15 用户批准「打包 Windows + 修改 GitHub 更新文件 + 推 1.0.5 双包强制更新」）**：
  Windows 绿色包按 runbook（--offline + 三开关 + UTF-8 选项，2m10s）✓；清单 1.0.5/vc62/force 经
  **Contents API 单文件直更** GitHub main（绕开本地 728 提交分叉与 workflow scope 限制——1.0.4 同模式）
  + K1 分离签名双验（openssl Verified OK + JDK PASS）✓；Release v1.0.5 + 双包资产（APK 5,048,518B /
  zip 72,538,866B）已上传 ✓；ghproxy 镜像字节与本地一致 ✓；jsDelivr 缓存窗口 5-12 分钟（≤24h，文档预期）；
  Windows 启动冒烟 launcher Alive/Responding ✓；交付落 Desktop（apk/zip/解包目录/SHA256.txt）✓；
  mapping-1.0.5.txt 已归档。本地 git 工作区仍未 commit（清单改动在 GitHub 侧，本地历史保持按兵不动）。
- **状态**：✅ 施工/实测/开闸/盐切版本/v9.2 修复/1.0.5 双平台强制更新发布完成（2026-11-15）。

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

### T36 · 1.0.5 分发回撤（防偷跑）+ 更新系统实施（🔴 2026-11-16 回撤、实施、**全量强制发布**均已完成）

- **指令轨迹**：①清理已挂出的 1.0.5（清 jsDelivr）→网络实测→规划实施细节→完善报告；
  ②（同日晚）「开始实施，完成后按真机文档推进测试；在我批准前不对外发布；减少夜间网络 IO；
  完整撤包流程与自检方法写入文档」。
- **回撤（全部走 API，未 push origin main）**：
  1. 清单回滚至 1.0.4/59 原字节（本地存档对 K1 验签 Verified OK 后 PUT，commits 25b21752/a5bf26f2）；
  2. Release v1.0.5 (id 446078737) 转 draft（资产保留，供替换重推；匿名侧全 404）；
  3. build 闸关：`DELETE /secrets/{name}` 路由不存在（404）→ **`POST /secrets value:""`（201）关闸**，
     probe 三点 ×2 轮无漂移；
  4. 实测矩阵全绿（gh-proxy 直读=1.0.4、匿名 latest=v1.0.4、1.0.5 资产双代理穿透 404、
     1.0.4 资产 206 存活、jsDelivr 交叉对验签失败自动跳过）。
  - 🔴 **新事故形态**：jsDelivr purge 全 finished 但**源站索引卡死**（Fastly MISS 回源重填旧字节，
    ≤12h 自愈）——purge 治不了源站；验证以 gh-proxy 直读 raw 为准。已入 runbook §8/§9。
- **实施（用户批准后完成，详证=`ARCO-更新链路镜像与速度调研-2026-11-16.md` §7）**：
  - UpdateApi 并行竞速（超时 5/8/30→3/5/10s，预算 4.5min→20-30s）+ fetchVerifiedManifests 全量候选；
  - 择优 = publishedAt>versionCode>镜像顺序；🔴 **seenMax 水位纠偏推演为不可达死代码，砍掉**
    （DB 停在 v7 零迁移）；
  - 白名单扩容 +githubproxy.cc/ghfast.top（可点下载入口，信任面论证入 KDoc）；
  - UpdateAsset schema 就位（本版不自动消费，应用内校验器立项待批）；
  - ON_RESUME 补查（UpdateCheckPolicy ≥60s/≤3 次，验签失败不补）；
  - 版本四处 1.0.5/**vc63**（versionName 按既定指示不变）；
  - `:shared:desktopTest` 全绿（新增择优×3/补查×4/白名单正反例/签名适配）；
  - 真机（K30）：覆盖安装保登录态、crash 0 字节、无弹窗判定正确、断网态如实报错、
    **ON_RESUME 补查「检查中…」真机自证**；竞速成功路径真机复测待设备网络恢复；
  - runbook §9 重写为**完整撤包手册**（逐命令流程+自检清单+历史案例）；
    通用脚本 `.agent_work/ops/rollback_update.py`；发版后必须存档 json+sig 对（新纪律）。
- **✅ 已发布（2026-11-16，全量强制更新，唯一带 `force:true` 的正式版）**：
  1. 资产：从含 T25 的当前树**重切 vc63**（APK 5,048,518B / sha256 `dbf6fe37…8c2d`；Windows zip
     72,560,895B / sha256 `22bd48fe…58a8`，最后一版），删除旧资产后重传，Release v1.0.5 (446078737) 转公开；
  2. 清单：`versionCode=63 / force=true / publishedAt=2026-11-16T07:04:25Z / keyId=k1`，含 `assets[]`
     指纹与镜像置前 links；K1 签名 `verify=true`；sig 先推、json 后推（commit `527b070`/`fbaf081`）；
  3. 四镜像实测：jsDelivr / gh-proxy / ghfast / ghproxy 全部 `63 + verify=true`；APK 经 githubproxy.cc
     完整下载哈希与本地一致；官方与两镜像 APK/zip `HEAD` 200 且长度精确；
  4. 强更闸：`ARCO_MIN_BUILD=63` 已写（Management API 201），实测 build 59 ⇒ `503 update_required`，
     build 63 ⇒ 过闸（假凭据 `401`）。
  5. 未做：真机「检查更新→弹窗→下载」整链复测（需设备）；发布后 12h 内 jsDelivr 源站索引仍可能陈旧，
     客户端靠 json/sig 同源对验签自动换镜像兜底。
- 发布形态：维持 **1.0.5 就地替换 vc63**（未升 1.0.6）；dist 仓与应用内下载器仍不启动。
- **2026-11-16 追加裁决**：Windows 版终止（1.0.5 为最后一版）⇒ 该 zip **已随本批重出并上传**（含 T25），
  此后不再构建/发布；交付主线只做 Android APK。
- ✅ **T25 重切已执行**：08:29 旧 vc63 产物作废；14:57/14:59 从当前树重出 Windows zip / APK（含 Room v8），
  mapping 重新归档为 `mapping-1.0.5-code63-20261116-1459.txt`；清单 sha256 与发布资产逐字节对应。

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
