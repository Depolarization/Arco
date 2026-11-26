# child2-auth · Arco 米哈游登录 SDK 与认证链路 · 全量技术细节提取

> 调研日期：2026-11-05。产出用途：支撑另一个集成米哈游登录 SDK 的新项目。
> 证据等级标注：[代码]=一手代码已直读；[文档]=docs 沉淀（含真机实测回执）；[推断]=由证据推出的判断，单独标注。
> 🔴 脱敏纪律：所有密钥/token/密码/签名原文一律 `<REDACTED>`，注明出处文件与字段名。本文不含任何可用的凭据值。
> 本文件环境读取时曾对 `token=`/`Authorization` 行内值自动掩码（`[redacted]`），与本文脱敏口径一致。

---

## ① 集成形态与关键决策

**1. 米哈游不存在官方第三方登录 SDK/OAuth**（无开发者门户、无 client_id 注册），生态内一切凭据均为逆向产物。[文档：D:\AndroidStudioProjects\Arco\docs\ARCO-登录SDK-可行性调研与设计报告-2026-10-31.md §4.1，引 UIGF mihoyo-api-collect 等]

**2. 因此 Arco 的路线 = 自研协议复刻，两条腿**：
- **米哈游线协议复刻**（登录本线）：`QrLoginSession` 复刻 App 版扫码状态机，`DsSigner` 复刻 DS 请求签名，`AuthManager` 复刻 stoken→genAuthKey→ugc_token 换票链。[代码：D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\QrLoginSession.kt / DsSigner.kt / AuthManager.kt]
- **跨应用登录态共享 SDK（broker）**：Android 通道 = signature 保护级自定义权限 + exported ContentProvider（静默取票）+ 显式 Intent 拉起授权 Activity（首次同意）+ 一次性 code 回传。**否决**：云端托管 stoken、sharedUserId、Android Credential Manager（不支持自定义 token）、自定义 scheme 直接回传 token（可抢注/伪造）。[文档：登录SDK可行性报告 §4.2/§5.5；代码：D:\AndroidStudioProjects\Arco\app\src\main\AndroidManifest.xml]

**3. 核心设计立场（新项目必须继承）**：**共享登录态，不共享根凭据**——stoken（全账号钥匙）永不出中枢、不上云；SDK 向消费方签发 **scope 化派生凭据**（ugc=官方网关四元组 / cloud=自家云 JWT / profile=只读身份 / creator=P3 拒发）。凭据流单向拉取（消费方从中枢取票，中枢绝不推）。[代码：D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\BrokerContract.kt 文件头两条"不可让的设计立场"]

**4. 为什么 SDK 收敛是对症下药**：N 个产品各自扫码 = 同一账号短时间在 N 个"新设备"反复登录（风控诱因）；收敛后官方视角 = 一个设备上的一个会话，且 DS salt 轮换等破裂点修一处全厂受益。[文档：登录SDK可行性报告 §0/§5.1]

---

## ② 线协议细节（米哈游侧）

### 2.1 主机白名单（AuthHttp 唯一 HTTP 出口，禁重定向 + 全局 500ms 串行节流 + 响应体 1MiB 上限）
[代码：D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\AuthHttp.kt]

| 常量 | 主机 | 用途 |
|---|---|---|
| HOST_PASSPORT | `passport-api.miyoushe.com` | App 版二维码登录（create/query/scan/confirm） |
| HOST_TAKUMI | `api-takumi.mihoyo.com` | `binding/api/genAuthKey`；云侧角色归属校验也用它 |
| HOST_UGC_API | `ugc-api.mihoyo.com` | `ugc_login/v1/client/ugc_token`（**只在**这台主机成立，不是 api-takumi） |
| HOST_PASSPORT_MIHOYO | `passport-api.mihoyo.com` | `account/ma-cn-session/app/exchange`（stoken→ltoken_v2，**仅白名单预留，无调用方**） |
| HOST_TAKUMI_RECORD | `api-takumi-record.mihoyo.com` | 只读战绩卡（发现同账号角色，给错 uid 得 1016） |
| HOST_HK4E_EVENT / HOST_AVATAR_CDN / HOST_WEBSTATIC | 头像链只读/公开 CDN | 与登录链路无关 |

### 2.2 扫码登录（App 版状态机）
[代码：QrLoginSession.kt]

- `POST /account/ma-cn-passport/app/createQRLogin`，body=`{}` → `data.url`（二维码原文）、`data.ticket`、`expires_in`。
- `POST /account/ma-cn-passport/app/queryQRLoginStatus`，body=`{"ticket": ...}` → `data.status`：`Created / Scanned / Confirmed`。
- **凭据在响应体** `data.tokens[]`，`token_type==1` 即 stoken（网页版 `/web/` 端点凭据只在 Set-Cookie 且**不含 stoken**，永远换不出 ugc_token——这是"扫码显示 -100"的历史根因）。`data.user_info.mid/aid` 补齐 cookie。
- **二维码原文格式**（10-08 实拍）：`https://user.mihoyo.com/login-platform/mobile.html?expire=<epoch>&tk=<uuid>&token_types=1#/login/qr`。[文档：扫码授权报告 §6.1]
- **正常终态错误码**：`-3501`=过期、`-3505`=用户取消，**不能当错误抛**；轮询间隔硬下限 2s，最大轮询 240s。
- 确认接力（扫别人的码）：**两段缺一不可** `POST /app/scanQRLogin` → `POST /app/confirmQRLogin`，body=`{ticket, token_types:[n]}`；跳过 scan 或缺 token_types 均 `-3001 参数不合法`；签名用 DS2 覆盖 body 原文（签的与发的必须逐字相同）。[代码：QrLoginSession.kt `confirmLoginTicket`；文档：扫码授权报告 §7.1 实测]

### 2.3 请求头（App 族）
[代码：QrLoginSession.kt `rpcHeaders()`]
`x-rpc-app_id: bll8iq97cem8`、`x-rpc-app_version: 2.71.1`、`x-rpc-client_type: 2`、`x-rpc-device_name/device_model: MI 10`、`x-rpc-sys_version: 13`、`x-rpc-channel: nochannel`、`x-rpc-device_id: <持久化设备ID>`、`DS: <签名>`、通用层 `User-Agent: Arco/0.1 (Android; read-only auth)`、`X-Rpc-Language: zh-cn`。凭据头（Cookie）只对白名单主机附加。

### 2.4 DS 签名（DsSigner）
[代码：D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\DsSigner.kt]
- DS1（无 body 端点：App 版扫码、genAuthKey）：`"<t>,<r>,md5hex("salt=<salt>&t=<t>&r=<r>")"`，t=秒级时间戳，r=6 位随机字母数字。
- DS2（body/query 参与签名：ugc_token、scan/confirm）：`"<t>,<r>,md5hex("salt=<salt>&t=<t>&r=<r>&b=<body>&q=<query>")"`，r=100001..200000 随机整数；**query 必须与实际发出的查询串逐字符相同**。
- salt 常量与客户端版本绑定：`SALT_APP_CT2`（App 2.71.1, ct=2）与 `SALT_CT5`（跨版本未变）——**值按纪律 <REDACTED>，出处 DsSigner.kt 字段 SALT_APP_CT2 / SALT_CT5**。服务端实测不交叉校验版本号与 salt（2.115.0 + 2.71.1 salt 也通过）。官方轮换 salt ⇒ 全面换票失败，只能重新取值。

### 2.5 换票链（stoken → ugc_token）
[代码：D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\AuthManager.kt `requestAuthKey`/`requestUgcToken`/`exchangeUgcToken`]
1. **根凭据 = 五字段 stoken cookie**：`stoken=<REDACTED>; mid=<mid>; stuid=<aid>; account_mid_v2=<mid>; account_id=<aid>`（官方按**名字**取，缺名即 rc=-100；stuid/account_id 同值、mid/account_mid_v2 同值，两个名字都要写）。[代码：QrLoginSession.kt `buildStokenCookie`]
2. `POST api-takumi.mihoyo.com/binding/api/genAuthKey`，body=`{auth_appid:"ugc_login", game_biz:"hk4e_cn", game_uid:<long>, region}`，Cookie=五字段 stoken cookie，DS1。三硬约束：Cookie 只发 stoken cookie；auth_appid 必须 `ugc_login`；game_uid 必须同账号（否则 `1016 角色还未绑定通行证账号`）。body 不写 auth_mode（推断字段，实测样本只有四字段）。
3. `GET ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token?authkey=...&auth_appid=ugc_login...`（查询串手工构造**原样**发出，同时是 DS2 签名输入）→ `ugc_token`（48 字符）+ 服务端下发 expire，**兜底 43200s=12h**。authkey 只走查询串、绝不写日志。
4. 官方网关调用必需 **4 头同源同账号**：`{token, X-Rpc-Ugc_login_uid, X-Rpc-Ugc_login_region, device_id}`——token 与 uid/region 错配会被归到 `-1000433`（"设备不一致"，极具误导性）。[代码：AuthManager.kt `ugcCallCredential` KDoc，2026-10-25 审计 A4]

### 2.6 令牌家族与生命周期 [文档：登录SDK可行性报告 §2.1/§4.1，代码佐证]
| 令牌 | 权限/用途 | 生命周期 | 刷新 |
|---|---|---|---|
| stoken（token_type=1） | 根凭据，全账号钥匙 | **无任何刷新端点**；`stokenExpireAt` 恒写 0（不假装知道），实测观测 ≥5 天 | 无；被官方吊销唯一恢复路径 = 重新扫码 |
| stokenCookie（5 字段） | genAuthKey 唯一可用 Cookie | 跟随 stoken | — |
| authkey | 签名短期票（~24h 社区口径） | 换发即用 | 每次换 ugc_token 重签 |
| ugc_token | UGC 网关 4 头之一，绑 device_id | 12h（服务端下发，兜底 43200s） | 懒续期（下） |
| ltoken + ltuid | V1 低权读（bbs-api L1 评论/搜索） | 长效 | stoken 派生（getLTokenBySToken） |
| cookie_token + account_id | 创作者中心 + 云 JWT 原料 | 短效（社区经验 1 天~1 个月） | stoken 派生，单飞缓存 |
| login_ticket | 已不能换 stoken | 30min | 不用 |

- **续期流程**：懒触发（TTL 过期或墙钟回拨）→ 用盘上 stokenCookie 纯服务端重签 genAuthKey+ugc_token，**无需扫码**；`refreshMutex` 单飞 + `saveForRefresh` 原子闸（落盘失败=PersistFailed，不丢旧票）；运行期自愈：网关返回 UGC_TOKEN_INVALID → 定向作废该账号票 → 硬重试 1 次。[文档：登录SDK可行性报告 §2.1；代码：AuthManager.kt `ensureFreshTokenFor`/`ugcCallCredential`]
- **判活**：盘有记录 ∧ 剩余 >60s（SKEW）→ Authorized；否则 Refreshing（可见面=登录墙，后台续期完自动回主界面）。
- **失效→扫码墙**：stoken 被吊销 → 换票 CREDENTIAL_INVALID(-100 等) → `SyncOutcome.ReloginRequired` → `GateState.Login`。
- **device_id**：首次生成即强制落盘、跨进程重启复用（Android/桌面双实现），与 ugc_token 强绑定，丢失即 -1000433 类失败。[代码：D:\AndroidStudioProjects\Arco\shared\src\androidMain\kotlin\com\gimw\arco\data\auth\DeviceIdProvider.android.kt]

### 2.7 凭据落盘与多账号 [代码：CredentialStore.kt / .android.kt / .desktop.kt]
Android：Keystore AES-256-GCM + SharedPreferences（逐账号 iv_/ct_ 键）；桌面：整份账户表 DPAPI 单文件 `credential.bin` + 临时文件 ATOMIC_MOVE 原子替换。accountKey=SHA-256(uid 派生)；**盘上活跃键是唯一事实源**（串号事故修复纪律）；Keystore 三态读（Ok/Unreadable/Empty——"读不全"≠"没登录"）。

### 2.8 错误码分类 [代码：AuthHttp.kt `classifyRetcode`]
`-100,-101,-200,-300,-31001,-31004,1005,1025,-1,400,401,403` → CREDENTIAL_INVALID（引导重扫）；`in -200000..-100000` → NETWORK_FAILED（**🔴 遗留：真凭据错误永远显示"网络失败"，永不引导重扫，区间未实测不收窄**）；其余 → PROTOCOL_CHANGED。HTTP 401/403 → CREDENTIAL_INVALID。

---

## ②' 云 JWT 链（arco-auth 客户端视角）
[代码：D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\cloud\ArcoAuthClient.kt / CloudAccess.kt]
- 原料 = `cookie_token + account_id + gameUid` 三元组（**唯一**可用组合来自创作者中心 cookie；缺任一字段返回 null，绝不退回 ltoken）。
- POST 到 Edge Function → ES256 JWT（`sub = u<gameUid>`，与 RLS `cloud_uid` 同口径）；JWT **只存内存**、按 gameUid 分区、提前 300s 换。
- 红线：arco-auth **只收短效 cookieToken 派生物**，高权限凭据（stoken）绝不进云。

---

## ③ brokerprobe · 独立符合性验证
[代码：D:\AndroidStudioProjects\Arco\brokerprobe\src\main\java\com\gimw\arco\probe\Protocol.kt / MainActivity.kt；文档：ARCO-总报告-加固遗留项与登录SDK-2026-10-31.md §1/§2/§6]
- **设计思路**：独立 Gradle 模块（包名 `com.gimw.arco.brokerprobe`），**刻意不依赖 :shared**；`Protocol.kt` 独立复刻全部 32 个协议常量（构建脚本比对与 `BrokerContract` 逐字一致）。与契约的任何漂移在联调时以 "unknown method / 未知键" 暴露——probe 就是那个"不用同一份代码也能接进来"的独立符合性验证者。**新项目可直接照抄这个模式做自己的接入验收。**
- **同签名前提**：probe 与主包同一把 release keystore 签名（apksigner 实证证书指纹 `2a7a0b6e…0a9d80` 相同）⇒ signature 权限自动授予。
- **测试方法**：真机"未登录消费方 × 已登录中枢"双态交叉验证。8 步按钮：①ping（协议版本）→②listAccounts→③authorize（ugc,cloud,profile，拉起授权页）→④⑤⑥acquire 三 scope→⑦revoke→⑧授权二维码（存相册，扫码授权形态 B）。UI 纯代码搭（零 XML/res），`Handler+Thread` 不引协程；结果双通道（屏上 TextView + logcat tag=`ArcoProbe`）。`ContentResolver.call`，`SecurityException`=signature 权限未授予、`IllegalArgumentException`=authority 不存在（两分法即接入排障手册）。
- **probe 内置契约自检**：账号列表明文 UID、四元组完整、无 stoken 键。真机实测全链通过（code 45-52 各轮）。
- 附带 `TextureProbeActivity`：TextureView 几何实验工具（`am start ... --ei variant 0|1`）——Camera2 预览变换调试用，"怀疑预览几何不对先跑它截屏量尺寸，不要靠推理"。

---

## ④ 云端 arco-auth-v6 部署形态与接口契约（值脱敏）
[代码（权威源码=线上）：D:\AndroidStudioProjects\Arco\supabase\functions\arco-auth\index.ts；文档：D:\AndroidStudioProjects\Arco\docs\ARCO-部署说明-arco-auth-v6.md]

- **形态**：Supabase Edge Function（Deno），项目 ref `auvlvmmvelfdovwbhlvv`，slug `arco-auth`；工程本地源码=线上内容（线上 version=8，2026-10-21 ACTIVE）。`verify_jwt=false`（函数自校验米哈游凭据，网关不拦）。
- **接口契约**：`POST /functions/v1/arco-auth`，body `{cookieToken, accountId, gameUid, version?, platform?}`；校验 cookieToken 长 8..256、accountId `^\d{6,20}$`、gameUid `^\d{6,12}$`、body ≤4096B。成功 `200 {token, expiresAt}`；失败 `{error: <短码>}`。
- **上游验证**：`GET https://api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn`，头 `Cookie: account_id=<accountId>; cookie_token=<REDACTED>`（值出处：请求体 cookieToken/accountId 字段）；超时预算 8s+5s 两段（**必须 < 客户端 OkHttp readTimeout 20s**，v5 的 22s 导致 503 送不到客户端）；校验角色列表含 `game_uid` 且 biz 为 hk4e_cn（归属不符=403）。
- **错误分层（按"谁能修"）**：`401 mihoyo_credentials_rejected`（上游明确拒绝，该重扫）/ `403 game_uid_not_owned` / `503 mihoyo_upstream_timeout|unavailable|bad_payload`（瞬时，重试有意义）/ `500 server_config_missing`。客户端只按 HTTP 状态分类（`500..599 ⇒ Transport`），不解析短码 ⇒ 老客户端免升级受益。
- **防重放缓存**：60s、key=`sha256(accountId|gameUid)`前 32 hex、内存 Map≤1000 条；**只有确定性拒绝（401/403）进缓存**，瞬时故障不缓存。
- **JWT 签发**：ES256（`npm:jose@5.9.6`），`sub=u<gameUid>`、`aud/role=authenticated`、TTL 12h、`kid` 头；私钥 PKCS8 来自 env `ARCO_JWT_PRIVATE_KEY`（值 <REDACTED>，Supabase 函数 secrets）、`ARCO_JWT_KID`、可选 `ARCO_JWT_ISSUER`。
- **日志纪律**：凭据绝不落日志/响应；uid 只以双掩码出现（sha256 前 8 + HMAC-SHA256 前 16，盐 env `ARCO_USAGE_SALT` 值 <REDACTED>）；使用统计走 service_role 调 `arco_usage_bump`，1.5s 超时，失败静默忽略。
- **部署**：`npx supabase@latest functions deploy arco-auth --project-ref auvlvmmvelfdovwbhlvv --use-api --import-map supabase/functions/arco-auth/deno.json --no-verify-jwt`；PAT 在 Windows 用户级环境变量 `SUPABASE_ACCESS_TOKEN`（注册表 HKCU\Environment）。**不要** `--prune`（会删其它函数）、**必须**显式传 import-map、`GET .../body` 返回 ESZIP 二进制。部署后 4 步验收：version+1/ACTIVE、import_map 指向当次构建、ESZIP 字节探测标记、假凭据 401 + 上游超时 503 实测。

---

## ⑤ 新项目可直接复用的资产清单（绝对路径 + 作用）

### A. 米哈游线协议层（登录本线）
| 路径 | 作用 |
|---|---|
| `D:\AndroidStudioProjects\Arco\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\QrLoginSession.kt` | App 版扫码状态机（create/query/scan/confirm）+ 五字段 cookie 拼装 + Set-Cookie 合并 |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\DsSigner.kt` | DS1/DS2 签名算法与 salt 常量 |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\AuthHttp.kt` | 官方主机白名单 + 禁重定向 + 串行节流 + 响应限长 + 错误分类的 HTTP 唯一出口 |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\AuthManager.kt` | stoken 唯一落盘入口、genAuthKey→ugc_token 换票、懒续期、四头同源访问器、L1/creator 派生层 |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\AuthModels.kt` | StoredCredential 凭据模型（toString 掩码纪律） |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\CredentialStore.kt`（+ androidMain/desktopMain 同名文件） | 双端加密落盘 + 三态读 + saveForRefresh 原子闸 |
| `...\shared\src\androidMain\kotlin\com\gimw\arco\data\auth\DeviceIdProvider.android.kt`（+ desktopMain 同名） | device_id 生成/持久化 |

### B. 云 JWT 层
| 路径 | 作用 |
|---|---|
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\cloud\ArcoAuthClient.kt` | 换 JWT 客户端 + ScanCredential 校验 |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\cloud\CloudAccess.kt` | JWT 内存缓存/提前换票 |
| `D:\AndroidStudioProjects\Arco\supabase\functions\arco-auth\index.ts`（+ deno.json） | 云侧权威源码（可整函数搬走重部署） |

### C. 登录 SDK（broker）全套
| 路径 | 作用 |
|---|---|
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\BrokerContract.kt` | 线协议契约：常量/Scope/错误三档/CredentialBundle 编解码/键白名单（零 android 依赖，JVM 可测） |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\BrokerCore.kt` | 中枢判定核心：发放面单点 acquire、身份默认拒、code/nonce 生命周期 |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\BrokerState.kt` | CodeVault（哈希作键，内存）+ GrantStore |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\ConsumerCore.kt` | 消费方状态机（transport/consent/cache 三抽象） |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\BrokerAdmin.kt` | 授权管理面（grant 列表/撤销；7 段编解码 GrantRowCodec 向后兼容） |
| `...\shared\src\androidMain\kotlin\com\gimw\arco\sdk\ArcoBrokerProvider.kt` | exported ContentProvider + signature 权限静默通道 |
| `...\shared\src\androidMain\kotlin\com\gimw\arco\sdk\BrokerKit.kt` | 中枢 Android 接线：AuthManager 注入 + 发放原语 + checkSignatures 二次校验 |
| `...\shared\src\androidMain\kotlin\com\gimw\arco\sdk\ArcoLoginSdkTransport.kt` | 消费方传输层（ContentResolver 翻译 + resolveContentProvider 防抢注 + ActivityResult 契约） |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\ScanContentRouter.kt` | 扫码内容零信任路由（官方登录码/授权码/拒绝三分） |
| `...\shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\QrLuminanceDecoder.kt` | YUV 亮度提取 + zxing 解码纯函数（rowStride 补齐） |
| `...\shared\src\androidMain\kotlin\com\gimw\arco\sdk\QrCameraScanner.kt` + `PreviewTransform.kt` | Camera2 取景（含生产者变换判定——见坑 #13） |
| `...\shared\src\androidMain\kotlin\com\gimw\arco\sdk\QrImageDecoder.kt` | 相册图片解码（降采样防 OOM） |
| `D:\AndroidStudioProjects\Arco\shared\src\androidMain\kotlin\com\gimw\arco\ui\broker\BrokerConsentActivity.kt`、`...\BrokerConsentContent.kt`、`...\ScanEntryActivity.kt` | 授权页（薄壳+共享内容）、扫码入口（取景+相册降级） |
| `D:\AndroidStudioProjects\Arco\app\src\main\AndroidManifest.xml` | 三节点接线模板：`<permission signature>`+uses-permission、provider（authority=`${applicationId}.broker`）、授权 Activity（**standard** launchMode）+ ScanEntryActivity（exported=false） |

### D. 独立符合性验证模板
| 路径 | 作用 |
|---|---|
| `D:\AndroidStudioProjects\Arco\brokerprobe\src\main\java\com\gimw\arco\probe\Protocol.kt` | 协议常量独立复刻（验证不共代码也能接入） |
| `D:\AndroidStudioProjects\Arco\brokerprobe\src\main\java\com\gimw\arco\probe\MainActivity.kt` | 8 步全链路真机冒烟驱动（含错误二分法） |
| `D:\AndroidStudioProjects\Arco\brokerprobe\src\main\java\com\gimw\arco\probe\TextureProbeActivity.kt` | TextureView 几何实验工具 |
| `D:\AndroidStudioProjects\Arco\shared\src\jvmSharedTest\kotlin\com\gimw\arco\sdk\`（BrokerProtocolTest/BrokerCoreTest/ConsumerCoreTest 等 6 文件） | 60+ 项 JVM 单测：安全性质逐条钉死（白名单/四元组原子性/code 单次/撤销即时/读不全不撤 grant/身份默认拒/错误三档/掩码） |

### E. 必读文档（绝对路径）
`D:\AndroidStudioProjects\Arco\docs\ARCO-登录SDK-可行性调研与设计报告-2026-10-31.md`（总设计）、`ARCO-总报告-加固遗留项与登录SDK-2026-10-31.md`（P1 实施+偏离+真机缺陷）、`ARCO-登录SDK-口径与UI修正-只读调研-2026-10-31b.md`（口径裁决：UID 明文化、UI 定稿）、`ARCO-扫码授权-头脑风暴与可行性-2026-11-01.md`（扫码两形态+confirm 端点实测）、`ARCO-扫码取景显示与扫码页UI-2026-11-01.md`（Camera2 几何坑）、`ARCO-部署说明-arco-auth-v6.md`（云侧运维）、`ARCO-逆向评估与前后端加固方案-2026-10-31.md` + `ARCO-逆向加固-执行回执-2026-10-31.md`（云侧安全边界与加固）。

---

## ⑥ 已知坑与安全红线

### 红线（违反即事故）
1. **stoken/stokenCookie 永不出中枢、不上云**；云端只收短效 cookieToken 派生物。[文档：登录SDK可行性报告 §5.5；代码：BrokerContract.kt ALLOWED_BUNDLE_KEYS 白名单不含 stoken 家族，测试钉死]
2. **凭据明文绝不进日志/异常/toString**：token/cookie/jwt/deviceId 家族长度化掩码（`maskSecret`）；UID/accountId 经 2026-10-31 用户裁决明文化（非隐私）。[代码：CredentialBundle.toString / CloudToken.toString]
3. **错误三档语义**：`RefreshFailed` **绝不引导重扫**（一次网络抖动不能把健康账号甩回扫码墙——历史事故教训）；只有 `NoCredential` 才引导 authorize/登录。[代码：BrokerContract.kt BrokerError KDoc]
4. 发放面**单点 acquire**（exchange 只回元数据）；撤销即时生效（连未消费 code 一起作废）；code 一次性、TTL 5min、nonce 绑定（nonce 不符**烧码**）。[代码：BrokerContract.kt / BrokerCore.kt]
5. 凭据落盘必须平台加密（Keystore AES-256-GCM / DPAPI+熵）；"读不全"（Unreadable）≠"没登录"，绝不因一次 Keystore 抖动撤 grant。
6. 云侧 JWT sub 由服务端 ES256 签发，客户端不得自造身份；RLS 以 `sub` 为唯一 uid 来源（不查映射表）。[文档：逆向加固回执 B1.5]

### 坑（新项目必踩概率最高的排在前）
1. **网页版扫码端点不下发 stoken** → 永远换不出 ugc_token（表现为 -100）；必须走 `/app/` 端点 + DS。[代码：QrLoginSession.kt 类文档，2026-09-27 实测]
2. **DS salt 与客户端版本绑定**，官方轮换即全面换票失败，无解只能重新取值。[代码：DsSigner.kt]
3. genAuthKey 三硬约束（五字段 cookie / auth_appid=ugc_login / 同账号 uid），任一写错 rc=-100 或 1016。[代码：AuthManager.kt `requestAuthKey` KDoc]
4. ugc_token 查询串是 DS2 签名输入，必须逐字符一致（AuthHttp 提供 `getJsonRawQuery` 专门为此）。[代码：AuthHttp.kt]
5. `-3501`/`-3505` 是正常终态不能当错误；queryQRLoginStatus 不能先 requireRetcode。[代码：QrLoginSession.kt]
6. scan→confirm 两段缺一不可、body 必须带 token_types（否则 -3001）。[文档：扫码授权报告 §7.1 实测]
7. 官方网关 4 头缺一即 -1000433（误导性"设备不一致"）；token 与 uid/region 必须同源同账号（切号窗口错配事故 A4）。[代码：AuthManager.kt `ugcCallCredential`]
8. 未知错误码区间 -200000..-100000 归为网络失败，真凭据错误永不引导重扫——上线前建议实测收窄。[代码：AuthHttp.kt `classifyRetcode`]
9. Android 11+ 包可见性：中枢对消费方 `getPackageInfo(GET_SIGNING_CERTIFICATES)` 抛 NameNotFoundException ⇒ 恒拒；改用 `PackageManager.checkSignatures`（不受可见性过滤）。[文档：总报告 §6 真机缺陷 2]
10. 证书指纹用 `Set<ByteArray>` 存储后 `in` 比对恒 false（ByteArray 不覆写 equals）——必须转十六进制串。[文档：总报告 §6 真机缺陷 1]
11. 授权 Activity 必须 **standard** launchMode：singleTask 会让 forResult 立即 CANCELED 回送（永远拿不到 code）。[代码：app\src\main\AndroidManifest.xml 注释；文档：总报告偏离 2]
12. 消费方只按 authority 字符串寻址可被抢注投喂伪造包 ⇒ transport 每次调用前 `resolveContentProvider` 解出真实提供方并 checkSignatures 同源校验。[文档：总报告 §5 发现g]
13. Camera2 预览：TextureView 会叠加 SurfaceTexture 生产者变换（相机 HAL 自带转正），首帧前读 `getTransformMatrix` 是单位阵——必须首帧后再读并判定 `producerAlreadyRotates`；横屏 Camera2Basic 配方搬进竖屏会双参数同时错（横向裁 74%）。[文档：扫码取景报告 §10/§12]
14. arco-auth 上游预算必须 < 客户端 readTimeout，否则 503 送不到客户端（v5 教训）；只有确定性拒绝进防重放缓存。[代码：supabase\functions\arco-auth\index.ts]
15. **仓库 ≠ 生产**：`.agent_work/*.sql` 不是生产现状（三处关键漂移曾导致误判）；评估云侧安全必须先导生产 `pg_policies/pg_constraint/pg_get_functiondef` 快照。[文档：逆向评估报告 §1]
16. stoken 被官方吊销唯一恢复路径是重扫（设计如此，不要试图"修复"它）；SDK 把"处理掉登录"收敛到中枢一处。
17. MIUI 真机：`adb install` 可能被拒（INSTALL_FAILED_USER_RESTRICTED）⇒ push /data/local/tmp 后 `su -c pm install -r -d`；`pm grant` 不清 appops ignore（"相机被禁用"先查 `appops get <包> CAMERA`）。[文档：扫码授权报告 §7.4 / 取景报告 §9.6]
18. Windows 桌面通道 P2 **冻结**（`BrokerAdmin.desktop.kt` 返回 null 是冻结的代码事实）；creator scope P3 拒发（协议声明、实现如实拒 UnsupportedScope）。

---

## 结论摘要（置信等级）
1. **Arco 无官方 SDK 可用，登录全线为自研协议复刻 + 自研跨应用 broker**（确定，一手代码+8 份文档互证）。
2. **登录本线的完整可复刻链路 = App 版扫码（passport-api.miyoushe.com）→ 五字段 stokenCookie → genAuthKey（api-takumi）→ ugc_token（ugc-api）+ DS1/DS2 签名**，所有端点/头/约束/错误码均已在代码中定位（确定）。
3. **云侧 arco-auth 是独立可搬运的 Edge Function**（本地源码=线上 v8），契约/错误分层/部署/验收全链有据（确定）。
4. stoken 真实寿命、未知错误码区间 -200000..-100000 的构成、跨 app 携带同 device_id 直连网关的实测，三项目前**无实测数据**（低置信，待新项目实测回填）。
