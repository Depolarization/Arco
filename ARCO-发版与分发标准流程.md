# Arco · 发版与分发标准流程（runbook）

> 适用范围：Android 版（release APK）+ Windows 绿色版（解包目录 + zip）。
> 状态：**2026-10-19 制定，尚未首次执行**（OV 证书与清单签名均未落地）。首次执行后请回来把实测耗时/踩坑补进 §10。
> 当前版本基线：**1.0.1 / versionCode 12**。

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
① 改版本号（3 处，见 §2）
② 构建：assembleRelease  +  packageGreenZip
③ 签名：Android 走 keystore（env 口令）；Windows 走 OV signtool
④ 生成 arco-update.json + 分离签名 arco-update.json.sig
⑤ 算 SHA-256（apk / zip / exe 三行）写进交付说明
⑥ 拷到 C:\Users\oscur\Desktop\Arco-Windows\
⑦ 三绿验收：静态全绿 · 安卓真机冒烟 · Windows 启动存活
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

## 2. 版本号：只有 3 处权威 + 1 处断言

| 文件 | 字段 | 备注 |
|---|---|---|
| `app/build.gradle.kts` | `defaultConfig.versionCode` / `versionName` | **权威源** |
| `shared/src/desktopMain/.../PlatformEnv.desktop.kt` | `DESKTOP_VERSION_NAME` / `DESKTOP_VERSION_CODE` | 桌面端自报版本 |
| `desktop/build.gradle.kts` | `arcoVersionName` | 决定产物目录名 / zip 名 |
| `shared/src/desktopTest/.../DesktopPlatformEnvTest.kt` | `assertEquals(9, …)` / `assertEquals("1.0.3", …)` | **改漏这里会测试红** |

🔴 内测期规则已解除（2026-10-19 用户裁决）：`versionCode` 与 `versionName` **同步递增**，不再只改 code。
用户明确要求提版本号时，才四处一起改。

---

## 3. 构建

```powershell
$env:JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"
Set-Location D:\AndroidStudioProjects\Arco

# Android release（必须用 PowerShell：需要用户级签名环境变量）
.\gradlew.bat --offline :app:assembleRelease

# Windows 绿色包（Git Bash 或 PowerShell 均可，不依赖签名口令）
.\gradlew.bat --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix
```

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

验收：`unzip -l app-release.apk | grep META-INF` 应有 `CERT.RSA`；`apksigner verify --print-certs` 的
`CN` 应与 keystore 一致。

### 4.2 Windows（OV 代码签名，**待采购**）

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

### 5.5 另外两条必做（比签名更便宜，先做也行）

| 项 | 做法 |
|---|---|
| host 白名单 | `links[].url` 的 host ∉ {`github.com`, `objects.githubusercontent.com`, `codeload.github.com`} ⇒ 降级为**纯文本**，不给可点按钮 |
| 版本交叉约束 | 清单 `versionName` 不得超过 `fetchLatestRelease()` 的 tag（`UpdateApi.fetchLatestRelease()` 现成，但目前只在镜像全失败时才走 ⇒ 需提到成功分支里比对） |

---

## 6. 交付与校验

### 6.1 目录约定（固定，不要改）

```
C:\Users\oscur\Desktop\Arco-Windows\
├── Arco\                                  ← 解包目录（覆盖前把旧的改名为 Arco-<日期> 留回滚）
├── Arco-<versionName>.apk
├── Arco-<versionName>-windows-x64-<yyyyMMdd>.zip
└── SHA256.txt                             ← 三行：apk / zip / exe
```

### 6.2 SHA-256（每次必附）

```powershell
$d="C:\Users\oscur\Desktop\Arco-Windows"
"Arco-<ver>.apk", "Arco-<ver>-windows-x64-<date>.zip", "Arco\Arco.exe" |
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

### 7.3 Windows

- 用 `Start-Process -FilePath <exe> -WorkingDirectory <dir>` 启动（`cmd /c start` 在本机静默无效）
- 子进程（真正的 JVM）存活、`Responding=True`、窗口标题 `Arco`
- **判新版看进程 `Path`，不看标题**

---

## 8. 发布

1. 把 `arco-update.json` + `arco-update.json.sig` 提交到仓库根（`main`），
   **不要**动 `update.json`（老版本 App 还在读它）；
2. 打 tag：`git tag v<versionName> && git push --tags`；
3. GitHub Release 上传 apk / zip，标题与 `versionName` 一致；
4. 等 jsDelivr 缓存刷新（通常 5–12 分钟，最长 24h）——期间客户端会退到 gh-proxy 镜像，属正常；
5. 用一台**旧版本**设备实测「检查更新 → 弹窗 → 打开链接」全链路。

---

## 9. 回滚

| 场景 | 动作 |
|---|---|
| 新版有致命 bug | `arco-update.json` 回滚到上一版内容并**重签**（`versionCode` 不要降，改用 `force:false` + 公告说明） |
| 只想止血 | 把 `links` 指向上一版 zip，`versionCode` 保持新版号（客户端不会"降级"，但新用户拿到的仍是旧包） |
| 签名密钥泄露 | 立即用 K2 重签并发布；客户端下次更新即切到 K2；**K1 从下一版客户端移除** |

---

## 10. 检查清单（发版时逐项打勾）

```
[ ] 版本号 4 处一致（3 处权威 + 1 处断言）
[ ] :shared:desktopTest 绿
[ ] assembleRelease 成功且签名正确（apksigner verify）
[ ] packageGreenZip 成功
[ ] Arco.exe 已用 OV 签名（signtool verify /pa）        ← 待证书采购
[ ] arco-update.json 已更新，且 openssl verify = Verified OK   ← 待清单签名落地
[ ] links host 全部在白名单内
[ ] SHA-256 三行已写入交付目录
[ ] 安卓真机：覆盖安装 + crash 0 字节 + 截图冒烟全 PASS
[ ] Windows：进程存活 + Responding + 窗口标题正确
[ ] 清单与签名已提交并 push，Release 已上传
[ ] 用旧版设备实测「检查更新」链路
[ ] .agent_work/mapping/mapping.txt 已归档（有混淆时）
```

---

## 附：待补的实测记录

首次按本 runbook 发版后，请把以下内容补回来：

1. 各步骤实际耗时；
2. jsDelivr 缓存刷新实际耗时；
3. OV 签名的实际采购渠道与年费；
4. 清单签名上线后，四镜像的字节一致性是否稳定（这是分离签名能成立的前提）。
