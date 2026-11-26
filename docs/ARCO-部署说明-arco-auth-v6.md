# 部署说明 · `arco-auth` Edge Function

> 什么时候读我：要部署 `arco-auth` 的新版本、或部署报错时。
> 权威源码：`supabase/functions/arco-auth/index.ts`（工程本地 = 线上内容）。
> 项目：`auvlvmmvelfdovwbhlvv`，函数 slug `arco-auth`。
> 本工程闭源：客户端源码永不进公网；Edge Function 属服务端代码，可部署到 Supabase。
> 当前线上版本 = **8**（2026-10-21 17:20 部署，ACTIVE）—— v6 的四项修复已上线并实测通过。
> 🟢 PAT 已在 **Windows 用户级环境变量 `SUPABASE_ACCESS_TOKEN`**（注册表），新进程自动继承。

---

## 一、v6/v7 改了什么（部署后能解决什么）

| # | 改动 | 解决的用户可见问题 |
|---|---|---|
| ① | **上游预算 22s → 13s**（8s + 5s） | 服务端 503 终于能送到客户端（此前 22s > 客户端 `readTimeout` 20s，客户端先断开） |
| ② | **错误码按「谁能修」分层** | 上游网络/超时 → 503 ⇒ 客户端显示「云请求失败（HTTP 503）」，**不再误报「云登录凭据无效」**；只有上游真拒绝凭据才显示「凭据无效」 |
| ③ | **失败防重放缓存只留确定性拒绝** | 一次上游抖动不再把该账号 60 秒内所有重试挡回同一个错（「重试无效」消失） |
| ④ | **`auth_fail` 也带 `uid_hash` + 双掩码日志** | 以后能按账号归因失败（此前 `uid_hash` 恒为空） |

**兼容性**：客户端 `ArcoAuthClient.fetchJwt` 只按 **HTTP 状态码**分类（`status in 500..599 ⇒ Transport`），
**不解析短码** ⇒ 现有 1.0.1 客户端**无需升级**即可受益。

**生产实测**（2026-10-21 17:12）：
- 假凭据 → **401 `mihoyo_credentials_rejected`**（新短码生效）；
- 撞上米哈游变慢 → **503 `mihoyo_upstream_timeout`，耗时 13.91s**（= 8s + 5s + 开销），
  **客户端能收到这个 503**（v5 的 22s 永远送不到）—— 这是 ① 被证实的直接证据。

---

## 二、部署方式 A：Supabase CLI（推荐 · 2026-10-21 实际使用并成功）

### 前置
🟢 **已完成（2026-10-21）**：PAT 已写入 **Windows 用户级环境变量 `SUPABASE_ACCESS_TOKEN`**
（注册表 `HKCU\Environment`，非明文文件）。**新开的进程自动继承，直接部署即可，无需再配置。**

令牌只从环境变量读，绝不写进代码 / 仓库 / 日志。

### 执行
```powershell
cd D:\AndroidStudioProjects\Arco
npx --yes supabase@latest functions deploy arco-auth `
  --project-ref auvlvmmvelfdovwbhlvv `
  --use-api `
  --import-map supabase/functions/arco-auth/deno.json `
  --no-verify-jwt
```

> 🔴 若在**已打开的旧终端**里执行报「令牌无效」，那是进程没继承新环境变量 ——
> **新开一个终端**（或用 `refreshenv`）即可。命令行前也可临时注入：
> `$env:SUPABASE_ACCESS_TOKEN = [Environment]::GetEnvironmentVariable('SUPABASE_ACCESS_TOKEN','User')`

### 参数说明
| 参数 | 为什么必须 |
|---|---|
| `--use-api` | 服务端打包，**免 Docker**，秒级完成（本机没有 Docker 守护进程） |
| `--import-map <路径>` | **必须显式给**，否则会继承上一次部署的 `import_map_path`（可能是失效的旧构建目录） |
| `--no-verify-jwt` | 线上 `verify_jwt=false`（`arco-auth` 自己校验凭据，不要网关再拦一层） |
| 函数名 `arco-auth` | 只部署这一个；**不要加 `--prune`**（会删掉线上其它函数） |

### 部署后自动验收（4 条，已固化进 `D:/Agent/tmp/deploy_arco_auth.py`）
1. `GET /v1/projects/<ref>/functions/arco-auth` → `version` 应 +1、`status=ACTIVE`；
2. `import_map_path` 应指向**当次**构建目录（`_7/source` 而非 `_5/source`）；
3. `GET .../functions/arco-auth/body` → 是 **ESZIP 二进制**（不是 JSON、也不是标准 zip），
   用字节探测 v6 标记（`UPSTREAM_TIMEOUT_MS` / `mihoyo_credentials_rejected` / `isCacheableFailure` …）；
4. 功能验证：假凭据 → 401 `mihoyo_credentials_rejected`；撞上游超时 → 503 `mihoyo_upstream_timeout`（~14s）。

---

## 三、部署方式 B：Management API 直连（CLI 不可用时的备用）

```powershell
$env:SUPABASE_ACCESS_TOKEN = [Environment]::GetEnvironmentVariable('SUPABASE_ACCESS_TOKEN','User')
& 'C:\Users\oscur\.workbuddy-ai\binaries\python\versions\3.13.12\python.exe' D:\Agent\tmp\deploy_arco_auth.py
```

实测坑：Management API 的部署端点是 `POST /v1/projects/<ref>/functions/deploy`
（**不是** `.../functions/<slug>`，那个只接受 GET），手搓 multipart 会返回
`500 Cannot read properties of undefined (reading 'toString')`（缺字段且报错不提示缺哪个）。
⇒ **优先用 CLI**（它知道正确端点与字段）。

---

## 四、部署方式 C：MCP 工具 `mcp__supabase__deploy_edge_function`（不推荐）

```json
{
  "name": "arco-auth",
  "entrypoint_path": "index.ts",
  "import_map_path": "deno.json",
  "verify_jwt": false,
  "files": [
    { "name": "deno.json", "content": "<deno.json 内容>" },
    { "name": "index.ts",  "content": "<index.ts 内容>" }
  ]
}
```

实测问题（2026-10-21）：`files` 数组参数**间歇性失效** —— 同一 payload 成功过 1 次，
之后连续 20+ 次恒报 `/files: must be array`（宿主侧文案，与内容无关）。
⇒ **改用方式 A。**

---

## 五、绝对不要犯的错

| 错误 | 正确做法 |
|---|---|
| 用 `SUPABASE_SERVICE_ROLE_KEY` 调 Management API | 那是数据库角色密钥，对 `api.supabase.com` 返回 **401**（已实测）。部署必须用 **PAT**（`sbp_`） |
| 部署时不传 `--import-map` | 会继承线上指向旧构建目录的 `import_map_path`（**T20 的教训**） |
| 部署时带 `--prune` | 会删掉线上其它 Edge Function |
| 以为「本地源码 = 线上源码」 | 2026-10-21 实测：本地那份曾是 **v3**，线上是 **v5**。**改之前必须先读线上** |
| 以为 `GET .../body` 返回 JSON | 它返回 **ESZIP 二进制**（`ESZIP2.3` 头），不是标准 zip，`zipfile` 读不了，要用字节探测 |
| 把 PAT 写进 workflow / 脚本 / 提交到仓库 | 只放环境变量，或仓库 **Actions secret**（`SUPABASE_ACCESS_TOKEN`） |
| 只传 `index.ts` 不传 `deno.json` | v6 的 import 用完整 specifier `npm:jose@5.9.6`（不依赖 import map），但 `import_map_path` 指向的文件必须**存在于本次 bundle** ⇒ 两个都要传 |
| 把源码双引号换成单引号后忘了原因 | 那是为绕过宿主代理传参截断（见 T21），**与运行时无关**；新写代码按工程风格用双引号即可 |
