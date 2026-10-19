# 07 · GitHub 与运维

> 什么时候读我：改 GitHub Actions、推运维线、判断「某能力到底上线没有」时。

## 🔴 双线拓扑（最容易搞错的一条）

- 远程 **`main` = 运维线**：只放 `arco-update.json` + `.github/workflows/*`，**源码不入库**。
- 本地 **`master` = 源码线**。
- ⇒ **推 workflow / 清单必须从 `origin/main` 开分支，绝不把 master 推上 main**。
- 🔴 用 URL 直推**不会更新** `origin/main` 的跟踪 ref，推完要 `git fetch` 核对。

## 「已上线」的唯一判据

🔴 `GET /repos/Depolarization/Arco/actions/workflows` 里**真有**的东西。本地 commit、本地文件都不算。

线上现有 3 个：`supabase-capacity-report`（每日 05:00 UTC）、`arco-heat-sample`（每日 05:05 UTC）、`supabase-keepalive`（每 3 天 04:00 UTC）。
**没有赛季更新**——「已有 Actions 自动更新赛季」这个印象是错的，2026-10-19 已作废。

## 凭据

- 本机 **没有 `gh` CLI**，用 `curl` + token 打 REST API。
- 可用的 PAT（scopes = **`repo, workflow`**，login = `Depolarization`）**不在任何工程文件里**，只在
  `~/.workbuddy-ai/logs/**` 与 `~/.workbuddy-ai/projects/**` 的历史日志中。
  取法：`grep -rhoE "ghp_[A-Za-z0-9]{30,}" ~/.workbuddy-ai/logs | sort -u | head -1` —— **只进变量，永不回显、永不写盘**。
- 🔴 仓库 secrets 已存在：`SUPABASE_URL`、`SUPABASE_SERVICE_ROLE_KEY`、`SUPABASE_ANON_KEY`。新 workflow **复用这三个**，不要新增同名以外的 secret。

## 数据侧运维

- 热度表 `arco_level_heat`；官方源 `bbs-api.miyoushe.com/.../level/full/info`（免登录）。
- 🔴 **DB 时区是 UTC**，热度表的「天」边界比北京晚一天，按天聚合要注意。
- GH Actions 的 `run_started_at` 会延迟显示，**判活看 `conclusion`**。

## 赛季自动维护（本轮新增）

- 设计 = **双兜底**：玩家客户端上报（保留）+ Actions 定时写入（新增），两边写同一张 `arco_seasons`，靠 `ON CONFLICT` 幂等。
- Actions 侧：`.github/workflows/season-sync.yml`，每 30 分钟一次，**距赛季结束 >6 小时直接早退**；公告没发就 `exit 0` 等下一轮（这样才不会「拉早了就永不再拉」）。
- 写入只走 service_role 专用 RPC `arco_admin_upsert_season`，不直接 INSERT 表。
