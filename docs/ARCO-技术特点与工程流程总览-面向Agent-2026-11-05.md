# Arco 技术特点与工程流程总览（面向 AI Agent）

> 产出：2026-11-05 ｜ 仓库：`D:\AndroidStudioProjects\Arco`（下称"Arco 仓库"，路径均为绝对路径）
> 用途：供**另一个集成米哈游登录 SDK 的项目**开发使用。目标读者是 AI agent。
> 依据：Arco 一手源码直读 + `docs\` 约 80 份专题文档 + 四路并行调研素材（原始底稿在 `.agent_work\techdoc\child1-stack.md` / `child2-auth.md` / `child3-workflows.md` / `child4-business-redlines.md`，比本文更细，可回查）。
> 保密纪律：本文不含任何密钥/token/盐的值。Arco 仓库同纪律：密钥只走环境变量，文档中一律 `<REDACTED>` + 出处标注。

---

## 0. 本文怎么用（agent 先读这一节）

1. **事实层级**：用户最新指令 > 本文 > Arco `docs\` 专题文档（清单见 §9.E）> Arco 源码注释。引用结论时给出处（文件 + 章节/行号），保持可核验。
2. **本文自包含**：承重事实全部内联。Arco 仓库路径只是"参考实现位置"，用于深入取证，**不假设你能读它**；读不到时以本文为准，不要猜。
3. **对号入座**：
   - 新项目要**从零复刻米哈游登录**（自持 stoken/ugc_token 等根凭据）→ 主读 §2、§3、§5、§9.A。
   - 新项目要**作为消费方接入 Arco 登录态共享 SDK（broker）**，或把 SDK 搬进自己的中枢 → 主读 §2、§4、§9.C/D。
   - 无论哪种：§7（工程流程）、§8（红线）、§10（未决实测）动手前必读。
4. **开工四问（继承自 Arco 事故档案，写任何东西前先答）**：
   ① 这一步会写什么（源码/构建产物/数据库/真机/git）？逐个确认有授权；
   ② 用户原话里有没有禁语（暂不改/别编译/先别发/只查/只要报告）——有就只做只读；
   ③ 我说"已完成"的证据是什么（必须是我刚重读过的产物，不是记忆里的计划）；
   ④ 要动真机，屏幕亮吗（先 `adb -s <序列号> shell "dumpsys power | grep mWakefulness="`，要 `Awake`）。

---

## 1. Arco 是什么（背景 30 秒）

- **产品**：《原神》千星奇域关卡「元素战争：猛弓」（`level_id=7027512957`）的端外战绩与数据分析平台。官方逐局记录只保留 ≈31 天（且每关每次请求 ≤300 行、无翻页），Arco 把它变成永不丢失、可按赛季窗口分析的档案；扩展出端外天梯与段位还原、好友关系拓扑、关卡热度曲线、云备份换机恢复、运营口径报表。
- **形态**：Kotlin 2.1.20 KMP 多模块（`:shared` 业务核心 + `:app`/`:desktop` 薄壳 + `:brokerprobe` 探针）+ Compose Multiplatform；本地 Room 是唯一真源，云侧 Supabase 免费档；米哈游线协议全部自研（无官方 SDK 可用）。包名 `com.gimw.arco`，闭源（源码只在本地 `master`，永不推送公网）。
- **状态**：Android 已正式发布 1.0.0→1.0.2→1.0.4；Windows 绿色 ZIP 在早期实发过，**2026-11-16 起 Windows 版终止，1.0.5 为最后一个 Windows 版本**（此后只交付 Android）。当前线上更新清单 `arco-update.json` = 1.0.4 / versionCode 59 / `force:true`；**1.0.5 / vc63 代码已就绪、待发布**（换票下放 + 三元组绑定 + DoH + 更新竞速/白名单扩容）。登录 SDK（broker）已于 2026-11 实装并多轮真机全链验收（授权页→48 位一次性 code→兑换 ugc 四元组 + cloud JWT→管理卡撤销，versionCode 45–52 各轮）。
- **为什么它的登录经验可迁移**：Arco 登录 SDK 的立项动机就是"多个自家产品共享同一份米哈游登录态"——你的项目很可能就是它预设的消费方。

---

## 2. 总体判断：米哈游登录没有官方 SDK（先读这一节再选路线）

1. **米哈游不存在官方第三方登录 SDK / OAuth**：无开发者门户、无 client_id 注册。生态内一切凭据均为逆向产物，自带风控与合规风险——自研 SDK 不改变这个性质。社区证据基线：UIGF mihoyo-api-collect（https://github.com/UIGF-org/mihoyo-api-collect）。
2. 所以"集成米哈游登录 SDK"只有两条实路线（Arco 两条都做了）：
   - **线协议复刻**：自己实现扫码/签名/换票（§3）。一次性成本高，之后完全自主。
   - **登录态共享 broker**：已登录的中枢 App 向同签名兄弟应用派生发放凭据（§4）。增量成本低，前提是存在已登录中枢。
3. **为什么"收敛共享"是对的**（风控视角）：N 个产品各自扫码 = 同一账号短时间内 N 个"新设备"反复登录（社区实测共识的风控诱因），外加 N 份 DS salt/续期/风控头维护。收敛后官方视角 = 一个设备上的一个会话，且 DS salt 轮换等破裂点**修一处全厂受益**。
4. **核心设计立场（必须继承）**：**共享登录态，不共享根凭据**。stoken（全账号钥匙）永不出中枢、永不上云；发放物是 scope 化派生凭据；凭据流单向（消费方从中枢拉取，中枢绝不推）。
5. **明确否决过的方案（勿再议，理由见 Arco docs）**：云端托管 stoken、sharedUserId、Android Credential Manager（不支持自定义 token）、自定义 scheme 直接回传 token（可抢注/伪造）、Windows 服务化（Chrome ABE 式）。

---

## 3. 米哈游登录线协议参考（Arco 已实证跑通）

> 证据：`shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\auth\` 全套源码 + 真机多轮验收。以下所有端点/头/约束/错误码均在代码中定位。

### 3.1 术语与令牌家族

| 令牌 | 权限/用途 | 生命周期 | 刷新方式 |
|---|---|---|---|
| **stoken**（token_type=1） | 根凭据，全账号钥匙 | **无任何刷新端点**；实测观测 ≥5 天（代码 `stokenExpireAt` 恒写 0 = 不假装知道） | 无；被官方吊销唯一恢复路径 = 重新扫码 |
| **stokenCookie**（5 字段） | genAuthKey 唯一可用 Cookie | 跟随 stoken | — |
| authkey | 签名短期票 | ~24h（社区口径） | 每次换 ugc_token 重签 |
| **ugc_token**（48 字符） | UGC 网关调用，绑 device_id | 12h（服务端下发 expire，兜底 43200s） | 懒续期（§3.7） |
| ltoken + ltuid | 低权读（bbs-api 评论/搜索） | 长效 | stoken 派生（getLTokenBySToken） |
| cookie_token + account_id | 创作者接口 + 云 JWT 原料 | 短效（社区经验 1 天~1 个月） | stoken 派生，单飞缓存 |
| login_ticket | 已不能换 stoken | 30min | 不用 |

### 3.2 HTTP 出口纪律（AuthHttp 模式，先搭这个再写业务）

- 全部米哈游请求走**唯一 HTTP 出口**：官方主机**白名单**（出白名单直接拒）、**禁重定向**、全局**串行节流 500ms**、响应体上限 **1MiB**、异常脱敏（异常消息不得含 URL/token/cookie）。参考：`...\data\auth\AuthHttp.kt`。
- 主机白名单（Arco 实际在用）：

| 主机 | 用途 |
|---|---|
| `passport-api.miyoushe.com` | App 版二维码登录 create/query/scan/confirm |
| `api-takumi.mihoyo.com` | `binding/api/genAuthKey`；云侧角色归属校验同主机 |
| `ugc-api.mihoyo.com` | `ugc_login/v1/client/ugc_token`（**只在这台主机成立**，不是 api-takumi） |
| `passport-api.mihoyo.com` | `account/ma-cn-session/app/exchange`（stoken→ltoken_v2，Arco 仅白名单预留无调用方） |
| `api-takumi-record.mihoyo.com` | 只读战绩卡（同账号角色发现；给错 uid 得 1016） |

### 3.3 扫码登录（必须走 App 版端点）

- `POST /account/ma-cn-passport/app/createQRLogin`（body=`{}`）→ `data.url`（二维码原文）、`data.ticket`、`expires_in`。
- `POST /account/ma-cn-passport/app/queryQRLoginStatus`（body=`{"ticket":...}`）→ `data.status`：`Created / Scanned / Confirmed`。
- **凭据在响应体** `data.tokens[]`，`token_type==1` 即 stoken；`data.user_info.mid/aid` 补齐 cookie。
  - 🔴 **网页版 `/web/` 端点不下发 stoken**（凭据只在 Set-Cookie）→ 永远换不出 ugc_token，表现为 -100。必须 `/app/` 端点 + DS。
- 二维码原文格式（实拍取证）：`https://user.mihoyo.com/login-platform/mobile.html?expire=<epoch>&tk=<uuid>&token_types=1#/login/qr`。
- **正常终态不是错误**：`-3501`=过期、`-3505`=用户取消，不能当错误抛；轮询间隔硬下限 **2s**，总时长上限 240s；`queryQRLoginStatus` 不能先做 retcode 断言。
- **确认接力（扫别人的码）两段缺一不可**：`POST /app/scanQRLogin` → `POST /app/confirmQRLogin`，body=`{ticket, token_types:[n]}`；跳过 scan 或缺 token_types 均 `-3001 参数不合法`；签名用 DS2 覆盖 body 原文（**签的与发的必须逐字相同**）。

### 3.4 请求头（App 族，QrLoginSession 实测配置）

`x-rpc-app_id: bll8iq97cem8`、`x-rpc-app_version: 2.71.1`、`x-rpc-client_type: 2`、`x-rpc-device_name/device_model: MI 10`、`x-rpc-sys_version: 13`、`x-rpc-channel: nochannel`、`x-rpc-device_id: <持久化设备ID>`、`DS: <签名>`；通用层 `User-Agent: Arco/0.1 (Android; read-only auth)`、`X-Rpc-Language: zh-cn`。凭据头（Cookie）只对白名单主机附加。

### 3.5 DS 签名（DsSigner）

- **DS1**（无 body 端点：App 扫码、genAuthKey）：`"<t>,<r>,md5hex("salt=<salt>&t=<t>&r=<r>")"`，t=秒级时间戳，r=6 位随机字母数字。
- **DS2**（body/query 参与签名：ugc_token、scan/confirm）：`"<t>,<r>,md5hex("salt=<salt>&t=<t>&r=<r>&b=<body>&q=<query>")"`，r=100001..200000 随机整数；**query 必须与实际发出的查询串逐字符相同**（AuthHttp 为此提供 `getJsonRawQuery`）。
- salt 与客户端版本绑定：`SALT_APP_CT2`（App 2.71.1, ct=2）与 `SALT_CT5`。出处 `DsSigner.kt` 字段，**值不入文档/日志**。服务端实测不交叉校验版本号与 salt；**官方轮换 salt ⇒ 全面换票失败，无解只能重新取值**——这就是"修一处全厂受益"的收敛点之一。

### 3.6 换票链（stoken → ugc_token，四步）

1. **根凭据 = 五字段 stokenCookie**：`stoken=<v2>; mid=<mid>; stuid=<aid>; account_mid_v2=<mid>; account_id=<aid>`。官方**按名字**取字段，缺名即 rc=-100；stuid 与 account_id 同值、mid 与 account_mid_v2 同值，**两个名字都要写**。
2. `POST api-takumi.mihoyo.com/binding/api/genAuthKey`，body=`{auth_appid:"ugc_login", game_biz:"hk4e_cn", game_uid:<long>, region}`，Cookie=五字段 stokenCookie，签名 DS1。**三硬约束**：Cookie 只发 stoken cookie；auth_appid 必须 `ugc_login`；game_uid 必须同账号（否则 `1016 角色还未绑定通行证账号`）。
3. `GET ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token?authkey=...&auth_appid=ugc_login...`：查询串手工构造**原样**发出（同时是 DS2 签名输入）→ `ugc_token`（48 字符）+ 服务端 expire（兜底 43200s=12h）。authkey 只走查询串、绝不写日志。
4. **官方网关 4 头同源同账号**：`{token, X-Rpc-Ugc_login_uid, X-Rpc-Ugc_login_region, device_id}`。token 与 uid/region 错配会被归到 `-1000433`（报"设备不一致"，极具误导性；Arco 2026-10-25 切号窗口审计 A4 事故）。

### 3.7 判活 / 续期 / 失效（AuthManager 状态机）

- **判活**：盘有记录 ∧ ugc_token 剩余 >60s（SKEW）→ `Authorized`；否则 `Refreshing`（可见面=登录墙，后台续期完自动回主界面）。
- **续期**：懒触发（TTL 过期或墙钟回拨）→ 用盘上 stokenCookie **纯服务端重签** genAuthKey+ugc_token，**无需扫码**；`refreshMutex` 单飞 + `saveForRefresh` 原子闸（落盘失败=PersistFailed，不丢旧票）；运行期自愈：网关返回 UGC_TOKEN_INVALID → 定向作废该账号票 → 硬重试 1 次。
- **失效→登录墙（唯一硬路径）**：stoken 被官方吊销 → 换票 CREDENTIAL_INVALID（-100 等）→ 业务同步失败 → ReloginRequired → 登录墙。**不要试图"修复"它，设计如此**；SDK 的价值是把"处理掉登录"收敛到中枢一处。
- **错误码分类**（`AuthHttp.classifyRetcode`）：`-100,-101,-200,-300,-31001,-31004,1005,1025,-1,400,401,403` → CREDENTIAL_INVALID（引导重扫）；`-200000..-100000` → NETWORK_FAILED（🔴 **遗留**：真凭据错误会一直显示"网络失败"、永不引导重扫——区间未实测不收窄，见 §10）；其余 → PROTOCOL_CHANGED。HTTP 401/403 → CREDENTIAL_INVALID。

### 3.8 凭据落盘与 device_id

- Android：Keystore AES-256-GCM + SharedPreferences（逐账号 `iv_`/`ct_` 键）；桌面：整份账户表 DPAPI 加密单文件 `credential.bin` + 临时文件 ATOMIC_MOVE 原子替换。参考：`...\data\auth\CredentialStore.kt`（+ androidMain/desktopMain 同名 actual）。
- accountKey = SHA-256(uid 派生)；**盘上活跃键是唯一事实源**（串号事故修复纪律）；Keystore **三态读**（Ok/Unreadable/Empty——"读不全"≠"没登录"，绝不因一次 Keystore 抖动撤会话/grant）。
- **device_id 首次生成即强制落盘、跨进程重启复用**（`DeviceIdProvider.android.kt`/`.desktop.kt`），与 ugc_token 强绑定，丢失即 -1000433 类失败。
- 多账号天然支持；**登出只删凭据、保留本地战绩**。

### 3.9 线协议坑清单（按必踩概率排序）

1. 网页版扫码端点不下发 stoken → 永远换不出 ugc_token（§3.3）。
2. DS salt 与客户端版本绑定，官方轮换即全面换票失败（§3.5）。
3. genAuthKey 三硬约束任一写错 → -100 或 1016（§3.6）。
4. ugc_token 查询串是 DS2 签名输入，必须逐字符一致（§3.6/§3.5）。
5. `-3501`/`-3505` 是正常终态不能当错误；queryQRLoginStatus 不能先 requireRetcode（§3.3）。
6. scan→confirm 两段缺一不可、body 必须带 token_types（§3.3）。
7. 网关 4 头缺一即 -1000433（误导性"设备不一致"）；切号窗口 token 与 uid/region 错配（§3.6）。
8. 未知错误码区间 -200000..-100000 归为网络失败（§3.7 遗留）。
9. stoken 被吊销唯一恢复路径是重扫（不要"修"它）。

---

## 4. 跨应用登录态共享 SDK（broker，Arco 已实装）

> 构件位置：`shared\src\jvmSharedMain\kotlin\com\gimw\arco\sdk\`（BrokerContract/BrokerCore/BrokerState/ConsumerCore/BrokerAdmin/ScanContentRouter/QrLuminanceDecoder/PreviewGeometry）+ `shared\src\androidMain\kotlin\com\gimw\arco\sdk\`（ArcoBrokerProvider/BrokerKit/ArcoLoginSdkTransport/QrCameraScanner/QrImageDecoder）。协议 = JSON over transport；BrokerContract **零 android 依赖**、JVM 可测，60+ 项 JVM 单测钉死安全性质（白名单/四元组原子性/code 单次/撤销即时/读不全不撤 grant/身份默认拒/错误三档/掩码）。

### 4.1 Android 通道（现成可搬，manifest 三节点接线模板）

```xml
<!-- ① signature 保护级自定义权限（中枢与消费方都要声明） -->
<permission android:name="com.gimw.arco.permission.BROKER_ACCESS"
            android:protectionLevel="signature" />
<!-- ② exported ContentProvider：静默取票通道；连接时系统自动唤起中枢进程
     ⇒ Android 不存在"中枢不在"的冷启动问题 -->
<provider android:name="com.gimw.arco.sdk.ArcoBrokerProvider"
          android:authorities="${applicationId}.broker"
          android:exported="true"
          android:permission="com.gimw.arco.permission.BROKER_ACCESS" />
<!-- ③ 授权 Activity：exported + standard launchMode + excludeFromRecents -->
<activity android:name="com.gimw.arco.ui.broker.BrokerConsentActivity" ... />
<activity android:name="com.gimw.arco.ui.broker.ScanEntryActivity"
          android:exported="false" ... />
```

- **首次授权**：消费方显式 Intent（`setPackage` 防劫持）forResult → 中枢弹授权页（账号单选 + scope 说明）→ 同意 → 回**一次性 code**（TTL ≤5min、单次、nonce 绑定，nonce 不符**烧码**）→ 消费方用 code 换 `CredentialBundle` → 本地加密落盘。code 绝不持久化。
- **静默续取**：`ContentResolver.call` acquire，缓存至 TTL-10min；中枢懒续期后发新票。消费方 SDK 因此**极薄**：不含 DS 签名/salt/风控头/genAuthKey——全部留在中枢。
- 🔴 **授权 Activity 必须 standard launchMode**：singleTask 会让 `startActivityForResult` 立即 CANCELED 回送，永远拿不到 code（真机踩过，manifest 注释原文）。

### 4.2 scope 模型（发放物）

| scope | 发放物 | 用途 |
|---|---|---|
| `ugc` | **四元组** `{ugc_token, gameUid, region, device_id}`（不可拆分） | B 直连米哈游官方网关 |
| `cloud` | ES256 JWT（`sub=u<gameUid>`） | B 访问自家云（Bearer） |
| `profile` | `{gameUid, accountId, region, 昵称/头像}` | 只读身份，无票据 |
| `creator` | `{cookie_token, account_id}` | **P3 现状=协议声明但中枢如实拒发**（`unsupported_scope`）；等第一个需要的消费方立项时再实现 |

- 撤销：removeAccount/登出 → 级联 revoke 全部 grant；撤销即时生效（连未消费 code 一起作废）；B 侧取票被拒 → 清缓存 → 提示重连中枢/重新 authorize。

### 4.3 调用方校验（三件套，缺一即拒）

1. **signature 权限**：系统按签名证书自动授予同签名应用（同 keystore 立约，零用户确认）。
2. **`PackageManager.checkSignatures` 二次校验**：🔴 不要用 `getPackageInfo(GET_SIGNING_CERTIFICATES)`——Android 11+ 包可见性会让它 NameNotFoundException 恒拒（真机踩过）。
3. **防 authority 抢注**：消费方 transport 每次调用前 `resolveContentProvider` 解出真实提供方再校验同源（只按 authority 字符串寻址会被伪包投喂）。
4. 证书指纹比对**必须转十六进制串**：`Set<ByteArray>` 存储后 `in` 比对恒 false（ByteArray 不覆写 equals，真机踩过）。

### 4.4 安全不变量（六条红线，测试逐条钉死）

1. stoken/stokenCookie **永不出中枢、不上云**（发放物白名单不含 stoken 家族，测试钉死）。
2. 凭据明文绝不进日志/异常/toString：token/cookie/jwt/deviceId 家族长度化掩码（`maskSecret`）；UID/accountId 明文（2026-10-31 用户裁决：非隐私）。
3. 错误三档：`RefreshFailed` **绝不引导重扫**（一次网络抖动不能把健康账号甩回扫码墙）；只有 `NoCredential` 才引导 authorize。
4. 发放面**单点 acquire**（exchange 只回元数据）；code 一次性、TTL 5min、nonce 绑定烧码。
5. 凭据落盘必须平台加密（Keystore AES-256-GCM / DPAPI+熵）；"读不全"≠"没登录"，不因一次 Keystore 抖动撤 grant。
6. 云侧 JWT sub 由服务端 ES256 签发，客户端不得自造身份；RLS 以 `sub` 为唯一 uid 来源。

### 4.5 掉登录语义（沿用三档，不发明新口径）

| SDK 事件 | 内因 | 消费方呈现 |
|---|---|---|
| NoCredential | 中枢无该账号/未登录 | 引导 authorize() |
| RefreshFailed | 中枢换票失败（网络/风控） | "稍后重试"，**不要**引导 B 侧重扫 |
| Revoked/Unauthorized | grant 撤销或中枢 401 | 清票据 → 重新 authorize |
| BrokerMissing | 连不上中枢 | "启动 Arco"引导（Android 自动唤起重试） |

- 中枢重登成功 → accountKey 稳定（uid 派生）→ grant 不变 → B 下次 acquire **无感恢复**。

### 4.6 Windows 通道（现状冻结）与设计备选

- **冻结事实**：`createBrokerAdmin()` 桌面返回 null（`BrokerAdmin.desktop.kt`）。桌面无 IPC/协议注册/单实例/后台执行面先例；绿色 ZIP 无安装钩子；窗口关闭 = broker 停。
- **P2 蓝图（未实施，供参考）**：本地回环 TCP（纯 JDK ServerSocket）+ 端口文件 `%APPDATA%\Arco\broker.port` + 单实例文件锁；调用方校验 = 挑战应答 + 进程镜像路径比对 + **指纹清单经 ECDSA P-256 验签下发**（复用更新清单公钥体系，把更新验签基础设施扩展成 SDK 信任锚）；文件中转降级通道（复用注入器先例）。行业先例规律：常驻方持长效会话，子应用拿一次性/短时效凭证（Epic exchange code / Riot / Steam）。
- 本机信任边界事实：同 Windows 用户任意进程都能解密/连接（DPAPI/管道 DACL 只防其他用户）——**防本机恶意软件不可承诺**，指纹校验定位是提高伪冒成本，不是边界。

### 4.7 符合性验证：brokerprobe 模式（新项目接入验收模板，照抄即用）

- 独立 Gradle 模块 `:brokerprobe`（applicationId `com.gimw.arco.brokerprobe`），**刻意不依赖 `:shared`**；`Protocol.kt` 独立复刻全部 32 个协议常量（构建脚本比对与 `BrokerContract` 逐字一致）。协议漂移在联调时以 "unknown method/未知键" 暴露——probe 就是"**不用同一份代码也能接入**"的独立符合性验证者。
- 与中枢**同一把 release keystore** 签名 ⇒ signature 权限自动授予。
- 8 步真机冒烟：①ping（协议版本）→②listAccounts→③authorize（ugc,cloud,profile，拉起授权页）→④⑤⑥acquire 三 scope→⑦revoke→⑧授权二维码（存相册扫码）。UI 纯代码搭零 XML；结果双通道（TextView + logcat tag=`ArcoProbe`）。
- 排障二分法：`SecurityException`=signature 权限未授予；`IllegalArgumentException`=authority 不存在。
- 参考：`brokerprobe\src\main\java\com\gimw\arco\probe\{Protocol,MainActivity,TextureProbeActivity}.kt`。

---

## 5. 云侧认证模式（arco-auth Edge Function，可整函数搬走）

- **动机**：云 RLS 行级隔离需要服务端身份；客户端**不持有任何可离线复现的云凭据**（早期 UID 派生密码盐方案已彻底废除）。
- **形态**：Supabase Edge Function（Deno 单文件 `supabase\functions\arco-auth\index.ts` + `deno.json`）；**工程本地源码 = 线上内容**（线上 version=8，ACTIVE）。`verify_jwt=false`（函数自校验米哈游凭据）。
- **契约**：`POST /functions/v1/arco-auth`，body `{cookieToken, accountId, gameUid, version?, platform?}`；校验 cookieToken 长 8..256、accountId `^\d{6,20}$`、gameUid `^\d{6,12}$`、body ≤4096B。成功 `200 {token, expiresAt}`；失败 `{error: <短码>}`。
- **上游校验**：`GET api-takumi.mihoyo.com/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn`（Cookie=cookie_token+account_id），确认该账号确实拥有 gameUid，不归属 → 403 `game_uid_not_owned`。
- **JWT**：ES256（`npm:jose@5.9.6`），`sub=u<gameUid>`、`aud/role=authenticated`、TTL 12h、`kid` 头；私钥 PKCS8 只存 Supabase secrets（`ARCO_JWT_PRIVATE_KEY`/`ARCO_JWT_KID`/可选 `ARCO_JWT_ISSUER`）。客户端 JWT **只存内存**、按 gameUid 分区、提前 300s 换。
- **错误分层（按"谁能修"）**：`401 mihoyo_credentials_rejected`（上游明确拒绝→该重扫）/ `403 game_uid_not_owned` / `503 mihoyo_upstream_timeout|unavailable|bad_payload`（瞬时→重试有意义）/ `500 server_config_missing`。**客户端只按 HTTP 状态分类**（`500..599 ⇒ Transport`），不解析短码 ⇒ 老客户端免升级受益。
- **防重放缓存**：60s、key=`sha256(accountId|gameUid)` 前 32 hex、内存 Map≤1000 条；**只有确定性拒绝（401/403）进缓存**，瞬时故障不缓存（否则一次抖动挡掉 60s 内全部重试）。
- 🔴 **上游预算（8s+5s）必须 < 客户端 OkHttp readTimeout（20s）**——v5 的 22s 导致 503 永远送不到客户端（实测教训）。
- **部署**：`npx --yes supabase@latest functions deploy arco-auth --project-ref auvlvmmvelfdovwbhlvv --use-api --import-map supabase/functions/arco-auth/deno.json --no-verify-jwt`。PAT 走 Windows 用户级环境变量 `SUPABASE_ACCESS_TOKEN`。**三禁**：不 `--prune`（删其它函数）、必须显式 `--import-map`（否则继承失效旧路径）、部署密钥是 PAT 不是 service_role key。部署后 4 步验收：version+1/ACTIVE、import_map 指向当次构建、`GET .../body` 为 **ESZIP 二进制**（字节探测标记，不是 JSON/zip）、假凭据 401 + 上游超时 503 实测。
- **红线**：只收短效 cookieToken 派生物（stoken 绝不进云）；凭据绝不落日志/响应；uid 只落双掩码（sha256 前 8 + HMAC-SHA256 前 16，盐 env `ARCO_USAGE_SALT`）。
- ⚠️ **部署漂移陷阱（重部署前必查）**：线上 v7 的 uid_hash key = 盐的 **fromhex 字节**，仓库 index.ts 现文是 `TextEncoder().encode(salt)` 文本字节——两法同盐不同 key，不改回 fromhex 会使新旧 uid_hash 序列断裂（心跳/留存口径断裂）。

---

## 6. 工程技术特点（选型与架构，供新项目对照）

### 6.1 版本链（一手实读 `build.gradle.kts`）

| 组件 | 版本 | 备注 |
|---|---|---|
| Gradle | 8.14.5 | wrapper 走 aliyun 镜像 |
| AGP | 8.9.1 | |
| Kotlin（android/multiplatform/jvm） | 2.1.20 | |
| Compose Multiplatform | 1.8.2 | :app 另挂 AndroidX Compose BOM 2025.09.00 |
| KSP | 2.1.20-1.0.32 | **与 Kotlin 严格匹配** |
| compileSdk/targetSdk | 36 | minSdk 24 |
| Java | 17（无 toolchain） | desugar_jdk_libs 2.1.5；构建机 JDK 21 需显式 JAVA_HOME |
| 关键库 | OkHttp 4.12.0 / kotlinx-serialization-json 1.8.1 / Room 2.8.5(KSP 双端)+sqlite-bundled 2.7.1 / WorkManager 2.10.2 / DataStore 1.1.1 / navigation-compose 2.9.8 / Coil 2.7.0 / ZXing 3.5.3 / JNA 5.19.1(DPAPI) | |

- **无 libs.versions.toml**：版本直写脚本，**每个依赖注一句来历**（"与 :app 逐字一致，不新增版本轴"或下限/冲突说明，如 serialization 1.8.1 = room-migration 2.8.5 运行时下限）。改版本前先读注释。

### 6.2 模块结构与 KMP 组织

```
:app        (com.gimw.arco, Android 壳, 主源码仅 ~12 个 .kt) ──▶ :shared
:desktop    (com.gimw.arco.desktop, CMP 桌面壳, Main.kt 单文件装配) ──▶ :shared
:brokerprobe(com.gimw.arco.probe, 独立 APK) ── 零依赖（有意不依赖 :shared）
:shared     (com.gimw.arco.shared, KMP: androidTarget + jvm("desktop"))
  手工中间源集 jvmSharedMain / jvmSharedTest（applyDefaultHierarchyTemplate=false，显式 dependsOn）
  子包: data\{auth,cloud,gateway,local,sync,season,update,peers,transfer,keepalive,heat,settings,avatar}
        domain\{rank,stats,heat,sync,time}  platform  sdk  ui\{theme,login,navigation,screens\...,components}
```

- expect/actual 文件后缀 `.android.kt`/`.desktop.kt` 严格成对；`PlatformEnv` expect 契约用**纯 String/Int**（Context 不进共享层，经 `ArcoRuntime.install(PlatformEnv)` 注入）。
- **DI 无框架**：服务定位器 + 工厂函数；commonMain 只有 platform 壳（ArcoLog/PlatformEnv），核心域模型全在 jvmSharedMain（Android/Windows 双端共享）。
- 桌面 devTools 源集：`-ParcoDevTools=true` 才编入（--screenshot/--inject-credential/--sync-now），**发布默认剥离**。

### 6.3 构建体系特性（每条都是踩坑换来的）

- aliyun 镜像前置 + `FAIL_ON_PROJECT_REPOS`；日常构建 `--offline`。
- **签名**：`arco_release.keystore`（不入 git）；口令只从环境变量 `ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`（alias `arco_key`）；**条件守卫**：仅当任务名含 Release/Bundle/build 才校验（防无条件抛挡死 debug/test/lint）。`:brokerprobe` 同一 keystore（signature 权限按证书比对）。
- **R8**：release 开 minify+shrink；keep 要点：kotlin.Metadata、@Serializable `$$serializer`/Companion、RoomDatabase 子类/@Entity、ListenableWorker 构造器、枚举 values/valueOf。🔴 **AGP 8.4+ 不混淆 debuggable 变体**（配置了也没用）——唯一可信判据是**查产物 dex**，不是看任务执行/看配置；mapping.txt 每次发版归档（永不入库）。已知边界：R8 不改字符串常量 ⇒ 端点与 publishable key 在 DEX 明文（公开键，真正边界=服务端+RLS）。
- `testBuildType = "release"`：instrumentedTest 走 release 变体 + `DebugCredentialInjector` 从 debug 包同签名注入登录态（release 非 debuggable ⇒ run-as 不可用）。
- **桌面绿包**：`packageGreenZip` = jpackage app-image + jlink 精简运行时；🔴 三开关 `--offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix` **一个不能省**（漏了 WiX 联网超时假失败，红在打包不在测试）；jlink 必须 `modules("jdk.unsupported")`（sun/misc/Unsafe，DataStore 路径 NoClassDefFoundError）；按 group 排除 androidx `*-jvmstubs` 桩与 Google androidx compose 组（同包同签名遮蔽 CMP 真实现，主页滑动即崩）；material-icons-extended 37MB→扫常量池裁按引用子集（命中 0 类构建失败）；**CMP 桌面 dp == AWT 单位 1:1**（开窗前按工作区裁尺寸）。改过 runtime 模块集/依赖必须跑双闸脚本并用 ZIP 产物复验（`:desktop:run` 完整 JDK 永远复现不了）。
- **版本号三处权威 + 一处断言**：`app\build.gradle.kts`（权威）/ `PlatformEnv.desktop.kt` / `desktop\build.gradle.kts` / `DesktopPlatformEnvTest` 断言——四处一起改。

### 6.4 数据架构

- **本地 Room = 唯一真源**，11 实体（matches/level_stats/seasons/profiles/sync_state/sync_log/tier_scores/level_heat/play_probe/ladder_ranking_cache/app_version）；`exportSchema=true`，**禁 fallbackToDestructiveMigration**；matches **只追加**，主键 `(gameUid, levelId, playAt)` 即去重键，留 `resultRaw`+`rawKv`+`schemaVersion`（映射表可升级重解析）。
- **对局四态**：`result_raw` 0=完成（官方缺省显式化）/1=胜/2=负/3=未完成；胜率分母只含胜负；时区全工程 `Asia/Shanghai` 常量（禁 `TimeZone.getDefault()`）；**单位陷阱**：`play_at` epoch 秒 / `arco_added_at`、`captured_at` epoch 毫秒 / `last_at` timestamptz。
- **云侧 Supabase**：8 张业务表（主力 `arco_matches`）+ 水位表 + 唯一公开视图；RLS 全开；`auth.users` 0 行（**完全绕开 Supabase 身份体系**，身份 = 自签 JWT sub）；`arco_matches` 无 DELETE policy（只追加语义）；写入口收敛到 SECURITY DEFINER RPC（客户端无法冒名写他人行）；P0 资源闸 = raw_kv 长度 CHECK + 语句级触发器限批量 ≤500 行 + 每用户行数配额 + 全表硬闸。
- ⚠️ 无本地 migrations 目录（SQL 底稿在 `.agent_work\` + 控制台手工执行）——**新项目建议建立正规版本化 migration 目录**。

### 6.5 工程协作约定（agent 纪律的制度化）

- 全中文注释带任务编号（W3–W9…）/日期/规格章节引用；事故修复在注释里写"现象→根因→修法→回归闸"；危险点 🔴/⚠️ 前缀。
- **知识路由**：`.task\START-HERE.md` 唯一接续入口（接手先读后更新看板，看板与 git log 冲突以 git 为准）+ `DOC-INDEX.md`（该读哪份材料哪一节）+ `PITFALLS.md`（**同一个坑第二次出现 = 维护失败**）；结论产生时即落盘，防上下文压缩丢失。
- **注释与暂时死代码是明确允许的形态**（隐藏 ≠ 废弃，多为用户裁决的"暂时收起"）；清理前先搜"死代码纪律"标记。
- **测试三层**：`:shared:desktopTest`（JVM 共享层全量，700+ 项，**每次改动的主闸门**）/ `:app:testDebugUnitTest`（52）/ `:shared:testDebugUnitTest`（Android 变体 ~306）。核心统计是**纯函数** + 固定证据文件基准断言（取证 .bin 解析结果直接落 JUnit）。

---

## 7. 主要工程工作流程

### 7.1 日常开发循环

```powershell
$env:JAVA_HOME = "C:/Users/oscur/.jdks/ms-21.0.12.1"   # 必须；裸 gradlew 走 Java 8 会失败
Set-Location D:\AndroidStudioProjects\Arco
.\gradlew.bat --offline :app:assembleDebug             # 日常验证
adb -s <序列号> install -r <apk>                        # 覆盖安装，绝不卸载（卸载毁登录态）
.\gradlew.bat --offline :shared:desktopTest            # 主闸门
```

- **验收范式**（工程强约束）：实现→冻结→静态验收 ∥ 动态验收（双轨独立、非实现者执行）→汇总问题→统一修复→复验；**不采信子代理自述**，独立复算（逐行审 diff、重跑检查命令、复算数字）；真机证据必须落盘可复核；数据类结论**对库核验**（拉 `arco.db`+`-wal` 反查，不看眼缘）；负例真机不可达 → Room 单测钉死并如实记"未覆盖"。
- **入库自检**：`git diff --cached --name-only | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"` 输出必须为空。

### 7.2 发版与分发（顺序不能反）

- **版本号规则**：`versionName` 只在正式发布递增（bug 修正位/功能次位/不兼容主位）；`versionCode` **每次构建递增、永不回退**，与 versionName 无算术关系；客户端更新判定**先比 versionName**。
- **构建**：Android 必须 PowerShell（签名口令在用户级环境变量）`--offline :app:assembleRelease`；桌面 `--offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix`。签名验收**只认 apksigner v2**（`--verify-v2` PASS；`--verify-v1 false` 是 AGP8 预期，旧判据"META-INF/CERT.RSA 存在"已作废）。
- **发布九步**（`docs\ARCO-版本与发布.md` §5）：
  1. 建 Release **草稿**先传资产（tag `v<versionName>`、target_commitish=运维线 commit、资产名与清单 URL 完全一致）；
  2. 验链 `curl -sIL` 200（Python urllib HEAD 会误报 404）；
  3. 改 `arco-update.json`（versionName/versionCode/force/body/links）；
  4. **ECDSA P-256 分离签名**并复验（🔴 只认 `arco-update-pub-K1.pem`；**绝不能用 `.agent_work\jwt_keys\es256_*`**——那是 Supabase JWT 密钥，误用曾致全体客户端检查更新失败）；
  5. GitHub Contents API 推清单与 .sig 到 `main`（**绝不推 master**）；
  6. **GET** `purge.jsdelivr.net` 强刷两文件（POST 会 MethodNotAllowed；响应须 `status: finished`）；
  7. 四镜像逐一验签 + 字节一致（jsDelivr 分辨缓存最长 12h，purge 完必须复验）；
  8. 旧版设备实测"检查更新→弹窗→打开链接"全链路；
  9. 回写版本登记表。
- **双线铁律（R1）**：本地 `master` = 源码线**永不推送**；远端 `Depolarization/Arco` 的 `main` = 运维线仅 12 个文件（清单+.sig+4 workflow+脚本+fixtures）。清单只走 Contents API `PUT /contents/{path}?branch=main`；Release tag 由 API 以 `target_commitish=运维线 commit` 创建，**不得建在 master**。workflow 文件更新 Contents API 必 404，需 workflow scope 的 PAT 从 `origin/main` 开分支推。
- **回滚**：清单回滚到上一版并重签（versionCode 不降、`force:false`+公告）；止血可把 links 指旧包；密钥泄露预案：K2 重签发布、K1 从下一版客户端移除（客户端内置双公钥，零窗口轮换）。

### 7.3 应用内更新与强制更新

- 清单结构：`{versionName, versionCode, force, body, links[8]}`（android/windows 各 4 条：高速 githubproxy.cc / ghfast.top / gh-proxy.com / 官方 github.com）。旧 `update.json` 停在 1.0.0 供老客户端读，**发布时不要动它**。
- 客户端流程：四镜像逐个取清单（同一镜像取 .json+.sig）→ **先验签后解析**（SHA256withECDSA 分离签名，内置公钥表逐个尝试）→ 验签失败 = 攻击信号**绝不降级**到未签名路径（显示"检查失败"，不误报"已是最新"）。
- **F5 双闸**（2026-10-31）：①下载 host 白名单 {github.com, objects.githubusercontent.com, codeload.github.com}，越界 links 逐条剔除（某平台一条不剩 ⇒ 降级纯文本不给可点按钮）——**发版新前提：每平台至少留一条白名单 host 直链**；②清单声称有新版时调 Release API 交叉佐证。
- `force:true` ⇒ 单按钮不可关闭弹窗（当前线上 1.0.4 即 force）。

### 7.4 云侧部署与运维（GitHub Actions 四件套，无构建 CI——构建全在本地）

| workflow | 频率 | 作用与要点 |
|---|---|---|
| keepalive | 每 3 天 | GET Supabase REST 根路径防**免费档 7 天无活跃自动暂停**；2xx/3xx/4xx=存活，仅 5xx/超时红叉；红叉只能 Dashboard 手动 Restore |
| capacity-report | 每日 05:00 UTC | RPC `arco_capacity_snapshot()`（全库 `pg_database_size` 口径——业务表 SUM 会差 20 倍）→ ≥60% WARN issue / ≥80% CRIT；同级 open issue 存在则跳过（幂等） |
| season-sync | 每 30 分钟 | 离线单测先行（红了不许写库）→ 抓官方公告解析赛程 → service_role RPC 幂等写 `arco_seasons`；早退判据 `now < whole_end-6h`；**B2 加固后是 arco_seasons 唯一写者** |
| heat-sample | 每日 | 免登录采样热度幂等落库；⚠️ PostgREST 对 void RPC 返回 **204 不是 200** |

- Secrets 纪律：`SUPABASE_URL`/`SUPABASE_ANON_KEY`/`SUPABASE_SERVICE_ROLE_KEY` 只进 GitHub Secrets/环境变量，绝不进代码/文档/APK/日志。
- Edge Function 部署见 §5；egress 无 API，仅周度人工抄数。

### 7.5 事故响应八步模式（从事故档案归纳）

1. 触发信号（监控红/用户反馈）→ 2. **只读静态排查先行**（本轮不改代码）→ 3. 证据链到可定位处（日志原文/代码行交叉/DB 反查）→ 4. 影响矩阵（逐版本、逐日期）→ 5. 修复建议**编号列清单等裁决**（含"不做会怎样"）→ 6. 最小修复 + **回归测试钉死事故场景** → 7. 优先零代码/既有通道解法（例：脏行走既有下行覆盖通道自愈）→ 8. 如实记账（失误专节、修复部署方式、抓不到的证据写明）。
- **教训型红线**：运维 SQL 含中文/非 ASCII 禁止 `curl -d` 直发（Git Bash 按 GBK 发出 ⇒ 落库双编码乱码；必须 UTF-8 文件 + `--data-binary @file` + 文本字段**字节级**回读核验）；密钥与制品配对验证（复验必须用客户端内置公钥）；"读仓库=读线上"不成立（先导生产快照再评估）。

### 7.6 真机纪律（adb）

```bash
# 开工前三连（root），缺一不可
su -c 'svc power stayon true'
su -c 'input keyevent KEYCODE_WAKEUP'
su -c 'settings put system screen_off_timeout 1800000'
# 每次交互前验屏幕（两条都要满足）
adb -s <序列号> shell "dumpsys power | grep mWakefulness="    # Awake
adb -s <序列号> shell "dumpsys display | grep mScreenState"   # ON
```

- 🔴 **判据升级**：看到 `NETWORK_FAILED`/「要扫码」/「页面空白」——**第一动作是查息屏**（MIUI/Doze 息屏断 WiFi，亮屏后 ping 是假阴性），不是查网络、不是查凭据。默认配置（stay_on=0、10 分钟息屏）决定了这是必然坑；Arco 同一坑复发两次（A6/A12）。
- `-s <序列号>` 显式指定设备（禁裸 adb——本机常年多设备且可能被其他 agent 使用）；MIUI `adb install` 被拒（INSTALL_FAILED_USER_RESTRICTED）⇒ push /data/local/tmp 后 `su -c pm install -r -d`；"相机被禁用"先查 `appops get <包> CAMERA`（`pm grant` 不清 appops）。

---

## 8. 红线与 agent 纪律（泛化自 Arco 档案，新项目直接继承）

### 8.1 授权总则（原文级，最重要）

> 用户给的是**任务级**授权，不是**能力级**授权。默认全为「否」，逐项翻成「是」必须有用户当轮的原话。
> 判定口诀：用户说「解决这个问题」= 允许我**调查并给方案**，不等于允许我编译、打包、动设备、改源码、提交。「解决」到什么程度由用户下一句话决定，不由我替他决定。

### 8.2 Arco 四条操作红线（新项目按精神沿用）

| 红线 | 内容 |
|---|---|
| R1 永不把代码送公网 | 闭源项目源码只在本地；远端只放运维文件；更新清单走 Contents API；**任何形式 push 源码都是事故** |
| R1b 冻结期开关 | 发布后冻结期内本地 commit 也禁；**沉默=冻结**；冻结期连"要不要 commit"都不许问（提议本身是把红线当选项） |
| R2 冻结期客户端修改只进待办 | 缺陷写编号待办清单（现状/影响/改法/验证/状态），不落源码 |
| R3 不擅自编译/打包/发版 | gradlew 任意 task 都算；"验证一下"先想只读验证（读代码/查日志/查库） |
| R4 真机授权+唤醒 | 读也算动设备；授权后仍要 -s 指定设备 + 先唤醒（§7.6） |

### 8.3 凭据与数据红线

- stoken/stokenCookie 永不出中枢、不上云；云端任何集合不出现凭据字段，上行前字段白名单校验。
- 凭据明文不进日志/异常/toString（`maskSecret` 长度化掩码；UID/accountId 明文经用户裁决）。
- 登出必须保留本地战绩（只删凭据）；「删除账号数据」独立入口 + 两次确认。
- 跨设备合并方向只有"补"，绝不用服务端结果覆盖本地（官方只删不加，覆盖=丢数据）。
- **米游社 uid（通行证 aid）≠ 游戏 game_uid**：两套命名空间无映射，传错拿到的是同号的另一个人。
- UI 不编造：追溯不到数据基线的数字不显示；禁"即将上线"占位；禁显示名次；禁用"历史最高"（改"有记录以来的最高"）。
- 绝不代用户执行游戏内写操作（如收藏/取消收藏）。
- 盐/密钥只从环境变量读，永不入库、永不打印；临时文件落统一 tmp 目录。

### 8.4 事故教训模式（可迁移精选）

| # | 模式 | 一句话 |
|---|---|---|
| M2 | 单点弱证据 | 单张截图不能证明会话失效；先查服务端状态码曲线 |
| M3 | 前置检查固化 | 写在文档里的"事后判据"拦不住人；环境前置检查必须变成**动手前的固定动作**（息屏/Doze 假阴性复发两次） |
| M4 | 写库双指纹 | 写库前两条独立指纹必须吻合；错写必须精确回滚 |
| M5 | 密钥配对 | 多套同用途密钥并存时先验配对再用；复验必须用"消费方视角"的公钥 |
| M6 | 完成的证据 | draft 通过 ≠ 代码落地；说"已完成"前重读产物 |
| M7 | 归因按执行顺序 | 触发器 → 约束 → 视图 → RLS；不能看到报错文本就近取因 |
| M8 | 显式作废 | 被推翻的结论必须显式作废并写清当时错误推理，不许悄悄改口径 |
| M10 | 仓库≠线上 | 部署物与源码漂移是数据口径断裂的常见源；重部署前先做序列兼容评估 |

---

## 9. 可复用资产索引（Arco 仓库 → 新项目）

> 基路径：`B = D:\AndroidStudioProjects\Arco\shared\src`；`JM = B\jvmSharedMain\kotlin\com\gimw\arco`；`AM = B\androidMain\kotlin\com\gimw\arco`。

### A. 米哈游线协议层（登录本线）

| 文件 | 作用 |
|---|---|
| `JM\data\auth\QrLoginSession.kt` | App 版扫码状态机 + 五字段 cookie 拼装 + Set-Cookie 合并 |
| `JM\data\auth\DsSigner.kt` | DS1/DS2 签名算法与 salt 常量 |
| `JM\data\auth\AuthHttp.kt` | 白名单+禁重定向+串行节流+限长+错误分类的唯一 HTTP 出口 |
| `JM\data\auth\AuthManager.kt` | stoken 唯一落盘入口、换票链、懒续期、四头同源访问器、L1/creator 派生 |
| `JM\data\auth\AuthModels.kt` | StoredCredential 模型（toString 掩码纪律） |
| `JM\data\auth\CredentialStore.kt`（+双 actual） | 双端加密落盘 + 三态读 + saveForRefresh 原子闸 |
| `AM\data\auth\DeviceIdProvider.android.kt`（+desktop actual） | device_id 生成/持久化 |

### B. 云 JWT 层

| 文件 | 作用 |
|---|---|
| `JM\data\cloud\ArcoAuthClient.kt` | 换 JWT 客户端 + ScanCredential 校验 |
| `JM\data\cloud\CloudAccess.kt` | JWT 内存缓存/提前换票 |
| `D:\AndroidStudioProjects\Arco\supabase\functions\arco-auth\index.ts`（+deno.json） | 云侧权威源码（可整函数搬走重部署） |

### C. 登录 SDK（broker）全套

| 文件 | 作用 |
|---|---|
| `JM\sdk\BrokerContract.kt` | 线协议契约：常量/Scope/错误三档/CredentialBundle 编解码/键白名单（零 android 依赖） |
| `JM\sdk\BrokerCore.kt` | 中枢判定核心：单点 acquire、身份默认拒、code/nonce 生命周期 |
| `JM\sdk\BrokerState.kt` | CodeVault（哈希作键，内存）+ GrantStore |
| `JM\sdk\ConsumerCore.kt` | 消费方状态机（transport/consent/cache 三抽象） |
| `JM\sdk\BrokerAdmin.kt` | 授权管理面（grant 列表/撤销） |
| `AM\sdk\ArcoBrokerProvider.kt` | exported ContentProvider + signature 权限静默通道 |
| `AM\sdk\BrokerKit.kt` | 中枢 Android 接线：AuthManager 注入 + 发放原语 + checkSignatures 二次校验 |
| `AM\sdk\ArcoLoginSdkTransport.kt` | 消费方传输层（ContentResolver 翻译 + resolveContentProvider 防抢注 + ActivityResult 契约） |
| `JM\sdk\ScanContentRouter.kt` / `QrLuminanceDecoder.kt` / `PreviewGeometry.kt` + `AM\sdk\QrCameraScanner.kt`/`QrImageDecoder.kt` | 扫码族：零信任路由/YUV 解码/Camera2 几何/相册降级 |
| `AM\ui\broker\{BrokerConsentActivity,BrokerConsentContent,ScanEntryActivity}.kt` | 授权页 + 扫码入口 |
| `D:\AndroidStudioProjects\Arco\app\src\main\AndroidManifest.xml` | 三节点接线模板（§4.1） |

### D. 独立符合性验证模板

`D:\AndroidStudioProjects\Arco\brokerprobe\src\main\java\com\gimw\arco\probe\{Protocol,MainActivity,TextureProbeActivity}.kt` + `B\jvmSharedTest\kotlin\com\gimw\arco\sdk\`（BrokerProtocolTest/BrokerCoreTest/ConsumerCoreTest 等 6 文件，60+ 项安全性质单测）。

### E. 必读文档（`D:\AndroidStudioProjects\Arco\docs\`）

1. `ARCO-登录SDK-可行性调研与设计报告-2026-10-31.md`（SDK 总设计，含外部机制调研与 Android/Windows 模式对比）
2. `ARCO-总报告-加固遗留项与登录SDK-2026-10-31.md`（SDK P1 实施 + 偏离 + 真机缺陷）
3. `ARCO-登录SDK-口径与UI修正-只读调研-2026-10-31b.md`（口径裁决：UID 明文化、授权 UI 定稿、scope 细节）
4. `ARCO-扫码授权-头脑风暴与可行性-2026-11-01.md` / `ARCO-扫码取景显示与扫码页UI-2026-11-01.md`（扫码两形态 + Camera2 几何坑）
5. `ARCO-部署说明-arco-auth-v6.md`（云侧部署与验收）
6. `ARCO-逆向评估与前后端加固方案-2026-10-31.md` + `ARCO-逆向加固-执行回执-2026-10-31.md`（云侧安全边界与加固）
7. `ARCO-发版与分发标准流程.md` + `ARCO-版本与发布.md`（发版 runbook 与版本事实权威）
8. `ARCO-接手必读-红线与事故档案.md`（红线原文 + 事故档案 A1–A12）
9. `ARCO-产品设计规格.md`（产品与数据语义权威）

---

## 10. 未决与需实测清单（新项目启动时先做）

1. **stoken 真实寿命**：无实测数据（观测 ≥5 天；`stokenExpireAt` 恒 0 是"不假装知道"）。SDK 化会把续期频率放大到多产品，先观测 genAuthKey 调用频率是否触发风控（设计已含"派生凭据缓存至 TTL 尾部"压频率，但需要数据）。
2. **未知错误码区间 -200000..-100000 实测收窄**：否则多产品共用会把"真凭据错误永远显示网络失败、永不引导重扫"的坑放大到全部产品。
3. **跨 app 携带同 device_id 直连官方网关**：理论同源安全（ugc_token 绑的就是这个 device_id），待真机验证。
4. **ugc_token 的 device_id 绑定强度**：公开渠道零文档，仓库实测结论是同 device_id 必须（-1000433）。
5. **uid_hash 口径冲突**（fromhex vs TextEncoder）：重部署 arco-auth 前必须裁决（§5 末）。
6. **米哈游条款口径**：多产品共用一份凭据是否触碰用户协议，发版前过一遍并留档声明。
7. **工程交接尾巴**（读 Arco docs 时留意时效）：版本登记表止于 1.0.2/44，1.0.3/1.0.4 登记断档；云侧 schema 无版本化 migration 目录；服务端钳位结果下行回写 `tier_scores` 已登记未实施。

---

## 11. 快速启动检查单（新项目建议顺序）

1. **定路线**（§2）：消费方接入 broker？还是复刻线协议自持凭据？还是"中枢=我的新项目"把 A/C 两组资产整体搬走？
2. **线协议层**：搬 §9.A 七文件 + AuthHttp 出口纪律；先跑通 扫码→五字段 stokenCookie→genAuthKey→ugc_token 全链（`-3501`/`-3505` 当正常终态处理）。
3. **凭据落盘**：平台加密（Keystore/DPAPI+熵）+ device_id 首次生成即持久化 + 三态读；stoken 绝不上云。
4. **自家云**（若需）：arco-auth 模式整函数搬走（§5）——错误分层按"谁能修"、上游预算 < 客户端 readTimeout、防重放缓存只收确定性拒绝。
5. **消费方接入**（若做）：照 brokerprobe 模式做独立符合性验证（不共代码接入，§4.7）；授权 Activity standard launchMode；checkSignatures 校验（§4.3）。
6. **建立工程纪律**：知识路由（START-HERE/DOC-INDEX/PITFALLS）+ 红线档案 + 事故档案；把 §8 红线抄进项目记忆。
7. **跑 §10 实测清单**，把数据回填进自己的文档。
8. **首版发版前**：§7.2 九步 + §7.3 双闸 + jsDelivr purge 完整演练一遍（顺序不能反）。
