# Arco · 云侧安全加固方案（T1 越权 + T2 打挂）

> 版本 **v1.1** ｜ 2026-10-11 ｜ 状态：🟡 **P0 已出可执行交付；P1 未开工**
> 前置阅读：`ARCO-产品设计规格.md` §3.1 / §3.1.1 / §4.2 / §4.2.1 / §5.6 / §12.5 / §12.6.4.4
> 本文是**施工文档**：给出到文件级、到 SQL、到验收判据的落地路径。§7 列出的不确定项**必须先现场验证**再动手。

**v1.1 变更（2026-10-11）**

| # | 变更 |
|---|---|
| 1 | §5.2.1 新增：参考实现的**三处必须修正**（`SECURITY DEFINER` / 空批放行 / `cloud_uid` 索引）——实作时发现 |
| 2 | §7.1 新增核查进度表：**§7-1 已实测通过**（自定义登录已启用）；**§7-2 未实测但证据明显倾向「相同」**；§7-5 已转为可执行预检 |
| 3 | §7.2 新增**核查中发现的新事实**：旧「用户名+密码」登录目前**仍然可用** ⇒ P1 必须去控制台关掉该登录方式 |
| 4 | 新增落地交付：`.agent_work/p0-hardening.sql` + `ARCO-云侧P0加固-执行清单.md` + `.agent_work/cloud_probe/`（3 个脚本） |

---

## 0. 这份文档解决什么

用户 2026-10-11 明确两个目标：

| # | 目标 | 问题性质 | 本文对应 |
|---|---|---|---|
| **G1** | 别让人翻别人的战绩 | **鉴权**（谁能变成谁） | §4 |
| **G2** | 别让数据库被打挂 | **防滥用**（谁能打多少） | §5 |

🔴 **关键判断：G1 是根因，G2 是它的下游。** 当前 T2 之所以成立，是因为攻击者能凭空造出合法 token（见 §1.2）。**把 G1 修掉，G2 的攻击面会自动缩掉一大半**——从"任何人都能打"缩成"只有持有效米哈游会话的人能打自己的配额"。所以本文把 G1 放在前面，但 §5 的**低依赖部分（P0）可以先单独做**（见 §8）。

---

## 1. 威胁模型

### 1.1 现状事实（已读代码 + 云端 DDL 核实，2026-10-11）

| 项 | 现状 |
|---|---|
| 客户端凭据 | `password = "Aa1" + base32(HmacSHA256(salt, gameUid)).take(29)`；`salt = BuildConfig.ARCO_CLOUD_SALT` |
| 盐的存放 | 🔴 **明文在 release dex**（已实测搜到，64 字符） |
| 登录 | `POST {env}.api.tcloudbasegateway.com/auth/v1/signin`（username `u<gameUid>`） |
| 会话 | access_token（JWT，`sub` = CloudBase 账号 uid） |
| 数据访问 | 客户端**直连** PostgREST `/v1/rdb/rest/{table}` |
| 行级隔离 | ✅ **已就位**：`cloud_uid = (current_setting('request.jwt.claims',true)::json->>'sub')` |
| 云端存什么 | 战绩 / 关卡统计 / 昵称头像 key / 赛季 / 公开对局。**米哈游凭据从不上云**（§4.2.1 白名单强制） |
| 服务端代码 | 🔴 **一份都没有**（纯客户端 + CloudBase 托管） |

> ⚠️ 注意：**RLS 不是缺失的那一环**。它拦的是"横向越权"；它拦不住一个**能算出密码的人**——因为对 RLS 而言，那个人**就是**该用户。

### 1.2 T1 · 横向越权读/改（对应 G1）

- **攻击者**：拿到 APK 的任何人。**不需要登录、不需要任何账号**。
- **路径**：
  ```
  解包 APK → 在 dex 里搜到 ARCO_CLOUD_SALT（明文）
  → 对任意 gameUid（半公开，游戏内可见）算 cloudPassword
  → POST /auth/v1/signin → 拿到该用户的 access_token
  → PostgREST 读/写/删该用户全部云端数据（RLS 认为他就是本人）
  ```
- **影响**：全量玩家战绩可读、可篡改、可删除；可往他人云端塞假对局（下行时会合并进对方**本地库**，见 §1.4 的「不可逆」说明）。
- **现有缓解**：**无**。

### 1.3 T2 · 资源耗尽（对应 G2）

| 编号 | 路径 | 说明 |
|---|---|---|
| T2a | 灌 PostgREST | 用派生 token 批量 POST，撑爆行数 / 磁盘 / 连接数 |
| T2b | 刷 signin | 高频打 `/auth/v1/signin`，打 auth 服务 |
| T2c | 超大 payload | 客户端 `PAGE_SIZE=200` 只是**对自己的约束**，攻击者不受限 |
| T2d | 成本攻击 | CloudBase 按调用/流量计费 ⇒ 刷接口 = 烧钱；打满免费额度 = **正常用户也用不了** |

- **现有缓解**：客户端有退避（`delay(1000 * n² + jitter)`），但**攻击者不用客户端**。
- 🔴 **特别提醒**：`raw_kv` 是 `text` 且**无长度约束**，单行可以塞很大；`MAX_PAGES = 1000` × `PAGE_SIZE = 200` 意味着一次读最多拉 20 万行。

### 1.4 明确不在范围内

- ❌ 米哈游账号本身的安全（凭据不上云，不归本工程管）
- ❌ 客户端本地数据的物理安全（属 §3.1.2 本地加密话题）
- ❌ 抗 DDoS（超出 CloudBase 与个人工程的能力边界，只能靠平台）
- ❌ 反调试 / 加固 / root 检测（规格 §3.1 已明确不做）

---

## 2. 设计原则

1. **客户端不持有任何可离线复现的凭据。** 这是本次改造的唯一硬指标。
2. **"能变成谁"必须由服务端判定**，判据是**可独立验证的米哈游身份**，不是"会算某个值"。
3. **纵深防御**：云函数入口限流 → 数据层配额/约束 → 平台侧告警。任一层失效，其余仍在。
4. **不为了安全把功能做坏**：跨设备零操作自动同步（规格 §5.6）必须保持。
5. **不确定的外部依赖不写死**（规格 §12.5 纪律）⇒ 全部集中在 §7，标注「必须现场验证」。

---

## 3. 总体方案

```
                    ┌─────────────────────────────────────────┐
   App（无盐）      │ 云函数 arco-auth（新增）                  │
   ────────────────►│ ① 限流（IP/账号/体积）                   │
   { cookieToken,   │ ② 调米哈游 REST 验证身份（纯 GET，无签名）│
     accountId,     │ ③ 校验「该账号确实拥有 gameUid」          │
     gameUid }      │ ④ createTicket(customUserId = u<gameUid>)│
                    └────────────────┬────────────────────────┘
                                     │ ticket
                    ┌────────────────▼────────────────────────┐
                    │ POST /auth/v1/signin/custom             │
                    │ ← access_token（sub 语义不变）           │
                    └────────────────┬────────────────────────┘
                                     │
                    ┌────────────────▼────────────────────────┐
                    │ PostgREST + 现有 RLS（**不改**）          │
                    │ + 新增：行数配额 / 批量上限 / 字段长度 CHECK│
                    └─────────────────────────────────────────┘
```

**核心**：把「能变成谁」从**会算密码**改成**能证明是本人**（§4），再给已验证的身份加**硬上限**（§5）。

---

## 4. 第一部分 · 鉴权改造（解 G1）

### 4.1 目标态

| | 现在 | 目标 |
|---|---|---|
| 客户端持有什么 | 🔴 盐（可复现任意用户密码） | ✅ **什么秘密都不持有** |
| 会话怎么来 | 客户端自己算密码 → signin | 云函数验证米哈游身份 → 签 ticket |
| 盐 | 在 APK 里 | **彻底删除**（代码 + 构建变量 + 环境变量） |
| 账号体系 | 控制台手工建 `u<gameUid>` | **自动创建**（自定义登录首次登录即建号） |

### 4.2 云函数 `arco-auth` 设计

**运行形态**：CloudBase 云函数（Node.js）+ HTTP 访问（云函数 HTTP 网关）。

**接口**：

```
POST /arco-auth
Content-Type: application/json
body: { "cookieToken": "...", "accountId": "...", "gameUid": "261958214" }

200 → { "ticket": "...", "expiresIn": 600 }
4xx → { "error": "<机器可读码>", "message": "<人类可读>" }
```

🔴 **入参为什么是 `cookieToken` 而不是 `stoken`**：验证只需要"读角色列表"这一件事，
`cookie_token` 的权限面比 `stoken` 窄得多（`stoken` 能换出 authkey / 续期 / 换 ltoken）。
**最小权限**：云函数只要它验证必需的那一个。

**验证链（🔴 全部是纯 REST，无 protobuf、无 DS 签名——这是本方案能落地的关键）**：

工程内已有实测结论（`.document/UGC_CAPABILITY.md` §…、`.task/progress/T2b.md`）：

```
GET https://api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn
    Cookie: <ltoken/ltuid 或 cookie_token/account_id>
    → 200 / retcode=0，返回该账号的游戏角色列表（含原神 UID）
```

**校验逻辑（伪代码）**：

```js
async function handler({ cookieToken, accountId, gameUid }) {
  await rateLimit(...);                       // 见 §5.1
  if (!/^\d{6,12}$/.test(gameUid)) return err("bad_game_uid");

  const cacheKey = sha256(cookieToken).slice(0, 32);
  let roles = await cache.get(cacheKey);      // 60s 缓存，防重放轰炸
  if (!roles) {
    roles = await mihoyoGetUserGameRoles(cookieToken, accountId); // 5s 超时，不重试
    if (!roles) return err("mihoyo_verify_failed");
    await cache.set(cacheKey, roles, 60);
  }

  const ok = roles.some(r => String(r.game_uid) === gameUid && r.game_biz === "hk4e_cn");
  if (!ok) return err("game_uid_not_owned");   // 🔴 核心拒绝分支

  const ticket = app.auth().createTicket(`u${gameUid}`);  // customUserId 4-32 位，合法
  return { ticket, expiresIn: 600 };
}
```

🔴 **三条纪律**：
1. **绝不记录 `cookieToken` / `accountId` / 任何凭据**（日志、异常消息、埋点一律脱敏）。这继承 §4.2.1 的精神。
2. **米哈游调用失败时直接拒绝，不重试**——否则云函数变成放大器（攻击者用一次请求触发 N 次上游调用）。
3. **`game_uid_not_owned` 是必须存在的分支**。没有它，云函数就是「拿自己的凭据换别人的票」的开放接口。

### 4.3 客户端改造（文件级）

| 文件 | 改动 | 备注 |
|---|---|---|
| `data/cloud/CloudBaseHttp.kt` | `signin(username, password)` → `signInWithTicket(ticket)`；端点 `/auth/v1/signin/custom`；body `{"provider_id":"custom","ticket":...}` | 返回体同样含 `access_token` 与 `sub` ⇒ **下游零改动** |
| 🆕 `data/cloud/AuthTicketClient.kt` | 调云函数取 ticket（独立 OkHttp + 超时/错误分类） | 云函数地址**不是秘密**，可入常量 |
| `data/cloud/CloudBaseGateway.kt` | `ensureSession()` 改两步：取 ticket → 换 token；缓存改按 token 有效期 | 逻辑改动小 |
| 🔴 **删除** `data/cloud/CloudCredentials.kt` | 盐 / `cloudPassword` / `base32Encode` / `SaltProvider` 全删 | 含对应单测 |
| `app/build.gradle.kts` | 删 `ARCO_CLOUD_SALT` 的 `buildConfigField` | 构建不再需要该环境变量 |
| `domain/ArcoConstants.kt` | 加 `AUTH_TICKET_ENDPOINT` | 按 §12.8 常量集中纪律 |
| `data/auth/` | 需能取出 `cookieToken` + `accountId` 供云函数调用 | 复用现有 `cookie_token 派生` 链路 |

> 客户端**不需要**引入 CloudBase SDK——本工程是纯 HTTP 客户端，继续走 HTTP 即可。

### 4.4 云端配置

1. 控制台 → 身份认证 → 登录方式 → **自定义登录** → 启用 → **下载私钥**
2. 私钥文件存进**云函数**（环境变量或函数目录），🔴 **绝不进 APK、绝不进 git**
3. RLS **不改**（`sub` 语义不变）
4. 建议把 RLS 策略**显式补全**（当前 `GRANT` 给了 `UPDATE/DELETE` 但没建对应策略，实际被拒——符合预期，但应写明白，避免后人误加策略）：

```sql
-- 显式声明：本工程不允许改历史对局、不允许删（只追加语义）
DROP POLICY IF EXISTS arco_matches_update_own ON public.arco_matches;
DROP POLICY IF EXISTS arco_matches_delete_own ON public.arco_matches;
-- 保持只有 select_own / insert_own
```

### 4.5 🔴🔴 历史数据迁移风险（本方案**最大**的风险点）

**问题**：现有云端行的 `cloud_uid` 是**旧账号**（`u<gameUid>` 用户名建的账号）的 `sub`。
自定义登录创建的会是**另一个** CloudBase 用户 ⇒ **`sub` 不同** ⇒ 老数据 RLS 查不到 = **用户"看不见"自己全部历史云端数据**。

**必须在测试环境先验证**（见 §7-2），然后二选一：

| 方案 | 做法 | 代价 |
|---|---|---|
| **M1 迁移** | 用管理员权限批量改 `cloud_uid`：`UPDATE arco_matches SET cloud_uid = <new_sub> WHERE game_uid = <uid>` | 一次性、可脚本化；需先拿到每个用户的 new_sub |
| **M2 不迁移** | 接受历史云端数据作废，靠**本地全量**重新上行 | 零迁移成本；但"换机后自动恢复历史"会退化成"只能恢复到本地已有的" |

🔴 **本工程的实际影响可控**：**本地是权威源，云端只是镜像**（同步只追加 + 按 `(gameUid, levelId, playAt)` 去重）。
只要每个用户**至少有一台设备保有本地库**，重新上行即可补回。所以 **M2 是可接受的**；若追求无损则做 M1。

> 建议：**先做 M2，把 M1 作为可选运维动作**。理由：M1 要求"每个用户的 new_sub 与 game_uid 的对应关系"，而这需要用户**各自登录一次**才能建立——本质上是把一次性的迁移摊到用户日常使用中，没必要单独排期。

### 4.6 回退：B 方案（若自定义登录在本环境不可用）

**触发条件**：§7-1 验证失败（本环境 PG 模式没有自定义登录入口 / ticket 换 token 失败）。

**改法（极小）**：云函数把最后一步 `createTicket(...)` 换成「服务端算密码 → 调 `/auth/v1/signin` → 返回 access_token」；客户端 `signInWithTicket` 换回原 `signin` 调用。

🔴 **回退后必须守住同一条纪律**：**§4.2 的①②③验证逻辑一字不改**。
B 方案的安全性**完全等于**C——因为门槛是"云函数验证米哈游身份"，而不是"用不用自定义登录"。
（若省掉验证，B 会**比现状更差**：变成一个公开的「输入 gameUid 就发 token」接口。）

**B 的代价（相对 C）**：盐成为「全用户共用 + 长期 + 确定性映射」的秘密，泄漏后要**轮换盐 + 重建全部账号**；C 只需换私钥（一键）。

---

## 5. 第二部分 · 防滥用（解 G2）

三道闸，纵深。**P0 部分不依赖云函数，可先做**。

### 5.1 闸 1 · 云函数入口（挡住"未验证的调用"）

| 措施 | 参数 | 理由 |
|---|---|---|
| 每 IP 限流 | ≤ 10 次/分钟 | 挡扫描与刷量 |
| 每 gameUid 限流 | ≤ 3 次/分钟 | 挡针对单账号的轰炸 |
| 请求体上限 | ≤ 4 KB | 本接口只需要三个短字符串 |
| 米哈游调用超时 | 5 s，**失败不重试** | 防放大 |
| 验证结果缓存 | key = `sha256(cookieToken)`，TTL 60 s | 同一会话重复请求不打上游 |
| 函数并发上限 | CloudBase 侧设小值（如 10） | 防止打满并发拖垮整个环境 |

🔴 **无效请求也要计入 IP 配额**——否则攻击者可以用大量无效请求把正常用户的配额挤掉。

### 5.2 闸 2 · 数据层（挡住"已验证用户的滥用"）

> 🔴 前提：这些约束**必须由服务端强制**。客户端 `PAGE_SIZE=200` 对攻击者无效。

```sql
-- ① 字段长度上限（防单行塞大对象）
ALTER TABLE public.arco_matches
  ADD CONSTRAINT arco_matches_raw_kv_len CHECK (length(raw_kv) <= 4096);

-- ② 批量上限 + 每用户行数配额（语句级触发器 + 转换表，PG 10+）
CREATE OR REPLACE FUNCTION public.arco_guard_matches_insert() RETURNS trigger AS $$
DECLARE
  incoming bigint;
  uids     int;
  total    bigint;
BEGIN
  SELECT count(*), count(DISTINCT cloud_uid) INTO incoming, uids FROM newtab;

  IF incoming > 200 THEN
    RAISE EXCEPTION 'batch too large: % rows (max 200)', incoming;
  END IF;
  IF uids <> 1 THEN
    RAISE EXCEPTION 'batch must target exactly one cloud_uid';
  END IF;

  -- AFTER 触发器：此时新行已可见，total 已含 incoming
  SELECT count(*) INTO total FROM public.arco_matches t
    WHERE t.cloud_uid = (SELECT cloud_uid FROM newtab LIMIT 1);

  IF total > 5000 THEN
    RAISE EXCEPTION 'per-user quota exceeded (max 5000 rows)';
  END IF;

  RETURN NULL;
END $$ LANGUAGE plpgsql;

CREATE TRIGGER arco_matches_guard
  AFTER INSERT ON public.arco_matches
  REFERENCING NEW TABLE AS newtab
  FOR EACH STATEMENT EXECUTE FUNCTION public.arco_guard_matches_insert();
```

- 同样模式套到 `arco_level_stats`（配额建议 500）
- `arco_accounts` 每用户 1 行（已由 `game_uid` 主键保证）
- 🔴 **这些 SQL 是参考实现，必须在控制台 SQL 编辑器里跑通并做一次正/负向测试**（见 §6-6/6-7）

**为什么用触发器而不是 RLS**：RLS 表达不了「计数上限」这种跨行约束。触发器是 PG 里唯一能对"写入规模"设硬闸的地方。

#### 5.2.1 🔴 参考实现的三处**必须修正**（2026-10-11 实作时发现）

1. **函数必须 `SECURITY DEFINER`**。参考实现漏了 —— 默认 `SECURITY INVOKER` 下，函数里的 `count(*)`
   受调用者的 RLS 约束，**只看得到调用者自己那几行** ⇒ 「全表硬闸」形同虚设（永远算不出真实总量）。
   配套要求：函数属主 = 表属主（或具 `BYPASSRLS`），且表**未** `FORCE ROW LEVEL SECURITY`。
   ⇒ 落地前用 `.agent_work/p0-hardening.sql` §0 的预检确证。
2. **空批要放行**。PostgREST 用 `Prefer: resolution=ignore-duplicates`，全为重复行时转换表可能为空
   ⇒ `count(DISTINCT cloud_uid)` = 0 ⇒ 若直接判 `uids <> 1` 会**误报**「batch must target exactly one cloud_uid」。
   必须先 `IF v_incoming = 0 THEN RETURN NULL`。
3. **`cloud_uid` 必须建索引**。RLS 的每条 SELECT/INSERT 与配额计数都落在 `WHERE cloud_uid = ?` 上，
   没有索引就是全表扫 —— 这既是性能问题，也是 T2a 的放大器（让攻击者用极低成本制造极昂贵查询）。
   建议复合索引 `(cloud_uid, game_uid, play_at)`，同时服务 RLS 过滤、配额计数、下行分页。

> ✅ **已实作版本**：`.agent_work/p0-hardening.sql`（含 §0 预检、§1 时间戳列、§2 索引、§3 CHECK、
> §4 守卫函数 + 触发器、§5 落地核对、§6 正负向测试、§7 回滚）；执行说明见
> **`ARCO-云侧P0加固-执行清单.md`**。参考实现用一个共享函数 + `TG_ARGV` 传阈值，避免三份重复。

### 5.3 闸 3 · 平台侧（兜底与可观测）

| 措施 | 说明 |
|---|---|
| 资源配额告警 | CloudBase 控制台设调用次数 / 流量 / 存储的告警阈值 |
| PG 连接数上限 | 防连接耗尽 |
| 备份 | 🔴 **确认已有定期备份**；没有就开。这是"被打挂"之后的最后一道 |
| 出流量监控 | 异常拉取（如某账号短时拉取百万行）应能看出来 |

### 5.4 客户端配合

- ✅ **保留**现有退避（`delay(1000 * n² + jitter)`）与重试上限
- ✅ **保留**同步最小间隔（`PROBE_MIN_INTERVAL` 90 s）——天然限流
- 🆕 新增：收到「配额超限」类错误时，**不要重试**，改为在状态条提示用户（配额是终态错误，重试无意义且会放大）

---

## 6. 验收判据（必须能写成可执行的测试）

| # | 判据 | 怎么测 | 期望 |
|---|---|---|---|
| 1 | 云函数拒绝"拿自己的凭据换别人的票" | 用 **A 的 cookieToken + B 的 gameUid** 调用 | 返回 `game_uid_not_owned` |
| 2 | 云函数拒绝伪造凭据 | 随机字符串当 cookieToken | 返回 `mihoyo_verify_failed` |
| 3 | **APK 里搜不到盐** | Python 扫 dex 字节，搜 `ARCO_CLOUD_SALT` 的值 + 全库高熵串扫描 | 命中 0 |
| 4 | 旧路径已死 | 用旧派生密码打 `/auth/v1/signin` | 失败（账号体系已废弃） |
| 5 | 云函数限流生效 | 同 IP 1 分钟内发 11 次 | 第 11 次被拒 |
| 6 | 批量上限生效 | 直连 PostgREST POST 10000 行 | 被 `batch too large` 拒绝 |
| 7 | 配额上限生效 | 单用户写满 5000 行后继续写 | 被 `per-user quota exceeded` 拒绝，且**客户端有明确提示** |
| 8 | **回归**：功能没被做坏 | 登录 → 同步 → 概览/段位/记录/我的四页 | 全通，数值与改造前一致 |
| 9 | **回归**：跨设备恢复仍零操作 | 清空本地 → 启动 → 自动下行 | 数据回得来（M2 下只保证"本地曾有过"的部分） |

🔴 **判据 3 是本次改造的"验收基准"**——它直接对应 G1。改完必须能贴出「dex 里搜不到盐」的实测输出。

---

## 7. 🔴 必须现场验证的事（**动手前先做，任何一项失败都要改方案**）

| # | 待验证 | 为什么关键 | 失败怎么办 |
|---|---|---|---|
| **1** | 本环境（**PG 模式**）控制台是否有「自定义登录」入口；`/auth/v1/signin/custom` 能否换到 token | 本环境曾踩过"只有 PG、没有文档库"的坑，**不能假设功能齐全** | 回退 §4.6 的 B 方案 |
| **2** | 🔴 **自定义登录返回的 `sub` 与旧账号的 `sub` 是否同一值** | 决定历史云端数据是否"失联"（§4.5） | 做 M1 迁移，或接受 M2 |
| **3** | `getUserGameRolesByCookie` 在**服务端**（非 App 环境）能否调通；需要哪些请求头 | 这是云函数验证链的**唯一支点**；App 能调通 ≠ 服务端能调通（UA / 风控 / 频控） | 改用 `getLTokenBySToken` 先换 ltoken 再查；或改走 UGC 网关（成本高得多） |
| **4** | 云函数 HTTP 触发的鉴权与域名要求 | 决定客户端怎么调 | 按文档配 |
| **5** | PG 是否允许建 `REFERENCING NEW TABLE` 的语句级触发器；`authenticated` 角色是否受其约束 | §5.2 的 SQL 依赖它 | 改用云函数代理写入 |
| **6** | CloudBase 免费额度 / 告警项 | §5.3 | 按实际配置 |
| **7** | `createTicket` 的 ticket 有效期 | 决定客户端缓存策略 | 按实际值调整 |

> 建议：**先把 §7-1/2/3 三件事用 curl + 控制台在半小时内验掉**，再决定是否开工。这三件事决定方案是否成立。

### 7.1 核查进度（2026-10-11 更新）

| # | 状态 | 实测证据 |
|---|---|---|
| **1** | ✅ **已验：本环境自定义登录已启用** | `POST /auth/v1/signin/custom {"provider_id":"custom","ticket":"bogus"}` → **HTTP 400 `无效的自定义登录token`**（provider 被识别且去校验了 ticket）；对照 `{"provider_id":"nope"}` → **HTTP 404 `provider nope not found`**。⇒ 方案成立，**不必回退 §4.6 的 B 方案** |
| **2** | 🟡 **未实测，证据明显倾向「相同」** | ① 旧账号实测：`u261958214` → `sub = 2108002008697171969`，且 JWT 载荷 `sub == user_id`，`/auth/v1/user/me` 亦同 ⇒ **`sub` 就是 CloudBase 内部 uid**。② 用**临时假私钥**签发的 ticket 载荷为 `{"env":…,"uid":"2108002008697171969",…}` ⇒ **票据把 `customUserId` 断言成 `uid`** ⇒ `sub` 极可能就等于 `customUserId`。③ 用假私钥已把链路端到端跑通（服务端报「私钥已过期或私钥不存在」，即按 `private_key_id` 查键并拒绝伪造签名）。**只差真私钥即可定论**，脚本见 `.agent_work/cloud_probe/custom_sub_probe.py` |
| **5** | 🟡 **已转为可执行预检** | `.agent_work/p0-hardening.sql` §0：查 `server_version ≥ 10` + `editor_role == matches_owner`（决定守卫函数能否绕过 RLS 看到全表）。执行 P0 步骤 1 即验 |
| 3 / 4 / 6 / 7 | ⬜ 未做 | — |

### 7.2 🔴 核查中发现的**新事实**（会改施工步骤）

**旧的「用户名 + 密码」登录方式目前是活的** —— 本次用旧派生密码 `POST /auth/v1/signin` **成功**（HTTP 200，返回 `sub`）。后果：

1. **P1 落地时必须去控制台把「用户名密码登录」关掉**，否则盐虽从 APK 移除，旧派生密码通道仍然敞开 ⇒ **T1 依旧未关**。
2. §6 判据 4 现在有了**可执行的改造前基线**：改造前 = HTTP 200 且返回 `sub`；改造后必须 = 失败。
3. 旧账号（`u261958214`，创建于 2026-10-08）与将来的自定义登录账号是**两条独立的用户记录** ⇒
   旧记录上的云端数据（`cloud_uid = 2108002008697171969`）在新身份下不可见（§4.5 的 M1/M2 即由此而来）。

---

## 8. 分期与回退

| 期 | 内容 | 依赖 | 风险 |
|---|---|---|---|
| **P0** | **不依赖云函数的防滥用**：`raw_kv` CHECK、批量上限、行数配额、全表硬闸、`cloud_uid` 索引、平台告警、备份确认 | 仅需 PG SQL 权限 | 低。**建议立刻做**，能立刻压低 T2 |
| **P0.5** | **验掉 §7-1/2/3** | 控制台 + curl | 低。**这是开工闸门** |
| **P1a** | 云函数**只做验证、不发 ticket**（返回 `{ok, gameUid}`），真机联调打通验证链 | §7-3 | 中 |
| **P1b** | 云函数签发 ticket + 客户端切 `/signin/custom` | §7-1/2 | 中 |
| **P1c** | 删除 `CloudCredentials.kt` + `ARCO_CLOUD_SALT` + 对应单测 | P1b 通过 | 低 |
| **P2** | 文档收口：规格 §3.1/§4.2/§12.6.4.4 改写；看板补行；归档 mapping | — | 低 |

**回退点**：P1b 若失败 ⇒ 切 B（只改云函数最后一步 + 客户端换回原接口），**P1a 的验证链完全复用**。

**当前进度（2026-10-11）**

| 期 | 状态 | 交付物 |
|---|---|---|
| P0 | 🟡 **交付已就绪，待你在控制台执行**（约 5 分钟） | `.agent_work/p0-hardening.sql`（幂等·可回滚·自带正负向测试）+ **`ARCO-云侧P0加固-执行清单.md`** |
| P0.5 | 🟡 部分完成：§7-1 ✅ 已实测；§7-2 🟡 证据倾向「相同」，只差真私钥；§7-3 ⬜ 未做 | `.agent_work/cloud_probe/custom_sub_probe.py` + `issue_ticket.js` |
| P1a/P1b/P1c/P2 | ⬜ 未开工 | — |

**不做的事**（防自我扩张）：
- ❌ 不引入 CloudBase SDK（继续纯 HTTP）
- ❌ 不做端到端加密 / 云端密文
- ❌ 不做反调试 / 加固 / root 检测（规格 §3.1）
- ❌ 不做多用户强隔离 / 权限体系（用户已明确「小圈子、没必要」）
- ❌ 不为此改本地数据模型（改动只发生在"云端身份怎么来"这一层）

---

## 9. 与现有文档的关系

| 文档 | 关系 |
|---|---|
| 规格 §3.1.1 / §4.2 / §4.2.1 | 本方案**继承**「凭据与数据分离」与「上行白名单」两条纪律，不改其语义 |
| 规格 §12.6.4.4 | 本方案是其「方案 B / C」的**落地展开**；落地后应把该节改为指向本文 |
| 规格 §12.8 | 新增常量（云函数地址）按该节纪律集中定义 |
| `.document/UGC_CAPABILITY.md` / `.task/progress/T2b.md` | §4.2 验证链的**实测出处**（`getUserGameRolesByCookie` HTTP=200/rc=0） |
| `ARCO-云侧P0加固-执行清单.md` | **本文 §5.2 的落地执行说明**（P0 手工清单：步骤 / 阈值余量表 / 正负向测试 / §7 核查结果 / 回滚） |
| `.agent_work/p0-hardening.sql` | P0 的**可执行 SQL**（幂等、含预检与回滚） |
| `.agent_work/cloud_probe/custom_sub_probe.py` · `issue_ticket.js` | §7-2 的闭合实验（需控制台下载的自定义登录私钥；脚本不含任何秘密） |
| `.agent_work/cloud_probe/p0_guard_probe.py` | P0 闸门的**真路径探针**（用真 token 直连 PostgREST，验证 `authenticated` 角色下同样生效） |

---

## 附：一句话结论

> **G1 靠"把秘密搬到服务端 + 服务端验证米哈游身份"解决；G2 靠"三道闸（云函数限流 / 数据层配额 / 平台告警）"解决。**
> 两者共用同一个新增组件（云函数），而**云函数的验证链只需两个纯 REST 调用**——工程内已有实测出处，不需要在 Node 里重写 protobuf 与 DS 签名。
> 🔴 **开工前必须先验掉 §7 的第 1/2/3 条**。
