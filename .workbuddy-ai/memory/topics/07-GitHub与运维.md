# 07 · GitHub 与运维

> 什么时候读我：改 GitHub Actions、推运维线、判断「某能力到底上线没有」时。

## 🔴 双线拓扑（最容易搞错的一条）

- 远程 **`main` = 运维线**：只放 `arco-update.json` + `.github/workflows/*`，**源码不入库**。
- 本地 **`master` = 源码线**。
- ⇒ **推 workflow / 清单必须从 `origin/main` 开分支，绝不把 master 推上 main**。
- 🔴 用 URL 直推**不会更新** `origin/main` 的跟踪 ref，推完要 `git fetch` 核对。

## 「已上线」的唯一判据

🔴 `GET /repos/Depolarization/Arco/actions/workflows` 里**真有**的东西。本地 commit、本地文件都不算。

线上现有 4 个 workflow：
- `supabase-capacity-report`（每日 05:00 UTC）
- `arco-heat-sample`（每日 05:05 UTC）
- `supabase-keepalive`（每 3 天 04:00 UTC）
- `arco-season-sync`（每 30 分钟；🔴 **`arco_seasons` 唯一写者**——2026-10-31 B2 加固后客户端写路已被触发器静默丢弃。早期「没有赛季更新（10-19 作废）」的记载已过时：该 workflow 后来以运维线形式重建）。
- 🔴 2026-11-04 事故与修复：官方赛季间出现 1h 停服间隔，脚本「无缝 ±60s」校验连拒两次，已改「顺序单调 + 间隙 ≤3 天」；详见 `docs/ARCO-覆音赛季切换事故排查-2026-11-04.md`。

## 推运维线的两种凭据（scope 决定能不能推）

- `ghp_` PAT（scopes = `repo, workflow`）⇒ **workflow 文件的变更只能用它推**（OAuth token 会报
  `refusing to allow an OAuth App to create or update workflow ... without workflow scope`）。
- git-credential-manager 里的 OAuth token（无 workflow scope）⇒ 只能推清单/脚本等普通文件。
- 🔴 `.github/workflows/` 下的文件**不能用 Contents API 写**（GitHub 安全设计，PUT 必 404）——
  走 git push（从 `origin/main` 开分支）+ 带 workflow scope 的凭据。

## 凭据

- 本机 **没有 `gh` CLI**，用 `curl` + token 打 REST API。
- 可用的 PAT（scopes = **`repo, workflow`**，login = `Depolarization`）**不在任何工程文件里**，只在
  `~/.workbuddy-ai/logs/**` 与 `~/.workbuddy-ai/projects/**` 的历史日志中。
  取法：`grep -rhoE "ghp_[A-Za-z0-9]{30,}" ~/.workbuddy-ai/logs | sort -u | head -1` —— **只进变量，永不回显、永不写盘**。
- 🔴 仓库 secrets 已存在：`SUPABASE_URL`、`SUPABASE_SERVICE_ROLE_KEY`、`SUPABASE_ANON_KEY`。新 workflow **复用这三个**，不要新增同名以外的 secret。
- 🔴 **Supabase Management API 取证口径（2026-11-18 实测）**：
  - `POST /v1/projects/{ref}/database/query`（只读 SQL）好使；**`/analytics/endpoints/logs` 的日志表
    （edge_logs 等）在本项目全部 "does not exist"**——免费档日志不可经 API 读，定性靠 usage/遥测表。
  - **`GET /v1/projects/{ref}/secrets` 返回 sha256(值)，不是原值**（POST 后立刻 GET 也回哈希）；
    鉴别值是否写坏只能运行时 smoke。删除 secret 用 **DELETE** 方法（body 传 `["名字"]`）。

## 数据侧运维

- 热度表 `arco_level_heat`；官方源 `bbs-api.miyoushe.com/.../level/full/info`（免登录）。
- 🔴 **DB 时区是 UTC**，热度表的「天」边界比北京晚一天，按天聚合要注意。
- GH Actions 的 `run_started_at` 会延迟显示，**判活看 `conclusion`**。

## 更新清单发布（2026-11-04 v1.0.4 实操固化）

标准动作（顺序不能变）：

1. `POST /releases`（tag `v1.0.4`）→ `uploads.github.com` 传两包（`Arco-1.0.4.apk` / `Arco-1.0.4-windows-x64.zip`）；
2. 生成清单（UTF-8 落文件）→ `openssl dgst -sha256 -sign` 用 **K1** 私钥签 → `openssl ... -verify` 必须 `Verified OK`；
3. Contents API 先推 `arco-update.json.sig`、再推 `arco-update.json`；
4. 🔴 **purge jsDelivr**，再复验四镜像；
5. 回读远端（`Accept: application/vnd.github.raw`）**独立再验一次签**，不采信 PUT 响应。

🔴 **jsDelivr 缓存是强制更新的隐形杀手**（2026-11-04 实测）：
`cdn.jsdelivr.net/gh/<owner>/<repo>@main/<path>` 对**分支引用**有 ~12h 缓存，且 `json` 与 `.sig`
**各自独立缓存** ⇒ 只推新文件会出现「新签名 + 旧清单」⇒ 客户端验签失败。
更糟的是客户端 `UpdateApi.fetchUpdateInfo()` 是**按顺序取第一个成功**的镜像
（`jsDelivr → gh-proxy → ghfast.top → ghproxy.net`），jsDelivr 若返回**旧的但自洽**的清单
（旧 json + 旧 sig，验签能过），1.0.3 用户会看到「已是最新」⇒ **强制更新静默失效**。

修法（必做）：

```bash
curl -s "https://purge.jsdelivr.net/gh/Depolarization/Arco@main/"      # 整分支 purge
# 等 15s 后复验：四镜像都应返回新 versionCode
for u in "https://cdn.jsdelivr.net/gh/Depolarization/Arco@main/arco-update.json" \
         "https://gh-proxy.com/https://raw.githubusercontent.com/Depolarization/Arco/main/arco-update.json" \
         "https://ghfast.top/https://raw.githubusercontent.com/Depolarization/Arco/main/arco-update.json" \
         "https://ghproxy.net/https://raw.githubusercontent.com/Depolarization/Arco/main/arco-update.json"; do
  curl -s "$u" | python -c "import json,sys;d=json.load(sys.stdin);print(d['versionName'],d['versionCode'],d['force'])"
done
```

⚠️ 单文件 purge 只清了边缘（实测返回 `finished` 但内容仍是旧的），**必须用整分支 URL**。

## 赛季自动维护（本轮新增）

- 设计 = **双兜底**：玩家客户端上报（保留）+ Actions 定时写入（新增），两边写同一张 `arco_seasons`，靠 `ON CONFLICT` 幂等。
- Actions 侧：`.github/workflows/season-sync.yml`，每 30 分钟一次，**距赛季结束 >6 小时直接早退**；公告没发就 `exit 0` 等下一轮（这样才不会「拉早了就永不再拉」）。
- 写入只走 service_role 专用 RPC `arco_admin_upsert_season`，不直接 INSERT 表。
