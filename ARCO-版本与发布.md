# Arco · 版本登记与发布管理

> **本文档是版本事实的唯一权威来源。** 任何人（包括我自己）提到某个版本时，先来这里查，不要凭记忆推测。
> 维护纪律：**每次构建一条内测记录；每次正式发布补一条已发布记录并整合 changelog。**

---

## §1 闭源与 GitHub 拓扑（最容易出事的一条）

- **本应用闭源。** 源码只存在于本地 `master` 分支，**永不推送**。
- 远端 `Depolarization/Arco` 的 `main` = **运维线**，只承载 12 个文件：
  `arco-update.json`、`arco-update.json.sig`、`.github/workflows/*`（4 个 workflow + season_sync 脚本 + 3 个 fixtures）。
- 🔴 **绝不可执行 `git push origin main`（从本地 master）** —— 那会把 664+ 个提交的完整源码推进公开仓库。
  更新清单只能用 **GitHub Contents API**（`PUT /repos/.../contents/{path}?branch=main`）或从 `origin/main` 开分支。
- 🔴 `git tag` 不要建在 master 上；`git push --tags` 会泄露源码。Release 的 tag 由 API 以
  `target_commitish = 运维线 commit` 创建（当前远端 `v1.0.1` → `21fa834`，其 tarball 只有 12 个文件）。

---

## §2 版本号体系（2026-10-19 重设）

| 字段 | 语义 | 递增规则 |
|---|---|---|
| `versionName` | 对外语义版本，用户在关于页看到 | **只在正式对外发布时**递增。修 bug → 修正位（1.0.1、1.0.2）；功能 → 次位；不兼容 → 主位 |
| `versionCode` | 安装序号，Android 判覆盖安装 | **每次构建都递增**，永不回退，与 versionName **无算术关系** |

- 内测期间 `versionCode` 递增、`versionName` 保持不变 ⇒ 测试机可覆盖安装，对外语义不乱跳。
- 客户端更新判定：**先比 `versionName`**（`isNewerVersion`），manifest 的 versionName 为空才退回 versionCode。
- 关于页目前只显示 `版本 <versionName>`，**不显示 versionCode** ⇒ 用户报「1.0.0」时要知道可能是内测包。

---

## §3 已发布版本登记表（正式对外）

| versionName | versionCode | 发布日期 | GitHub Release | 资产（字节数） | SHA-256（前 16 位） |
|---|---|---|---|---|---|
| **1.0.0** | 3 | 2026-10-14 | `v1.0.0` | `Arco-1.0.0.apk` 4,345,247 | — |
| **1.0.1** | **24** | **2026-10-20** | `v1.0.1`（待发布） | `Arco-1.0.1.apk` 4,614,734<br>`Arco-1.0.1-windows-x64.zip` 71,7xx,xxx | apk `9193defd120215b3`<br>zip `ad1840241d09cdbe` |
| **1.0.2** | **26** | **2026-10-22（待发布）** | — | `app-release.apk` 4,615,090 | apk `7199adeb17228ab9` |

- 1.0.1 的 release 页：https://github.com/Depolarization/Arco/releases/tag/v1.0.1
- 1.0.1 对应 manifest：`arco-update.json` = `1.0.1 / 19 / force:false`，links 四条（android 2 + windows 2）。
- **1.0.1 是当前唯一在架正式版**；1.0.0 仍可下载（tag 与资产都在）。
- 🔴 **1.0.2 尚未发布**（2026-10-22 20:15 构建 + 真机冒烟通过，见 §冒烟记录）。
  `versionCode` 取 **26** 而非 20/25：`app/build.gradle.kts` 在 1.0.1 发布后已递增到 25（内测包），
  按「每次构建递增、永不回退」⇒ 26。**不要**按 versionName 的小数位推算 versionCode。
  冒烟：设备 `2162f16c`（Redmi K30 5G / Android 10），C1–C5 全 PASS，FATAL/ANR 为空，证据在
  `D:\Agent\tmp\arco-smoke-102\`。⚠️ Windows 包**尚未构建**，发布前需补 `packageGreenZip`。

### 各发布版本的主要内容（用户问到时直接答，不要猜）

**1.0.1（code 19）** —— 相对 1.0.0 的主要内容：
1. 修复换账号后**整页重建**（导航壳 `key(currentUid)` 会销毁 navController/返回栈/滚动位置）。
2. 修复**跨账号战绩污染**（取数用活跃凭据、落库按参数 uid；现入口/抓取前/落库前三道身份校验）。
3. 「云端备份」「参与端外天梯」开关**按账号独立**，并在进「我的」页时**与云端对账**（修跨端永不同步）。
4. 天梯榜改**服务端全量重算初始化**、后续客户端上报；提交分数上下界改为按赛季全量对局计算（不再被水位锁死）。
5. `arco_ladder_verified` 并入 `arco_ladder_scores`；`season_key` 只存版本号。
6. 段位改为**按需补算**，不再依赖同步恰好跑过；本机无战绩时强制全量恢复。
7. 天梯页拨开关自动刷新；切换赛季回顶；段位/天梯/记录页空态统一；关于页文案精简并写明各账号上榜独立。

**1.0.0（code 3）** —— 首发：游玩统计 · 逐局记录 · 段位推算 · 云端备份与换机恢复 · 数据导出导入 · 同玩者查询。

---

## §4 内测构建登记表（changelog 源，均**未**对外发布）

交付位置统一为 `C:\Users\oscur\Desktop\Arco-Windows\`（只保留当前一份，历史包已清）。

### 10-13 ~ 10-14（版本重设前）

| 版本 | versionCode | 日期 | 交付物 | 主要内容 |
|---|---|---|---|---|
| 0.0.9 | — | 10-13 | 临时本地构建 | **不是真版本**：临时改 versionName 以构造「有更新」链路验收 |
| 0.1.0 | 1 | 10-13 | `Arco-0.1.0-release.apk` 4.12MB | 首发推包：图表标签均匀化、记录页边距 |
| 0.1.1 | 2 | 10-14 | `Arco-0.1.0-release.apk` 4.34MB | matchRow 8 键、mapper 改 resultRaw、0→FINISHED 映射 |
| 1.0.0 | 3 | 10-14 | `Arco-1.0.0.apk` 4,345,247B | **正式首发**（重命名 + 更新清单/Release 上线） |

### 10-18 ~ 10-19 上半夜（当时用递增 versionName，已作废）

| 版本 | versionCode | 日期 | 主要内容 |
|---|---|---|---|
| 1.0.1 | 4 | 10-18 | 段位/排序视图等早期内测 |
| 1.0.2 | 5 | 10-18 | 逐局记录改版 |
| 1.0.3 | 6 | 10-19 | 热度/详情页 |
| 1.0.4 | 7 | 10-19 | 段位系统数据获取 |
| 1.0.5 | 11 | 10-19 | 稳定性修复 |

> 🔴 已确认（2026-10-20 用户告知）：**这批包从未在任何真机上安装过**，仅作历史归档，无需处置。
> （提醒保留：它们的 versionName 比 1.0.0 高，若将来装机则会被判定「已是最新」而收不到正式版更新。）

### 10-19 夜 ~ 10-20（版本体系重设后，versionName 恒为 1.0.1）

| versionCode | commit | 日期 | 主要内容（changelog 素材） |
|---|---|---|---|
| 12 | `2fae752` | 10-19 | 天梯两表合一大表；`season_key` 只存版本号；「云端备份/上榜」开关按账号独立；版本体系重设 |
| 13 | `a8b739c` | 10-19 | 修切号整页重构（删 nav 层 `key(currentUid)`）；天梯「我的行」改满宽无圆角 |
| 14 | `7385e9e` | 10-19 | 修三处闭包捕获旧账号（串味）；本机无战绩时强制全量同步/恢复 |
| 15 | `6b300a1` | 10-20 | 段位不再依赖同步：旧键段位分清理 + 按需补算 |
| 16 | `01063c3` | 10-20 | 抽出统一空态组件 `ArcoEmptyState`，段位空态对齐 |
| 17 | `9f1a8b5` | 10-20 | 天梯空态统一；关于页文案精简并写明「各账号上榜独立」；删除隔离表 |
| 18 | `aeb53f4` | 10-20 | 排行榜服务端全量重算初始化；上榜可见性云端回读（修跨端永不同步） |
| **19** | `5709037` | 10-20 | 天梯拨开关自动刷新；切赛季回顶；关于页去 Markdown 星号 —— **已发布** |

---

## §5 发布流程（顺序不能反）

1. **建 Release，先传资产、先别发布**（草稿态）：
   tag `v<versionName>`、`target_commitish = 运维线 commit`、资产名必须与清单 URL 里的**完全一致**。
2. **验链**（发布后）：`curl -sIL <直链>` 必须 200（注意：Python `urllib` HEAD 会误报 404，必须用 curl）。
   镜像 `ghproxy.net` 那条也验一次。
3. **改 `arco-update.json`**：`versionName / versionCode / force / body / links`（links 必须含 **windows** 两条）。
4. **签名**：`java SignUpdateManifest.java arco-update.json <私钥>`；签完**必须复验**（`verify=true`）。
   🔴 **私钥只有一把是对的**：`D:/Agent/tmp/arco-sign/arco-update-key-K1-pkcs8.pem`
      （对应公钥 `arco-update-pub-K1.pem`，与 `ArcoConstants.UPDATE_PUBKEYS["k1"]` 逐字节相同）。
   🔴 **绝不能用 `.agent_work/jwt_keys/es256_*`** —— 那是 Supabase 的 JWT 签名密钥，
      与更新清单密钥**不是同一对**。2026-10-20 我用它签了清单并推送，导致**所有客户端检查更新全部失败**
      （验签不通过 → 按设计拒绝降级到未签名路径 → `NoSource` → 关于页弹「检查更新失败，请检查网络后重试」）。
   🔴 **复验必须用 `arco-update-pub-K1.pem`**，不是 `jwt_keys/es256_public.pem`；
      两者都"能验过自己签的"，只有前者能代表客户端。
5. **推清单**：GitHub Contents API，`branch=main`，只推这两个文件（**绝不推 master**）。
5.5 **强制刷新 jsDelivr**（🔴 不可省略）：对 `arco-update.json` 与 `arco-update.json.sig` 各执行一次
   `curl -s "https://purge.jsdelivr.net/gh/Depolarization/Arco@main/<文件>"`，响应须含 `"status": "finished"`。
   ⚠️ **必须用 GET**；POST 会返回 `MethodNotAllowed`（我曾据此误判「purge 无效」）。
5.6 **purge 后必须逐个镜像复验实际内容**（不能只看 purge 返回 finished）：
   jsDelivr 的**分支解析结果**有自己的缓存（实测响应头 `s-maxage=43200` ≈ 12h），
   且其 data API 可能 502（「Couldn't fetch versions」，与 2026-10-14 同症状）。
   这种情况下 purge 虽报告 `CF:true/FY:true`，源站仍返回**旧 commit 的内容** ⇒ 复验会发现它没变。
   另三个镜像（gh-proxy / ghfast.top / ghproxy.net）直读 raw.githubusercontent，purge 后立即生效。
6. **四镜像逐一验签**：jsDelivr / gh-proxy / ghfast.top / ghproxy.net 全部 `verify=true` 才算完。
7. **本文档 §3 补一行 + §4 把该 versionCode 标记为已发布。**

### 两个致命顺序错误
- **只推 Release 不改清单** ⇒ 清单还是旧版 ⇒ 老用户判定「已是最新」，**收不到任何提示**。
- **先推清单后传资产** ⇒ 用户点了 404。

---

## §6 已知风险

| 风险 | 现状 | 处置 |
|---|---|---|
| **旧格式赛季键（`7.1-霄练赛季`）** | 老客户端本地缓存旧键 ⇒ 读榜匹配不到行，PostgREST 回 `200 + []` ⇒ **空榜但不报错**；提交则被格式 CHECK 拒（23514）⇒ 上不了榜 | ✅ **已在服务端兜住**（2026-10-20）：`arco_ladder_ranking` 与 `arco_submit_ladder_score` 入口都把 `p_season` 归一化到第一个 `-` 之前。实测新旧键都返回同样行数。见 `.agent_work/ladder-v4-season-key-compat.sql` |
| **jsDelivr 缓存陈旧** | 2026-10-20 实测：清单已更新，但那台 1.0.0 真机仍判定「已是最新」。原因 = 该机从 jsDelivr（候选第一个）读到**旧 1.0.0 清单 + 旧签名**，验签通过后直接返回 UpToDate，不再试后续镜像。<br>**已修复**：`GET https://purge.jsdelivr.net/gh/Depolarization/Arco@main/arco-update.json`（**必须 GET**，POST 返回 `MethodNotAllowed`），把 `.json` 与 `.sig` 各 purge 一次，CF/Fastly 双节点均 `status: finished`；复验 3/3 返回 1.0.1 且 `verify=true`。 | **每次改完清单，必须立即 purge 这两个文件**，否则边缘节点会用旧清单(+有效旧签名)让老用户判定「已是最新」。见 §5 第 5.5 步 |
| 内测旧包收不到更新 | 10-18~19 上半夜的 1.0.2~1.0.5 包 versionName 高于 1.0.1 | 见 §4 告警 |
| 关于页不显示 versionCode | 用户无法区分同名内测包 | 待下版本加 `版本 X.Y.Z（构建 N）` |

---

## §7 强更与降级口径

- `force: true` ⇒ 强制更新（单按钮、不可关闭，2026-10-14 真机验证过）。**当前两版都是 `force: false`。**
- 验签失败（清单在但签名不对/缺失）⇒ 客户端**拒绝降级**到未签名的 Release API 路径，最终 `NoSource` ⇒ 手动检查显示「检查失败」，**不会**误报「已是最新」。
