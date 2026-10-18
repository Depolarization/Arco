# Arco Windows 绿色版 1.0.2 · 安全状况报告

> 取证时间 2026-10-18 21:05 ~ 21:12
> 交付物：`C:\Users\oscur\Desktop\Arco-Windows\Arco-1.0.2-windows-x64-20261018.zip`（68.3 MB）
> 解包目录：`C:\Users\oscur\Desktop\Arco-Windows\Arco\`

---

## 一、结论摘要（先看这段）

| 维度 | 状态 | 说明 |
|---|---|---|
| 是否含恶意代码 | **无迹象** | 全部可执行文件来源可溯：本工程构建产物 + 本机 JDK 的 jlink 运行时 + Microsoft VC++ 运行库 |
| 是否有代码签名 | 🔴 **无** | `Arco.exe` 与 18 个 JDK 运行时 DLL **均未签名** ⇒ **Windows SmartScreen 首次运行会弹「未知发布者」** |
| 是否含密钥/凭据 | **无** | 包内零 `service_role` / 零 JWT / 零 keystore / 零 `.env` |
| 凭据落盘方式 | **DPAPI 加密** | `%APPDATA%\Arco\credential.bin`，整文件加密，解密失败 fail-fast |
| 运行时是否最小化 | **是** | jlink 仅 8 个模块，双回归闸通过 |
| 是否可被篡改而不被发现 | 🔴 **可以** | 无签名 ⇒ 中间人可以替换 zip 内任意文件，用户无法察觉。**必须靠 SHA-256 核对** |

**一句话**：这套东西本身没有可疑成分，但它**没有身份证明**。风险不在「里面藏了坏东西」，而在「你无法证明拿到手的这份就是我做的那份」。

---

## 二、文件构成（228 个条目 / 解压后 132.7 MB）

```
Arco-1.0.2-windows-x64/
├── Arco.exe                 452 KB   启动器（jpackage 生成）
├── app/
│   ├── 58 个 .jar                      Kotlin/Compose 应用与依赖
│   ├── skiko-windows-x64.dll  12.1 MB  Compose 的 Skia 原生渲染库
│   ├── Arco.cfg                        jpackage 启动配置（classpath / JVM 参数）
│   └── resources/
└── runtime/                  jlink 裁剪运行时（8 个模块）
    └── bin/                  64 个 dll（其中 46 个是 Microsoft 的 api-ms-win-* 与 VC++ 运行库）
```

- 压缩比 1.94（正常范围，非 zip bomb）
- 无路径穿越条目（无 `..` / 绝对路径 / 盘符）

---

## 三、可执行文件签名逐项取证

共 **66** 个可执行文件（1 个 exe + 65 个 dll）：

| 状态 | 数量 | 构成 |
|---|---:|---|
| `Valid`（Microsoft 签名） | **46** | `api-ms-win-*` 转发库 + `msvcp140.dll` / `vcruntime140.dll` / `vcruntime140_1.dll` / `ucrtbase.dll`（VC++ 运行库） |
| `NotSigned` | **20** | 见下表 |

### 3.1 未签名的 20 个（逐项列出，不隐藏）

| 文件 | 来源 | 为什么没签 |
|---|---|---|
| `Arco.exe` | **本工程构建产物** | 我们没有购买代码签名证书（OV/EV）。这是 SmartScreen 警告的直接原因 |
| `skiko-windows-x64.dll` | Compose Multiplatform 依赖 | JetBrains 上游发布物本身不带 Authenticode 签名 |
| `awt.dll` `fontmanager.dll` `freetype.dll` `java.dll` `javajpeg.dll` `jawt.dll` `jimage.dll` `jli.dll` `jsound.dll` `lcms.dll` `mlib_image.dll` `net.dll` `nio.dll` `prefs.dll` `splashscreen.dll` `syslookup.dll` `verify.dll` `zip.dll` | **本机 JDK 的 jlink 运行时** | 由 `jpackage` 从本机 JDK 的 `.jmod` 提取。Temurin/MS OpenJDK 的 Windows 产物**历来不带 Authenticode 签名**，这是上游常态，不是我们的改动 |

> ⚠️ 这 18 个 DLL 的内容来自本机 JDK 安装目录（`jlink` 提取），**不是**从网上下载的第三方二进制。

### 3.2 已验证的完整性

| 项 | 值 |
|---|---|
| zip SHA-256 | `0850EF9CE877FF838A3DAB69D4BCC647CE3CC95DBE766C066BBF93633C097292` |
| Arco.exe SHA-256 | `228E6BF28F56E7E13558734D5A2446A677E8DB289CCFDDC3F9B4801F6C9841EE` |
| APK SHA-256 | `8FA0C3F7B1C16065BC91178834954629584686B71A90CED9BFB545C24C9AAB49` |

**你自己核对的方式**（PowerShell）：

```powershell
Get-FileHash "C:\Users\oscur\Desktop\Arco-Windows\Arco-1.0.2-windows-x64-20261018.zip" -Algorithm SHA256
```

与上面第一行一致 ⇒ 文件在传输中未被改动。

---

## 四、包内是否有敏感信息残留

逐项扫描 59 个 jar 与全部文件名：

| 检查项 | 结果 |
|---|---|
| `service_role` 密钥 | **0 次** |
| JWT 形态字符串（`eyJhbGciOi`） | **0 次** |
| `SECRET` 字样 | **0 次** |
| `password` 字样 | 1 个 jar（`foundation-desktop-1.8.2`）命中 2 次 —— **Compose 上游库的自动填充类型枚举**，非我们的密钥 |
| `session.json` / `device_id` / `qr.*` / `keystore` / `.jks` / `.apk` / `.aab` / `*.log` | 文件名扫描 **0 命中** |

> Supabase **anon key** 确实在包内，但它是**设计上公开的**（App 内公开常量，等价于「这个客户端有权读公开数据」）。真正的权限边界在服务端 RLS，不在这把 key 上。

---

## 五、运行时安全边界

### 5.1 最小化运行时（已过双回归闸）

`runtime/release` 的 MODULES = **8 个**：
`java.base` `java.datatransfer` `java.desktop` `java.logging` `java.prefs` `java.xml` `jdk.crypto.ec` `jdk.unsupported`

- `verify_runtime_modules.py`：✅ 覆盖完整（app 引用的 JDK API 全在运行时内，缺一个就会首启崩）
- `verify_no_stub_bindings.py`：✅ 无桩绑定引用

> `jdk.unsupported` 是必须的：DataStore 的 protobuf-lite 与 coroutines 用到 `sun.misc.Unsafe`，缺它会弹 AWT Error 框后退出。这是 2026-10-17 的 P0 事故点，本次已复查。

### 5.2 网络出口（全部域名）

| 域名 | 用途 |
|---|---|
| `auvlvmmvelfdovwbhlvv.supabase.co` | **唯一自建后端**（账号映射 / 对局 / 天梯榜） |
| `ugc-api.mihoyo.com` | 千星奇域网关（拉本账号对局、头像） |
| `hk4e-ann-api.mihoyo.com` · `hk4e-ann-static.mihoyo.com` | 官方赛季公告（抓赛程） |
| `bbs-api.miyoushe.com` · `bbs-static.miyoushe.com` · `www.miyoushe.com` · `upload-bbs.miyoushe.com` · `oig.mihoyo.com` · `fastcdn.mihoyo.com` | 米游社公开数据 / 头像 CDN |
| `cngf01-picture-download.yuanshen.com` | 千星头像 CDN |
| `api.github.com` · `github.com` · `raw.githubusercontent.com` · `gh-proxy.com` · `ghfast.top` · `ghproxy.net` · `cdn.jsdelivr.net` | **更新检查**（四镜像回退） |

**没有**遥测、没有埋点上报、没有第三方分析 SDK。

### 5.3 本地数据

| 项 | 位置 | 保护 |
|---|---|---|
| 凭据（stoken / ugc_token） | `%APPDATA%\Arco\credential.bin` | **DPAPI 整文件加密**；解密失败抛异常（fail-fast，不静默降级） |
| 设置 | `%APPDATA%\Arco\datastore\` | DataStore（明文，只含偏好开关） |
| 游玩数据库 | `%APPDATA%\Arco\` | 明文 SQLite（本机数据，不外传） |
| `device_id` | 同上 | 与 Android 逐字一致，用于绑定 token |

---

## 六、风险清单与处置建议

| # | 风险 | 严重度 | 当前状态 | 建议 |
|---|---|---|---|---|
| 1 | **无代码签名 ⇒ SmartScreen 拦截** | 🟡 中 | 每次都弹「未知发布者」，需点「更多信息 → 仍要运行」 | 公开分发前买 **OV 代码签名证书**（约 ¥1–2k/年）或 EV 证书（可立即建立信誉） |
| 2 | **无签名 ⇒ 无法防篡改** | 🟡 中 | 拿到 zip 的人无法判断是否被动过 | 每次交付附 SHA-256；正式分发用签名 + 校验页 |
| 3 | JDK 运行时 DLL 未签名 | 🟢 低 | 上游常态 | 无需处置；介意的话可换到带签名的 JDK 发行版（如 Oracle JDK，但授权不同） |
| 4 | anon key 可被提取 | 🟢 低 | 设计如此 | 权限边界在 RLS，已实测 anon 只能读公开榜 + 被 claims 守卫挡住写 RPC |
| 5 | 明文 SQLite | 🟢 低 | 本机数据 | 内测无需加密；若要加，用 SQLCipher |
| 6 | 无自动更新签名校验 | 🟡 中 | 🔴 **已取证确认：客户端完全没做校验** | 🔴 **建议给 `arco-update.json` 加签名或 hash 校验**，否则镜像被劫持可投递任意更新 |

### 6.1 第 6 条取证结论（2026-10-18 查证，此前为「未核实」）

**结论：客户端对更新清单零校验，镜像方可以完全决定「提示你有新版本」和「把你送到哪个下载链接」。**

证据链（全部为代码事实，非推断）：

| 环节 | 实现 | 事实 |
|---|---|---|
| 清单来源 | `UpdateMirror.candidates()`（`UpdateMirror.kt:23`） | 依次尝试 **jsDelivr → gh-proxy.com → ghfast.top → ghproxy.net**，**首个成功即采用**，与其它镜像的内容不做交叉比对 |
| 取清单 | `UpdateApi.fetchUpdateInfo()`（`UpdateApi.kt:59-74`） | 只做 `fetchText` + JSON 反序列化；**无 hash、无签名、无证书 pinning** |
| 判新版本 | `UpdateChecker.evaluateMirrorResult()` | 直接信清单里的 `versionName` / `versionCode` |
| 下载链接 | `update.json` 的 `links[].url` | **原样透出给用户点击**，`UpdateDialog` 只负责展示 |
| 落地方式 | 由系统浏览器 `ACTION_VIEW` 打开 | **不在 App 内静默下载安装** ⇒ 攻击者拿不到自动执行 |

**定级修正：🟡 中偏下。** 理由是全球的 `https` 传输本身有 TLS 保护，能替换内容的只有「镜像运营方」这一方；而最终产物要用户自己在浏览器里下载再双击安装/装机，**不存在静默远程代码执行**。攻击形态是**钓鱼**（骗你在「关于页/更新弹窗」里点一个看起来像官方的链接），不是 RCE。

**加固方案（按性价比排序）**：

1. **🥇 清单内自校验（改动最小，收益最大）**：在 `arco-update.json` 增加 `"sha256"` 字段（对应产物哈希），客户端下载后或至少在选择链接前比对该字段；再进一步把整份清单用 ed25519 签名、客户端内置公钥验签 —— 这样镜像方连「伪造有新版本」都做不到。
2. **🥈 收缩镜像面**：`jsDelivr` 直连 GitHub 仓库内容（内容可寻址），优先级已排第一；可考虑**只在 jsDelivr 失败时才退到代理镜像**，并对代理镜像取到的清单做「版本号不得超过官方 API `/releases/latest`」的交叉约束。代码里已有 `fetchLatestRelease()` 这个官方通道，接上即可。
3. **🥉 域名白名单**：对 `links[].url` 做 host 白名单校验（只放行 `github.com` / `objects.githubusercontent.com` / 自家分发域），非白名单链接降级为纯文本不给出可点击按钮。

> 现状可接受的前提是：**内测小范围分发**。一旦公开分发，第 1 条应列为发版前置。


---

## 七、给验收者的操作建议

1. **先核 SHA-256**（见 §3.2），再解压
2. 解压到**非系统目录**（如 `D:\Apps\Arco`），不要放 `C:\Program Files`（需要管理员权限，且 jpackage 绿色版不写注册表）
3. 启动方式：直接双击 `Arco.exe`，或
   ```powershell
   Start-Process -FilePath "D:\Apps\Arco\Arco.exe" -WorkingDirectory "D:\Apps\Arco"
   ```
   （🔴 不要用 `cmd /c start`，本机实测静默无效）
4. 若被 SmartScreen 拦：核对过 SHA-256 后点「更多信息 → 仍要运行」
5. 验证版本：设置/关于页应显示 **1.0.2**
6. 验证天梯：天梯页选「7.1-霄练赛季」应见 26 行，榜首 `183375975` / 10280；「7.0-幻演赛季」15 行，榜首 `135140080` / 2840
7. 赛季卡区间应是 **2026/09/23 - 2026/11/04**（赛季全程，不是游玩期 09/24 起）
   > ⚠️ 本报告初版此处误写为「2026/09/22 ~ 2026/11/03」——那是 **UTC 日期**。
   > 全工程时区口径是 `ArcoConstants.ZONE = Asia/Shanghai`（规格 §6），UI 格式 `yyyy/MM/dd`，
   > 故北京时间下应为 **09/23 - 11/04**。已于 2026-10-18 真机复测确认，见 `.task/progress/SMOKE-103-REPORT.md` §C。

---

## 八、本次取证未覆盖的项

诚实标注，不代替验证：

- **未做静态逆向审计**（未逐 jar 反编译审代码）。本报告的「无恶意代码」结论基于：全部二进制来源可溯（本工程构建 + 本机 JDK + Microsoft 运行库）+ 无密钥残留 + 网络出口可枚举。
- **未做真机（真 Windows）全新环境安装测试**——由用户自行验收。

> 原「未验证 update.json 的 hash 校验机制」一项已于 2026-10-18 补齐，见 §6.1（结论：零校验，建议按该节加固）。
