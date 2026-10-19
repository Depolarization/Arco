# Windows 安全审计（第二轮）· 主代理线上复核

> 2026-10-19 18:20 ~ 18:25，**直连线上库**（Supabase `auvlvmmvelfdovwbhlvv`）与**真实匿名/认证请求**复核
> 子代理报告 `.task/progress/WIN-SEC-AUDIT2.md` 的结论。子代理按纪律「未连线上库」，其 RLS/GRANT 结论全部来自
> `.agent_work/*.sql` 文本，且它自己标注 `pg-ddl.sql` 是**过期快照**（环境 ID 不同）。
> 本节用线上 `pg_policies` / `information_schema` / 实际 HTTP 请求把「未定」项钉死，并**修正 1 条、加重新定级 1 条**。

---

## 一、用线上事实确认的（子代理结论成立）

### V1 🔴 `arco_matches` 的 INSERT 策略**没有** `cloud_uid ↔ game_uid` 绑定 —— 成立

线上 `pg_policies`：

| 表 | INSERT 策略 | with_check |
|---|---|---|
| `arco_matches` | `arco_matches_insert_own` | `cloud_uid = (current_setting('request.jwt.claims',true)::json->>'sub')` |

⇒ 只校验「写进自己名下」，**不校验 game_uid 是否属于自己**。攻击者可 POST 一行
`cloud_uid=<自己>, game_uid=<受害者>`，污染其同玩者战绩墙；且 `arco_submit_ladder_score` 取
`max(play_at) FROM arco_matches WHERE game_uid=v_uid`（不过滤 cloud_uid）⇒ 可把别人的天梯
`updated_at` 顶到未来（`ON CONFLICT ... GREATEST` 会固化）。**子代理 A.1.1 的定级与推理成立。**

### V2 🔴 天梯分数服务端零校验 —— 成立

`arco_submit_ladder_score` 只有：claims 非空、`p_season` 长度 1..64、`p_score ∈ [0,1000000]`、
`arco_accounts` 归属反查、行数配额；**没有任何与 `arco_matches` 的一致性比对**。
⇒ 不改包、不读算法，直接 `POST /rest/v1/rpc/arco_submit_ladder_score {"p_score":1000000}` 即可登顶。

### V3 🟡 「任何登录用户可以伪造赛季行」—— 成立（且 anon 被挡住，需更正口径）

线上 `pg_policies`：`arco_seasons_insert` 的 `roles = {authenticated}`、`with_check = true`。

实测（`SET LOCAL ROLE` + `RAISE EXCEPTION` 强制回滚，**零残留**）：

| 角色 | 结果 |
|---|---|
| `anon` | ❌ `42501 new row violates row-level security policy`（**无策略 ⇒ 被挡**） |
| `authenticated` | ✅ 插入 `9.9-probe` **成功**（仅被 `arco_seasons_key_chk` 的格式正则约束：`^[0-9]+\.[0-9]{1,3}-[^[:cntrl:]]{1,40}$`，攻击者轻易满足） |

⇒ 结论同子代理 A.1.2，但**把「任何用户」收紧为「任何已登录用户」**；anon 不可写。
后果仍成立：赛季窗口是 `simulate` 的输入 ⇒ 投毒即全端段位错乱；且客户端下行 `seasons` 无显式 limit。

---

## 二、🔴 子代理漏掉的一条（本轮实测发现，已修）

### `arco_public_games` 是可自动更新视图 + 未设 `security_invoker` + 未收回 DML ⇒ **已登录用户可改任何人的对局**

线上事实：

| 项 | 值 |
|---|---|
| `pg_class.relkind` | `v`（视图），owner = `postgres` |
| `reloptions` | `null`（**没有** `security_invoker=true`） |
| `information_schema.views.is_updatable` | **YES** |
| 视图定义 | `SELECT play_at, game_uid, result_raw FROM arco_matches`（简单视图 ⇒ 自动可更新） |

实测（全部为**无害探针**：0 行匹配 / 被 NOT NULL 挡下 / DO 块内强制回滚）：

| 探针 | 结果 | 说明 |
|---|---|---|
| `anon` INSERT 视图（带 `return=representation`） | `42501 permission denied for view` | 真因是 anon **没有 SELECT**（RETURNING 需要它），不是 DML 被拒 |
| `anon` INSERT 视图（`return=minimal`） | `23502 null value in column "cloud_uid"` | 🔴 **权限层已放行**，只是视图不暴露 `cloud_uid` 才被 NOT NULL 挡下 —— **这是巧合，不是设计** |
| `anon` PATCH / DELETE（0 行匹配） | `42501` | 因缺 SELECT，过滤器无法解析 ⇒ 被挡 |
| `authenticated` `UPDATE public.arco_public_games SET result_raw=result_raw WHERE game_uid='__nope__'` | **通过**（0 行，随后被我 `RAISE` 回滚） | 🔴 **已登录用户可改任意行的 `play_at` / `result_raw`**，以属主身份执行 ⇒ **绕过基表 RLS** |

⇒ 定级 🔴：任何拿到 JWT 的玩家都能篡改**所有人**的对局结果与时间戳（进而影响同玩者战绩墙、
`arco_public_games` 公开数据、以及他人天梯 `updated_at`）。这比 A.1.1 更直接——A.1.1 只能「加自己的假行」，
这条能「改别人的真行」。

### 已执行的修复（迁移 `revoke_dml_on_public_games_view`）

```sql
REVOKE INSERT, UPDATE, DELETE, TRUNCATE, REFERENCES, TRIGGER
  ON public.arco_public_games FROM anon, authenticated;
```

- 安全前提：客户端**只 SELECT** 该视图（`CloudBaseGateway.TABLE_PUBLIC_GAMES`，`CloudBaseHttp.ALLOWED_TABLES`
  里仅用于查询），全仓无任何写入该视图的代码 ⇒ **零功能影响**。
- 修后复核：`has_table_privilege` → `anon: sel=f ins=f upd=f` / `authenticated: sel=t ins=f upd=f` ✅；
  重放 `authenticated` 的 UPDATE 探针 → `42501 permission denied for view` ✅（READ 仍正常）。

---

## 三、还没修、需要你裁决的两条（附现成 SQL）

### R1 🔴 `arco_matches` 加 `cloud_uid ↔ game_uid` 绑定触发器

```sql
CREATE OR REPLACE FUNCTION public.arco_matches_guard_owner() RETURNS trigger
LANGUAGE plpgsql SET search_path = public, pg_temp AS $$
BEGIN
  IF NEW.cloud_uid <> 'u' || NEW.game_uid THEN
    RAISE EXCEPTION 'arco_matches: cloud_uid/game_uid mismatch'
      USING ERRCODE = 'insufficient_privilege';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER arco_matches_owner_bind BEFORE INSERT ON public.arco_matches
  FOR EACH ROW EXECUTE FUNCTION public.arco_matches_guard_owner();
```

**风险（为什么我没有直接做）**：若存在「账号 A 的对局被用账号 B 的票上传」的窗口（切号时
`UploadMerger` 是全局单例、`pendingCloud` 按当前 uid 取数），该触发器会让**整批写入被拒** ⇒ 静默丢数据。
必须先量「现网是否已存在 `cloud_uid <> 'u'||game_uid` 的行」，再决定是硬拒还是只告警。

### R2 🟡 `arco_seasons` 收掉 `authenticated` 的 INSERT

赛季数据只有运维/抓取流程写，**客户端没有任何写入该表的代码**（`CloudBaseGateway` 只 `pagedSelect`）。
最小修 = `REVOKE INSERT ON public.arco_seasons FROM authenticated;` 并删掉 `arco_seasons_insert` 策略。
风险：若将来要做「客户端抓赛程自动入库」，得改回走 RPC / service_role。

### R3 🟡 天梯分收口（长期）

见子代理 §A.4 / §B.4：唯一有牙齿的做法是服务端用 `arco_matches` 重算后比对。
内测期可先加粗闸（`p_score <= 该账号已记录对局数 × 单局最大增量`）。

---

## 四、对子代理报告的两处口径修正

1. **A.1.2 的「任何登录用户」→「任何已登录（authenticated）用户」**；anon 实测被 RLS 挡（子代理未测，只看了策略文本）。
2. **关于 `arco_public_games`**：子代理写「anon 已 `REVOKE`」——不准确。线上 `role_table_grants` 显示
   anon 仍持有 INSERT/UPDATE/DELETE/TRUNCATE/REFERENCES/TRIGGER（**只有 SELECT 被收回**）。
   正因为它缺 SELECT，UPDATE/DELETE 才「意外」被挡；而 `authenticated` 有 SELECT，于是**畅通**。
   这也是本节第二部分那条 🔴 的直接成因。

---

## 五、举证边界

- 本节所有结论都是**线上实测**（SQL + HTTP），与子代理的纯静态结论互相独立。
- 未做：`authenticated` 真实 JWT 的端到端写请求（本机凭据当前被 arco-auth 判 401，见主报告）；
  因此「已登录用户改他人对局」是**用 `SET LOCAL ROLE authenticated` 在库内等价复现**，不是走 HTTP。
- 所有写探针均在 `DO` 块内 `RAISE EXCEPTION` 强制回滚或匹配 0 行，**线上零残留**（已复检行数未变）。
