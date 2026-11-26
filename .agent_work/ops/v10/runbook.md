# v11「纯签名机」运维手册（2026-11-19 · B 方案执行后）

> 前置阅读：`docs/ARCO-v10.1-后端复查与运维决策-2026-11-19.md`（B 方案决策与残余风险）、
> `docs/ARCO-接手必读-红线与事故档案.md` A13（删除事故与铁律）。
> **现库状态（M4 已执行）**：`arco_auth_binding` / `arco_usage_daily` 及全部相关函数已删除；
> 天梯 RPC 已恢复无闸版；`arco-auth` 线上 = v11（纯签名机，版本 22）；
> `ARCO_USAGE_SALT` 已从云端与本机用户环境变量删除。
> 归档：`m4_remove_gate_binding_usage.sql`、`archived_usage_functions.json`、
> `archived_tables_meta.json`、`arco-auth_v11_index.ts`、`arco_stats.py.archived`。

## 1. 术语与现状口径

- **签发**：`arco-auth` 只校验 body 形状（cookieToken 8–256、accountId 6–20 位数字、
  gameUid 6–12 位数字），通过 build 闸后签发 `sub=u<gameUid>` 的 12h ES256 JWT。
  **无 av / attested claim**。请求里的 `evidence` 字段被完全忽略（仅为旧客户端兼容）。
- **身份锚点**：服务端不再有。归属校验由客户端 `MihoyoPreflight` 在设备侧直连米哈游完成；
  服务端按用户明确接受的残余风险运行（报告 §3.4）。
- **build 闸**：`ARCO_MIN_BUILD=63` 不变；旧于 63 的 build 返回 503 `update_required`。
- **遥测**：`arco_client_events` + `arco_client_event_bump` 保留（明文 uid、anon 可调、日限 50、
  90 天清理）。usage 表/函数/盐已不存在。
- **天梯**：`arco_submit_ladder_score` 无 av 闸；钳位公式（`base ± 80 × 赛季内对局数`）不变。
  **所有 UID 自动可提交，无需任何人工解锁。**

## 2. 已失效的历史章节（v10）

| 原章节 | 状态 |
|---|---|
| §2 人工解锁 `arco_admin_verify_binding` | **函数与表均已删除，失效** |
| §3 人工撤销 `arco_admin_revoke_binding` | **函数与表均已删除，失效** |
| §4 再锚定程序（ARCO_UPSTREAM_VERIFY） | **整条链路已删除，失效** |
| 监控 SQL a/b（usage / binding） | **表已删除，失效** |

> 历史正文可从 git 历史与 `docs/ARCO-换票下放v10-零上游改造方案-2026-11-19.md` 查阅。
> **不要**再尝试创建/恢复这些表与函数；恢复任何一道闸都必须同时恢复整套绑定链，
> 否则所有 v11 票都无 `av`，闸等于不生效。

## 3. 滥用处置（伪造行 / 刷榜）

B 方案下天梯从「防伪」降级为「诚实玩家自证 + 事后治理」。发现异常时的处置：

```sql
-- ① 先核对命中行（A13 铁律：破坏性 SQL 先 SELECT count(*)）
SELECT count(*) FROM public.arco_matches WHERE game_uid = '<uid>';
SELECT count(*) FROM public.arco_ladder_scores WHERE game_uid = '<uid>';

-- ② 删除伪造对局行（🔴 必须带 game_uid 专属谓词；先备份到 .agent_work/ops/）
DELETE FROM public.arco_matches WHERE game_uid = '<uid>';

-- ③ 作废该 uid 的榜分（删除后客户端下次同步会按真实对局重建）
DELETE FROM public.arco_ladder_scores WHERE game_uid = '<uid>';
```

其他手段：
- **封禁某个 build 版本**：提高 `ARCO_MIN_BUILD`（全局闸，慎用；先确认在野版本分布）。
- **事后封禁**：保留对局与榜分证据后，按 uid 清理；必要时在客户端硬编码黑名单（需发版）。
- **不再有**「撤销绑定 / 人工解锁」这类动作——相关对象已不存在。

## 4. 监控 SQL（全部只读）

```sql
-- a. matches 写入异常（刷行信号：单 uid 单日增量 TopN）
SELECT game_uid, count(*) n, max(arco_added_at) latest
  FROM public.arco_matches
 WHERE arco_added_at > now() - interval '1 day'
 GROUP BY 1 ORDER BY n DESC LIMIT 10;

-- b. 榜分跳变（正常应为逐局小幅变化；单日暴涨即异常）
SELECT game_uid, season_key, score, updated_at
  FROM public.arco_ladder_scores
 WHERE updated_at > now() - interval '1 day'
 ORDER BY updated_at DESC LIMIT 20;

-- c. 客户端遥测（换票/预检健康度；明文 uid）
SELECT day, kind, count(*) rows, sum(n) events
  FROM (
    SELECT (created_at AT TIME ZONE 'Asia/Shanghai')::date AS day, kind, 1 AS n
      FROM public.arco_client_events
     WHERE created_at > now() - interval '2 days'
  ) t GROUP BY 1,2 ORDER BY 1,2;

-- d. 表容量（P0 三档闸仍在：单批 ≤500、每用户 ≤5 万、全表 500 万）
SELECT count(*) FROM public.arco_matches;
```

## 5. 回滚

| 对象 | 回滚能力 |
|---|---|
| `arco-auth` | v10 bundle 未被 git 跟踪（部署时是工作区未提交状态，已被 v11 覆盖）。**不建议回滚到 v10**；如确需，按 v10 设计文档重建，并同时重建绑定表/usage 表/盐。 |
| 绑定表 / usage 表 | 已 drop，**不可在线恢复**；数据在 `arco_usage_daily_export_2026-11-19.csv/json`（547 行）与 `arco_auth_binding_export_2026-11-19.json`（6 行），可从导出回灌空表。 |
| 天梯 RPC | 现行 = v9.2 无闸版。若重新引入业务闸，需同时恢复整套信任链（见 §2 注）。 |
| 盐 | 云端与本机用户环境变量均已删除；旧 usage 数据只余导出文件，无重新哈希需求。 |

## 6. A13 补救台账（历史，v11 起不再适用）

- 被删 17 行（16 真实 + 1 探针）不可恢复；台账 `remediation_ledger.json`。
- **B 方案后「重绑恢复 verified」这一补救目标本身已消失**：绑定表已删，所有用户一视同仁，
  天梯闸已删，不存在「attested 冻结」状态。
- 受影响 uid 清单仅作历史记录保留。
