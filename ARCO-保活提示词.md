# Arco · 「无感保活」改造提示词

> **用法**：把本文整段粘给一个新会话（或作为派单交给 CLI 子代理）即可开工。
> 本文**自包含** —— 接手者看不到此前的对话，所有事实、判据、红线都写在下面。
> 工程根：`D:\AndroidStudioProjects\Arco`。

---

## 0. 一句话目标

把「**一次扫码 → 长期自动保活**」做成**真的**，并且**用户全程零感知**：

> 不加任何 UI 文案、不加任何提示/引导/警告/通知。
> 用户唯一应该感受到的是：**打开就能用**。

---

## 1. 先读（不可跳）

1. `.task/START-HERE.md` —— 唯一接续入口（含进度看板；M0–M6 已完成，真实进度以 `git log` 为准）。
2. `.task/SUBAGENT_HANDBOOK.md` —— 若要派子代理，把这份路径写进**每一份**派单。
3. `ARCO-产品设计规格.md` —— 先读 **§0（权威层级）→ §10.0（决策状态）→ §12（施工准备）**，再读其余。
4. 本文。

开工前按 `.task/任务清单-main.md` 的模板补一个任务区块（写清「完成标准」再动手），收工后更新其事件总表。

---

## 2. 已核实的事实（直接用，不要重新论证）

### 2.1 已经实现好的（**不要重做**）

- `app/src/main/java/com/gimw/arco/data/auth/AuthManager.kt`
  的 `ensureFreshTokenDetailed()` 已实现 **纯服务端重签**：

  ```
  stoken → POST api-takumi.mihoyo.com/binding/api/genAuthKey   → authkey(344)
         → GET  ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token → ugc_token(48)
  ```

  已含：单飞 `refreshMutex`（并发只签一次）· **墙钟回拨检测**（`SystemClock.elapsedRealtime` 锚点，防用户改时间骗过 TTL）·
  `invalidateUgcToken()` 自愈（只清 token 缓存、不动 stoken 与 Keystore）· `UgcCredentialFailure` 三分类。

- 🔴 **authkey 与 ugc_token 是「每次都一起重新派生」**：authkey 不落盘、无独立 TTL、随用随签。
  **不要给 authkey 另造一条续期路径**（那会凭空多一个状态源）。

- 触发时机：`ui/login/AppGate.kt:296` 的 `LaunchedEffect(Unit){ vm.autoSync() }` → `SyncOrchestrator` 步骤 **S0** 调 `ensureFreshToken()`；
  且**任何** UGC 调用都经 `credentialProvider → ugcCallCredential → ensureFreshTokenDetailed()`（**每次调用自愈**）。

### 2.2 本次要补的缺口

- 🔴 **全工程没有任何后台调度**：无 `WorkManager` / `AlarmManager` / `<receiver>` / `<service>`，
  `AndroidManifest.xml` 里连 `<provider>` 都没有。
  ⇒ 续期**只在用户打开 App 时**发生。**用户超过 5 天不开 App，再打开就必须重新扫码**。
- 🔴 **`stoken` 是唯一根凭据**：`ltoken` / `cookie_token` / `authkey` / `ugc_token` **全部**由它纯服务端派生。
  实测寿命 **≥5 天**（GIMW 记录：09-27 落盘的 stoken 到 10-02 仍 `rc=0`），**上限从未测过**。
- 规格**没有**「令牌生命周期与自动续期」专节：机制只散落在 §3.3 F2 第⑥步 / §5.2 S0 / §5.3 L2 / 附录一句 `TTL 43200`。

### 2.3 GIMW 的参照（**只借「同一问题的成熟解法」**）

- 代码：`D:\AndroidStudioProjects\GIMW\app\src\main\java\com\gimw\app\data\sync\OwnRecordsSyncWorker.kt`
  —— `CoroutineWorker` + `PeriodicWorkRequestBuilder(1, TimeUnit.DAYS)` + `enqueueUniquePeriodicWork(..., ExistingPeriodicWorkPolicy.KEEP)`。
  🔴 其注释已写明：**必须复用进程级单例**，双实例各持 `cached` 会「**用陈旧副本回退对方刚续期的凭据**」。
- 权威结论：`D:\AndroidStudioProjects\GIMW\.task\design\DATA-CAPABILITY-AND-USAGE.md` §2 ——
  「stoken 纯服务端派生，**无需再扫码**」「`ugc_token` **可纯服务端续签**」「**无 refresh 端点**（10 个候选全 404）⇒ 到期重签」「stoken 寿命 ≥5 天」。
- ⚠️ **只借代码与链路结论，不要照搬 GIMW 的产品设计**（那是另一个项目）。

---

## 3. 要做的事

### 任务 A（核心）· 静默后台保活

- 用 **WorkManager** 加一个**日粒度**周期任务，`ExistingPeriodicWorkPolicy.KEEP`（重复排程**不重置**已排好的周期）。
- 依赖用 `androidx.work:work-runtime-ktx:2.10.2` —— 版本已在规格 **§12.2** 钉死（取自 GIMW 依赖块），**不要自选版本**。
- **职责单一**：跑一次**既有的** `SyncOrchestrator`（复用 `SyncOrchestrator.get(app)` 单例，
  🔴 **不得 new 第二套** AuthManager / CredentialStore / DeviceIdProvider —— 见 §2.3 的陈旧副本坑）。
  它内部 S0 天然就会续期，**不要**另写一条续期链路。
- 🔴 **静默**：失败**不弹任何东西**、不写用户可见状态、不踢下线。异常自己收敛并只记**脱敏**日志（凭据绝不进日志）。
- 🔴 **不新增 `<receiver>`**（尤其不要 `BOOT_COMPLETED`）：WorkManager 自己会持久化并处理重启，额外 receiver 只会扩大打扰面。
- 🔴 **不申请任何新权限。**
- **排程时机**：登录成功后幂等排一次；已有登录态的冷启动时也幂等排一次（`KEEP` 保证不重置）。
  **不要**在未登录时排（避免空跑）。

### 任务 B（关键）· 判定 `stoken` 是否「可滑动续期」

**这决定「无感」能走多远，必须实测 —— 不许靠读代码或记忆下结论。**

- 素材：`.agent_work/kv_capture/session.json`（含 stoken + 签发时刻；已在 `.gitignore`，**不得提交、不得进云**）。
- 方法：用既有 `.agent_work/kv_capture/{login,capture,probe2}.py` 的只读派生链路，**每天跑一次**探测，
  把 `rc` 与日期落盘到 `.agent_work/kv_capture/`（脚本 `*.py` 与结论文档 `*.md` 入库，日志 `*.log` 不入库）。
- 判据：
  - 连续多日（**≥7 天**）每日调用后仍 `rc=0` ⇒ 倾向 **滑动续期**（用一次续一次）⇒ 后台保活即可把「必须重扫」窗口压到接近零。
  - 某日突然 `rc≠0` 且**距签发时间固定** ⇒ **绝对 TTL** ⇒ 后台保活只能覆盖 `ugc_token`，**stoken 到期仍必须重扫**。
- 🔴 **拿到 ground truth 之前，文档里禁止写「可永久保活」**
  （本工程纪律：肯定性/否定性结论**都要有证据**；规格 §2.7.2 就是前车之鉴）。
- 🔴 这个实验**需要时间**：先把每日脚本排上、开始记录，**不要为了等结论而停工** —— A / C / D 照做。
- ⚠️ 若判定为**绝对 TTL**：🔴 **禁止**用 UI 文案去补偿（用户明确要求不加文案）。
  正确做法是让**重登路径本身顺滑**（扫码 → 本地数据保留 → 回到原页），并把事实写进**内部文档**（任务 C）。

### 任务 C · 补内部文档（这是给 agent 看的，不是用户文案）

在 `ARCO-产品设计规格.md` **新增一节 §3.4「令牌生命周期与自动续期」**（放在 §3.3 关键流程之后），至少写清：

1. 派生链与各 token 的 TTL / 寿命（authkey 随用随签、无 TTL；`ugc_token` 43200 s；`stoken` ≥5 天，**上限见任务 B 结论**）；
2. **无 refresh 端点** ⇒ 到期只能**重签**（不是「刷新」）；
3. **触发矩阵**：冷启动同步 S0 ／ 每次 UGC 调用自愈 ／ **新增：后台周期保活**；
4. 🔴 **stoken 边界**：**唯一**必须重扫的场景；并显式写明「若 stoken 为绝对 TTL，则 N 天不开需重扫」；
5. 与 GIMW 的差异（GIMW 有每日 Worker，Arco 本次补齐）。

同步更新：**§5.1 触发时机表**加一行「后台周期保活」；**§12 附录**的鉴权事实行补 stoken 寿命。
🔴 文档可以写这些；但**不得**把「可能需重扫」之类写进 **§9 文案总表**（见红线 1）。

### 任务 D（可选，低优先）· 死代码收尾

- `AuthManager.runCredentialDerivation()` / `DerivationReport` **全工程零引用**，
  但它的 KDoc 却写着「交给门控（`ui/login/AppGate.kt`）」—— **移植时丢的接线**。
- **Arco 只用 `ugc_token`**（`creatorCallCredential` / `l1WebCookie` 全无调用点），
  三层探测里的 `ltoken` / `cookie_token` 与 Arco 无关 ⇒ **不接门控是合法简化**，不是功能缺失。
- 二选一：**删掉**死代码；或**保留但把 KDoc 改成**「Arco 只用 ugc_token，故意不接门控」。
- 🔴 **绝不动 `deriveLToken`** —— 它仍在**登录链路**（`stoken → ltoken → 角色发现`）上使用，删了会断登录。

---

## 4. 红线（违反即返工）

1. 🔴 **零新增用户可见文案**：不改 §9 文案总表（**只允许删除误导项**）；不新增 Toast / Snackbar / AlertDialog / 横幅 / 引导 / 空态提示。
2. 🔴 **不做系统通知**（用户硬约束，规格 §1.4）：无通知权限、无 `NotificationChannel`。WorkManager ≠ 通知，**可用**。
3. 🔴 续期/保活失败**绝不**踢人下线、**绝不**删本地数据（§8.4.0：只有「登出」才删凭据，且**本地战绩必须保留**）。
4. 🔴 凭据**不进日志、不进异常消息、不进云端**（§3.1.1 / §4.2.1 白名单校验）。
5. 🔴 **不得阻塞 UI**：后台任务与主线程解耦；冷启动到主界面的路径**不得**等待后台任务。
6. 🔴 **不新申请权限**；**不引入 §12.2 之外的新依赖**（WorkManager 用 `2.10.2`）。
7. 🔴 **不改既有决策**：只在指定位置**新增**小节，不推翻规格里的既有结论。

---

## 5. 验收标准（全部满足才算完成）

1. **静默性（最重要，可机器判定）**
   - `git diff` 中 **§9 文案总表无新增行**（只减不增）；
   - 全工程 grep **无新增** `Toast.makeText` / `Snackbar` / `AlertDialog` 调用点（与基线对比）；
   - `AndroidManifest.xml` **无新增** `<receiver>` / `<service>` / 权限声明。
2. **排程正确**：真机 `adb -s 2162f16c shell dumpsys jobscheduler | grep -i arco` 能看到周期任务；**重启设备后仍在**。
3. **保活有效（真机）**：把 `ugc_token` 人为作废（调 `invalidateUgcToken()`，或把系统时间前拨 >12 h）后，
   **不做任何用户操作**，下一次冷启动同步能**自动恢复** —— **无重扫提示、无错误态**。
4. **不打扰**：冷启动到主界面**无可感变慢**；后台失败时 UI 与之前**逐像素一致**。
5. **单测**：既有 **96** 个单测**全绿**；新增至少覆盖「后台任务失败不外抛、不影响主流程」。
6. **证据**：logcat 片段 + 真机截图（亮 / 暗）；探针写 `.task/progress/<ID>.md`；commit 前缀 **`M7:`**。
7. **文档**：§3.4 新节落地，且 §5.1 / §12 的交叉引用**用 grep 验证章节号真实存在**。
8. **入库自检**：commit 前跑
   `git diff --cached --name-only | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"` ⇒ **必须输出空**。

---

## 6. 汇报

**≤200 字**，只报三件事：**改了什么 / 怎么验的 / 有没有偏离**。
禁止自述「应该没问题」「理论上可行」—— 验收一律以命令输出与真机证据为准。

**现在开始：读 `.task/START-HERE.md`，更新进度看板，补任务区块，然后从任务 A 开工。**
