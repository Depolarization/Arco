# Arco · 云侧换库选型评估（零预算 · 免费数据库）

> 版本 **v1.0** ｜ 2026-10-11 ｜ 状态：✅ **推荐方案已定，待现场验证**
> **用户裁决**：不打算花钱 ⇒ **换库**，要一个「免费量大 + 可靠」的数据库。
> **本文档的输入**（两份权威文档，结论必须与它们自洽）：
> - **`ARCO-云侧安全加固方案.md`** v1.1 —— 威胁模型 T1/T2、RLS + 触发器安全闸（**换库的硬约束来源**）
> - **`ARCO-云侧成本与容量评估.md`** v1.1 —— CloudBase PG 按「CPU 活跃时长」计费、免费额度仅 ≈35 分钟/天（**换库的动机来源**）
>
> **外部事实核实**（2026-10-11，逐条查官方文档/实测，**免费政策会变，落地前必须复核**）：
> - Supabase：免费额度、免费项目暂停机制、JWT / 第三方 JWT、可用区域
> - Neon：Free plan limits 官方 FAQ
> - 中国大陆可访问性：第三方从大陆阿里云节点的实测（2026-08-27）

---

## 0. 结论

### 推荐：**Supabase（免费版）**

> **一句话**：它是唯一同时满足「**零成本** + **免费额度够用** + **能原样承接本工程整套 PostgreSQL 安全模型**」的选项。

| 判据（来自两份既有文档） | Supabase 免费版 | 说明 |
|---|---|---|
| ① **不按请求数 / 不按活跃时长计费** | ✅ **API 请求无限** | 直接消灭 `成本评估` 里「活跃时长烧钱」的根因 |
| ② 免费额度够 200 人 | ✅ 500 MB 存储 / 5 GB 出网 / 50,000 MAU | 实测需求 ≈ 60 MB / ≈200 MB/月 / 200 人（**见 §3.2**） |
| ③ 能承接 **RLS + 语句级触发器** 安全闸 | ✅ 原生 PostgreSQL | **P0 的 `p0-hardening.sql` 几乎原样可搬**（见 §4.1） |
| ④ 有 **PostgREST 式自动 REST 网关** | ✅ 就是 PostgREST 本身 | 现状客户端调的就是 PostgREST（`/v1/rdb/rest` → `/rest/v1`） |
| ⑤ 能接受**外部签发 JWT**（`sub` 语义） | ✅ 支持导入 JWT Signing Key | `sub = u<gameUid>` 语义不变（见 §3.3） |
| ⑥ 有**服务端执行点**跑 `arco-auth` | ✅ Edge Functions **50 万次/月免费** | 且**没有** CloudBase 免费档的 3s 超时硬伤 |
| ⑦ 永久免费、无需信用卡、允许商用 | ✅ | 官方明确「free tier has no time limit, no credit card」 |

**唯一的硬伤**：🔴 **中国大陆访问延迟偏高**（第三方实测中位 TTFB **393 ms**，非被墙）⇒ 见 **§5.1**，**必须真机实测同步体验后再定案**。

**次选 / 退路**：Neon（同为 PG，但**按时长计费**且无 PostgREST）> CloudBase 文档型新环境（国内、免费，但**无 RLS ⇒ 安全层要重写**）。见 **§2 / §6**。

---

## 1. 🔴 换库的硬约束（从安全报告推导，**不是自选**）

### 1.1 本工程云侧架构现状（引自 `安全加固方案.md` §1.1）

| 项 | 现状 |
|---|---|
| 客户端凭据 | `password = "Aa1" + base32(HmacSHA256(salt, gameUid)).take(29)`；**盐明文在 release dex** |
| 数据访问 | 客户端**直连** PostgREST `/v1/rdb/rest/{table}` |
| 行级隔离 | ✅ `cloud_uid = (current_setting('request.jwt.claims',true)::json->>'sub')` |
| **服务端代码** | 🔴 **一份都没有**（纯客户端 + CloudBase 托管） |
| 写规模硬闸 | PG **语句级触发器**（`REFERENCING NEW TABLE`）+ CHECK 约束（`p0-hardening.sql`） |

### 1.2 ⇒ 五条不可让步的硬约束

| # | 约束 | 违反的后果 |
|---|---|---|
| **C1** | 必须是 **PostgreSQL**（或原生支持 RLS + 语句级触发器） | `p0-hardening.sql` **全部作废**，安全层重写 |
| **C2** | 必须有 **PostgREST 式自动 REST 网关** | 要自己写 API 层（现状 0 份服务端代码）⇒ 工作量爆炸 |
| **C3** | 必须能接受**外部签发的 JWT**，`sub` 可承载业务 ID | `sub = u<gameUid>` 语义断裂 ⇒ 所有 RLS policy 要改 |
| **C4** | 必须有**服务端执行点**（云函数 / Edge Function） | `arco-auth`（验证米哈游身份）无处可跑 |
| **C5** | 免费额度必须覆盖「**200 人 × 500 局 + 排行榜**」 | 撞额度上限 ⇒ 停服（CloudBase 免费档正是此坑） |

> 🔴 **纪律提醒**：C1–C4 是**从既有权威文档推导的**，不是本次新提的设计。
> 若换库方案违反其中任何一条，等于**推翻 `安全加固方案.md` 的 P0/P1** ⇒ 必须显式记录代价，不得默默带过。

---

## 2. 候选对比（6 个，全部为「永久免费档」）

| 平台 | 计费模型 | 免费额度（2026-10-11 核实） | RLS | PostgREST 式网关 | 服务端执行点 | 迁移成本 | 判定 |
|---|---|---|---|---|---|---|---|
| **Supabase** | **按存储 + 出网 + MAU**（🔴 **API 请求无限**） | 500 MB DB / 1 GB 文件 / **5 GB 出网**/ 50,000 MAU / **Edge Functions 50 万次** / 2 项目 | ✅ 免费可用 | ✅ **PostgREST 原生** | ✅ Edge Functions（Deno） | 🟢 **最低** | ✅ **推荐** |
| **Neon** | 🔴 **按计算时长**（CU-hours）+ 存储 | **100 CU-h/项目/月**（≈0.25 CU 跑 **400 h** ≈ 13.3 h/天）/ 1 GB / 5 GB 出网 / 100 项目 | ✅ PG | ⚠️ 有 Data API（较新） | ❌ 需自建 | 🟡 中 | 🟡 **次选**（同为时长模型，且 5 分钟挂起） |
| **CloudBase 文档型（新环境）** | 按**调用次数 + 容量** | 仍 3,000 点/月（同厂商、**国内最快**） | ❌ **无 RLS**（只有安全规则） | ✅ 有 | ✅ 云函数 | 🔴 **安全层重写** | 🟡 **退路**（见 §6） |
| **Turso** | 按行读写 | 9 GB / 10 亿行读/月 | ❌ SQLite 无 RLS | ❌ | ✅ 需写 Workers | 🔴 重写 | ❌ 排除 |
| **Cloudflare D1** | 按行读写 | 5 GB / 500 万行读/天 / 10 万行写/天 | ❌ SQLite 无 RLS | ❌ | ✅ Workers | 🔴 重写 | ❌ 排除 |
| **MongoDB Atlas M0** | 按存储 + 出网 | 512 MB | ❌ 无 RLS（有 collection 规则） | ❌ | ✅ Realm/Functions | 🔴 **数据模型重写** | ❌ 排除 |
| **Firebase Firestore** | 🔴 **按读写次数** | 1 GB / 5 万读/天 / 2 万写/天 | ❌ 无 RLS（Security Rules） | ❌ | ✅ Functions | 🔴 重写 | ❌ 排除（且**国内基本不可用**） |

> **排除逻辑（避免"只排除一个候选就下结论"）**：
> - **Turso / D1 / Atlas / Firestore 全部违反 C1**（无 RLS）⇒ 要么把鉴权搬进 Workers（= 新增一整套服务端代码 + 重写安全模型），要么放弃行级隔离。
>   这两条都与 `安全加固方案.md` 的核心（**客户端直连 + 数据库层强制隔离**）冲突。
> - **Firestore 额外违反 C5**：按读写次数计费 ⇒ 正是用户担心的「每日 5–10 次查询」会花钱的模型。
> - **Neon 不违反 C1**，但**计费模型与 CloudBase 同病**（时长），且缺 PostgREST 原生网关 ⇒ 迁移成本高、收益小。

---

## 3. 为什么是 Supabase（逐条对齐既有文档）

### 3.1 计费模型：直接消灭「活跃时长」痛点

`成本评估.md` §2 查明：CloudBase PG **按每 5 分钟窗口 × 0.5 核计费**（14.25 点/窗口），**窗口内 1 次与 1000 次请求同价**，且**免费档只够 ≈35 分钟/天**。

Supabase 免费版：**API 请求无限**，计费只与**存储 / 出网 / MAU** 挂钩 ⇒ **与「活跃时段铺多宽」彻底解耦**。

> 这正是用户想要的：**用户随时打开 App 都不额外花钱**。

### 3.2 额度够不够（把账算给用户看）

| 维度 | 免费额度 | 本项目需求（200 人 × 500 局，含排行榜） | 余量 |
|---|---|---|---|
| **数据库存储** | **500 MB** | 见下方测算 ≈ **60 MB** | **≈ 8×** ✅ |
| **出网带宽** | **5 GB/月** | 见下方测算 ≈ **200 MB/月** | **≈ 25×** ✅ |
| **MAU** | **50,000** | 200 | **250×** ✅ |
| **Edge Function 调用** | **500,000/月** | `arco-auth` ≈ 6,000/月（缓存后更少） | **≈ 80×** ✅ |

**存储测算**（按 PG 行 + 索引开销 ≈ 500 B/行估）：

```
arco_matches      200 人 × 500 局   = 100,000 行 × 500 B  ≈ 50 MB
arco_level_stats  200 人 × 35 条    =   7,000 行 × 200 B  ≈  1.4 MB
arco_accounts     200 人            =     200 行 × 1 KB   ≈  0.2 MB
arco_public_games 200 人 × 500 局   = 100,000 行 × 100 B  ≈ 10 MB
                                                   合计  ≈ 61.6 MB
```

**出网测算**：

```
首次全量：200 人 × 500 行 × 500 B           ≈  50 MB（一次性）
日常增量：200 人 × 10 次/天 × 2 KB × 30 天  ≈ 120 MB/月
重装全量：40 人/月 × 250 KB                 ≈  10 MB/月
                                        合计 ≈ 180 MB/月
```

> ✅ **结论：额度绰绰有余，且「半年后数据变多」也不构成问题**（存储 8× 余量，出网 25× 余量）。
> 这比 CloudBase 免费档（**每天 35 分钟**）好了一个数量级——**但代价是放弃了「国内低延迟」**（见 §5.1）。

### 3.3 安全模型原样承接（**迁移成本最低的关键**）

| 现有实现（CloudBase PG） | Supabase 等价物 | 改动量 |
|---|---|---|
| RLS policy `cloud_uid = (current_setting('request.jwt.claims',true)::json->>'sub')` | **同表达式**（Supabase 的 PostgREST 也设置 `request.jwt.claims` GUC） | 🟢 **可能零改动**（需验证，见 §5.5） |
| 语句级触发器 `arco_guard_stmt()` + `REFERENCING NEW TABLE` | **标准 PG，原样可用** | 🟢 **零改动** |
| CHECK 约束（`raw_kv ≤ 4096`、批量上限等） | **标准 PG，原样可用** | 🟢 **零改动** |
| 索引（`cloud_uid` 复合索引） | **标准 PG，原样可用** | 🟢 **零改动** |
| `POST /auth/v1/signin`（用户名密码） | `POST /auth/v1/token?grant_type=password` | 🟡 改 URL + 字段名 |
| 数据访问 `/v1/rdb/rest/{table}` | `/rest/v1/{table}` | 🟡 改 base URL |
| 云函数 `arco-auth`（CloudBase） | **Edge Function**（Deno） | 🟡 重写（语言/运行时不兼容） |

### 3.4 🔴 换到 Supabase 后，安全性**比 CloudBase 更好**

`安全加固方案.md` §1.2 的核心威胁 T1 是：**盐（`ARCO_CLOUD_SALT`）明文在 dex ⇒ 谁都能算出任意用户密码**。

Supabase 官方**明确反对 HS256 共享密钥**，并给出与本工程教训**完全一致**的理由（原文）：

> 「A shared secret that is in the hands of a malicious actor can be used to impersonate your users...
> It can be very easy to accidentally leak the shared secret in publicly available source code...
> **This is especially true if you accidentally add the secret in ... mobile app package or other executable.**」

⇒ Supabase 推荐的路径是：**用非对称密钥（RS256/ES256）在服务端签发 JWT**，客户端只拿 token、**不持有任何可离线复现的凭据**。

**这正好是 `安全加固方案.md` §2 设计原则第 1 条的目标态**：
> 「**客户端不持有任何可离线复现的凭据**。这是本次改造的唯一硬指标。」

⇒ 在 CloudBase 上这是要**额外改造**（P1 云函数 + createTicket）才能达到的；
在 Supabase 上这是**平台默认姿势**，而且**公钥可公开、私钥只在服务端** ⇒ **比 CloudBase 的"盐在 dex"强一个档次**。

### 3.5 Edge Functions 顺带解决 CloudBase 免费档的 3s 硬伤

`成本评估.md` §5 查明：CloudBase **免费体验版云函数超时被钉死在 3s、内存 256M 且不可改** ⇒ 强杀 `arco-auth` 的米哈游上游调用。

Supabase Edge Functions：免费 **50 万次/月**，**无 3s 这种硬钉**（Deno 运行时，默认 wall-clock 限制宽松得多）。

> ⚠️ 具体超时上限**以 Supabase 官方文档为准**，落地前必须查（不在本文档写死）。

---

## 4. 迁移工作量（文件级）

### 4.1 SQL 层（**工作量最小的一块**）

`p0-hardening.sql` 的 6 个可执行段里，**§1–§4、§6 预期可原样搬**：

| 段 | 内容 | 迁移改动 |
|---|---|---|
| §0 预检 | 查 `relowner` / `relforcerowsecurity` | 🟢 原样 |
| §1 | `arco_added_at` 时间戳列 | 🟢 原样 |
| §2 | 三个 `cloud_uid` 索引 | 🟢 原样 |
| §3 | 两个 CHECK 约束 | 🟢 原样 |
| §4 | 守卫函数 + 3 个语句级触发器（`SECURITY DEFINER`） | 🟢 原样 |
| §5 | 落地核对 | 🟢 原样 |
| §6 | 正负向测试 | 🟢 原样 |
| §7 回滚 | | 🟢 原样 |

🔴 **唯一需要重做的是 §0 预检与 RLS policy 的 `sub` 取法验证**（见 §5.5）——Supabase 的 `auth.uid()` 返回 **uuid**，而我们的 `sub` 是文本 `u<gameUid>`，**不能用 `auth.uid()`**；但可以**继续用 `current_setting('request.jwt.claims',true)::json->>'sub'`**（Supabase 的 `auth.uid()` 内部就有这条 fallback ⇒ 该 GUC 一定存在）。

### 4.2 客户端

| 文件/位置 | 改动 |
|---|---|
| base URL 常量 | `{env}.api.tcloudbasegateway.com` → `https://{project}.supabase.co` |
| 数据路径 | `/v1/rdb/rest/{table}` → `/rest/v1/{table}` |
| 登录路径 | `/auth/v1/signin` → `/auth/v1/token?grant_type=password` |
| apikey 头 | 需新增（Supabase 要求 `apikey: <publishable key>`） |
| 🔴 **删除 `ARCO_CLOUD_SALT` 与密码派生** | **客户端不再持有任何派生凭据**（安全等级提升，见 §3.4） |

### 4.3 `arco-auth`（CloudBase 云函数 → Supabase Edge Function）

- 业务逻辑（调 `getUserGameRolesByCookie` 验证米哈游身份）**不变**
- 运行时从 Node 改为 **Deno**（Edge Functions）
- 输出从 `createTicket` 改为**用私钥签发 JWT**（`sub = u<gameUid>`，非对称算法）

---

## 5. 🔴 风险与必须现场验证的事（**动手前先做**）

| # | 事项 | 为什么关键 | 怎么验 |
|---|---|---|---|
| **1** | ✅ **已验（§10.1）** · 🔴 **中国大陆真机访问延迟** | 第三方从大陆阿里云节点实测：**3/3 请求成功，中位 TTFB 393 ms，LCP 2.2 s**（**非被墙**）⇒ 是「慢但可用」。但 App 的同步体验能否接受**必须自己测** | 真机（Redmi K30 5G）在**移动数据 + 家宽**两种网络下，对 `https://{project}.supabase.co/rest/v1/...` 打 20 次，记录 P50/P95 |
| **2** | 免费项目 **7 天不活跃自动暂停** | 官方：**连续 7 天无数据库请求**即暂停（需手动恢复）。200 人日常使用**不会触发**；但「小圈子放假一周」有风险 | 配**保活**（GitHub Actions 定时 `curl` 或 UptimeRobot）；**恢复窗口 1 年**，数据不丢 |
| **3** | ✅ **已验（§10.2）** · 2026-10-30 起**需显式 Postgres grants** | 官方变更：新项目（2026-05-30 后）必须为 PostgREST 显式 `GRANT`；现有项目 **10-30 起受影响** | 建库时**主动写全 GRANT**，不要依赖自动暴露 |
| **4** | ✅ **已验（§10.5）** · `request.jwt.claims` GUC 是否可用 | 决定 RLS policy **能否零改动** | 建库后在 SQL 编辑器 `select current_setting('request.jwt.claims', true);`（带 JWT 的请求下） |
| **5** | Edge Functions **超时/内存上限**实际值 | 决定 `arco-auth` 调米哈游的超时设计 | 查 Supabase 官方文档（**不在本文档写死**） |
| **6** | 非对称签名密钥的**签发与轮换**流程 | 这是新安全模型的根 | 查 `JWT Signing Keys` 文档；密钥**永不入客户端** |
| **7** | 数据出境合规（PIPL） | 数据存境外（**Supabase 无大陆 region**，最近东京/首尔）。**< 10 万人非敏感信息豁免**安全评估/标准合同/认证 ⇒ 本项目 200 人**豁免** | 知悉即可；本项目规模不触发 |

---

## 6. 退路（若 §5.1 实测不可接受）

| 退路 | 触发条件 | 代价 |
|---|---|---|
| **CloudBase 文档型（新建环境）** | 国内延迟必须极低 | 🔴 **无 RLS ⇒ `p0-hardening.sql` 全部作废**，改用「安全规则」重写；且免费仍 3,000 点/月（够用，按调用计费 ≈816 点/月） |
| **Neon** | 想留在 PG 生态 | 🟡 同为**时长计费**（100 CU-h ≈ 13.3 h/天，**远好于 CloudBase 免费档**），但缺原生 PostgREST ⇒ 迁移成本上升 |
| **自建（VPS）** | — | ❌ **违反「不花钱」硬约束**（服务器要钱） |
| **回到个人版 19.9 元** | 换库收益不抵迁移成本 | 见 `成本评估.md` §6（**但用户已明确不花钱**） |

---

## 7. 对现有计划的影响

| 计划项 | 影响 |
|---|---|
| **P0（纯 SQL 三档闸）** | ✅ **基本原样保留**（§4.1）⇒ **这是选 Supabase 的最大理由** |
| **P1 的 `arco-auth`** | 🟡 重写为 Edge Function；**超时不再受 3s 硬钉** |
| 🔴 **`ARCO_CLOUD_SALT` 与密码派生** | ✅ **可整体删除** —— 新架构下客户端不持有任何派生凭据（安全等级**提升**） |
| **数据迁移** | 🟡 现有 CloudBase 数据量小（1 个用户 ≈200 行）⇒ 导出/导入，工作量小 |
| **`成本评估.md` §6 推荐（个人版 19.9 元）** | ⏸️ **被本次用户裁决取代** ⇒ 该节保留为「若愿付费时的最优解」留档 |
| **`安全加固方案.md` §5.3（平台侧能力核查）** | 🟡 全部针对 CloudBase，换库后**需按 Supabase 重做一遍**（限流/告警） |

---

## 8. 下一步（按顺序）

1. 🔴 **先验 §5.1（国内延迟）** —— 这是**唯一能一票否决**的项，30 分钟可测完（真机 curl）。
2. 若通过 ⇒ 建 Supabase 项目（**东京/首尔 region**）+ 跑 `p0-hardening.sql` 迁移 + 验 §5.4。
3. 再动 `arco-auth`（Edge Function）与客户端 base URL 改造。
4. 🔴 **不要先改客户端** —— 若延迟不可接受，客户端白改。

---

## 9. 建库配置清单（2026-10-11 用户实际创建时核对）

| 项 | 用户的选择 | 判定 | 说明 |
|---|---|---|---|
| 项目名称 | `arco` | ✅ 可以 | project ref（URL 子域 `https://<ref>.supabase.co`）**由平台自动生成，与名称无关** |
| 数据库密码 | Dashboard 生成的强密码 | ✅ 保持 | 🔴 **这是 `postgres` 管理密码**（用于迁移 / SQL 编辑器 / psql），**不是客户端凭据** ⇒ 存进密码管理器；客户端用的是 publishable key |
| **地区** | **东北亚（东京）** | ✅ **正确** | 🔴 **创建后不可更改**（与 CloudBase 数据库类型同理）。Supabase 无大陆 region，**东京/首尔是最近的两个**，东京合理 |
| 启用数据 API | ✅ 勾选 | 🔴 **必须保持** | 这就是 **PostgREST**（`/rest/v1`）—— 客户端直连全靠它，关掉等于架构不成立 |
| 自动显示新表 | ✅ 勾选 | ✅ **建议保持**（见 §9.1） | 自动 GRANT 给 Data API 角色 ⇒ 省去手动 grants，且**规避 2026-10-30 的 grants 变更**；安全由「自动 RLS」兜底 |
| **启用自动 RLS** | ✅ 勾选 | 🔴 **必须保持** | **安全根基**：新表自动 `ENABLE ROW LEVEL SECURITY` ⇒ **无 policy 时默认拒绝**（这正是 `p0-hardening.sql` 依赖的行为） |

### 9.1 为什么「自动显示新表」可以保持勾选（虽然官方建议禁用）

官方文案写「我们建议禁用此功能以手动控制访问权限」——那是**面向多租户 SaaS** 的通用建议（怕忘记配 RLS 就裸奔）。对本工程：

1. 我们的**表结构固定且只有 4 张**（`arco_matches` / `arco_level_stats` / `arco_accounts` / `arco_public_games`），**全部都需要客户端访问**，没有需要隐藏的表。
2. 它与「启用自动 RLS」是**成对**的：新表自动 GRANT **且**自动 `ENABLE RLS` ⇒ 即便某张表忘了写 policy，结果是**默认拒绝**（安全），不是裸奔。
3. ✅ **额外收益**：Supabase 2026-10-30 起要求「新项目必须为 PostgREST 显式 GRANT」——自动暴露**正好满足**该要求。
4. 🛡️ **双保险**：`p0-hardening.sql` 里**仍然显式写全 `GRANT`**（不依赖自动），做到「显式优于隐式」。

> 若想更保守：可禁用此开关，改为**全部手动 GRANT**。代价是每次建表多一步，收益是可读性更高。**本工程不建议**（少一个坑）。

### 9.2 🔴 创建完成后立刻做 3 件事

| # | 动作 | 说明 |
|---|---|---|
| 1 | **记下 3 个密钥** | ① `publishable`/`anon` key → **客户端用**；② `secret`/`service_role` key → 🔴 **绝不入客户端**（等于管理员）；③ JWT signing key → 后续做**非对称签名**用 |
| 2 | 🔴 **真机测延迟**（§5.1） | **这是唯一能一票否决的项**，30 分钟可测完。⚠️ 创建项目**免费**，测不通过直接删项目即可，**零损失** |
| 3 | 跑迁移 | 先建表 → 再跑 `p0-hardening.sql`（§1–§4、§6）→ 验 §5.4 的 `request.jwt.claims` GUC |

> ⚠️ **顺序不可颠倒**：**先测延迟，再改客户端**。否则延迟不可接受时客户端白改。

### 9.3 MCP 服务器与 Agent Skills 配置（2026-10-11 落地）

**① Supabase MCP（已写入 `~/.workbuddy-ai/mcp.json`，作为第 4 个 server）**

```json
"supabase": {
  "type": "streamableHttp",
  "url": "https://mcp.supabase.com/mcp?project_ref=auvlvmmvelfdovwbhlvv&features=docs%2Caccount%2Cdatabase%2Cdebugging%2Cdevelopment%2Cfunctions%2Cbranching",
  "timeout": 120000
}
```

- 🔴 **不会自动生效** ⇒ 需到 **连接器管理页 → 右上角「自定义连接器」入口 → 对 `supabase` 点「信任」**。
- 🔴 **认证两种方式**（`supabase` skill 第 92/112 行给出官方口径）：
  - **OAuth（浏览器授权）**：简单，但**会拿到全账号权限的 token**；
  - **受限 PAT + `Authorization: Bearer` header**（**推荐**）：权限可 scope 到单个项目，更符合本工程「最小权限」纪律。
- ⚠️ **能力边界（务必知悉）**：`database` feature 允许 AI **执行任意 SQL（含 `DROP`）**；`development`/`branching` 可创建分支环境。该 MCP **只作用于 `project_ref` 限定的本项目**。

**② Agent Skills（已装到 `~/.workbuddy-ai/skills/`）**

| skill | 内容 | 与本工程的关系 |
|---|---|---|
| **`supabase-postgres-best-practices`** | 33 篇 PG 规则（RLS / 索引 / 触发器 / schema 设计 / 锁 / 连接池 / 监控） | 🔴 **直接对口** —— P0 的 SQL 闸与 RLS policy 编写 |
| **`supabase`** | Supabase 全产品使用与排错（Auth / Edge Functions / RLS 调试 / 日志） | 🔴 对口 P1 的 Edge Function 与 RLS 排障 |

- 来源：`github.com/supabase/agent-skills`（**Supabase 官方**，MIT 许可）
- 🔴 **已做安装前安全审计**：纯 markdown 文档、**skill 内零可执行脚本**、危险模式命中项全部是**教学文字**（如「用 curl 探活，401 是预期的」）⇒ **P2（安全）**，已安装。
- ⚠️ **需重启 WorkBuddy 会话**后才会出现在 skill 列表中（当前会话列表尚未包含）。
- 📌 该 skill 印证了 §9.1 的判断（原文）：「newly created tables **may not be automatically exposed** via the Data (REST) API... `anon` and `authenticated` roles will need to be **explicitly granted** access.」

---

## 10. Supabase 落地记录（2026-10-11 全部实跑，非纸面推演）

> 项目：`arco` · project_ref **`auvlvmmvelfdovwbhlvv`** · 地区东北亚（东京）
> 执行方式：**Supabase MCP**（`apply_migration` / `execute_sql`），三次 migration 均已入项目 migration 历史。

### 10.1 §5.1 国内延迟实测（唯一的一票否决项）—— ✅ **通过**

| 场景 | 网络 | P50 | P95 | max | 判定 |
|---|---|---|---|---|---|
| 真机 Redmi K30 5G（`adb shell curl` × 20） | 家宽 WiFi `TP-LINK_5G_BD78` | **391 ms** | **473 ms** | 689 ms | ✅ 可接受 |
| 真机 ICMP（`ping -c 5`） | 同上 | **90 ms** RTT | — | 93 ms | 与第三方「大陆 TTFB 中位 393 ms」**几乎完全吻合** |
| PC 对照（`curl` × 5） | 家宽 | TTFB 278 ms | — | 530 ms | 解析到 Cloudflare 边缘 `104.18.38.10` |
| 真机 | **移动数据** | ⚠️ **未测** | | | 🔴 见下方取证说明 |

🔴 **取证纪律（不要写错）**：移动数据一栏标 **「未测」**，**不是「不通」**。
失败现象是 `ping: unknown host` / `curl` 全部 `000`，根因已查实为 **`gsm.sim.state = ABSENT,ABSENT`（两个卡槽均无 SIM）+ `mobile_data=0`** ⇒ **这台测试机根本没有可用的移动网络**。
未被排除的假设是「各运营商到 Cloudflare 边缘的质量」⇒ **上线前必须用带 SIM 的手机补测**，但该项**不足以否决**本次选型（家宽已通过，且移动数据与家宽通常同量级）。

**判读**：单次请求 ≈ 400 ms；首同步 200 行 = 1 批 ⇒ **< 1 s**；日常增量 1–5 行/批 = 1 次请求 ⇒ **体验可接受**。

### 10.2 四次 migration

| # | name | 内容 |
|---|---|---|
| 001 | `arco_init_schema` | 5 张表 + 主键 + 4 个索引 + **显式 GRANT** + `arco_public_games` 视图 + 显式 `ENABLE ROW LEVEL SECURITY` |
| 002 | `arco_init_rls` | **8 条 RLS policy**（4 表 × SELECT/INSERT） |
| 003 | `arco_p0_guards` | `p0-hardening.sql` **§1 / §3 / §4 原样移植**（服务端时间戳 · 2 个 CHECK · 守卫函数 + 3 个语句级触发器） |
| 004 | `arco_level_stats_retention` | **level_stats 保留策略**（2026-10-12）：`arco_level_stats_retention()`（SECURITY DEFINER 语句级触发器，每 `(cloud_uid, game_uid)` 只留最新 180 行）。本地 embedded-postgres 验证 8/8 + 线上真路径零污染（BEGIN…ROLLBACK，插 185 ⇒ 裁到 180）双通过。SQL：`.agent_work/db-fix/level_stats_retention.sql`；背景见 `ARCO-数据库问题报告-2026-10-12.md` 问题 1 |

**表与列**（列定义全部来自 `app/src/main/java/com/gimw/arco/data/cloud/CloudBaseGateway.kt` 的 `matchRow` / `levelStatRow` / `accountRow` / `seasonRow`）：

| 表 | 主键 | 说明 |
|---|---|---|
| `arco_matches` | `(cloud_uid, game_uid, play_at)` | 逐局记录：`kill` / `death` / `assist` / `result` / `result_raw` / `raw_kv` / `schema_version` / `synced_at` |
| `arco_level_stats` | `(cloud_uid, game_uid, captured_at)` | 关卡累计：`total_play_seconds` / `last_play_at` / `official_total_matches` / `is_favorited` |
| `arco_accounts` | `(cloud_uid, game_uid)` | 千星档案：`nickname` / `avatar_type` / `avatar_full_key` / `avatar_thumb_key` / `fetched_at` |
| `arco_seasons` | `season_key` | **全局表，无 `cloud_uid`**：`ann_id` / `source` / `parsed_by` / 六段时间戳 |
| `arco_public_games` | — | **视图**（非表）：只暴露 `play_at` / `game_uid` / `result` / `nickname` / `avatar_type` / `avatar_thumb_key`，**无 K/D/A** |

- 🔴 **RLS policy 一律用 `current_setting('request.jwt.claims', true)::json->>'sub'`，不走 `auth.uid()`** —— Supabase 的 `auth.uid()` 返回 **uuid**，而本工程 `sub` 是文本 `u<gameUid>`。
- `arco_seasons` 的 INSERT 用 `WITH CHECK (true)`，靠客户端 `Prefer: resolution=ignore-duplicates` 去重（撞 `season_key` 主键时静默忽略）。
- `arco_seasons` **不挂守卫触发器**，对齐 `p0-hardening.sql` §4 原文（全局表，增长受真实赛季约束）。⚠️ 这是**已知缺口**：P1 上线后需复查其无限插入风险。

### 10.3 §0 预检：守卫函数能否看到全表 —— **三条判据全过**

| 项 | 实测 | 期望 | 判定 |
|---|---|---|---|
| `pg_version` | **17.11** | ≥ 10（转换表触发器是 PG 10 引入） | ✅ |
| `editor_role` / `matches_owner` | `postgres` / `postgres` | 相同 | ✅ |
| `editor_bypassrls` | **true** | true | ✅ |
| `matches_force_rls` / `relrowsecurity` | false / **true** | false / true | ✅ |

⇒ **SECURITY DEFINER 守卫函数可见全表 ⇒ 全表硬闸有效**（否则 `count(*)` 只看得到自己那几行，闸形同虚设）。

### 10.4 落地核对

**触发器 4** ✅（`arco_matches_guard` / `arco_level_stats_guard` / `arco_accounts_guard` / **`arco_level_stats_retention_trg`**（migration 004，2026-10-12 在役），均 `tgenabled='O'`）
**CHECK 2** ✅（`arco_matches_raw_kv_len` / `arco_matches_text_len`）
**policy 8** ✅（`r`=SELECT / `a`=INSERT，四表各一对）
**索引 4** ✅ + 4 个主键索引

### 10.5 正负向测试（全部在**真路径**下跑：`SET LOCAL ROLE authenticated` + `request.jwt.claims`）

| # | 用例 | 期望 | 实测 |
|---|---|---|---|
| C1 | 正向：写自己的行 | 成功 | ✅ `rows_i_can_see = 1` |
| C2 | 负向：写别人的 `cloud_uid` | RLS 拒 | ✅ `new row violates row-level security policy for table "arco_matches"` |
| C3 | 负向：一次插 **501** 行 | 批量闸拒 | ✅ `arco_guard[arco_matches]: batch too large: 501 rows (max 500)` |
| C4 | 负向：`raw_kv` = **4097 B** | CHECK 拒 | ✅ `violates check constraint "arco_matches_raw_kv_len"` |
| C5 | 正向：一次插 **500** 行 | 接受（证明闸没设过紧） | ✅ `should_be_500 = 500` |
| C6 | 负向：一批跨 2 个 `cloud_uid` | 拒 | ✅ `batch must target exactly one cloud_uid (got 2)` |
| C7 | 零污染 | 4 表均 0 行 | ✅ 全部 `rows = 0` |

> C1–C6 全部以 `BEGIN … ROLLBACK` 收尾 ⇒ **真实表零残留**。

### 10.6 §5「必须现场验证的事」状态更新

| # | 事项 | 状态 |
|---|---|---|
| 1 | 🔴 中国大陆真机延迟 | ✅ **家宽 WiFi 通过**（P50 391 ms）；⚠️ 移动数据**未测**（本机无 SIM），上线前补测 |
| 2 | 免费项目 7 天不活跃暂停 | 🔴 **待办** —— 配保活（GitHub Actions 定时 `curl` / UptimeRobot） |
| 3 | 2026-10-30 起需显式 GRANT | ✅ **已在 migration 001 写全**（`anon` / `authenticated` 显式授权，不给 `anon` 表权限） |
| 4 | `request.jwt.claims` GUC 是否可用 | ✅ **可用** —— C1/C2 正是用它跑通的，postgREST 语义与 CloudBase 一致 |
| 5 | Edge Functions 超时/内存上限 | 🔴 **待查**（决定 `arco-auth` 调米哈游的超时设计） |
| 6 | 非对称签名密钥的签发与轮换 | 🔴 **待做**（P1 的根；私钥永不入客户端） |
| 7 | 数据出境合规（PIPL） | ✅ 200 人**豁免**，知悉即可 |

### 10.7 下一步（按 §8 顺序，第 2 步已完成）

1. ✅ §5.1 延迟实测 —— **通过**
2. ✅ 建库 + P0 闸门迁移 + §5.4 GUC 验证 —— **完成**（本节）
3. 🔜 **P1：`arco-auth` 重写为 Supabase Edge Function**（Deno，非对称私钥签 JWT，`sub = u<gameUid>`，`role = authenticated`）
4. 🔜 **客户端改造**：base URL → `https://auvlvmmvelfdovwbhlvv.supabase.co`、路径 `/v1/rdb/rest/{t}` → `/rest/v1/{t}`、登录改签 JWT、新增 `apikey` 头、🔴 **删除 `ARCO_CLOUD_SALT` 与密码派生**
5. 🔜 数据迁移（现有 CloudBase 1 个用户 ≈200 行）+ `arco-auth` 上线后**端到端真机复测**（含真实 REST 而非 SQL 模拟）
6. 🔜 保活配置 + 按 Supabase 重做 §5.3 平台侧能力核查

> ⚠️ **顺序仍然不可颠倒**：3 未完成之前不动 4 —— 客户端没有 JWT 来源，改了也连不上。
