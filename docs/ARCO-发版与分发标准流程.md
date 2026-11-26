# Arco · 发版与分发标准流程（runbook）

> 适用范围：**Android 版（release APK）**。
> 🔴 **2026-11-16 用户裁决：Windows 版终止，1.0.5 为最后一个 Windows 版本。**
> 此后不再构建、不再发布、不再验收、不再维护 Windows 包；§3 的 Windows 绿色包、§4.2 的 OV 签名、
> §6.1 的 zip 交付、§7.3 的 Windows 启动验收**一律停用**，仅作历史留档。
> 桌面源码与 `DESKTOP_VERSION_*` 仍随版本号同步修改（否则 `DesktopPlatformEnvTest` 会红），但**不产出交付物**。
> 状态：2026-10-19 制定；Android 侧已多次实发（1.0.2–1.0.5），实测记录见 §10 与《ARCO-版本与发布.md》。
> 当前版本基线：**1.1.0 / versionCode 66**（2026-11-19 构建；服务端 v10.1 B 方案 + D-3 + rawKv 移除）。

## §0.1 版本号体系（2026-10-19 重设）

| 字段 | 语义 | 递增规则 |
|---|---|---|
| `versionName` | **对外语义版本**（用户在「关于」页看到的） | **只在正式对外发布时**递增：修 bug +1 修正位（1.0.1、1.0.2…）；功能级变更 +1 次位；不兼容变更 +1 主位 |
| `versionCode` | **安装序号**（Android 用它判能否覆盖安装） | **每次构建都递增**，永不回退；与 versionName **无算术关系** |

- 🔴 内测构建也递增 `versionCode`，但 `versionName` 保持不变 —— 这样测试机能覆盖安装，而对外语义不乱跳。
- 🔴 例：1.0.0（code 3）是首个正式版；之后内测构建 code 4…12，versionName 仍是 1.0.0；
  第一次正式发版时把 versionName 定为 **1.0.1**（code 沿用当次构建号）。
- 关于页建议同时显示 `版本 X.Y.Z（构建 N）`，方便让用户报问题时说清是哪个包。

---

## 0. 一页速查（TL;DR）

```
① 改版本号（Android 权威 + 桌面同步，见 §2）
② 构建：assembleRelease
③ 签名：Android keystore（env 口令）
④ 生成 arco-update.json + 分离签名 arco-update.json.sig
⑤ 算 SHA-256（apk）写进交付说明
⑥ 交付到 `Desktop\Arco-Windows\`（1.0.5 四件套：apk + zip + `Arco\` + SHA256.txt；1.0.6 起仅 apk + SHA256.txt）
⑦ 两绿验收：静态全绿 · 安卓真机冒烟
⑧ 提交清单与签名到仓库（镜像自愈）→ 打 tag / GitHub Release
```

---

## 1. 前置条件（缺一项就停手）

| 项 | 要求 | 说明 |
|---|---|---|
| JDK | `C:/Users/oscur/.jdks/ms-21.0.12.1` | 裸 `./gradlew` 会走 Java 8 失败，必须显式 `JAVA_HOME` |
| Android 签名口令 | 用户级环境变量 `ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD` / `ARCO_KEY_ALIAS`（= `arco_key`） | **无回退**：`app/build.gradle.kts:22-33` 缺一个就 `GradleException` |
| keystore | `arco_release.keystore`（**不入 git**，另有 `.bak-*` 备份） | 丢了就再也发不出能覆盖安装的包 |
| 仓库 | `Depolarization/Arco` **必须 public** | 更新检查四镜像全依赖公开 raw/jsDelivr |
| 桌面端双闸 | `verify_runtime_modules.py`、`verify_no_stub_bindings.py` | 改过 runtime 模块集才必须重跑 |

> ⚠️ `setx` 只对**之后新启动**的进程生效。在 Git Bash 里 `env | grep ARCO_` 看不到，但 PowerShell 会话里看得到 —— **构建走 PowerShell 工具**（`$env:ARCO_STORE_PASSWORD` 已在）。

---

## 2. 版本号：Android 权威 1 处 + 桌面同步 2 处（仅测试用）+ 1 处断言

| 文件 | 字段 | 备注 |
|---|---|---|
| `app/build.gradle.kts` | `defaultConfig.versionCode` / `versionName` | **权威源**（唯一交付平台） |
| `shared/src/desktopMain/.../PlatformEnv.desktop.kt` | `DESKTOP_VERSION_NAME` / `DESKTOP_VERSION_CODE` | 桌面端自报版本；仅测试/调试 |
| `desktop/build.gradle.kts` | `arcoVersionName` | 决定产物目录名；1.0.5 后不再出包 |
| `shared/src/desktopTest/.../DesktopPlatformEnvTest.kt` | `assertEquals(…, …)` | **改漏这里会测试红** |

🔴 内测期规则已解除（2026-10-19 用户裁决）：`versionCode` 与 `versionName` **同步递增**，不再只改 code。
用户明确要求提版本号时，才四处一起改。

---

## 3. 构建

```powershell
$env:JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"
Set-Location D:\AndroidStudioProjects\Arco

# Android release（必须用 PowerShell：需要用户级签名环境变量）
.\gradlew.bat --offline :app:assembleRelease

# ⛔ Windows 绿色包（2026-11-16 起停用；1.0.5 是最后一个 Windows 版本，仅留档）
# .\gradlew.bat --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix
```

> 🔴 上面三个开关 **一个都不能省**（2026-10-29 22:47 实测）：漏 `--offline` 与 `-x :downloadWix`
> 时，插件在 Windows 上仍会把根任务 `:downloadWix` 拉进任务图去 GitHub 拉 WiX；网络一抖就是
> `SocketTimeoutException: Read timed out` ⇒ **BUILD FAILED，zip 还是上一次的旧文件**，
> 而 `:shared:desktopTest` 其实已经跑绿（红在打包、不在测试，别误判成代码问题）。
> 打包前另须确认 `:shared` 的 desktop 编译已反映本次改动：`createDistributable` 吃的是
> `shared-desktop-*.jar`，改过 `desktopMain` 就要连带重编。
> 验「发出去的字节真是这一版」：`javap -constants -classpath <解包目录>/app/shared-desktop-*.jar com.gimw.arco.platform.PlatformEnv_desktopKt`
> 读 `DESKTOP_VERSION_CODE`。

产物：

| 产物 | 路径 |
|---|---|
| APK | `app/build/outputs/apk/release/app-release.apk` |
| 解包目录 | `desktop/build/compose/binaries/main/app/Arco/`（含 `Arco.exe` / `app/` / `runtime/`） |
| 绿色 zip | `desktop/build/greenZip/Arco-<versionName>-windows-x64.zip` |

---

## 4. 签名

### 4.1 Android（已自动化）

由 `app/build.gradle.kts` 的 `signingConfigs.release` 读取环境变量自动完成，**无需手工步骤**。

验收**只认 `apksigner`**（路径取自 `local.properties` 的 `sdk.dir`，本机为 `D:\AndroidSDK\build-tools\36.0.0\apksigner.bat`）：

```bash
apksigner verify --print-certs app-release.apk   # 应有 1 个签名者，CN 与 keystore 一致
apksigner verify --verify-v1=true app-release.apk  # ❌ 会 FAIL —— 这是预期，不是缺陷
apksigner verify --verify-v2=true app-release.apk  # ✅ 必须通过
aapt2 dump badging app-release.apk | head -1        # versionCode / versionName 与 gradle 一致
```

🔴 **作废的旧判据**：本文件此前写「`unzip -l app-release.apk | grep META-INF` 应有 `CERT.RSA`」——
**AGP 8 起 release 包只打 v2（及 v3）签名方案，`META-INF/CERT.RSA` 根本不存在**，按旧判据会把
正常签好名的包误判成「未签名」。v1 只在 minSdk 需要兼容 API < 24 时才要求；我们 minSdk=24，v2 足够。
实测锚点：1.0.2/code43 与 1.0.3/code44 均为 `v1=false / v2=true`、证书 SHA-256 `2a7a0b6e…0a9d80`（同一把 key）。

### 4.2 Windows（OV 代码签名，**待采购**）— ⛔ 2026-11-16 起停用

> 现状：`Arco.exe` 与 20 个 dll **全部未签名** ⇒ SmartScreen 首启弹「未知发布者」。
> 未签名也意味着**无法防篡改**，只能靠 SHA-256 核对。

采购与准备：

1. 买 **OV 代码签名证书**（约 ¥1–2k/年）。2023 起 CA/B 论坛要求私钥存放在 HSM ⇒
   实际形态是「USB token」或「云签名服务」（Azure Trusted Signing / DigiCert KeyLocker 等）。
2. **CI 推荐云签名服务**（USB token 插不进 GitHub Runner）。

签名命令（本地 / 自建机）：

```powershell
signtool sign /fd sha256 /td sha256 ^
  /tr http://timestamp.digicert.com ^
  /a "C:\...\Arco\Arco.exe"
signtool verify /pa /v "C:\...\Arco\Arco.exe"
```

🔴 **签名的边界（必须写进交付说明，不要夸大）**：
- Authenticode 只能签 **`Arco.exe` 这个启动器**。`app/*.jar` 由 JVM 加载，**无法用 Authenticode 覆盖**。
- 所以签名证明的是「启动器是我发的」，**不能**证明「每个 jar 没被动过」。
- 真正覆盖 jar 的手段只有：清单签名（§5）+ 服务端哈希对照（尚未做）。

### 4.3 不要做的事

- ❌ 不要给 `runtime/**` 里的 JDK dll、`skiko-windows-x64.dll` 签名（不是我们的产物，签了反而可疑）。
- ❌ 不要给 Windows 端加 ProGuard/R8 混淆（结论见 `.task/progress/WIN-SEC-AUDIT2.md` §B2：防不住任何东西，且 Skiko/Compose 的 keep 规则风险高）。

---

## 5. 更新清单签名（`arco-update.json`）

### 5.1 🔴 算法选型修正：用 **ECDSA P-256**，不是 ed25519

原计划 ed25519，**存在平台的可用性风险**：

| 平台 | Ed25519 支持 | 结论 |
|---|---|---|
| Android `minSdk 24` | 平台 JCA **没有** Ed25519（curve25519 系原语在旧 API 上缺失） | ❌ 24 上必然不可用 |
| Android API 29–32 | 取决于系统 Conscrypt 版本，**不可靠** | ⚠️ 不能作为验签依赖 |
| Android API 33+ | `Signature.getInstance("Ed25519")` 可用 | ✅ |
| Windows JVM（JDK 21） | ✅ 支持 | ✅ |

我们 `minSdk=24`，且**验签失败会退化成"永远查不到更新"**——这种依赖不能赌机型。
替代方案：**ECDSA P-256 + SHA-256（DER 编码签名）**——`Signature.getInstance("SHA256withECDSA")`
从 API 11 起就有，双端通吃；签名约 70–72 字节，base64 后 ~96 字符。
（若坚持 ed25519，只能内置 BouncyCastle 或自实现，为几十行验签代码增加数 MB 依赖，不值得。）

### 5.2 文件形态：**分离签名**，不要往清单里塞字段

```
仓库根/
├── arco-update.json          ← 内容一字不改（四镜像字节一致）
├── arco-update.json.sig      ← base64(ECDSA-P256-SHA256 对上面文件的原始字节签名)
└── arco-update.pub.json      ← {"keyId":"k2","alg":"ES256","pub":"<base64 SPKI>"}（可选，供外部核对）
```

为什么分离：一条 JSON 加字段就得重新序列化，四个镜像（jsDelivr / gh-proxy / ghfast.top / ghproxy.net）
的空白与字段序不一定一致 ⇒ 验签会莫名其妙失败。分离后**签的是原始字节**，谁改一个空格都过不了。

### 5.3 生成与验签

```bash
# 一次性：生成密钥对（P-256）
openssl ecparam -name prime256v1 -genkey -noout -out arco-update-key.pem
openssl ec -in arco-update-key.pem -pubout -out arco-update-pub.pem
base64 -w0 arco-update-pub.pem   # → 填进 ArcoConstants.UPDATE_PUBKEY_K1 / K2

# 每次发版：签
openssl dgst -sha256 -sign arco-update-key.pem -out sig.der arco-update.json
base64 -w0 sig.der > arco-update.json.sig

# 本地自检（发布前必做）
openssl dgst -sha256 -verify arco-update-pub.pem -signature sig.der arco-update.json
# 期望输出：Verified OK
```

客户端：
1. 从**同一个镜像**取 `arco-update.json` 与 `arco-update.json.sig`（不同镜像会因缓存窗口不一致而失败）；
2. `Signature.getInstance("SHA256withECDSA")` 用内置公钥验；
3. 验不过 ⇒ 抛 ⇒ `UpdateChecker.check()` 已有的 `catch → NoSource` 接住 ⇒ 用户看到「已是最新」；
4. 清单里带 `keyId`，客户端按 id 选公钥。

### 5.4 密钥轮换（零窗口期）

- 客户端**内置 2 把公钥**（K1 当前 / K2 下一把），清单带 `keyId`。
- 轮换流程：先用 K2 签一版但**不发布**做预演 → 随**上一版客户端**把 K2 公钥发出去 → 下一版开始用 K2 签。
- 私钥只在发版机（或 CI Secret），**绝不入库、绝不进 jar**。

### 5.5 另外两条必做（比签名更便宜，先做也行）—— ✅ 2026-10-31 已接线（工单 F5）

| 项 | 做法 | 现在的代码事实 |
|---|---|---|
| host 白名单 | `links[].url` 的 host ∉ {`github.com`, `objects.githubusercontent.com`, `codeload.github.com`, `githubproxy.cc`, `ghfast.top`} ⇒ 降级为**纯文本**，不给可点按钮。🔴 2026-11-16（T36）扩容：实测最快两镜像 `githubproxy.cc`（≈200KB/s）/ `ghfast.top`（ZIP ≈270KB/s）**转正为可点下载入口**（此前镜像直链对所有已发布客户端永远不可点，用户只能点官方直链——国内最差链路） | `UpdateUrlPolicy.TRUSTED_DOWNLOAD_HOSTS` 用 OkHttp `HttpUrl` 解析后**精确比对**（`github.com.evil.com`、`github.com@evil.com`、非 https 全拒）；收口在 `UpdateChecker.buildAvailable()`——所有 `Available` 的唯一出口，越界条目逐条剔除，本平台一条可信链接都不剩时整体降级。信任面论证：代理可在 github.com 之外换包 ⇒ Android 由「同签名才能覆盖安装」兜底；真根治=应用内下载+sha256 校验（立项待批，清单 `assets[].sha256` 字段已就位） |
| 版本交叉约束 | 清单 `versionName` 不得超过 `fetchLatestRelease()` 的 tag（`UpdateApi.fetchLatestRelease()` 现成，但目前只在镜像全失败时才走 ⇒ 需提到成功分支里比对） | `evaluateMirrorResult` 在清单**声称有新版本**时调 `fetchLatestRelease()` 佐证；`versionName > tag` ⇒ 判不可信。API 不可达 = 无从比对 ⇒ 放行（清单已验签，不因 `api.github.com` 被墙把可用更新判死）；200 却拿不到可比对 tag（草稿/缺 tag）⇒ 降级 |

🔴 **发版时的新前提**（这两条闸的代价）：每个平台**至少留一条白名单 host 的直链**（`github.com/.../releases/download/...`）。
未转正的镜像代理 host（`ghproxy.net`、`gh-proxy.com`、`cdn.jsdelivr.net`）**不在**下载白名单里——它们只是取清单的通道
（ghproxy.net 6-10KB/s 已弃；gh-proxy.com 中速不进，控制信任面）。清单里若某平台只剩这些链接，客户端会显示「有新版本」但**不给下载按钮**。

---

## 5.9 运维 SQL 非 ASCII 红线（2026-11-01 事故教训）

**任何经 `curl -d` 直发的 Management API SQL，请求体里不得含非 ASCII 字符（中文 season 名等）。**
Windows Git Bash 会把内联中文按 GBK 发出 ⇒ 落库即双编码乱码（2026-10-31 D9 等值回写把 `arco_seasons.name`
写成 8 字符乱码，1.0.1~当前全部在线包的天梯页头部显示乱码，次日修复）。

**正确做法**：SQL 先落 UTF-8 文件 → JSON 包裹（`json.dumps({'query': sql}, ensure_ascii=False)`）→
`curl --data-binary @file`。**回读核验必须含文本字段本身**（只对数字字段做等值核验 = 漏检），
`length(name)=4 AND length(name::bytea)=12` 这类字节级断言最可靠。

## 6. 交付与校验

### 6.1 目录约定（固定，不要改）

> 🔴 2026-11-16：**1.0.5 是最后一个 Windows 版本** ⇒ 1.0.5 仍按四件套**完整交付**（已执行）；
> **1.0.6 起只交付 `apk` + `SHA256.txt`（单行）**，zip / `Arco\` 解包目录 / exe 行不再产出。

**1.0.5 及以前（四件套）：**

```
C:\Users\oscur\Desktop\Arco-Windows\
├── Arco\                                  ← 解包目录（覆盖前把旧的改名为 Arco-<日期> 留回滚）
├── Arco-<versionName>.apk
├── Arco-<versionName>-windows-x64-<yyyyMMdd>.zip
└── SHA256.txt                             ← 三行：apk / zip / exe
```

**1.0.6 起（仅 Android）：**

```
C:\Users\oscur\Desktop\Arco-Windows\
├── Arco-<versionName>.apk
└── SHA256.txt                             ← 单行：apk
```

### 6.2 SHA-256（每次必附）

**1.0.5 及以前（三行）：**
```powershell
$d="C:\Users\oscur\Desktop\Arco-Windows"
"Arco-<ver>.apk", "Arco-<ver>-windows-x64-<date>.zip", "Arco\Arco.exe" |
  ForEach-Object { $p=Join-Path $d $_; "{0}  {1}" -f (Get-FileHash $p -Algorithm SHA256).Hash, $_ }
```

**1.0.6 起（单行）：**
```powershell
$d="C:\Users\oscur\Desktop\Arco-Windows"
"Arco-<ver>.apk" |
  ForEach-Object { $p=Join-Path $d $_; "{0}  {1}" -f (Get-FileHash $p -Algorithm SHA256).Hash, $_ }
```

---

## 7. 三绿验收（全过才允许对外发）

### 7.1 静态

```bash
JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1" ./gradlew --offline :shared:desktopTest
```
- `:shared:desktopTest` BUILD SUCCESSFUL
- 版本号四处一致（§2）
- `git status --porcelain | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"` **输出为空**

### 7.2 安卓真机（**必须看图**）

- `pm install -r` **覆盖安装**（🔴 绝不许卸载——会毁登录态）
- `logcat -b crash` = **0 字节**
- 冒烟必须**截图 + 看图**判定，逐条给「截图路径 + 我看到的 + PASS/FAIL」；没有截图的结论标「无法判定」
- 已知环境坑见 `.workbuddy-ai/memory/MEMORY.md` 的「冒烟方法论」一节（`su -c` 点屏、`stayon`、坐标取 bounds）

### 7.3 Windows — ⛔ 已停用（1.0.5 为最后一版，不再验收）

- 用 `Start-Process -FilePath <exe> -WorkingDirectory <dir>` 启动（`cmd /c start` 在本机静默无效）
- 子进程（真正的 JVM）存活、`Responding=True`、窗口标题 `Arco`
- **判新版看进程 `Path`，不看标题**

---

## 8. 发布

1. 把 `arco-update.json` + `arco-update.json.sig` 提交到仓库根（`main`），
   **不要**动 `update.json`（老版本 App 还在读它）；
2. 打 tag：`git tag v<versionName> && git push --tags`；
3. GitHub Release 上传 apk / zip，标题与 `versionName` 一致；
4. 🔴 **清单内容三件套（T36 schema v2，1.0.5/63 起客户端开始消费）**：
   ① `publishedAt` = ISO8601 UTC 发布时间戳（竞速择优的**权威序**——运维回滚=新时间戳+旧版本号
   也能正确表达；漏填 ⇒ 客户端退回 versionCode 择优）；② `assets[].sha256`/`size` = 发布脚本对
   包文件计算（本版仅运维核验/人工比对用，应用内校验器立项待批）；③ `links[]` **镜像条目置前**
   （数组顺序=弹窗展示顺序；githubproxy.cc/ghfast.top 已入白名单可点，官方直链殿后）。
   改完清单 ⇒ openssl K1 验签 Verified OK 再 PUT；
5. 🔴 **jsDelivr 缓存必须主动 purge，不能干等**（2026-11-15 1.0.5 首次实测：发布后 40 分钟
   jsDelivr 仍供旧版清单 ⇒ 客户端第一镜像取到旧版即判「已是最新」，永远落不到后面已刷新的镜像）。
   purge 配方（GET 即可，status=finished 即生效，几秒内全 CDN 生效）：
   `https://purge.jsdelivr.net/gh/Depolarization/Arco@main/arco-update.json` 与
   `https://purge.jsdelivr.net/gh/Depolarization/Arco@main/arco-update.json.sig`；
   purge 后逐镜像复验版本号与字节一致（gh-proxy.com / ghfast.top / ghproxy.net 实测无长缓存，发布即新）。
   🔴 **purge 治不了「源站索引卡死」**（2026-11-16 回撤实测：purge 多轮全 finished，边缘仍供旧
   内容——Fastly MISS 后回源重填旧字节，陈旧层在 jsDelivr 源站的 @main 分支解析，≤12h 自愈）。
   ⇒ 发布/回撤验证一律以 **gh-proxy.com 直读 raw** 为准；jsDelivr 卡索引期间客户端因 json/sig
   交叉对验签失败会自动换镜像（设计内可容忍）；>12h 仍卡按 10-14 先例换路径名（最后手段）；
6. 用一台**旧版本**设备实测「检查更新 → 弹窗 → 打开链接」全链路。

---

## 9. 回滚 / 撤包

### 9.0 场景速查

| 场景 | 动作 |
|---|---|
| 新版有致命 bug | `arco-update.json` 回滚到上一版内容并**重签**（`versionCode` 不要降，改用 `force:false` + 公告说明） |
| 发布后未验收即撤回（防偷跑，2026-11-16 实战） | 走 **9.1 完整流程**（清单回滚 + Release 转草稿 + 闸关）+ **9.2 自检清单** |
| 只想止血 | 把 `links` 指向上一版 zip，`versionCode` 保持新版号（客户端不会"降级"，但新用户拿到的仍是旧包） |
| 签名密钥泄露 | 立即用 K2 重签并发布；客户端下次更新即切到 K2；**K1 从下一版客户端移除** |

### 9.1 完整撤包流程（发布后未验收撤回，逐命令级）

> 适用：新版已挂出但尚未验收/尚未打算让用户接触，需要**整体下架**。
> 2026-11-16 对 1.0.5/62 实战验证过全程（`ARCO-更新链路镜像与速度调研-2026-11-16.md` §4）。
> 工具：token 走 `git credential fill`（勿落盘）；通用脚本 `.agent_work/ops/rollback_update.py`。

**第 1 步 · 备料（找上一版的清单原字节）**
1. 本地存档优先：`D:\Agent\tmp\arco-ops\arco-update-<版本>.json` 与同名 `.sig`
   （🔴 **每次发版后必须把 json+sig 对存档进该目录**，撤包时才有原字节可用）；
2. 本地没有 ⇒ GitHub 历史：`GET /repos/Depolarization/Arco/commits?path=arco-update.json`
   找上一版清单 commit → `GET /contents/arco-update.json?ref=<commit>` 取字节；
3. 🔴 **配对必须密码学验证，不能信 ref 快照**：sig 是独立 commit，`?ref=<json commit>` 处取到的
   sig 往往是**上一版改 json 前的旧 sig**（2026-11-16 实测踩中）。
   验证：`base64 -d <sig文件> > pair.der && openssl dgst -sha256 -verify <K1公钥pem> -signature pair.der <json文件>`
   ⇒ 必须 `Verified OK` 才准上传。

**第 2 步 · 清单回滚（Contents API，绝不 `git push origin main`）**
- 用 `rollback_update.py`（或 push_manifest.py 同款 GET-sha→PUT 流程）把 json+sig 成对 PUT 回 `main`；
- PUT 后 `GET /contents/...?ref=main` 复核 blob 字节 sha256 与本地一致。

**第 3 步 · Release 转草稿（防下载偷跑的硬后盾）**
- `PATCH /repos/Depolarization/Arco/releases/<id> {"draft": true}`（release id 用
  `GET /releases` 按 tag 查）；
- 资产**保留不删**（供日后替换重推）；草稿态对匿名不可见：tag 页/资产直链/`releases/tags` 全 404。

**第 4 步 · build 闸关（与管理侧一致）**
- 🔴 `DELETE /v1/projects/<ref>/secrets/{name}` **路由不存在（404）**；
  `value:null` 被 400 拒 ⇒ 正解 = `POST /v1/projects/<ref>/secrets` 写 `[{"name":"ARCO_MIN_BUILD","value":""}]`
  （201）——`buildGate` 读到非数字即闸关（等价"未设置"）；
- 写入后 **probe 三点 ×2 轮**（盐事故纪律）：下限 build 应穿过闸（假凭据→`401 mihoyo_credentials_rejected`
  = 非 503 的证明）、更低/缺失 build 同样非 503；间隔 ≥25s 防实例漂移；
- 不关闸的后果：清单回滚后旧版用户被 503 卡死在「无更新可下」的死锁里。

**第 5 步 · 缓存清理**
- purge jsDelivr 两路径（§8 配方）；🔴 purge 治不了**源站索引卡死**（≤12h 自愈）——
  期间客户端因 json/sig 交叉对验签失败**自动跳过**该镜像，属设计内可容忍，验证以 gh-proxy 直读为准；
- 逐镜像 curl 复验版本号（gh-proxy.com / ghfast.top / ghproxy.net 直读 raw）。

**第 6 步 · 网络层自检**（= 9.2 清单）

### 9.2 撤包自检清单（逐项打勾，全绿才算撤干净）

```
[ ] gh-proxy.com 直读 raw 清单 = 回滚版（versionName/versionCode 逐字核对）
[ ] ghfast.top / ghproxy.net 直读 raw 清单 = 回滚版
[ ] （jsDelivr 允许暂陈旧：json×sig 交叉对验签必失败 ⇒ 客户端跳过；>12h 仍陈旧才升级处置）
[ ] 匿名 GET api.github.com/releases/latest = 旧版本 tag
[ ] 匿名 GET api.github.com/releases/tags/<新版tag> = 404（草稿不可见）
[ ] 新版资产直链经两个独立代理穿透 = 404（= GitHub 上游确认不可下载）
[ ] 旧版资产直链经代理穿透 = 200/206（回滚清单引用的链路不断）
[ ] 匿名 Release 页 <tag> = 404（github.com 直连不通时以代理穿透为准）
[ ] build 闸：下限 build probe 非 503；更低/缺失 build probe 非 503（×2 轮，间隔 ≥25s）
[ ] usage 表排除本轮 probe 探测行（version=gatetest-<日期>）
[ ] 次日复查 jsDelivr 是否自愈；仍卡 ⇒ 按 10-14 先例换路径名（最后手段，需批准）
```

### 9.3 历史案例（为什么这套流程是现在这样）

- **v1.0.1**：Release 至今 `draft=True` ——「转草稿隐藏」的仓库先例；
- **2026-11-04**：`rollback: stop 1.0.4 distribution`（commits 2749c302/1f6f2621）——当日两次
  清单更替的中途回撤先例（当时未留完整流程文档，2026-11-16 撤包因此重新摸索了一遍）；
- **2026-11-16**：1.0.5/62 撤包 = 本流程的实战首跑（清单原字节回滚 + 草稿 + 空串关闸 +
  jsDelivr 源站卡索引的发现），自检全绿。
- 🔴 **元教训**：撤包流程此前散落在事故记忆里、没有写成 runbook，导致每次都要重新探索。
  本节即固化产物；**每次发版后存档 json+sig 对**是撤包能快速执行的前提。

---

## 10. 检查清单（发版时逐项打勾）

```
[ ] 版本号 4 处一致（Android 权威 + 桌面同步 2 处 + 1 处断言）
[ ] :shared:desktopTest 绿
[ ] assembleRelease 成功且签名正确（apksigner verify）
[ ] 新赛季已种子：arco_ladder_season_status('<新赛季键>') ⇒ season_found=true 且窗口覆盖真实对局
[ ] arco-update.json 已更新，且 openssl verify = Verified OK   ← 待清单签名落地
[ ] links host 全部在白名单内
[ ] SHA-256（apk）已写入交付说明
[ ] 安卓真机：覆盖安装 + crash 0 字节 + 截图冒烟全 PASS
[ ] 清单与签名已提交并 push，Release 已上传
[ ] 用旧版设备实测「检查更新」链路
[ ] .agent_work/mapping/mapping.txt 已归档（有混淆时）
```
⛔ Windows 相关三项（绿色包 / OV 签名 / 启动存活）已于 2026-11-16 随 Windows 版终止一并移除。

---

## 附：待补的实测记录

首次按本 runbook 发版后，请把以下内容补回来：

1. 各步骤实际耗时；
2. jsDelivr 缓存刷新实际耗时；
3. OV 签名的实际采购渠道与年费；
4. 清单签名上线后，四镜像的字节一致性是否稳定（这是分离签名能成立的前提）。
