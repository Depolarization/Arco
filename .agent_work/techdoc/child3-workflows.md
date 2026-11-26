# child3 · Arco 工程主要工作流程提取（开发→构建→发布→分发→云侧部署→运维→事故响应）

> 用途：《面向 AI agent 的技术特点与工程流程总览》素材之三。
> 依据：docs\ 10 份必读文档 + update.json / arco-update.json + supabase\ + tools\ + .github\ + gradle 构建脚本实读。
> 日期：2026-11-05。引用一律绝对路径。密钥/token/口令均以 <REDACTED> 代替（本文件未涉及原文，仅注明出处）。

---

## 0. 总览：两条线拓扑（一切流程的地基）

- **源码线**：本地 `master` 分支，**永不推送**（闭源）。工作根 `D:\AndroidStudioProjects\Arco`。
- **运维线**：远端 `Depolarization/Arco` 的 `main`，只承载 **12 个文件**：`arco-update.json`、`arco-update.json.sig`、`.github/workflows/*`（4 个 workflow）+ season_sync 脚本 + 3 个 fixtures。
  - 🔴 绝不 `git push origin main`（会泄漏 664+ 提交的源码）；清单只能走 **GitHub Contents API PUT（branch=main）**，tag/Release 由 API 以 `target_commitish=运维线 commit` 创建。
  - workflow 文件的更新 Contents API 必 404（GitHub 安全设计），需 **workflow scope 的 PAT** 从 `origin/main` 开分支推（出处：`D:\AndroidStudioProjects\Arco\docs\ARCO-版本与发布.md` §1、§5；`D:\AndroidStudioProjects\Arco\docs\ARCO-覆音赛季切换事故排查-2026-11-04.md` §8.2）。

---

## ① 标准发版流程（逐步骤）

来源：`D:\AndroidStudioProjects\Arco\docs\ARCO-发版与分发标准流程.md`（runbook，2026-10-19 制定）、`D:\AndroidStudioProjects\Arco\docs\ARCO-版本与发布.md` §5。

### 1.1 版本号规则（3 处权威 + 1 处断言）

| 文件 | 字段 | 说明 |
|---|---|---|
| `D:\AndroidStudioProjects\Arco\app\build.gradle.kts` | `defaultConfig.versionCode / versionName`（当前 **59 / 1.0.4**，实读确认） | 权威源 |
| `D:\AndroidStudioProjects\Arco\shared\src\desktopMain\kotlin\com\gimw\arco\platform\PlatformEnv.desktop.kt` | `DESKTOP_VERSION_NAME / DESKTOP_VERSION_CODE` | 桌面自报版本 |
| `D:\AndroidStudioProjects\Arco\desktop\build.gradle.kts` | `arcoVersionName`（当前 "1.0.4"） | 决定产物目录名 / zip 名 |
| `D:\AndroidStudioProjects\Arco\shared\src\desktopTest\...\DesktopPlatformEnvTest.kt` | `assertEquals(...)` | 改漏这里测试红 |

- `versionName`：对外语义版本，**只在正式发布时递增**（bug +修正位 / 功能 +次位 / 不兼容 +主位）。
- `versionCode`：安装序号，**每次构建递增、永不回退**，与 versionName 无算术关系（1.0.2 用 26，因为内测包已推到 25）。2026-10-19 用户裁决：正式发布时两者同步递增。
- 客户端更新判定**先比 versionName**，manifest versionName 为空才退回 versionCode（`ARCO-版本与发布.md` §2）。

### 1.2 构建命令

```powershell
$env:JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"   # 必须 JDK 21；裸 gradlew 会走 Java 8 失败
Set-Location D:\AndroidStudioProjects\Arco
# Android release：必须 PowerShell（签名口令在用户级环境变量）
.\gradlew.bat --offline :app:assembleRelease
# Windows 绿色包：三开关一个不能省
.\gradlew.bat --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix
```

- 🔴 2026-10-29 实测：漏 `--offline`/`-x :downloadWix` 时插件把 `:downloadWix` 拉进任务图，联网拉 WiX 超时 ⇒ BUILD FAILED，但 `:shared:desktopTest` 已绿 —— **红在打包不在测试**，别误判成代码问题（runbook §3；`ARCO-版本与发布.md` §4 code 43 条目）。
- 产物：`app\build\outputs\apk\release\app-release.apk`；`desktop\build\compose\binaries\main\app\Arco\`（解包目录）；`desktop\build\greenZip\Arco-<ver>-windows-x64.zip`。
- 验「发出去的字节真是这一版」：`javap -constants -classpath <解包目录>\app\shared-desktop-*.jar com.gimw.arco.platform.PlatformEnv_desktopKt` 读 `DESKTOP_VERSION_CODE`。
- gradle 发布相关 task（`D:\AndroidStudioProjects\Arco\desktop\build.gradle.kts` 实读）：`createDistributable`（jpackage app-image + jlink）→ `subsetMaterialIconsJar`（扫 class 常量池，把 37MB material-icons-extended 裁成数十 KB 子集，命中 0 类即 GradleException 拒绝出包）→ `packageGreenZip`（自定义 Zip task）；`prepareWixPlaceholder` 为 WiX 输入占位。`-ParcoDevTools=true` 才把调试入口（--screenshot/--inject-credential/--sync-now）编进包，**发布默认剥离**。
- Android release 开 R8：`isMinifyEnabled=true + isShrinkResources=true`（`app\build.gradle.kts`），**每次发版必须归档 mapping.txt** 到 `.agent_work\mapping\`（永不入库）。

### 1.3 签名

- **Android（自动化）**：`signingConfigs.release` 读用户级环境变量 `ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD`（值 <REDACTED>，出处：本机用户级环境变量）/ `ARCO_KEY_ALIAS`（=`arco_key`）；缺一个即 `GradleException`（条件守卫：仅请求 release 产物时校验，见 `app\build.gradle.kts:22-33`）。keystore `D:\AndroidStudioProjects\Arco\arco_release.keystore` **不入 git**（实读确认在盘，另有 .bak 备份）。
- **验收只认 apksigner**：`apksigner verify --print-certs`（1 个签名者 CN=Arco）、`--verify-v2=true` 必须 PASS；`--verify-v1=false` 是 **AGP 8 预期**（minSdk=24，v2 足够），旧判据「META-INF/CERT.RSA 存在」已作废。证书 SHA-256 `2a7a0b6e…0a9d80`（42/43/44 同一把 key）。
- **Windows**：OV 代码签名**待采购**（CI 推荐云签名服务）。未签名 ⇒ SmartScreen「未知发布者」。Authenticode 只能签 `Arco.exe` 启动器，**jar 覆盖不到**（jar 靠清单签名+哈希对照）。不签 runtime/JDK dll；不给 Windows 端加 R8（WIN-SEC-AUDIT2 §B2）。

### 1.4 更新清单 + 分发渠道（详见②）

- 生成 `arco-update.json` + 分离签名 `arco-update.json.sig`（ECDSA P-256，`openssl dgst -sha256 -sign` → base64 DER，96B，实读确认在仓库根）；复验 `openssl dgst -sha256 -verify arco-update-pub-K1.pem` ⇒ `Verified OK`。
- SHA-256 三行（apk/zip/exe）写 `C:\Users\oscur\Desktop\Arco-Windows\SHA256.txt`；交付目录固定 `C:\Users\oscur\Desktop\Arco-Windows\`（覆盖前旧解包目录改名 Arco-<日期> 留回滚）。
- 发布顺序（**不能反**，`ARCO-版本与发布.md` §5）：
  1. 建 Release **草稿**先传资产（tag `v<versionName>`，target_commitish=运维线 commit，资产名与清单 URL 完全一致）；
  2. 验链 `curl -sIL` 200（Python urllib HEAD 会误报 404）；
  3. 改 `arco-update.json`（versionName/versionCode/force/body/links）；
  4. 签名并复验（🔴 只用 `arco-update-pub-K1.pem`；**绝不能用 `.agent_work\jwt_keys\es256_*`**——那是 Supabase JWT 密钥，2026-10-20 误用导致全体客户端检查更新失败）；
  5. Contents API 推清单与 .sig 到 main（绝不推 master）；
  6. **GET** purge.jsdelivr.net 强刷两文件（必须 GET，POST 返回 MethodNotAllowed），响应 `status: finished`；
  7. **四镜像逐一验签**（jsDelivr/gh-proxy/ghfast.top/ghproxy.net）+ 字节一致；jsDelivr 分辨缓存 `s-maxage=43200`（12h）可能滞后，purge 完必须复验内容；
  8. 旧版设备实测「检查更新→弹窗→打开链接」全链路；
  9. 回写 `ARCO-版本与发布.md` §3/§4 登记表。
- **两个致命顺序错误**：只推 Release 不改清单 ⇒ 老用户收不到提示；先推清单后传资产 ⇒ 用户点 404。
- **回滚**：清单回滚到上一版并重签（versionCode 不降、`force:false`+公告）；止血可把 links 指旧包；密钥泄露 ⇒ K2 重签发布、K1 从下一版客户端移除（客户端内置双公钥零窗口轮换）。

---

## ② 应用内更新 / 强制更新机制

来源：`arco-update.json`/`update.json` 实读；`shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\update\{UpdateApi.kt, UpdateChecker.kt, UpdateModels.kt}`；`shared\src\jvmSharedMain\kotlin\com\gimw\arco\domain\ArcoConstants.kt:60`；runbook §5；`ARCO-版本与发布.md` §7。

- **双清单现状**：`D:\AndroidStudioProjects\Arco\update.json`（旧格式，**停在 1.0.0/3**，老版本 App 仍在读，发布时**不要动它**）；`D:\AndroidStudioProjects\Arco\arco-update.json`（现行清单，**1.0.4 / 59 / force:true**，links 8 条 = android+windows 各 4：githubproxy.cc 高速 / ghfast.top / gh-proxy.com 备用 / github.com 官方直链）。旁边 `arco-update.json.sig` 96B base64 DER 分离签名。
- **算法**：ECDSA P-256 + SHA-256（`SHA256withECDSA`，`UpdateApi.kt:198`）。选型理由：minSdk 24 平台 JCA 无 Ed25519、API 29–32 不可靠；`SHA256withECDSA` 从 API 11 起双端通吃（runbook §5.1）。
- **分离签名**：签 `arco-update.json` 原始字节，四镜像空白/字段序不一致 ⇒ 签名塞 JSON 内必然验不过。
- **客户端流程**：四镜像逐个取清单（候选列表在 UpdateApi）→ 从**同一镜像**取 .json+.sig → **先验签后解析**（keyId 对应 `ArcoConstants.UPDATE_PUBKEYS`，逐个尝试公钥，任一通过再回查清单 keyId 一致；k1 公钥为 SPKI base64，代码注释明示「可公开材料」，私钥只在发版机）→ 验签失败 = `SignatureFailure`（攻击信号，**绝不降级**到未签名的 Release API 路径）⇒ 手动检查显示「检查失败」，**不会**误报「已是最新」；通道类失败单独分类 `NetworkFailure`（说真话：让用户查网络）。
- **F5 双闸（2026-10-31 接线）**：
  1. host 白名单 `UpdateUrlPolicy.TRUSTED_DOWNLOAD_HOSTS` = {github.com, objects.githubusercontent.com, codeload.github.com}，OkHttp HttpUrl 精确比对（`github.com.evil.com`、`github.com@evil.com`、非 https 全拒）；收口 `UpdateChecker.buildAvailable`，越界 links 逐条剔除，某平台一条可信链接不剩 ⇒ 整体降级为**纯文本**（`UpdateUntrustedReason.OffWhitelistHost`），不给可点按钮。⇒ 发版新前提：**每平台至少留一条白名单 host 直链**，镜像代理 host 不是可信发包通道。
  2. 版本交叉约束：清单声称有新版本时调 `fetchLatestRelease()` 佐证，versionName > tag ⇒ `VersionNotCorroborated` 降级；API 不可达 = 无从比对 ⇒ 放行（清单已验签）。
- **强更**：`force:true` ⇒ 单按钮不可关闭弹窗（1.0.0 真机验证过；当前清单 1.0.4 即 force:true）。
- **jsDelivr 缓存红线**：每次改完清单必须 GET purge `.json` 与 `.sig` 各一次，否则边缘节点用「旧清单+仍有效的旧签名」让老用户判「已是最新」（2026-10-20 实测事故）。
- **测试**：`shared\src\jvmSharedTest\kotlin\com\gimw\arco\data\update\UpdateCheckerTest.kt`、`UpdateCheckerGateTest.kt`、`UpdateManifestLiveFixtureTest.kt`（后者用内置公钥对**线上真实清单**做 live 验签）。

---

## ③ 云侧 Supabase 部署与加固

来源：`D:\AndroidStudioProjects\Arco\docs\ARCO-云侧安全加固方案.md`、`ARCO-云侧P0加固-执行清单.md`、`supabase\functions\arco-auth\index.ts` 实读、runbook §5.9、覆音事故文档。

- **演进**：2026-10-11 用户裁决从 CloudBase 换 **Supabase 免费版**（省钱；威胁模型 T1 横向越权 + T2 资源耗尽不变，三档 SQL 闸照做）。项目 ref：`auvlvmmvelfdovwbhlvv`（见 keepalive.yml 注释）。
- **鉴权架构**：客户端**不持有任何可离线复现的凭据**（旧 CloudBase 盐已彻底删除）。`supabase\functions\arco-auth\index.ts`（Deno Edge Function，v6 2026-10-21 上线，单文件 index.ts + deno.json）：
  - `POST /functions/v1/arco-auth` body `{cookieToken, accountId, gameUid, version?, platform?}`；
  - 调米哈游 `getUserGameRolesByCookie`（纯 REST）验证「该账号确实拥有 gameUid」，不归属 ⇒ 403 `game_uid_not_owned`；
  - 用非对称私钥（jose `SignJWT`/`importPKCS8`）签 JWT：`sub=u<gameUid>`、aud/role=authenticated、TTL 12h ⇒ 客户端拿 token 直连 PostgREST；RLS 行级隔离 `cloud_uid = request.jwt.claims.sub`。
  - 错误分层 v6：503 上游超时/5xx（Transport，别重扫）/ 401 `mihoyo_credentials_rejected`（真该重扫）/ 403；上游预算 8s+5s **必须 < 客户端 readTimeout 20s**（v5 的 22s 导致 503 送不到客户端）；失败缓存只留确定性拒绝（一次网络抖动不挡 60s 重试）；凭据绝不落日志，uid 只落 sha256 前 8 位掩码。
- **仓库组织（实读确认）**：`D:\AndroidStudioProjects\Arco\supabase\` 只有 `functions\arco-auth\` + `.temp\`（cli-latest、linked-project.json，supabase CLI link 痕迹）。**没有本地 migrations 目录**——SQL 变更以 `.agent_work\` 下底稿执行：`p0-hardening.sql`、`ops\arco_ops_capacity.sql`/`arco_usage_daily.sql` 等，经控制台 SQL 编辑器或 Management API（curl）手工应用。
- 🔴 **运维 SQL 非 ASCII 红线**（runbook §5.9，2026-10-31 D9 事故）：任何 `curl -d` 直发的 Management API SQL 请求体不得含非 ASCII（Git Bash 按 GBK 发出 ⇒ 落库双编码乱码）。正确做法：SQL 落 UTF-8 文件 → `json.dumps({'query': sql}, ensure_ascii=False)` → `curl --data-binary @file`；回读核验必须含文本字段 + 字节级断言（如 `length(name)=4 AND length(name::bytea)=12`）。
- **P0 数据层闸**（三档，纯 SQL，防 T2）：
  - A1 `raw_kv` 长度 CHECK ≤4096（实测均值 68B，余量 ≈39×）；
  - A2 语句级触发器批量 ≤500 行且单批单 cloud_uid（客户端 PAGE_SIZE=200，余量 2.5×–100×）；
  - A3 每用户行数配额 50000（≈20 年）+ A4 全表硬闸 500 万行（SECURITY DEFINER 计数绕 RLS）；
  - 阈值按实测留 2.5×–25000× 余量，「正常使用数学上不可能触闸」；在克隆表上跑 P0-PASS×6/FAIL 0 正负测试；本地用嵌入式 PostgreSQL 18.6 预验过。
  - `arco_matches` **无 DELETE 策略**（只追加语义；测试哨兵行必须 ROLLBACK，否则只能管理员清）。
- **逆向加固第二批（2026-10-31）**：B2 `arco_seasons_client_skip` 触发器静默丢弃客户端赛季写入（**GitHub Actions 成为 arco_seasons 唯一写者**）；B3b `arco_matches_insert_own` WITH CHECK 加 `play_at ≤ now()+86400`（只拦未来），客户端 `ArcoConstants.CLOUD_PLAY_AT_FUTURE_TOLERANCE_SEC=86400` 同口径预滤（按批 all-or-nothing，一条未来行会让整批存量永久卡云外）；B7.2 收回 SECURITY DEFINER 函数（`arco_recompute_season_score`/`arco_level_stats_retention`）对 anon+authenticated 的 EXECUTE。
- **密钥纪律**：`SUPABASE_SERVICE_ROLE_KEY` 只进 GitHub Secrets / 本机环境变量（tools\arco_stats.py 用 `ARCO_SUPABASE_SERVICE_KEY` 读），绝不进代码/文档/APK；`.agent_work\jwt_keys\` 的 es256 密钥对只用于 Supabase JWT，**与更新清单签名密钥不是同一对**（10-20 事故教训）。

---

## ④ 日常开发循环（验证与冒烟）

来源：`D:\AndroidStudioProjects\Arco\docs\ARCO-执行提示词.md`、`ARCO-保活提示词.md`、`ARCO-对话框抖动与热度解冻-2026-11-03.md` §三、`ARCO-版本与发布.md` §4。

- **环境事实**：JDK `C:/Users/oscur/.jdks/ms-21.0.12.1`；SDK `D:\AndroidSDK`；真机 Redmi K30 5G（`2162f16c`）长期可用；构建走 PowerShell（签名 env 在用户级）。
- **日常命令**：`:app:assembleDebug` → `adb install -r`（**覆盖安装，绝不卸载**——卸载毁登录态）；单测三层：`:app:testDebugUnitTest`（52 项）、`:shared:testDebugUnitTest`（Android 变体 ~306）、`:shared:desktopTest`（JVM 共享层全量，761+ 项，每次改动的**主闸门**）。
- **指标验收**：核心统计是**纯函数**（domain/stats，入参 List<Match>+TimeWindow，不碰 Room/网络），用固定证据文件（kv_capture P1_game_records_menggong.bin）解析结果直接落成 JUnit 断言（N=76 胜33/负27/完成15/未完成1 等基准，执行提示词 §5.2）。
- **验收范式**（执行提示词 §3.3–3.5，工程强约束）：实现→冻结→静态验收∥动态验收（双轨独立、由非实现者执行）→汇总问题→统一修复→复验；**验收不采信子代理自述**，必须独立复算（`git show <hash>` 逐行审 diff、重跑检查命令、复算数字）；真机证据必须落盘可复核；子代理报告 ≤200 字（改了什么/怎么验的/有无偏离）。
- **冒烟纪律**：截图+看图逐条给「截图路径+我看到的+PASS/FAIL」，无截图的结论标「无法判定」；数据类结论**对库核验**（拉 `arco.db`+`-wal` 反查，不看眼缘）；`logcat -b crash` 0 字节；负例真机不可达时用 Room 单测钉死并如实记「未覆盖」。
- **桌面双闸**：`.agent_work\verify_runtime_modules.py`（jlink 模块集 vs jar 引用）+ `.agent_work\verify_no_stub_bindings.py`（扫 `*_commonStubsKt` 桩绑定），改过 runtime 模块集或依赖时**必须双绿**。
- **入库自检**：`git diff --cached --name-only | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"` 输出必须为空。
- **知识路由**：`.task/START-HERE.md` 唯一接续入口（每次接手先读后更新看板，看板与 `git log` 冲突时以 git 为准）；`.task/DOC-INDEX.md`（该读哪份材料哪一节）+ `.task/PITFALLS.md`（同一个坑第二次出现=维护失败）；结论产生时即落盘，防上下文压缩丢失。

---

## ⑤ 运维与保活机制

来源：`D:\AndroidStudioProjects\Arco\docs\ARCO-上线前运维落地-2026-10-13.md`、`.github\workflows\` 4 份 yml 实读、`ARCO-保活提示词.md`。

- **载体**：GitHub Actions（运维线仓库），告警=Issue 分级。4 个 workflow（实读确认）：`keepalive.yml`、`capacity-report.yml`、`season-sync.yml`、`heat-sample.yml`。
- **keepalive（P0）**：每 3 天 04:00 UTC GET `{SUPABASE_URL}/rest/v1/`（带 anon key）。判定：2xx/3xx/4xx=服务在响应（保活有效）；仅 5xx/超时红叉。🔴 Supabase 免费档 7 天无活跃自动暂停，暂停后无法自动恢复 ⇒ 红叉后到 Dashboard 手动 Restore。
- **capacity-report（P1）**：每日 05:00 UTC 调 RPC `arco_capacity_snapshot()`（SECURITY DEFINER，行 1=`pg_database_size` 全库口径——业务表 SUM 会把 11.6MB 低估成 0.59MB，差 20 倍）→ `db_total/500MB` 占比 → ≥60% 建 `[容量告警:WARN]` issue（label warning）、≥80% `[容量告警:CRIT]`（urgent+红叉）；同级 open issue 存在则跳过（幂等）；阈值是 workflow env 常量。
- **season-sync**：`*/30 * * * *` cron；先跑 `.github\scripts\test_season_sync.py` 离线单测（红了不许写库）→ 抓官方公告解析赛程 → 写 `arco_seasons`（ON CONFLICT DO UPDATE 幂等 + 守卫触发器）。早退判据 `now < whole_end-6h` 跳过（软失败 exit 0 不刷红）；退出码 1=真异常需人看；concurrency `cancel-in-progress: false`。**B2 加固后是 arco_seasons 唯一写者**。2026-11-04 衔接校验从「无缝 ±60s」改为「顺序单调 + 有界间隙（gap≥-60s 且 ≤3 天）」+2 项回归测试。
- **egress 周巡检**（半人工）：无 API，每周一 Dashboard 抄 Egress/DB size/MAU 三数记台账（`ARCO-上线前运维落地-2026-10-13.md` §4/§5）；>60%（3GB）连续 2 月评估升 Pro；实时告警/按用户拆分**明确做不到**。
- **用量看板**：`D:\AndroidStudioProjects\Arco\tools\arco_stats.py`（实读）——只读 `arco_usage_report` RPC 聚合值（不含 uid_hash），服务端密钥只从环境变量 `ARCO_SUPABASE_SERVICE_KEY` 读，产出控制台表+`arco-stats-<日期>.html`（HTML 不含密钥）。`tools\gen_launcher_icon.py` = 启动图标生成器（满弦主题、单源管线，同 GIGI）。
- **客户端侧保活**：WorkManager `KeepAliveWorker` 日粒度周期任务（`ExistingPeriodicWorkPolicy.KEEP`，复用 `SyncOrchestrator` 单例，S0 天然续期 ugc_token）；红线：静默（失败不弹任何东西）、无新增权限/ receiver、不踢下线、凭据不进日志；stoken 是唯一根凭据（≥5 天寿命，无 refresh 端点，到期只能重签/重扫）。
- **Secrets 清单**：GitHub 仓库配 `SUPABASE_URL` / `SUPABASE_ANON_KEY` / `SUPABASE_SERVICE_ROLE_KEY`（service_role 值 <REDACTED>，出处：GitHub Secrets，绝不进代码）。

---

## ⑥ 事故响应模式（两份事故文档归纳）

样例：`D:\AndroidStudioProjects\Arco\docs\ARCO-覆音赛季切换事故排查-2026-11-04.md`、`ARCO-对话框抖动与热度解冻-2026-11-03.md`；另参考 runbook §5.9（SQL 乱码）、`ARCO-版本与发布.md` §5（JWT 密钥误用）。

**通用八步模式**：
1. **触发信号**：监控红（Actions 连续失败）或用户反馈（段位显示异常/对话框抖动）。
2. **只读静态排查先行**：本轮不改代码（「本轮只读」「无代码改动（纯排查）」），结论先行 + 严重性分级表。
3. **证据链到可定位处**：Actions 日志原文摘录、本地未提交 diff 的注释原文（A10 事故的根因记录在 `SeasonCapture.kt` 注释里）、代码行交叉印证（`CloudBaseGateway.kt:105`）、DB 反查（`matches LEFT JOIN profiles` 缺失 0/221）。
4. **影响矩阵**：逐版本（新版 code57 / 旧版）、逐日期（今天/明天）判定受影响面与次生风险（如「11-05 起覆音天梯上报全量被拒」）。
5. **修复建议编号列清单等裁决**（F1–F4），含「不做这条会怎样」的最紧急项标注；修复与验证以**追记**形式补进同一文档（§8）。
6. **最小修复 + 回归测试钉死事故场景**：如 `test_maintenance_gap_is_accepted`（+1h/+12h 放行）与 `test_oversized_gap_is_rejected`（10 天拒）。
7. **优先找零代码/既有通道解法**：覆音脏行自愈最终走既有 `restoreFromCloud` 下行通道（12h 节流全量拉 seasons、REPLACE 覆盖脏行）⇒ 全部客户端含旧版 ≤12h 自愈；硬编码 `ensureXiaoLian` 种子已删除（违反规格「赛季名/区间不得硬编码进前端」）。
8. **如实记账**：抓不到过渡帧就写明采样精度不足并改用代码层面证据；失误专节（「这一轮我自己的失误」）；修复部署方式写明（Contents API + PAT，误 push 被 non-fast-forward 拒绝后核对远端 12 文件未污染）。

**已沉淀的教训型红线**：运维 SQL 非 ASCII 双编码乱码（10-31）；用 Supabase JWT 密钥签更新清单致全员检查更新失败（10-20）；jsDelivr 旧清单+旧有效签名让用户判「已是最新」（10-20）；jlink 精简运行时 ≠ 完整 JDK（10-17）。

---

## ⑦ Windows 桌面移植现状与结论

来源：`D:\AndroidStudioProjects\Arco\docs\ARCO-Windows版移植-最终报告-2026-10-17.md`（含附录 A–D）+ `desktop\build.gradle.kts` 实读。

- **架构**：KMP 三模块 —— `:shared`（KMP，`jvmSharedMain` 103 文件：domain 15 + data ~60 + UI ~35）、`:desktop`（CMP 1.8.2 桌面壳，约 1000–1300 行，state 驱动导航自写壳替代 androidx.navigation）、`:app` 收敛为 17 文件（壳 2 + 不移植清单 15）。测试守恒迁移全程未破（357→686 项全绿）。
- **交付形态**：免安装绿色 ZIP（NFR-6 ≤80MB，实测 68.6–72MB），jlink 精简运行时 + material-icons 子集裁剪；数据目录 `%APPDATA%\Arco`，凭据 DPAPI 加密（`credential.bin`，桌面失败语义刻意 fail-fast 与 Android 不同——DPAPI 整文件失败降级会伪造假象）。
- **四场典型崩溃/缺陷与修复**（每场都有新回归闸）：
  1. **jlink 缺 `jdk.unsupported`**（sun/misc/Unsafe，DataStore 自动登录路径 NoClassDefFoundError）⇒ `desktop\build.gradle.kts` `modules("jdk.unsupported")`；新闸 `verify_runtime_modules.py`。教训：**凡改 runtime 模块集必须用打出来的 ZIP 复验，`:desktop:run`（完整 JDK）永远复现不了**。
  2. **androidx `*-jvmstubs` 桩家族**遮蔽 CMP 真实现（同包同签名顶级函数，编译期无告警）⇒ 按 group 排除 `androidx.compose.ui`/`animation`/`foundation`/`runtime` + navigation-jvmstubs；新闸 `verify_no_stub_bindings.py`。
  3. **同步阻塞主线程**（SyncOrchestrator 全文零 withContext、OkHttp execute 阻塞）⇒ 入口统一切 `Dispatchers.IO`（Android/桌面/ticker/探针全受益，同一份 jvmSharedMain 代码）。
  4. **CMP 桌面窗口 dp == AWT 单位 1:1**（反编译 `Windows_desktopKt.setSizeImpl` 实证，与密度无关）⇒ `clampedDefaultSize()` 开窗前按工作区 ×0.9 裁剪（show 后 setSize/setState 修正无效）。
- **取舍留痕**（报告 §五）：spec 被实测证伪 6 处均留档；「估算纪律」入工程记忆（禁用文件数当工作量代理；必须分搬迁/重构/新开发三档报）。
- **结论/现状**：Windows 版功能与 Android 一致（1.0.4 起 Windows 补齐热度卡片）；未代码签名（SmartScreen 首启提示），OV 证书待采购；`data/heat`、`data/detail` 等隐藏功能未移植（用户裁决）；版本号与 Android 复用同一套；关于页下载入口指向 Release 页（10-20 裁决：硬编码直链会断掉逐级升级链）。

---

## 附 · 待证项 / 未覆盖

1. runbook 声明「OV 证书与清单签名均未落地」但实读 `arco-update.json.sig`（96B）已存在且 1.0.4 清单带 force:true —— 说明 runbook §状态行落后于实际进度；1.0.4 发版是否按 runbook §10 清单全项打勾**无法从本地文档确认**。
2. `heat-sample.yml` 内容未读（用途从命名与 docs 推断为热度采样，未核）。建议查 `D:\AndroidStudioProjects\Arco\.github\workflows\heat-sample.yml`。
3. `ARCO-版本与发布.md` 登记表止于 1.0.2/26 与内测 44；1.0.3/1.0.4 的正式发布记录未见（1.0.4 清单已存在），交接时应向用户确认登记断档原因。
4. supabase 无本地 migrations 目录，云侧 schema 全量真值只能从云端 `pg_dump` 或 `.agent_work\` 底稿拼合 —— 新项目若复用应建立正规的版本化 migration 目录。
