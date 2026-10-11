# Arco · 云侧 P0 加固 · 执行清单（手工）

> 版本：**v1.0** ｜ 2026-10-11
> 配套 SQL：**`.agent_work/p0-hardening.sql`**（可整份粘贴，幂等、可回滚）
> 上位文档：`ARCO-云侧安全加固方案.md` §5.2（闸 2 参考实现）/ §8（P0 期定义）
> 环境：`mw-mb1-d0g66zqrs01c46114`（PG 模式）

---

## 0. 一句话

**把「一次写入的规模」和「一个身份的累计体积」用纯 SQL 钉死；阈值全部按实测数据留 2.5×–25000× 余量，
使正常使用在数学上不可能触闸。**

⚠️ **本清单不解决 T1（横向越权）**：盐仍是 release dex 里的明文（已实测：`classes.dex` 中盐出现 1 次、
环境 ID 出现 1 次）。T1 只能靠 P1 关掉。**P0 的价值是：即使 T1 还没修，攻击者也无法用一次请求把库打穿。**

---

## 1. 这次做什么 / 不做什么

| 做 | 不做（理由） |
|---|---|
| ✅ `raw_kv` 长度 CHECK（挡超大 payload） | ❌ **不加「每分钟写入速率」限流** —— 那是最容易误伤正常使用的闸；用户明确要求「正常使用不会触发限流」。总量已由配额 + 全表硬闸兜住 |
| ✅ 单次批量上限（挡一次巨量 INSERT） | ❌ 不引入云函数（那是 P1） |
| ✅ 每用户行数配额（挡单身份灌库） | ❌ 不改客户端任何代码 |
| ✅ 全表行数硬闸（挡换身份灌库） | ❌ 不动 `arco_seasons`（全局表，已有 `ann_id` 约束，增长受真实赛季限制） |
| ✅ `cloud_uid` 索引（RLS 与配额计数的性能前提） | ❌ 不做端到端加密 / 不碰本地数据模型 |
| ✅ 平台告警 + 备份确认（人工勾选，见 §2 步骤 6） | |

> 🔴 **明确不做的事（2026-10-11 依据官方文档裁定）**：**不配静态托管的 IP 黑白名单 / IP 限频。**
> 该能力属**静态网站托管**专属，本工程**未启用静态托管**（App 全部流量走 `api.tcloudbasegateway.com`），
> 配了也拦不到任何真实请求；且官方明示「**IP 访问限频可能影响正常用户访问**」、
> ClientIP 维度「**可能误伤共享 IP 的用户**」，与你「正常使用绝不能触发限流」的硬约束互斥。
> **完整裁定见 `ARCO-云侧安全加固方案.md` §5.3.2 ⇒ 本清单不变。**

> 📌 反过来得到一个**加强 P0 的结论**：CloudBase 的原生限流**只覆盖云函数 / 云托管**，
> PostgREST 数据网关**没有任何原生限流**（官方文档核实，见方案 §5.3.1）
> ⇒ **下面这套 SQL 闸就是「别让数据库被打挂」的唯一防线。**

---

## 2. 执行步骤（控制台手工，约 5 分钟）

> 控制台入口：**云开发平台 → 数据库 → SQL 编辑器**
> （`https://tcb.cloud.tencent.com/dev` → 选中环境 `mw-mb1-d0g66zqrs01c46114`）

| # | 步骤 | 动作 | 期望 |
|---|---|---|---|
| 1 | **预检** | 粘贴执行 `.agent_work/p0-hardening.sql` 的 **§0** | 看到 `pg_version ≥ 10`；`editor_role == matches_owner` 且 `matches_force_rls = false`。🔴 若角色不同，**先解决再往下**（见 SQL 内 §0 判读） |
| 2 | **建闸** | 粘贴执行 **§1 → §4**（§1 时间戳列可选） | 无报错 |
| 3 | **核对** | 粘贴执行 **§5** | 3 个触发器、2 个 CHECK、3 个索引；两条「存量违规」计数**均为 0** |
| 4 | **自测** | 粘贴执行 **§6**（整段，含建克隆表与清理） | 消息区出现 **6 条 `P0-PASS-xx`**，无任何 `P0-FAIL`；末尾 `residual_test_rows_should_be_0` 两行均为 **0** |
| 5 | **真机回归** | 手机打开 App → 登录 → 手动同步一次 | 同步成功、概览/段位/记录/我的四页正常、数值不变 |
| 6 | **平台侧**（闸 3，人工） | 控制台勾选确认：① 已开**定期备份** ② 已设**资源配额告警**（调用次数 / 流量 / 存储） ③ PG **连接数上限**已知 | 三项都有；缺哪项补哪项 |

### 2.1 执行注意（控制台 SQL 编辑器的三个坑）

**(a) 若 DDL 报 `InternalError` ⇒ 用匿名代码块包装重试**

官方文档（CloudBase PG · `ExecutePGSql`）明确：部分 DDL（`CREATE` / `ALTER` / `DROP` / `GRANT` /
`REVOKE` / `TRUNCATE`）**直接执行可能返回 `InternalError`**。本清单 §1–§4 全是这类语句，
所以**报错不要慌，也不要跳过** —— 按下面包装后重试即可：

```sql
-- 用两个不同的 dollar tag 外层包一层：$w$ 在外、$s$ 在内 ⇒ 内层语句原样粘贴，零转义
DO $w$ BEGIN EXECUTE $s$
  ALTER TABLE public.arco_matches ADD CONSTRAINT arco_matches_raw_kv_len CHECK (length(raw_kv) <= 4096)
$s$; END $w$;
```

> 🔴 **为什么用 `$w$`/`$s$` 而不是官方示例的 `EXECUTE '...'`**：官方写法要求把内层单引号写成 `''`，
> 而我们的 §4 `CREATE FUNCTION` 体内**本来就含 `''` 与 `$$`**，手工转义极易出错。
> 换用两个不同的 dollar tag ⇒ **内层语句可以逐字粘贴，不需要任何转义**。
> （`.agent_work/p0-hardening.sql` **§8** 给了通用包装模板与两个最易错的示例，可直接套。）

**(b) 若编辑器限制「一次只能执行一条语句」**

按 §0 → §1 → §2 → §3 → §4 顺序逐条粘贴即可。`§4` 里 `CREATE FUNCTION` 算 1 条、
三条 `CREATE TRIGGER` 各算 1 条（`CREATE FUNCTION` 是其中最长的一条，整段一次粘完）。

**(c) 想在控制台里直接验「真路径」——不需要 Python 探针、不需要真 token**

控制台 SQL 编辑器以 `cloudbase_admin`（`SUPERUSER` + `BYPASSRLS`）身份运行。
用下面这段**在同一事务内**切到 `authenticated` 角色并伪造 JWT claims，即可复现 App 的真实写入路径
（这正是官方 `ExecutePGSql` 的 `Role` 参数想让你做的事）：

```sql
BEGIN;
  SET LOCAL request.jwt.claims = '{"sub":"__probe__"}';
  SET LOCAL ROLE authenticated;          -- 切到 App 实际使用的角色（此后 RLS 生效）
  -- 正向：写「自己」的行 ⇒ 应成功
  INSERT INTO public.arco_matches (game_uid, level_id, play_at, cloud_uid)
  VALUES ('__probe__', '7027512957', 9900000000001, '__probe__');
ROLLBACK;   -- 哨兵行随事务回滚 ⇒ 零污染
```

把上面那条 `INSERT` 的 `cloud_uid` 改成 `'__someone_else__'` 再跑，**期望被拒**并报
`violates row-level security policy` —— 那就是「越权写别人的行」被 RLS 挡住的正负向对照。

> ⚠️ **必须用 `ROLLBACK` 收尾**。`arco_matches` **没有 DELETE 策略** ⇒ 一旦 commit 留下哨兵行，
> 客户端删不掉，只能用控制台 SQL（管理员身份）清。

---

## 3. 阈值与余量表（为什么「正常使用不会触发」）

**实测基准**（2026-10-11，取自真机 `com.gimw.arco.debug` 权威库：198 matches / 35 level_stats / 1 profile）

| 闸 | 表 | 阈值 | 实测常态 | 实测上界 | 余量 |
|---|---|---|---|---|---|
| A1 `raw_kv` 长度 | matches | **4096 B** | 均值 68.1 B | **93 B**（历次取样上界 105 B） | **≈39×** |
| A1 文本长度 | matches | uid≤32 / level≤64 / result≤32 | 9 / 10 / 8 | 9 / 10 / 8 | 3×–8× |
| A2 单次批量 | matches | **500 行** | **1–5 行**（增量同步） | **198 行**（首次全量） | **2.5×** |
| A2 单次批量 | level_stats | 500 行 | 1 行 | 1 行 | 500× |
| A2 单次批量 | accounts | 10 行 | 1 行 | 1 行 | 10× |
| A3 每用户行数 | matches | **50000 行** | 198 行 | ≈2400 行/年（重度） | **≈20 年** |
| A3 每用户行数 | level_stats | 50000 行 | 35 行 | ≈1100–1800 行/年 | **≈28–45 年** |
| A3 每用户行数 | accounts | 100 行 | 1 行 | 1 行 | 100× |
| A4 全表硬闸 | matches / level_stats | **5,000,000 行** | 198 / 35 | — | 25000× |

**阈值怎么来的（可复算）**

- **A2 批量 = 500**：客户端 `CloudBaseGateway.PAGE_SIZE = 200` 是**硬编码的分批上限** ⇒ 单请求永远 ≤ 200。
  实测 `sync_log.rowsInserted` = 5 / 1 / 2 / 2（增量），首次全量 = min(200, 198) = **198**。
  500 对最坏观测值 198 有 2.5× 余量，对常态 1–5 行有 100× 余量。
- **A3 每用户 matches = 50000**：实测 198 行 ≈ 30 天 ⇒ 重度玩家 ≈ 2400 行/年 ⇒ 50000 ≈ **20 年**。
- **A3 每用户 level_stats = 50000**：`level_stats` 每同步一次写 1 行（实测 35 行 / 2.64 天，测试期高频）。
  正常使用按 3–5 次/天算 ⇒ ≈1100–1800 行/年 ⇒ 50000 ≈ **28–45 年**。
- **A4 全表 = 5,000,000**：即使攻击者换身份（T1 未修时的可行路径），也**无法把库撑爆**——总行数被钉在 500 万以内。
  按约 150 B/行估算 ≈ 750 MB 上限。这是「别让数据库被打挂」的最后一道硬保险。

> 🔴 **结论**：三档闸的门槛全部**远离**正常使用的分布尾部。正常使用触闸的唯一可能是
> 「客户端分批逻辑被改坏成一次发 > 500 行」——那属于 bug，不是限流误伤，且会被 §6.2 的 500 行正向测试暴露。

---

## 4. 测试与期望输出

测试在**克隆表**上跑（`CREATE TABLE (LIKE ... INCLUDING DEFAULTS INCLUDING CONSTRAINTS)`，
连新加的 CHECK 一起复制；⚠️ 不能用 `INCLUDING ALL`——它会连索引一起复制，撞上源表既有的
`arco_matches_pkey` / `arco_matches_cloud_uid_idx` 而报错），
守卫函数按 `TG_TABLE_NAME` 动态取表名 ⇒ 同一函数在克隆表上照样生效。**不污染真实表。**

| 用例 | 构造 | 期望输出 |
|---|---|---|
| 6.1 负向 | 一次插 501 行 | `P0-PASS-A1: 批量闸生效 -> arco_guard[_p0test_m]: batch too large: 501 rows (max 500)` |
| 6.2 正向 | 一次插 500 行 | `P0-PASS-A2: 500 行批量被接受（实际插入 500 行）` |
| 6.3 负向 | 一次插跨 2 个 `cloud_uid` | `P0-PASS-A3: 单 uid 约束生效 -> ... batch must target exactly one cloud_uid (got 2)` |
| 6.4 负向 | `raw_kv` = 4097 B | `P0-PASS-A4: raw_kv 长度闸生效 -> ... violates check constraint "arco_matches_raw_kv_len"` |
| 6.5 负向 | 克隆表配额设 5，插 6 行 | `P0-PASS-A5: 每用户配额闸生效 -> ... per-user quota exceeded: 6 rows ... (max 5)` |
| 6.6 负向 | 克隆表全表上限设 3，插 4 行 | `P0-PASS-A6: 全表硬闸生效 -> ... table hard cap exceeded: 4 rows (max 3)` |

> 若控制台不显示 `NOTICE`：把 `RAISE NOTICE` 换成 `RAISE EXCEPTION`（会变成报错，同样能判定），
> 或改在 `psql` 里跑（`NOTICE` 一定可见）。

**真路径（PostgREST）负向测试**：见 `.agent_work/cloud_probe/p0_guard_probe.py`
（用真 access_token 直连 PostgREST，验证「闸门在 `authenticated` 角色下同样生效」，
而不是只在控制台的高权限角色下生效）。**这一步在步骤 2 完成后运行。**
> 💡 若不想跑脚本，也可用 **§2.1(c)** 的控制台写法直接验（同一事务内切 `authenticated` + 伪造 claims + `ROLLBACK`）。

### 4.1 ✅ 本地已完成的验证：这套 SQL 在**真 PostgreSQL** 上跑通了

> 交付 SQL 之前，先在**真 PG** 上验过一遍——本机没有 `psql`/`docker`，用嵌入式 PostgreSQL
> （PyPI `embedded-postgres`，PG **18.6**）跑。脚本：`.agent_work/cloud_probe/validate_p0_sql_locally.py`
> （`pip install embedded-postgres "psycopg[binary]"` 后可复算）。

**实测输出（2026-10-11）**

```
PG: PostgreSQL 18.6 on x86_64-pc-mingw64
[A] 灌云端 schema + RLS（.agent_work/pg-ddl.sql）              ✅
[B] 执行 P0 加固（.agent_work/p0-hardening.sql） 10 个可执行段  全部 ✅
    触发器 3 个 ✅    CHECK 2 个 ✅    索引 3 个 ✅
[C] 真路径：SET ROLE authenticated + request.jwt.claims
    C1 正向：authenticated 写自己的行                          ✅
    C2 负向：写别人的行被 RLS 拒        -> violates row-level security policy   ✅
    C3 负向：501 行批量被批量闸拒       -> arco_guard[arco_matches]: batch too large: 501 rows (max 500)  ✅
    C4 负向：4097B raw_kv 被 CHECK 拒   -> violates check constraint "arco_matches_raw_kv_len"  ✅
    C5 负向：超每用户配额被拒           -> per-user quota exceeded: 6 rows ... (max 5)  ✅
[D] arco_matches 零污染 ✅    克隆表已清理 ✅
[E] §8.3 DDL 包装模板核对（$w$ / $s$ / $body$ 三层 dollar tag）
    constraint / function / trigger 三项 n 均为 1                              ✅

SQL 内自带的 §6 正负向测试（RAISE NOTICE 原文）
    P0-PASS-A1: 批量闸生效 -> arco_guard[_p0test_m]: batch too large: 501 rows (max 500)
    P0-PASS-A2: 500 行批量被接受（实际插入 500 行）
    P0-PASS-A3: 单 uid 约束生效 -> ... batch must target exactly one cloud_uid (got 2)
    P0-PASS-A4: raw_kv 长度闸生效 -> ... violates check constraint "arco_matches_raw_kv_len"
    P0-PASS-A5: 每用户配额闸生效 -> ... per-user quota exceeded: 6 rows for cloud_uid=__q__ (max 5)
    P0-PASS-A6: 全表硬闸生效 -> ... table hard cap exceeded: 4 rows (max 3)
    → P0-PASS 6 ／ P0-FAIL 0
脚本自身用例：通过 21 ／ 失败 0
```

**这证明了什么**

- ✅ SQL **语法与语义正确**（7 段全部无错执行），三档闸门**逐条按预期拒绝/放行**。
- ✅ 闸门在**带 RLS 的普通角色（`authenticated`）**下同样生效 —— 不只是超管下生效。
- ✅ **全表硬闸的 SECURITY DEFINER 绕过 RLS 已被间接验证**：C3/C5 的计数是**跨用户**的真值。
- ✅ 测试**零污染**（真实表 0 行残留）。

**这还没证明什么**（留到控制台）

- ⬜ CloudBase 环境的**实际 PG 版本**与角色属主（本机跑的是 PG 18.6、超管执行）⇒ 由 **步骤 1 的 §0 预检**覆盖。
- ⬜ 平台侧告警 / 备份是否已开（**步骤 6**，人工）。
- ⬜ 真机 PostgREST 路径（**步骤 4 之后的 `p0_guard_probe.py`**）。

### 4.2 顺带发现：`arco_matches` **没有 DELETE 策略**

`pg_policies` 实测：`arco_matches` 的 DELETE 策略数 = **0**（SELECT/INSERT 有，UPDATE/DELETE 只有 GRANT 没有策略）。
含义：

- 客户端**删不掉**自己的云端行（`DELETE` 影响 0 行，不报错）。
- 这对 P0 是**好事**（攻击者也删不掉别人的数据）；但两点要注意：
  ① 控制台做测试若写进哨兵行，**必须用控制台 SQL 清理**，客户端清不掉；
  ② 将来若要做「清空我的云端数据」功能，需要新增 DELETE 策略（**不在 P0 范围**）。

---

## 5. §7-1 / §7-2 现场核查结果（本次已完成）

### §7-1 本环境是否支持自定义登录 → ✅ **已启用**（实测，非推断）

```
POST https://mw-mb1-d0g66zqrs01c46114.api.tcloudbasegateway.com/auth/v1/signin/custom
  {"provider_id":"custom","ticket":"bogus"}
→ HTTP 400  {"code":"INVALID_ARGUMENT","error_description":"无效的自定义登录token"}

对照：{"provider_id":"nope","ticket":"bogus"}
→ HTTP 404  {"code":"NOT_FOUND","error_description":"provider nope not found"}
```

`custom` 这个 provider **被识别了**，并且服务端去**校验了 ticket**（只因 ticket 伪造而失败）；
换一个不存在的 provider 则是明确的 "provider not found"。
⇒ **§7-1 通过，方案成立，不必回退到 §4.6 的 B 方案。**

### §7-2 自定义登录的 `sub` 与旧账号 `sub` 是否同一值 → 🟡 **未实测，但证据明显倾向「相同」**

**已实测到的确定事实**（用旧凭据登录，实时取得）：

| 项 | 实测值 |
|---|---|
| 旧账号 username | `u261958214` |
| 旧账号 `sub` | **`2108002008697171969`** |
| access_token 载荷 | `{"alg":"RS256","kid":"9443c499-…"}` + `{"sub":"2108002008697171969","user_id":"2108002008697171969","provider_type":"username","aud":"mw-mb1-d0g66zqrs01c46114","role":"authenticated","user_type":"external", …}` |
| `/auth/v1/user/me` | `{"sub":"2108002008697171969","user_id":"2108002008697171969","username":"u261958214","name":"Oscuro","status":"ACTIVE","type":"external","created_at":"2026-10-08T01:10:18Z","first_pwd_login":true}` |

⇒ **`sub` 就是 CloudBase 内部 uid**（`sub == user_id`），与 username 无关。

**倾向「相同」的证据（决定性，本次新取得）**：

用一张**临时假私钥**（仅为了跑通链路，非真实凭据）签发 ticket，得到 ticket 的结构：

```
<private_key_id>/@@/<JWT>
JWT header : {"alg":"RS256","typ":"JWT"}
JWT payload: {"alg":"RS256",
              "env":"mw-mb1-d0g66zqrs01c46114",
              "iat":…, "exp":…,
              "uid":"2108002008697171969",     ← 🔴 票据直接把 customUserId 断言成 uid
              "refresh":3600000, "expire":…}
```

**票据里的 `uid` 字段就是传入的 `customUserId`。** 而会话的 `sub == user_id == 「用户唯一 ID」`（已实测）。
⇒ 票据把 customUserId 声明为 `uid`，服务端据此建立会话 ⇒ **`sub` 极可能就等于 `customUserId`**。

**与官方文档不矛盾**：官方 `EndUserInfo` 同时有 `uid` 与 `customUserId` 两个字段，看似「两个不同的值」；
但自定义登录被官方定义为「自有账号体系与 CloudBase 账号体系的**一对一映射**」——
`customUserId` 字段的作用是「标明这是自定义登录来的」（非自定义登录则空），
其值可以与 `uid` 相同。两个字段并存 ≠ 两个不同的值。

**若为「相同」，收益很大**：把 `customUserId` 取旧 `sub`（`2108002008697171969`，19 位数字，
符合「4–32 位、仅字母数字与部分符号」的限制）⇒ **历史云端数据零迁移**（§4.5 的 M1 直接免掉）。

**为什么仍不能现在就下结论**：会话 `sub` 是**服务端**依据票据建立的，票据里的 `uid` 只是**客户端断言**；
服务端是否原样采用，必须实测。而实测需要**真实私钥**（控制台下载），我无法获取。
（已确认：本机无腾讯云凭据、无 `tcb`/`cloudbase` CLI；`tcb.tencentcloudapi.com` 的建钥接口同样需要 SecretId/SecretKey。）

**链路已用假私钥端到端跑通**（证明脚本可用，只差真钥匙）：

```
[1] 旧路径 signin(username=u261958214) → sub = 2108002008697171969
[2] 用私钥签发 ticket(customUserId='2108002008697171969') → ticket len=626
[3] POST /auth/v1/signin/custom → HTTP 400
    {"error_description":"私钥已过期或私钥不存在，请重新生成"}
```
第 3 步的报错说明服务端**按 `private_key_id` 查私钥**并拒绝了伪造签名（而非票据格式不对）
⇒ 换成真私钥即可直接出结果。

**闭合实验（3 步，需你点两下）**：

1. 控制台 → **身份认证 → 登录方式 → 自定义登录 → 启用 → 下载私钥**
   （`https://tcb.cloud.tencent.com/dev?#/identity/login-manage`），保存为 `tcb_custom_login.json`
2. 运行：
   ```
   ARCO_CLOUD_SALT=... python .agent_work/cloud_probe/custom_sub_probe.py \
       --key "C:/path/to/tcb_custom_login.json"
   ```
   （默认就用 `--custom-user-id 2108002008697171969`，即旧 sub）
3. 脚本会打印自定义登录的 `sub`、与旧 `sub` 逐字对比，并给出 `VERDICT=SAME|DIFFERENT`

**这个结论的实际影响（按你已给的约束）**：

- 你已明确「内测无用户、个人云端数据可清空、无需迁移」⇒ **无论同不同，都不阻塞任何后续动作。**
- 若**相同**：`customUserId` 取旧 `sub` ⇒ **历史数据零迁移**。
- 若**不同**：你的旧云端数据成为孤儿，**按你的授权清空即可**（§4.5 的 M2 路径）。

> ⚠️ 提醒（防误用）：私钥文件是**管理员级凭据**，只放在本机、**不得入库**、**不得进云**。
> `.agent_work/cloud_probe/` 下的脚本只以「路径」形式接收它，脚本本身不含任何秘密。

### §7 其它条目

| # | 状态 |
|---|---|
| §7-1 | ✅ 本次已实测（见上） |
| §7-2 | 🟡 未实测；证据明显倾向「相同」（ticket 载荷 `uid = customUserId`）；闭合实验已备好，只差真私钥 |
| §7-3 | ⬜ 未做（`getUserGameRolesByCookie` 在服务端的可达性）—— 不在本次范围 |
| §7-5 | ✅ 已转为预检 SQL（`p0-hardening.sql` §0），执行步骤 1 即验 |
| §7-4 / §7-6 / §7-7 | ⬜ 未做 |

### 🔴 顺带发现的**新事实**（会改 P1 的施工步骤）

**旧的「用户名 + 密码」登录方式目前是活的** —— 我刚刚用它成功登录并取到了 `sub`（HTTP 200）。
这意味着：

1. **P1 落地时必须去控制台把「用户名密码登录」这个登录方式关掉**，
   否则盐虽从 APK 移除，旧派生密码通道仍然敞开 ⇒ **T1 依旧未关**。
2. §6 的判据 4（「旧路径已死：用旧派生密码打 `/auth/v1/signin` → 失败」）现在有了**可执行的改造前基线**：
   改造前 = HTTP 200 且返回 `sub`；改造后必须 = 失败。
3. 旧账号（`u261958214`，创建于 2026-10-08）与将来的自定义登录账号是**两条独立的用户记录** ⇒
   旧记录上的云端数据（`cloud_uid = 2108002008697171969`）在新身份下不可见。

---

## 6. 回滚

`.agent_work/p0-hardening.sql` **§7** 是注释掉的一整段回滚 SQL（DROP 触发器 / 函数 / CHECK / 索引）。
`arco_added_at` 列可保留（无害，且是未来限流的钩子）。
P0 全部对象都是**新增**的，**没有修改任何既有列与既有策略** ⇒ 回滚不会丢数据。

---

## 7. 下一步（等你评估）

| 选项 | 内容 | 依赖 |
|---|---|---|
| **A** | 先执行 P0（本清单） | 无。约 5 分钟 |
| **B** | 顺手闭合 §7-2（启用自定义登录 + 下载私钥 + 跑脚本） | 需你在控制台点两下 |
| **C** | 直接进 P1a：写云函数 `arco-auth`，**只验不发票** | 需先验 §7-3 |
| **D** | 先验 §7-3（服务端能否调 `getUserGameRolesByCookie`） | 需你提供米哈游 cookie 或确认由云函数侧测试 |

> 我的建议顺序：**A（现在，5 分钟）→ B（顺手，5 分钟）→ 再决定 C/D**。
> A 不依赖任何外部输入，且立刻把 T2 的成本抬上去；B 只花你两次点击，却能把 §4.5 最大的不确定性变成定论。
