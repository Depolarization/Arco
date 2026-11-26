# ARCO-登录SDK · 口径与UI修正 · 只读调研(v2 修订) · 2026-10-31b

> **状态**:只读,零代码改动。v1 六点答复已获裁决;本版 = ①补「自动播种」方案(替代"由你走 Management API"的模糊表述) ②按 D1-D5 裁决落实施清单 ③D6 重写。
> **裁决记录**:D1 彻底关单;D2 UI+日志都去;D3 本轮去;D4 按建议(「登录态授权」、不加说明行);D5 单选+对齐我的页账号卡;D6 留 P3(2026-10-31 追裁);D7 核查=已有自动化在跑,转激活清单;D8 撤销(生产 GRANT 已实证在位)。

---

## 1. 种子与**自动播种**(回应"是否每赛季都要手动")

### 1.1 种子是什么(不变)

`arco_seasons` 一行 = `{season_key("7.1"), 名称, prep/play/show 三段起止秒, whole_start/whole_end, ann_id}`。云端两处直接吃它:①`arco_submit_ladder_score` 校验 season_key 存在(缺行=上报被拒);②分数钳位统计「赛季内云端局数」只用 `whole_start/whole_end`——窗口错 ⇒ 局数恒 0 ⇒ 云端分**无声**钉死在继承起始分。

### 1.2 上报/更新的现行事实

客户端上报已彻底断开(B2 加固:写权收回 service_role,客户端 INSERT 被 `arco_seasons_client_skip` 触发器静默丢弃;`SeasonCapture`/`ManualSeasonSeed` 只写本地库)。唯一写入口 = `arco_admin_upsert_season`(service_role 专用 RPC,幂等 upsert,同 key 重跑即覆盖修正)。

### 1.3 自动播种:**已经存在,且在跑**(D7 核查结论,2026-10-31 实证)

**你的记忆正确,轮子不用重造。**`.github/workflows/season-sync.yml`(`arco-season-sync`,10-19 由另一会话的 agent 建好)+ `.github/scripts/season_sync.py`(618 行解析器,`SeasonHtmlParser.kt` 逐字移植)+ 325 行离线单测。GitHub API 实证:

| 项 | 实测 |
|---|---|
| workflow 状态 | `active`,在 main 分支(内容与本地 d80ee86 同 blob,经独立提交链 + 夹具修正提交推达) |
| 运行史 | **65 轮:64 success + 1 failure**;首轮 #1(10-19,红,形态判断为当时 secrets 未配);此后 64 连绿,最新 #65 于今日 09:21Z |
| 生产 GRANT | `pg_proc.proacl = {postgres=X, service_role=X}` ⇒ **service_role 的 EXECUTE 已在生产在位**(v2 前稿写"缺 GRANT"是只核了 `.sql` 文件未核生产,**更正**;D8 撤销) |
| Secrets | 64 连绿 ⇒ `SUPABASE_URL`/`SUPABASE_SERVICE_ROLE_KEY` 必然已配(缺 secrets 会在早退之前 exit 1,不可能连绿) |
| 30 分钟 cron | ✓(`*/30`),另有 workflow_dispatch 手动通道 |

**🔴 唯一的要害:64 连绿全是「早退绿灯」,写路径至今未实战。**脚本先查库内最晚 `whole_end`,`now < whole_end-6h` 即跳过(exit 0);7.1 `whole_end≈11-03 22:00Z` ⇒ 现在正处于跳过窗,且**即使过了 11-03,官方没发 7.2 公告也只会走「公告尚未更新」软失败**——两条路都测不到 RPC。10-19 回执如实记录的「RPC 参数名未与真实 PostgREST 对过账」**至今仍是活的**;好在失败形态是红灯(非静默),不会写歪。

**另一个设计弱点(记档)**:官方改版公告页(标题/赛程块标记)⇒ 解析软失败 ⇒ **绿灯静默停更**(SEASON-SYNC.md 边界 #4),只能人工察觉。可与 D9 的验证一并考虑要不要加「连续 N 天早退之外的软失败 ⇒ 红灯」。

### 1.4 激活清单(下轮执行,替代原 D7/D8)

| # | 项 | 说明 |
|---|---|---|
| **D9(新增,待批)** | **写路径主动验证:等值回写一发** | PostgREST 参数名映射只有真打 RPC 才能验。安全做法:先 SELECT 生产 7.1 现行 13 参数 → 原值 POST `/rest/v1/rpc/arco_admin_upsert_season`(service_role)→ 幂等 upsert 语义零变化(仅 captured_at/parsed_by 递增)。一发同时验证 URL/参数名/权限/幂等/解析输出五件。⚠️ 这是**写生产**(等值回写),需你批准;不做则只能赌 11-03 后的首个真实窗口,而那个窗口大概率因公告未发而继续空转 |
| 2 | workflow 注释陈旧 | 文件头注释还写着「客户端+Actions 双兜底」——B2 后客户端写路已断,现 workflow 是**唯一写者**;顺手改注释(不改逻辑) |
| 3 | 软失败红灯化(可选) | 「非早退期的软失败连续出现 ⇒ exit 1」可选加;不加则维持静默停更+人工察觉的现状 |

## 2. ## 2. 战绩传不上去:结论与 T32 处置

### 2.1 失败模式(v2 修订:裁决已落)

- **整体阻断**(GFW 对 Supabase 域的 DNS 污染/SNI 阻断/TLS 重置,你接触的三起):= 黑户。服务端状态与「用户主动关闭云端」**逐字节等价**——无行、无榜、无补报,按设计不报段位不进榜。你接触的三起中,VPN 解决者恢复正常上报;代查/悬而未决者即黑户口径。**处置与关闭云同步的用户完全一致,不做任何区分对待。**
- 服务端错误不可查(Management API 日志端点 404,免费 plan 无日志面);黑户唯一痕迹 = 行缺席,无法与「从未用云者」区分。
- **部分可达形态**(v1 §2.3 提出的「小 RPC 过、大上传败 ⇒ 榜上冻结分」):**按裁决记档、不观察、不处置、不加任何客户端或服务端机制**。本人行本就改用本地分(10-24 Task 1-C),自见一致;他人所见的冻结分属于该用户自身链路问题,与关闭云同步者「榜上无行」同族。T32 的观察期与按需巡检一并**彻底关单**。

### 2.2 T32 关单执行(下轮随实施批次落)

待办清单 T32 状态改为:**✅ 关单(2026-10-31 用户裁决)**。理由留档:整体阻断=设计等价态;部分可达形态记档不处置;服务端无日志可查,任何巡检都无法转化为行动。

## 3. Windows 冻结

确认保持。本轮与后续 SDK UI 修正全部只落 Android 面;`createBrokerAdmin()` 桌面返回 null 的冻结事实不变。

## 4. 分级权限对照(结论不变)

你的印象 = 原始报告 = 实现 = 真机实证,无相悖。要点复述:分级粒度是 **scope**(ugc=官方网关四元组 / cloud=自家云 JWT / profile=只读身份),同签名只自动获得「调用资格」,凭据本身首次必须人工同意、此后静默。「仅需 cookie 等低权凭据」对应 **creator scope**(见 §7-D6 重述)。

## 5. 去打码实施清单(D2 裁决:UI+日志都去)

**口径**:UID/accountId 非隐私,全链明文化;🔴 **token/cookieString/stoken 的长度化掩码(`maskSecret`)是「凭据明文不进日志」红线,绝不动**。下轮一次性执行:

### 5A. SDK 用户可见面

| # | 调用处 | 改法 |
|---|---|---|
| 1 | `BrokerKit.consentAccounts`(:98) | 回明文 uid(随 §6 数据源扩展一并重写) |
| 2 | `BrokerGrantsCard`(:65) | 明文 UID;scope 串删除(§6-5) |
| 3 | probe(Protocol.maskUid + MainActivity 三处) | 明文化;**「明文 uid 自检」逻辑移除**(协议面已改为明文,见 5C) |

### 5B. SDK 日志面

| # | 调用处 | 改法 |
|---|---|---|
| 4 | `BrokerCore`(:45 caller、:323 uidMaskedForLog) | 明文 |
| 5 | `CredentialBundle.toString`(:231/:234 的 uid、accountId) | 明文;token/deviceId 长度化**保留** |

### 5C. 协议面(D3 裁决:本轮去)

| # | 项 | 改法 |
|---|---|---|
| 6 | `SharedAccount` 线格式(`toWire`/`parseWire`) | 首字段由掩码改明文 uid;`BrokerCore.listAccounts` 去掩码 |
| 7 | 测试翻转 | `BrokerProtocolTest`(掩码断言→明文断言)、`BrokerCoreTest.listAccounts 只掩码`(改为明文+无 grant 行)、`ConsumerCoreTest` 相应处 |
| 8 | `BrokerKit` `ConsentAccount` | `masked` 字段删除(数据源重写见 §6-3) |

### 5D. 非 SDK 日志面(F4 三处 + 同口径延伸面)

| # | 调用处 | 改法 |
|---|---|---|
| 9 | `LadderViewModel`(:131,F4 点名项) | 明文 |
| 10 | `SyncOrchestrator`(:934 发布方 uid、:480 串号护栏) | 明文 |
| 11 | `CloudToken.toString`(`ArcoAuthClient.kt:90`) | uid 明文;jwt 长度化**保留** |
| 12 | 同口径延伸面(建议一并去,保持日志口径统一):`ArcoAuthClient.kt:54`(ScanCredential toString)、`AuthManager.kt:1250/:1274`、`AuthModels.kt:180-181/:263`(StoredCredential.toString 等) | uid/accountId 明文;cookieString/token 长度化保留 |
| 13 | 测试翻转 | `ArcoAuthClientTest` 的负向断言「toString 不得出现 261958214」移除/反转为「jwt 明文不得出现、uid 允许」 |

**注**:`StoredCredential.maskUid` 函数本体在 5A-5D 清空后若无剩余调用即删除;`AuthModels.kt:72` 的「toString 掩码保留」旧注释同步改写(该注释是上一轮的部分放开决定,被本轮裁决覆盖)。

## 6. 授权页与管理卡重设计(定稿执行清单)

| # | 改法 | 影响面 |
|---|---|---|
| 1 | 大标题 → **「登录态授权」** | strings 改 `broker_consent_title`(审批记录更新为已批) |
| 2 | 「选择要授权的账号」升级为**卡片标题**(SectionCard 形态),行内 16dp 对齐 | BrokerConsentActivity |
| 3 | 账号行**整卡复用我的页 AccountRow 布局**:头像 + 昵称/明文 UID 两行 + 右侧对钩(选中=授权目标);删「当前账号」角标与文案 | BrokerConsentActivity 重写;**`consentAccounts` 数据源扩展**:savedAccountKeys+loadCredentialState 之外接 `LocalRepository.listProfiles()` 补昵称/头像(与 AppGate.kt:222 同一读法,含 Unreadable 跳过规则);strings 删 `broker_consent_current` |
| 4 | **删「拒绝」按钮**;「同意授权」宽度撑满与卡片一致;拒绝 = 系统返回(现有行为:finish 无 result ⇒ 消费方收 CANCELED,零代码) | BrokerConsentActivity;`broker_consent_deny` 保留(无效请求页仍用) |
| 5 | **单选**(D5 裁决;与我的页账号卡语义一致——那也是单选);预选 = 当前账号(无角标) | 协议/ConsumerCore 零改动 |
| 6 | 管理卡:只留「应用名 + UID 行」(scope 串删);**空 ⇒ 整卡不渲染** | BrokerGrantsCard;MyScreen 挂卡条件加「grants 非空」(首拉后空 ⇒ 零高度);strings 删 `broker_grants_empty` |
| 7 | 授权页 scope 说明**保留**(请求时知情,用户裁决维持) | 无改动 |

## 7. 决策点(v2)

**已裁决(D1-D5,记录如上,随下轮实施执行)。**

**D6 重述(待裁)**——creator scope 现在开还是留 P3:

- **它是什么**:米游社网页接口用的 **cookie 对**(`cookie_token` + `account_id`)。主 App 自己现在就在用它(创作者中心 Cookie、bbs-api 头像链),由 stoken 派生,`creatorCallCredentialFor` 已有现成实现+缓存。
- **什么产品需要它**:系列里要**直调米游社/bbs-api 类接口**的工具——例如独立的头像下载工具、创作者数据查询。不需要打官方游戏网关(那是 ugc scope),也不需要我们自己的云(那是 cloud scope)。
- **两个选项的实际差别**:
  - **①留 P3(现状)**:协议里声明 creator、中枢如实拒发(`unsupported_scope`)。等真有产品要接的那一轮再实现。工作量极小(原语一段+文案一条+测试)。
  - **②本轮实现**:中枢真的能发 cookie 对了。但**目前没有任何消费方**,等于交付一条从未被真机验证过的发放路径(风险与收益不成比例;真机验证也得等有消费方)。
- **建议**:①留 P3——等第一个需要 cookie 对的产品立项时,半小时实现+当天真机验证,比现在开更稳。

**新增(§1.4)**:**D7** 自动化形态(建议 Actions 全自动);**D8** service_role GRANT 一行生产 DDL(建议批准,自动化的硬前置)。


---

## 8. 执行回执(2026-10-31 晚,裁决后同一批)

**D9 写路径验证(已批已执行)**:
- ⚠️ **等值回写曾引入事故,已修复(2026-11-01 补记)**:回写走 curl 内联中文,Windows Git Bash 按 GBK 发出请求体
  ⇒ `arco_seasons.name` 落库为 8 字符双编码乱码(1.0.1~当前全部在线包的天梯页头部显示乱码,用户 11-01 08:51 报告)。
  事故根因 = 回读核验只对了数字字段、漏了文本字段本身。**修复**:SQL 落 UTF-8 文件经 `--data-binary @file` 重写
  → 回读 `name=霄练赛季,len=4,bytes=12` ✓;全部受影响客户端(含 1.0.1,其云恢复含 seasons upsert)下次成功同步自愈。
  防复发红线写进《发版与分发标准流程》§5.9。原记录(数字字段部分仍成立):13 项数字值一致、captured_at 毫秒垃圾值修正为标准秒。
- PostgREST 参数映射:publishable key 打 RPC → **42501 permission denied** ⇒ 函数名+13 个 `p_*` 参数全部匹配(否则 PGRST202)+ 权限正确拒绝。10-19 回执的"参数名未对账"边界**关闭**。
- 结合 Actions 64 连绿(读路径+secrets 在位)+ 生产 ACL(service_role=X),11-03 窗口开启后的首次真实捕获无已知阻塞。

**去打码(5A-5D 全链)**:SDK UI/协议/日志 + 数据层(AuthManager/AuthModels/ArcoAuthClient/SyncOrchestrator/LadderViewModel)全部明文化;🔴 凭据红线零破口(token/cookie 家族 maskSecret/长度化逐行核验,静态审查 a 项 PASS);`maskUid` 生产消费方清零(仅剩 AuthState/LoginResult 死字段管线与测试注入器自持副本,记档待清)。

**UI 重设计**:授权页(短标题「登录态授权」/SectionCard 对齐/**复用我的页账号行**=AccountCardRow 抽出共享组件,头像+昵称+明文 UID+单选对钩/无当前角标/删拒绝钮(返回=拒绝)/同意钮撑满);管理卡(空⇒item 槽位级不渲染+明文 UID 无 scope 串);strings 删 2 键改 1 值;静态审查两个 P3(空卡槽位间距/过时措辞)当轮修完。

**闸门**:desktopTest **710/0/0** + app **52/0/0**(含翻转后的断言);静态审查总判「可出包,无阻断」;三目标离线编译过。

**交付与真机(code 46)**:
- `Arco-1.0.3.APK`(versionCode **46**,SHA `19C70467…20FCD`)+ `Arco-Probe-1.0.3.APK`(SHA `46761D6B…3FCE`)→ 桌面 Arco-Windows,SHA256.txt/mapping 已更新;旧 45 包改名留档。
- 真机 `2162f16c` 覆盖安装 46,冒烟:新授权页逐元素截图核验(标题/对齐/明文 UID+昵称+头像/单选对钩/无拒绝钮/**撑满同意钮**——uiautomator bounds 报触点目标,截图为准)→ 同意 → 48 位 code → 兑换 → ugc 四元组+cloud JWT(此后 cloud 票 uid 为裸 uid,前缀修正生效)→ 我的页管理卡(明文 UID、无 scope)→ 卡内撤销 → 整卡消失(空态不渲染活体验证)→ **登录态全程零丢失**(终验:账号管理页双账号明文 UID 在列)。真机临时文件已清理。

**遗留(记档)**:workflow 注释修正已改本地未 push(push 需走发版流程授权);软失败红灯化(§1.4-3)可选未做;AuthState/LoginResult `uidMasked` 死字段管线择机清理;probe 与 D9 的 GitHub Actions 无耦合。


---

## 9. 追加事故回执(2026-11-01)

### 9.1 天梯页赛季名乱码(用户 11-01 08:51 报告)

**根因 = §8 的 D9 等值回写**:`curl -d` 内联中文被 Windows Git Bash 按 GBK 发出 ⇒ `arco_seasons.name`
落库为 8 字符双编码乱码。1.0.1 等所有包的二进制**无罪**(其 seasons 云恢复与现行同构,忠实显示了坏数据)。
已按 §5.9 红线用 UTF-8 文件通道重写修复(回读 `name=霄练赛季, len=4, bytes=12`);全部客户端下次成功同步自愈。

### 9.2 arco_friend_level_reports 空表(用户 11-01 报告)

**法医链**(服务端取证,零猜测):
- `pg_stat_user_tables` 账本:`n_tup_ins=44 / n_tup_del=40 / n_tup_upd=18` ⇒ **上报链一直在正常工作**
  (10-28 277 报、10-29 双端报 18×2、10-29 22:56 Windows 覆盖刷新 18 次 update、之后 5 增 39 删)。
- 表空 = **差分删除清光**:`friend_rate` 每关好友列表按时段波动(2026-10-31 用户预言应验),列表变短/变空时,
  差分把"消失"好友如实删光(code 41 的护栏只拦"缺容器",没拦"容器在但零条目/整表消失")。
- 服务端整链实证:铸真 JWT → 打两个 RPC → 行落库/delta 增删精确(d9diag 诊断行,验后即清)。

**修复(护栏,code 47)**:`domain/sync/FriendReportGuard`——①官方列表空 ⇒ no-op(不提交/不推进节流);
②整表消失且零新增 ⇒ 可疑 no-op(保留云端拓扑行);个别好友正常增删不受影响。新增 5 项单测,
desktopTest **715/0/0** + app **52/0/0**。code 47 双包已交付并覆盖安装真机。

**数据回填**:用用户本人凭据经官方接口取当前真实 19 人列表,走同一 RPC 覆盖式回填(与客户端行为等价),
验后清掉诊断行 ⇒ 表现含 19 行真实数据。

**遗留**:「差分删除」的产品语义(官方列表波动是否应删拓扑边)待用户裁决——备选:改为只增不删
(拓扑按 last_seen 判新鲜度,边为历史事实)。

### 9.3 真机复测与后端校验(2026-11-01 10:00,用户指令)

- **切号触发实测**:261 节流中(至 11-01 21:07)⇒ 用 277 触发(其节流 10-29 22:28 已过期)。
  我的页切号 → 自动同步 → **`friend reports reconciled: uids=1 added=0 removed=0 bootstrap=false`**——
  277 在梦工关的好友列表=1 人(探针实证即主账号 261),与快照一致 ⇒ 走 `!hasDelta` no-op,
  护栏正常放行、节流推进。**护栏 + 上报链在真机上行为与单测一致。**
- **后端校验**:u261=19 行(last_seen 09:51,回填);**u277=0 行**——早前清空事件误删了 277 的行、
  而 277 的本地快照仍记着它(「快照说谎」缺口:外源清空不经客户端,快照永不自愈)。
- **修复**:经 277 自己的凭据(Windows 凭据容器,DPAPI)派生 JWT,按其真实好友列表
  bootstrap 回填(friend_rate 实测 `[261958214]`,与客户端日志逐字吻合)⇒ 后端现为
  **u261=19 行 + u277=1 行,双侧一致**;手机已切回 261。
- **新缺口(已裁决 2026-11-01:接受)**:「快照说谎」——外源删除会让客户端快照与云端永久分叉且 no-op 化。
  用户裁决接受(护栏已挡客户端侧成因;外源删除只剩运维 SQL 一种来源,概率与影响均可忽略)。


---

## 10. 可行性调研:已授权应用被卸载的显示 + 授权卡显示应用名(2026-11-01)

### 10.1 消费方被卸载时,「我的」页授权卡会怎样(现状先行)

授权行存在**中枢本地**(arco_broker_grants),消费方卸载**不会**通知中枢 ⇒ 行**无限期保留**:
卡片照常显示该行(应用名/UID/撤销钮)。后果三段:①行休眠(无人行使,无风险);②**同签名重装 ⇒ 授权静默复效**
(微信/QQ 开放平台同型:授权跟着「账号×应用身份」走,不跟安装态;重装免重新同意);③用户可手动撤销。
待授权请求(pending/code)5 分钟自然过期,卸载不留尾。**现状 = 行业惯例,无事故形状。**

**缺的只是「已卸载」的可见性**:用户看到一行应用却不确定它还在不在。检测可行性(关键前提已实证):
- `checkSignatures(本包, 消费方包)`:**已装但不可见 ⇒ MATCH(真机实证,10-31 识别修复即靠它)**;
  **未安装 ⇒ SIGNATURE_UNKNOWN_PACKAGE**(系统语义:包不存在)。⇒ **一行代码即可可靠区分「已卸载」与「在装」,
  不需要 QUERY_ALL_PACKAGES、也不需要消费方契约声明。**(常量映射在实现时按目标 API 校准。)

### 10.2 授权卡显示应用名(替代包名)的可行性

**完全可行,且应该以「授权时快照」为主**:
- 授权页**已经在解析**应用名(`loadLabel`,冒烟实证显示「Arco Probe」)——目前用完即弃。
  改为**落库**:`Grant` 增加 `labelSnapshot` 字段(持久化编解码加第 7 段,旧 6 段行向后兼容解码为无快照)。
- 卡片显示链:**labelSnapshot → 实时 loadLabel(在装且可见时)→ 包名兜底**。
  实时层受包可见性限制(中枢看不见任意包),所以快照是主来源、实时只是锦上添花;
  现存旧行(probe 授权)无快照且实时不可见 ⇒ 继续显示包名,**撤销+重新授权一次即升级为应用名**。
- `SECURITY` 不受影响:labelSnapshot 是中枢自己在授权页解析的(不信任消费方自报),泄了也无害。

### 10.3 实施面(若批准)

| 文件 | 改动 |
|---|---|
| `BrokerState.Grant` + 持久化编解码 | +`labelSnapshot: String?`(第 7 段,向后兼容) |
| `BrokerConsentActivity` | 落 grant 时带上已解析的 appLabel |
| `BrokerGrantsCard` | 显示链切换;行尾「已卸载」标注(checkSignatures=UNKNOWN_PACKAGE ⇒ 显示,一行判断) |
| strings | +1 条:`broker_grant_uninstalled`(「已卸载」,走审批) |
| 测试 | 持久化含 label 往返;旧格式兼容;显示链回退顺序 |

不动的:线协议(纯中枢本地字段)、AndroidManifest、云侧、桌面(管理卡桌面本就 null)。

### 10.4 决策点

| # | 决策 | 选项 | 建议 |
|---|---|---|---|
| **D10** | 卸载后授权行策略 | ①保留+「已卸载」标注(重装同签名静默复效;行业惯例;检测一行代码) ②卸载即自动撤销(重装需重新同意;且「未装」与「装但不可见」在无契约时不可分辨,需引入消费方契约声明才可靠) | ① |
| **D11** | 显示名方案 | ①授权时快照入库+兜底链(建议) ②纯实时解析(不可靠) | ① |

获批后一轮落码(含单测),随下个交付批次出包。


### 10.5 实施回执(2026-11-01,D10/D11 裁决后)

**裁决**:D10 = ①(保留+不加已卸载标注——标注方案随裁决一并搁置);D11 = ①(快照入库)。

| 项 | 落点 |
|---|---|
| `Grant.labelSnapshot: String?` | `BrokerContract.kt`(纯中枢本地字段,不进线协议;null=旧格式行) |
| `grant()` 合并语义 | 授权页每次同意刷新快照(空值不覆盖旧值);scope 合并语义不变 |
| 编解码 | **抽出 `GrantRowCodec`(jvmSharedMain, internal)**:7 段新格式/6 段旧格式向后兼容、label 控制符消毒(0x1F/LF/CR→空格)、段数不符 fail-closed。Android 持久化委托之——消毒与兼容性自此可 JVM 单测 |
| 授权页 | 落 grant 时带上已解析的 appLabel(复用副标题同一解析值) |
| 卡片显示链 | `labelSnapshot ?: callerPackage`(旧 probe 行回退包名,撤销+重授权一次即升级) |

**闸门**:desktopTest **721/0/0**(+6 codec 单测:往返/旧格式兼容/消毒/段数 fail-closed/非法字段)+ app **52/0/0**;code 48 双包交付(主包 SHA `DEDD624B…8AE67`),真机覆盖安装:登录态自愈后核验——授权卡旧行按设计回退包名显示 ✓、无 FATAL。
**工程坑(记档)**:python heredoc 的 ``/`
` 转义会落成真实控制字节进 Kotlin 源码(编译错)——含转义的源码修补一律走 Edit 工具或 base64 通道;`pg_stat_statements.track=top` 不记录 plpgsql 内部语句(取证时别找)。
