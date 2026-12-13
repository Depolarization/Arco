# Arco · 版本登记与发布管理

> **本文档是版本事实的唯一权威来源。** 任何人（包括我自己）提到某个版本时，先来这里查，不要凭记忆推测。
> 维护纪律：**每次构建一条内测记录；每次正式发布补一条已发布记录并整合 changelog。**
>
> 🔴 **2026-11-16 裁决：Windows 版终止——`1.0.5` 是最后一个 Windows 版本。**
> 此后不再构建/发布/登记 Windows 包；本文件此前的 Windows 条目仅作历史事实保留。
> 交付平台收敛为 Android 单一平台；打包与发布流程见《ARCO-发版与分发标准流程.md》。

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
| 1.0.1 | 24 | 2026-10-20 | ⚠️ `v1.0.1`（2026-10-27 实测 Release 与资产已从 GitHub 消失，仅剩 tag → `21fa834`） | `Arco-1.0.1.apk` 4,614,734<br>`Arco-1.0.1-windows-x64.zip` 71,7xx,xxx | apk `9193defd120215b3`<br>zip `ad1840241d09cdbe` |
| **1.0.2** | **26** | **2026-10-27** | `v1.0.2`（target_commitish `a386b72`，Release id 425479537） | `Arco-1.0.2.apk` 4,800,338<br>`Arco-1.0.2-windows-x64.zip` 71,954,644 | apk `ebda93fd3d0acfe3`<br>zip `06238ccb8146b806` |
| **1.0.5** | **63** | **2026-11-16** | `v1.0.5`（Release id 446078737，已公开） | `Arco-1.0.5.apk` 5,048,518<br>`Arco-1.0.5-windows-x64-20261116.zip` 72,560,895 | apk `dbf6fe3799d93756`<br>zip `22bd48fec0419b99` |
| **1.1.0** | **66** | **2026-11-19** | `v1.1.0`（Release id 451165785，target_commitish `fbaf081` 运维线，已公开） | `Arco-1.1.0.apk` 5,064,902（**Android-only，Windows 版已终止不交付**） | apk `bc4e31a264e8160387` |
| **1.1.1** | **67** | **2026-11-29** | `v1.1.1`（Release id 462321036，target_commitish `d7ba81e2` 运维线，已公开） | `Arco-1.1.1.apk` 5,064,898（**Android-only**） | apk `eb599edac34acf46` |
| **1.1.2** | **68** | **2026-12-07** | `v1.1.2`（Release id 472127212，target_commitish `73888255` 运维线，已公开） | `Arco-1.1.2.apk` 5,064,902（**Android-only**） | apk `cde0375c7bd0bbc9` |
| **1.2.0** | **69** | **2026-12-13** | `v1.1.2` 之后的 `v1.2.0`（Release id 480125898，`https://github.com/Depolarization/Arco/releases/tag/v1.2.0`，已公开，target_commitish `main`） | `Arco-1.2.0.apk` 5,064,914（**Android-only，强制更新**） | apk `7e29dc9b5c2326f9` |

- 1.0.1 对应 manifest：`arco-update.json` = `1.0.1 / 19 / force:false`，links 四条（android 2 + windows 2）。
- 🔴 **2026-10-27 发 1.0.2 前实测远端异常**：GitHub 上 `v1.0.1` Release（含两个资产）已不存在（404），
  `main` 的 `arco-update.json` 也被回退成 **1.0.0/3** 的内容（commit `dba8568` 信息写 1.0.1/19 但落的是 1.0.0 字节，
  `a386b72` 随后重签 .sig）。已上机用户的 1.0.1 不受影响；原因无记录，待用户核对是否本人手动回滚。
- 🔴 **2026-10-27 21:5x 清单二次推送（commit `8eb7125`/`60498a2`）**：真机实测 ghproxy.net 仅 6–10KB/s、
  首字节 ~30s ⇒ links 换为 githubproxy.cc（实测 ~200KB/s 最快）+ ghfast.top（ZIP ~270KB/s）+ gh-proxy.com + 官方，
  **每平台 4 条共 8 条**，ghproxy.net 移除。K1 重签 `Verified OK`。
- 🔴 **jsDelivr 分辨缓存滞后**：本次推送后 jsDelivr 出现「新 json + 旧 .sig」的跨文件错配（purge 报 finished
  仍刷不过来，实测 ~10min 未收敛，其 `@main` 分辨缓存 s-maxage=43200 最长 12h 自愈）。客户端设计可容忍：
  镜像 #1 验签失败 ⇒ 自动落到 gh-proxy/ghfast/ghproxy.net（三者均已复验 1.0.2 + 签名通过），更新链路不中断。
- 🔴 **1.0.2 已于 2026-10-27 正式发布**：Release v1.0.2（APK 4,800,338B = 10-27 18:41 构建，含串号剪枝/防回灌；
  ZIP 71,954,644B = 10-27 18:40 构建）。清单 `arco-update.json` = `1.0.2 / 26 / force:false`，links 四条，
  K1 分离签名；四镜像逐一验签 `Verified OK` 且字节一致；jsDelivr 已 GET purge（CF/Fastly finished）。
  签名 base64 留档：`MEQCIFekCMzSFMRY9+xcnJyVLd0HiA8VrBqALo2B5pIgjG/NAiAORiUB4uBxoCDalUkUbPo5mePEvcsnUKXJO4hFNnP3KA==`
  `versionCode` 取 **26** 而非 20/25：`app/build.gradle.kts` 在 1.0.1 发布后已递增到 25（内测包），
  按「每次构建递增、永不回退」⇒ 26。**不要**按 versionName 的小数位推算 versionCode。
  冒烟：设备 `2162f16c`（Redmi K30 5G / Android 10），C1–C5 全 PASS，FATAL/ANR 为空，证据在
  `D:\Agent\tmp\arco-smoke-102\`。⚠️ Windows 包**尚未构建**，发布前需补 `packageGreenZip`。

### 1.2.0 / vc69 正式发布（2026-12-13，Android-only，**强制更新 force:true**）

- **背景**：官方切关，旧关卡数据源失效。关卡 GUID `7027512957` → `33023432589`（「元素战争：猛弓！」），旧版不升级即无数据可用，故本版 `force:true`，并用 `ARCO_MIN_BUILD=69` + JWT 签名密钥轮换硬拒绝旧版云读写。
- **代码基线**：分支 `migrate/level-33023432589`，10 个迁移提交 + `081a69d`（v11 换票补录，1.1.2 曾以未提交源码发布）。完整施工与验收见 `docs/ARCO-元素战争猛弓-1.2.0施工与真机验收记录-2026-12-13.md`。
- **构建**：APK 5,064,914 B，SHA-256 `7e29dc9b5c2326f9d7e22a04ecd6639de8384318f88617edeef5cca4768624e8`，证书 `2a7a0b6e…0a9d80`（CN=Arco，同 key），`vc69 / 1.2.0`。
- **Release**：id `480125898`，target_commitish `main`；草稿传 APK（资产名 `Arco-1.2.0.apk`）后公开，GitHub asset digest `sha256:7e29dc9b…` 与本地一致；官方直链 `curl -sIL` 200 / `Content-Length: 5064914`；经 githubproxy.cc 完整下载逐字节一致。
- **清单**：`1.2.0 / 69 / force=true / publishedAt=2026-12-13T05:59:34Z / keyId=k1`，Android-only（assets 1 + links 3）；1,857 B，SHA-256 `edbda0a753a97e251dc4f77504fca11abe05c48975381fca82f367cc49a2d808`；`.sig` 先推（`6eccc26`）、json 后推（`019c771`，Contents API）。K1 签名 base64 `MEQCIEvhaLvEN2pA7grfh+W5kw/br0kJOp9awIObA/6cKOy9AiAMAZLC+CfJIawGdPwGjaq+DNGy8781ybkF9ik7L7JOtw==`。
- **镜像**：jsDelivr / gh-proxy.com / ghfast.top / ghproxy.net 4/4 均为 1.2.0 且验签 PASS；jsDelivr 两文件 purge 完成。
- **新鲜度采样**：`heat-sample.yml` 已在 main（`225ecb5`）并跑通（run `49072704065`），每日 05:05 UTC 写新关卡。
- **开闸**：`ARCO_MIN_BUILD` 63→69；JWT 签名密钥旧 `e001ec08` revoke、新 `37bd4894` in_use。vc68 换票 503 / 旧票 401；vc69 换票 200 且读写正常。`arco_level_stats.is_favorited` 备份后已删列。
- **真机**：K30 `2162f16c` 上 vc68 弹「必须更新」并报 `UpdateRequired(build=503)`；回装 vc69 后首页/逐局/段位正常、云写入恢复。

### 1.1.2 / vc68 正式发布（2026-12-07，Android-only，常规更新 `force:false`）

- **背景**：部分扫码账号能完成二维码认证，却在角色发现阶段被旧 `getLTokenBySToken` 端点以正数 `1002` 拒绝；线上失败发生在 Supabase 换票之前（同轮 27 次 `arco-auth` 全部 HTTP 200、`mint ok`）。角色发现改为现行 passport SDK 的 `app/exchange` V2 LToken 派生（`stoken + mid → ltoken_v2 + ltmid_v2`），V1 CookieToken 链路保持不变。
- **配套收敛**：V1 解析只接受 `data.ltoken + ltuid`，不再把 V2 或泛化 `token` 当作 V1；续期统一重建五字段 SToken Cookie，记录中的 stoken/account_id 优先于陈旧 Cookie；V2 派生失败不再回退旧 V1 或裸 SToken；显式 retcode 与网络不可达分开判定；L1 Cookie 仅走 V1 派生；云端凭据派生失败保留「已拒绝 / 网络不可达」分类并进入既有冷却。
- **构建**：APK 5,064,902B，SHA-256 `cde0375c7bd0bbc9516807b8d29b0c3fe52e4fe9f02aad76d61ce1630aab977a`；签名证书 `2a7a0b6e…0a9d80`（CN=Arco，同 key）；`apksigner verify` v1=false/v2=true、1 签名者；badging `versionCode='68' versionName='1.1.2'`。`:shared:desktopTest` 871 项、`:app:testDebugUnitTest` 52 项，共 923 项全绿。
- **真机冒烟**：设备 `2162f16c`（Redmi K30 5G / Android 10）从 1.1.1/vc67 覆盖安装到 1.1.2/vc68，未卸载/清数据；当前 UID `260755955` 与六个账号列表完整保留，游玩/逐局记录/段位/端外天梯/我的均正常，关于页显示 1.1.2；`cookie_token 派生成功`，crash 缓冲区安装前后逐字节一致（9,467B，无新增 FATAL/ANR）。证据在 `D:\Agent\tmp\arco-smoke-112\`。
- **Release**：`v1.1.2`，Release id `472127212`，target_commitish `738882554028e795affa1008c5b1a9da0c89f61c`；先建草稿传 APK 再公开，资产 API digest 与本地 SHA-256 一致。
- **清单**：`versionName=1.1.2 / versionCode=68 / force=false / publishedAt=2026-12-07T10:27:28Z / keyId=k1`；仅 Android APK 资产。Contents API 先推 `.sig`（commit `f6e4edc8`）再推 json（commit `03c6cf90`），远端字节逐字节复核一致。K1 分离签名经 openssl 与 App 内置公钥独立验签均 `Verified OK / PASS`，签名 base64：`MEYCIQCIlPSCUVm4Tchk3GFKhQeBhJDZuIz22kj3sfn5mB/kyAIhAJ53HxOSIC5OY6xC8n5s6Y6OEEHNeGkx9J7ZP+3qSGHN`。
- **镜像与下载**：jsDelivr / ghfast.top / ghproxy.net 三镜像均为 1.1.2/68 且 K1 验签通过；gh-proxy.com 的 `/main/` 路径仍供 1.1.1 旧字节，`/refs/heads/main/` 路径已返回新字节。jsDelivr 两路径 purge 均 HTTP 200。经 githubproxy.cc 与 ghfast.top 完整下载 APK，均为 5,064,902B、SHA-256 与本地一致；匿名 `/releases/latest` 已返回 `v1.1.2`。
- **强更闸**：`ARCO_MIN_BUILD=63` 不变，vc68 直接过闸。

### 1.1.1 / vc67 正式发布（2026-11-29，Android-only，常规更新 `force:false`）

- **背景**：cookie_token 旧派生端点 `getCookieAccountInfoBySToken?stoken=&uid=` 长期 `-464`，导致首页官方总局数取不到、显示横杠。米游社 2.118.1 现行 SDK 走 `passport-api.mihoyo.com/account/ma-cn-session/app/exchange`（扫码 stoken + mid → V1 cookie_token + account_id）。Arco 换用同一链路，保持 `full/info` 接口不变。逐局 K 字段兼容后端「击杀」→「击败」改名。
- **构建**：APK 5,064,898B，SHA-256 `eb599edac34acf4620dd80a9d603ae609cc5b56c4bebf20e9d4f8e15200215a3`；签名证书 `2a7a0b6e…0a9d80`（CN=Arco，同 key）；`apksigner verify` v1=false/v2=true、1 签名者；badging `versionCode='67' versionName='1.1.1'`。`:shared:desktopTest` 全量重编 BUILD SUCCESSFUL（首次增量编译的 expect/actual 报错为缓存假阳性）。K30 覆盖安装冒烟：UID 318557423 总局数 2716、K 列正常、无 crash。
- **清单**：`versionName=1.1.1 / versionCode=67 / force=false / publishedAt=2026-11-29T12:07:36Z / keyId=k1`；`assets[]` 仅 Android 一条（apk sha256+size）；links 三条、镜像置前（githubproxy.cc / ghfast.top / 官方直链），全部白名单 host。
- **签名**：K1 分离签名（`arco-update-key-K1-pkcs8.pem`）；`VerifyUpdateManifest`（内置公钥）与 openssl + `arco-update-pub-K1.pem` 双重 `PASS/Verified OK`。签名 base64 留档：
  `MEQCIE+Ehxk6Ysi+DN1Lw6ppUunEGetjqkBOM7YI/vr0Api1AiAiaoaFqtyWsFdBFQTGAknC4vOzRlz9bHBpQY6sfdSp3A==`
- **推送**：Contents API 推 `.sig`（commit `a5037d3c`）与 json（commit `73888255`）到 `main`，逐字节 GET 复核一致；未 `git push origin master`。Release v1.1.1 target_commitish `d7ba81e2`，先草稿传资产再发布。
- **四镜像实测（2026-11-29）**：jsDelivr / ghfast.top / ghproxy.net 的客户端路径返回 `1.1.1/67/force:false`、JSON sha256 `d26a4530cf2b9009…`、K1 验签 PASS。`gh-proxy.com` 的客户端路径 `/main/` 该次仍供 1.1.0 旧字节（验签自洽但陈旧）；同域 `/refs/heads/main/` 路径返回新字节、sha256 一致、验签 PASS ⇒ 确认是 GitHub 分支名解析缓存（与 jsDelivr `@main` 同类），非清单/签名错误。客户端四镜像竞速择优按 `publishedAt` 取最新，3/4 新鲜清单足以确保用户收到更新；待该镜像自然刷新后复验。`.json`/`.sig` 各 GET purge 一次（status `finished`，CF/FY true）；四个下载入口 HEAD 均 200 且 `Content-Length=5064898`。
- **强更闸**：`ARCO_MIN_BUILD=63` 不变，vc67 直接过闸。

### 1.1.0 / vc66 正式发布（2026-11-19，Android-only，常规更新 `force:false`）

- **背景**：服务端 v10.1 B 方案（全栈极简）——`arco-auth` 升 v11 纯签名机；D-3 修复（首次登录/本机无本人战绩改强制全量恢复，占位行不计入）；rawKv 彻底移除改 `source`+`fetchedByUid` 来源标记，Room 8→9、备份 schema 1→2。构建/测试/真机证据见《ARCO-v10.1-后端复查与运维决策-2026-11-19.md》§7。vc65 为 D-3 中间构建（未发布），vc66 为最终构建。
- **构建**：APK 5,064,902B，SHA-256 `bc4e31a264e81603873c09396c13033228617b649ff523e4554d15a44cb7a29a`；签名证书 `2a7a0b6e…0a9d80`（CN=Arco，同 key）；`apksigner verify` v1=false/v2=true、1 签名者；badging `versionCode='66' versionName='1.1.0'`。Windows zip 仅供构建校验（sha256 `ce3fd1e7db5127d377af12d50aa3163e03dab9cba8514278ff8f34b330e552bf`），按 2026-11-16 裁决**不交付**。
- **清单**：`versionName=1.1.0 / versionCode=66 / force=false / publishedAt=2026-11-19T10:08:25Z / keyId=k1`；`assets[]` 仅 Android 一条（apk sha256+size）；links 三条、镜像置前（githubproxy.cc / ghfast.top / 官方直链），全部为白名单 host。**无 Windows 条目**。
- **签名**：K1 分离签名（`arco-update-key-K1-pkcs8.pem`），本地公钥与客户端 `ArcoConstants.UPDATE_PUBKEYS["k1"]` 逐字节一致；openssl verify `Verified OK`。签名 base64 留档：
  `MEYCIQCcJ9Flkb9Ko0ML5XYQJX0eswRGgcV9yNSjB8pe4xX+cwIhAP3vwlv83NCN3ems2Ln82/5gYCFUOEc9ceJVXoFWcFNb`
- **推送**：GitHub Contents API 推 `.sig`（commit `4f51a975`）与 json（branch=main，逐字节 GET 复核一致）；**未执行 `git push origin main`**。
- **四镜像实测（2026-11-19）**：jsDelivr / gh-proxy.com / ghfast.top / ghproxy.net 全部返回 `1.1.0 / 66 / force:false`，JSON sha256 一致（`3966ccce7bb9…`），逐一 K1 验签 `Verified OK`；`.json` 与 `.sig` 各 GET purge 一次（status `finished`，CF/FY true）。经 ghfast.top 完整下载 APK，SHA-256 与本地构建逐字节一致；官方与两镜像下载直链 HEAD 均 200 且 `Content-Length=5064902`。
- **强更闸**：`ARCO_MIN_BUILD=63` 不变，vc66 直接过闸；旧 1.0.5/vc63 仍可通过（常规更新，非强更）。

### 🔴 1.0.5 / vc63 强制发布（2026-11-16，唯一带 `force:true` 的正式版）

- **构建**：从含 T25（`matches.syncedAt` 毫秒化 + Room v8 迁移 + 副本判据混口径防御）的当前树**重切 vc63**；
  08:29 那份旧 vc63（不含 T25）作废。APK 5,048,518B，签名证书 `2a7a0b6e…0a9d80`（CN=Arco，与前版同 key）；
  `mapping-1.0.5-code63-20261116-1459.txt` 已归档。Windows zip 同批重出（**最后一个 Windows 版本**），
  资产名 `Arco-1.0.5-windows-x64-20261116.zip` 72,560,895B。
- **清单**：`versionCode=63 / force=true / publishedAt=2026-11-16T07:04:25Z / keyId=k1`；含 `assets[]`
  （apk/zip 的 sha256+size）与镜像置前的 6 条 links（每平台：githubproxy.cc / ghfast.top / 官方直链）。
  K1 签名复验 `verify=true`；签名 base64 留档：
  `MEYCIQCQEpg9aySVXbGGiZcrBXE5JYHFpHAJWi1H6TWpZlddqAIhAJ7XBJ09j2p5eAGxLils9ROJeWAusSRxcDijWok0GiVE`
- **四镜像实测（2026-11-16）**：jsDelivr / gh-proxy.com / ghfast.top / ghproxy.net 全部返回 `versionCode=63`、
  `force=true`，逐一 K1 验签 `verify=true`；jsDelivr 已 GET purge。APK 经 `githubproxy.cc` 完整下载，
  SHA-256 与本地构建逐字节一致；官方与两镜像的 APK/zip `HEAD` 均 200 且 `Content-Length` 精确匹配。
- **强更闸**：`ARCO_MIN_BUILD=63` 已写入 arco-auth secrets 并实测——build 59 ⇒ `503 update_required`，
  build 63 ⇒ 通过闸（假凭据走到上游，`401 mihoyo_credentials_rejected`）。
  ⇒ 全体旧版（1.0.4/vc59 及更早）换票被拒，配合 `force:true` 只能更新到 1.0.5。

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

> 🔴 **vc63 例外**：它在 2026-11-16 被直接对外强制发布（见 §3 专节），故不在此表重复登记。
> 🔴 **vc65 / vc66 例外**：vc65 是 1.1.0 的 D-3 中间构建（未发布），vc66 为 1.1.0 正式构建，2026-11-19 直接对外发布（见 §3 专节），均不在此表重复登记。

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

### 10-29（1.0.2 发布后的内测构建，versionName 仍为 1.0.2）

| versionCode | 日期 | 交付物 | 主要内容 |
|---|---|---|---|
| 40 | 10-29 08:45 | `Arco-1.0.2.APK` 4,833,214B | 好友关系拓扑上报链 + 队友/对手标注（**未登记细节，据拓扑可行性报告**） |
| **41** | 10-29 17:01 | `Arco-1.0.2.APK` 4,833,214B<br>SHA-256 `4AEF6EFC…1661929DA` | friend_rate 解析加固：**顶层 f4 容器锚定，缺容器按失败、绝不上报空列表**（覆盖式 RPC 防空写）；双账号（261/277）交叉实证 + 578 项 desktopTest 全绿。真机 `2162f16c` 已回执：logcat 上报 18 人成功，后端 18 行且集合一致 |
| **42** | 10-29 19:31 | `Arco-1.0.2.APK` 4,833,210B<br>SHA-256 `027E1249…D0E4EE9D`（22:55 被 43 顶下 canonical 名，旧包**没删**，另存为 `Arco-1.0.2-code42.APK`） | 进游玩页自动静默上报（UpToDate 也路过）+ 24h 节流/本地快照差分/可删除/bootstrap 对账 + 切号身份双闸；记录页对话框改版与最近拉榜本地缓存。Desktop 590 项 + Android 52 项全绿、独立静态验收通过。<br>真机 `2162f16c` 已回执（10-29 20:09 覆盖安装，数据保留）：UI 三项（去「我」/ 胜利 chip 回 KDA 行 / 段位单色整行「传奇27星 · 5700分」）与设计一致；`user_version=7`；`ladder_ranking_cache` 33 行（seasonKey 7.1，fetchedAt 20:09:01）⇒ 新缓存确实在写，且对话框显示分与缓存行逐一对上（283894571→5700、102111700→11780）。<br>🔴 **未回执**：①「进游玩页→自动静默上报」本次无上报日志，与 24h 节流窗口一致（17:01 刚报过），须待节流过期后看 `friend reports reconciled` + 后端行数才算新链生效；②记录页「查无此人⇒无段位布局」的负例未采到（点到的 8 人恰好全在 33 行缓存内） |
| **43** | 10-29 22:18 安卓 / 22:53 桌面 | **两包**：<br>`Arco-1.0.2.APK` 4,833,218B<br>SHA-256 `4D3D0DA2…78809D`<br>`Arco-1.0.2-windows-x64-20261029.zip` 72,141,768B<br>SHA-256 `5F3A878D…591BEBBE`（解包 `Arco\Arco-1.0.2-windows-x64\`，`Arco.exe` SHA `228E6BF2…C9841EE`）<br>签名证书 `2a7a0b6e…0a9d80`（与 42 同一把 key，正向自检通过）<br>`mapping.txt` 已归档 `.agent_work/mapping/mapping-1.0.2-code43-20261029-2218.txt`（永不入库） | v4 微调轮（设计调研报告 §7）：① 玩家信息对话框段位行改 A 案加空格；② 新增「最近战绩」行（路线 C 诚实口径 = 本机可见的该玩家最新一局，**不叫**「最后同步」）；③ 点头像直接开头像下载弹层（记录页 / 天梯页两个入口）。<br>闸门：Desktop **603 项 / 69 套件全绿**（新增 `LastPlayTierTest` 12 项 + `observeMaxPlayAt` 空值契约）。两轮静态审查：首轮判「不可出包」的两条阻塞（详情对话框叠层盖住 Snackbar、`syncedAt` 口径注释失实）+ 两条应改（`uid.toLong()` 崩溃面、换账号浮窗残留）已全部修完，复审判**无新增阻塞**。<br>真机 `2162f16c` 覆盖安装（22:28，数据保留）冒烟**逐条对库核验**（拉 `arco.db` + `-wal` 反查，不看眼缘）：<br>· 段位行「传奇 122 星 · 15220 分」「传奇 96 星 · 12660 分」「传奇 86 星 · 11620 分」⇒ A 案空格生效；<br>· 最近战绩三档实测 **昨天 / 2 天前 / 10-20**，与 DB 里该 uid 的 `MAX(playAt)` 与日差逐一对上（187271049→10-28 00:51→昨天、213279646→10-27 01:10→2 天前、179432985→10-20 01:08→10/20）；同玩局数 5/0/0 亦与 `playAt` 同秒交集一致；<br>· 两个入口点头像 ⇒ 详情+玩家信息对话框**双双关闭**后弹层独占，保存提示「已保存到相册」在无障碍树里抓到；落盘 `头像_179432985_2026-10-29.png` 317,884B、`头像_187271049_2026-10-29.png` 300,085B；<br>· 无 FATAL/ANR，进程存活。<br> **顺带补上 42 的欠账**：22:28:42 抓到 `friend reports reconciled: uids=1 added=1 removed=0 bootstrap=true` ⇒ 静默上报新链确实在跑。<br>⚠ **未覆盖**：①「本地无该玩家任何行 ⇒ 整行不渲染」的负例真机不可达（榜内除 1 人外全有本地行），改由 Room 单测钉死「无行 ⇒ null 而非 0」；② 换账号残留修复未做真机切换（怕碰串味红线），仅静态审查通过；③ 占位头像走内置 PNG 那条分支未采到。<br>**Windows 绿包（22:53 新出）**：构建必须照 §3 写全 `--offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix` —— 22:47 那次漏了这三个开关，插件在 Windows 上无条件把 `:downloadWix` 拉进任务图，联网拉 WiX 读超时把整条链打断（`:shared:desktopTest` 当时已 603 项跑完，红的是打包不是测试）。<br>🔴 顺手修了一处**版本漂移**：桌面 `DESKTOP_VERSION_CODE` 停在 36 而 `:app` 已到 43 ⇒ 按 §2 四处一起改，并用 `javap -constants` 直接读**交付目录里那颗 `shared-desktop-*.jar`** 确认 `DESKTOP_VERSION_CODE = 43`、`material-icons-extended` 已换成 53,986B 子集 jar（整包 68.8 MiB，仍在 NFR-6 的 80MB 内）。<br>三绿之「Windows 启动存活」：双击交付目录的 `Arco.exe` ⇒ 进程存活 25s+、窗口标题 `Arco`、截图里登录墙 + 手机号/密码输入框 + 图标全部渲染（缺类会在合成期抛，说明裁剪子集够用），测毕已关闭进程。⚠ 桌面这次只验到登录墙，未登录进四 tab，故 about/seasons 页的图标未逐项复采。 |

---

### 10-31（逆向加固第二批后的首个 1.0.3 构建，**仅内部交付，未对外发布**）

| versionCode | 日期 | 交付物 | 主要内容 |
|---|---|---|---|
| **44** | 10-31 14:01:46 构建 / 14:05 交付 | `Arco-1.0.3.APK` 4,833,358B<br>SHA-256 `B318583B…B13FB866`（交付副本与构建产物**逐字节同哈希**）<br>已写入 `C:\Users\oscur\Desktop\Arco-Windows\SHA256.txt` 首行<br>签名证书 `2a7a0b6e…0a9d80`（**与 42/43 同一把 key**）<br>`mapping.txt` 已归档 `.agent_work/mapping/mapping-1.0.3-code44-20261031-1401.txt`（50,605,659B，与构建产物同哈希，永不入库） | 本轮=**外部逆向报告的加固第二批**（云端 3 项 + 客户端 4 项），详单见 `docs/ARCO-逆向加固-执行回执-2026-10-31.md` §8–§15。<br>· **B3b 行级时间闸**：生产 `arco_matches_insert_own` 的 WITH CHECK 追加 `play_at ≤ now+86400`（只拦未来不拦历史）+ 客户端上行前同口径滤行；<br>· **B7.2 撤权**：`arco_recompute_season_score` / `arco_level_stats_retention` 收回 anon+authenticated 的 EXECUTE（前者是 SECURITY DEFINER，能绕过榜表 RLS 读 `visible=0` 的行）；<br>· **B6 导入闸**：只认当前登录账号 + 其余条目按账号剔除；`MAX_IMPORT_MATCHES` 改按**单账号**计（整文件求和会废掉多账号机器的自产备份）；<br>· **F4 日志脱敏** · **F5 更新链路 host 白名单 + 版本交叉约束**；<br>· 待审文案见 `docs/ARCO-新增文案-待审批清单-2026-10-31.md`（U1–U5 已落码、**待追认**；U6 未落）。<br>闸门：`:shared:desktopTest` **650 项全绿**（= jvmSharedTest 608 `@Test` + desktopTest 42，逐项对得上）、`:app:testDebugUnitTest` **52 项全绿**；派单两轮只读静态审查的 9 条结论逐条处置（2 条判**不成立**并以代码自证、3 条修复、4 条如实记为尾巴）见回执 §12。<br>签名与版本核验（AGP 8 只出 **v2** 方案 ⇒ `unzip -l \| grep META-INF` 里没有 `CERT.RSA`，这条判据已过时，以 `apksigner verify` 为准）：<br>· `verify --print-certs` ⇒ **1 个签名者 `CN=Arco`**，证书 SHA-256 `2a7a0b6e…0a9d80`；`--verify-v1` **false** / `--verify-v2` **true**（与 AGP 8 行为一致，非缺陷）；<br>· `badging` ⇒ `versionCode='44' versionName='1.0.3'` 与 `app/build.gradle.kts` 一致；<br>· R8 mapping 里**存在**本轮新增符号（`partitionUploadableMatches` / `UpdateUrlPolicy` / `selectImportAccounts`），且 `DevToolsMain` / `CredentialInjector` **不存在** ⇒ 调试入口确实被剥离。<br>🔴 **未做**：① 真机安装与冒烟（**用户明确禁止**，我批准前不得再操作设备）⇒「装机后不崩、四 tab 可用」这一条只有单测与静态审查背书；② 未对外发布（不建 Release、不改 `arco-update.json`、不 push）。<br>⚠️ 版本号四处已同步（`app/build.gradle.kts` 权威 / `PlatformEnv.desktop.kt` / `desktop/build.gradle.kts` / `DesktopPlatformEnvTest` 断言），**桌面 1.0.3 绿包本轮未出**，交付目录里的 Windows 包仍是 1.0.2 / code 43。 |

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

- `force: true` ⇒ 强制更新（单按钮、不可关闭，2026-10-14 真机验证过）。**当前 1.2.0/vc69 为 `force: true`（强制更新，2026-12-13 真机复验）**；
  上一次 1.1.2/vc68 为 `force: false`（常规更新），1.1.1/vc67 同为 `force: false`；
- 验签失败（清单在但签名不对/缺失）⇒ 客户端**拒绝降级**到未签名的 Release API 路径，最终 `NoSource` ⇒ 手动检查显示「检查失败」，**不会**误报「已是最新」。
