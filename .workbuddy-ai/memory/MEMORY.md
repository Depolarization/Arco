# Arco · 项目长期记忆（curated）

> 工程：`D:\AndroidStudioProjects\Arco` —— 千星奇域关卡「元素战争：猛弓」端外数据平台（Android）。
> 权威文档：**`ARCO-产品设计规格.md`**（当前 **v1.8**，施工前唯一权威）。
> 本文件只放**跨会话长期有效**的约定与纪律；过程细节见 `2026-10-07.md` 等日流水。

## 一、权威层级（动设计前必查）

```
用户最新指令  >  ARCO-产品设计规格.md（本工程唯一权威）
              >  .document/（千星奇域的既有调研材料，可采信但要核实际）
              >  GIGI / GIMW 等外部标杆（**只借"同一问题的成熟解法"，不得覆盖本工程既有决策**）
```

🔴 **外部标杆纪律**：引用 GIGI/GIMW 前必须先问「本工程对此是否已有决策」。有决策则不得用标杆覆盖。
🔴 **代码可移植 ≠ 设计可移植**：GIMW 的**代码**（鉴权/网关/protobuf/Room/SyncWorker）高度可复用；
GIMW 的**产品设计**与本工程无关（另一个项目）。

## 二、硬约束（用户明确交代）

- **只做猛弓一个关卡**（`level_id = 7027512957`）。
- **不做渠道服**；登录不判服务器，默认官服 `cn_gf01`。
- **不做 i18n**，只面向国服官服国内玩家。
- **不做系统通知**（只做应用内状态条）。
- 云侧用**腾讯云 CloudBase Android SDK**（环境 `mw-mb1-d0g66zqrs01c46114`），**不是** WorkBuddy 内置云服务。
- **数据库不存登录凭据**，但**存玩家全量游玩历史**；**跨设备自动同步一份到本地**。
- 云账号 = `u<gameUid>` + **由 gameUid 派生**的密码（用户感知不到；小圈子，不做强隔离）。
- **头像必须用千星头像**，**禁止用米哈游/大世界头像**。
- **包名 `com.gimw.arco`**（用户指定；`namespace` 与 `applicationId` 同值）。⚠️ 装机后不可改。
- **签名照 GIGI 方案、由 agent 管理**：口令只从环境变量（`ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD` / `ARCO_KEY_ALIAS`）读，
  **无任何回退**；keystore `arco_release.keystore`（PCK12，alias `arco_key`）**不入 git、必须另存备份**；
  🔴 **M0 通过后立刻生成**（先用 debug 签名装机后换 release 会逼用户卸载重装、本地战绩全丢）。流程见规格 §12.6。
  构建需 **JDK 21**（`C:/Users/oscur/.jdks/ms-21.0.12.1`）。
- 关于页反馈：**B 站主页** `https://space.bilibili.com/560719483`，`ACTION_VIEW` 走系统浏览器（禁 WebView）。
- 🔴 **正式版必须开 R8 混淆 + 资源裁剪**（2026-10-11 用户裁决：小圈子 200–300 人 + 云端隐私数据）。
  ⇒ **作废**规格旧结论「不设防逆向」（§3.1）与「Arco v1 不开混淆」（§12.6.4）。
  实测 **17.7 MB → 4.28 MB**。keep 规则见 `app/proguard-rules.pro`，逐条理由见规格 §12.6.4.1。
  🔴 **但混淆 ≠ 保密**：R8 **不改字符串常量** ⇒ `ARCO_CLOUD_SALT`（64 字符）**明文存在于 release dex**，
  连同云环境 ID / 网关域名 / 表名 ⇒ 「提取盐 + 复现派生算法 ⇒ 冒充任意用户」**防不住**。
  用户要的「防外传导致数据库被攻击」**单靠混淆达不到**；加固三档见规格 §12.6.4.4（A 接受 / B 服务端保管盐 / **C 换 RLS 鉴权=根治**）。

## 三、两条取证纪律（血的教训）

1. 🔴 **机制级结论必须先读权威文档**，不得从邻近代码/局部现象推断（`grep` 到的是实现片段，机制写在文档里）。
2. 🔴 **否定性结论的举证责任远高于肯定性结论** —— 说「不是 X」必须**排除所有候选假设**；
   只排除一个候选就写「不是 X」是**越级**，会**主动误导**后续接手者。
   ⇒ **没有 ground truth 时写「未定」，不要写「已证伪」。**
   （实例：v1.4 用"分布检验"推出「`f1` 不是性别枚举」，v1.5 被 GT 推翻 —— 见规格 §2.7.2）

## 四、已验证的关键事实（可直接用）

- **数据能力**：E1 `levels/game_records`（**必须 `f2=2`**，仅最近 ~30 天逐局）·
  E2 `levels/play_time`（累计秒，全历史）· E3 `levels/collection/list`（累计局数，**仅收藏关卡**）·
  E6 `creator/home_info`（**uid → 千星昵称 + 头像**）。
- **留存窗口 ≈ 30 天**，无任何翻页可突破 ⇒ **每次打开必须同步落库**（只追加、按 `(gameUid, levelId, playAt)` 去重）。
- **结果四态**：记录级 `f2 = 1` 胜 / `2` 负 / `3` 未完成 / **缺省 = 完成**（经用户游戏内截图 8/8 核对）。
- **猛弓 kv 键名**：`击杀` / `阵亡` / `助攻`（取 kv 的 `f2`；`f3` 恒为 `"3"`，**不是总值**，不参与计算）。
- **头像**：`creator/home_info` 的 `f4.f4` = `{f1, f4, f5, f6}`；
  **显示优先级：`f4`/`f5`（自定义图）> `f1`**；三档全定案：
  `f1 = 900001` 男头图 / `900002` 女头图 / `900003` **官方默认占位图**（头像被官方清除后重置；与未解锁千星奇域同图）。
  三张图同域同批（`fastcdn.mihoyo.com/static-resource-v2/2025/10/11/`），**必须内置进 App**（接口不下发）；
  与自定义头像 CDN `cngf01-picture-download.yuanshen.com` **不同域**。
  `creator/home_info` 给的是**千星昵称**；米游社昵称是另一套，**不可混用**。
- **鉴权**：App 版扫码 → `stoken`（寿命 ≥5 天）→ `binding/api/genAuthKey` → `ugc_token`（48 字符，与 `device_id` 强绑定）。**纯服务端，不需要开游戏**。
- 🔴 **ID 命名空间（务必分清，已实测定论）**：
  `creator/home_info` 吃 **game_uid**（原神/千星 UID）；米游社 `bbs-api…/user/wapi/getUserFullInfo?uid=` 吃 **米游社社区 uid（= 米哈游通行证 aid）**。
  **两套体系无映射**，拿 game_uid 去查米游社会查到**同号的另一个人**。
  ⇒ 千星昵称/头像**只能**用 `creator/home_info`；米游社的任何 avatar 字段都**禁止**混用。

## 五、可复用资产

- **GIMW 代码** `D:\AndroidStudioProjects\GIMW`：鉴权链 / `DsSigner` / `GatewayClient` / ProtoCodec / Room / SyncWorker。
- **GIGI** `D:\AndroidStudioProjects\GIGI`：导航骨架 / 主题（**禁动态取色**，语义色只作前景）/ 扫码登录墙 / 多用户管理 / 关于页。
- **取证脚本** `D:\AndroidStudioProjects\Arco\.agent_work\kv_capture\`：
  `login.py`（只登录并落 `session.json`，免反复扫码）· `capture.py`（PB 编解码 + 网关调用）·
  `probe_avatar*.py`（头像取证 1–10 轮）。
- **证据** `.document/evidence/kv_capture/`（82 个文件，`README.md` 为索引）。

## 六、工程卫生

- **git 基线 = `1d0f480`**（2026-10-07 建仓；208 文件）。**每个任务区块完成即 commit 一次**（前缀 `M<里程碑>:`）——
  `git log` 是进度看板的最终 ground truth（`.task/START-HERE.md` §3 看板若与它冲突，**以 git 为准**）。
- 🔴 **每次 commit 前跑入库自检**：
  `git diff --cached --name-only | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"` ⇒ **必须输出空**。
- `session.json`（含 stoken）与 `device_id.txt` 已在 `.gitignore`，**不得提交、不得进云**；
  `arco_release.keystore`（含 `*.jks`/`*.keystore`）同样**永不入库**、必须另存备份。
- `.gitignore` 对 `.agent_work/` 是**选择性**规则：**脚本 `*.py` 与结论文档 `*.md` 入库**（可复用资产），
  产物 `out/`、日志 `*.log`、凭据不入库 —— 不要整目录忽略。
- **测试真机**：`Redmi K30 5G`，adb 序列号 **`2162f16c`**（Android 10 / API 29 / arm64-v8a，2026-10-07 核实已连接）。
- 规格每轮变更都在开头「版本变更」留痕；**被推翻的结论必须显式作废并留档**（含当时的错误推理）。

### 六·补 · 混淆/打包三条铁律（2026-10-11 起）

1. 🔴 **混淆是否生效，只能查产物**：① `mapping.txt` 里目标类是否真改成短名；② dex 里原类名字串是否真消失。
   **"配置写了 / 任务执行了 / 构建成功"三个都不是判据**。
2. 🔴 **AGP 8.4+ 不混淆 debuggable 变体**：`debuggable=true` + `isMinifyEnabled=true` ⇒ AGP **静默禁用**混淆（只给警告），
   **显式挂 proguardFiles 也无效**。要在 debug 变体上验混淆，必须**同时** `isDebuggable = false`（仅冒烟，验完回滚）。
   （本工程因此发生过一次**无效验收**：在未混淆的 debug 包上"冒烟通过"。）
3. 🔴 **每次发版必须归档 `mapping.txt`** 到 `.agent_work/mapping/`（含全部原类名 ⇒ **永不入库**，`.gitignore` 已排除），
   否则线上崩溃堆栈**无法反解**；并做**混淆包真机全链路冒烟**（启动/登录态/四页/同步落库/Worker）。

**本机取证坑**：**没有 `strings` 命令**（`strings|grep -c` 会静默返回 0 = 假阴性）⇒ 查 dex 字符串一律用
Python 读字节 + `bytes.count()`；Windows 原生 Python 不认 MSYS `/tmp` ⇒ 用 `cygpath -w` 转路径。

## 七、交付给下游 agent 的规矩（v1.7 起）

- 规格 §10.0 定义**三态**：✅已裁决 / 🟡**默认生效**（未否决即按建议实现，**不要等确认**）/ 🔴待用户输入。
  🔴 **禁止再写「未裁决不得开工」这类会全面停工的规则。**
- **§12 施工准备**是执行者第一站：真实版本表（已核对 gradle，勿自选）+ 源码移植映射表（绝对路径）+ 常量清单。
- **会赔上核心价值的缺口必须显式写死**，例如：**登出只删凭据、必须保留本地战绩**（§8.4.0）。
- 交付前必做**验收基准表**（用证据 `.bin` 重算的精确数字），让下游能写成纯函数单测（§8.3）。
- 🔴 **不确定的外部依赖不写进规格**（如 CloudBase SDK 坐标）⇒ 写「以官方文档为准 + 必须现场验证的 N 件事」。

## 八、云侧安全加固（T13 起，2026-10-11）

**权威文档链**（动云侧任何东西前必读）：
`ARCO-云侧安全加固方案.md`（v1.1，方案/威胁模型/分期）→ **`ARCO-云侧P0加固-执行清单.md`**（P0 手工执行说明）
→ `.agent_work/p0-hardening.sql`（可执行 SQL，幂等·可回滚·自带正负向测试）。

**两个目标**：G1 别让人翻别人的战绩（= T1 越权）／ G2 别让数据库被打挂（= T2 资源耗尽）。
🔴 **P0 只治 T2，不治 T1** —— 盐（`ARCO_CLOUD_SALT`）仍在 release dex 明文可搜；**T1 只能靠 P1**（云函数验证米哈游身份 + 签发 ticket + 删盐）。

**P0 = 纯 SQL 三档闸**（不依赖云函数，可立刻做）：
单次批量 ≤ 500 · 每用户行数 ≤ 50000 · 全表硬闸 5,000,000 · `raw_kv` ≤ 4096 B · `cloud_uid` 复合索引。
🔴 **故意不加「每分钟速率限流」** —— 用户明确要求「**正常使用绝不能触发限流**」；总量由配额 + 全表硬闸兜住。
阈值一律按**实测数据 × 大余量**定（实测：198 行 / raw_kv max 93B / 单批 1–5 行 / 35 条 level_stats）。

🔴 **写 PG 触发器守卫的三条铁律**：
1. **函数必须 `SECURITY DEFINER`** —— 否则函数里的 `count(*)` 受调用者 RLS 限制，只看得到自己那几行，**全表闸形同虚设**。
   且要求函数属主 = 表属主（或 `BYPASSRLS`）、表未 `FORCE ROW LEVEL SECURITY`（落地前查 `relowner`/`relforcerowsecurity`）。
2. **空批必须放行**（`IF v_incoming = 0 THEN RETURN NULL`）—— PostgREST 的 `resolution=ignore-duplicates` 全落空时转换表为空。
3. **`cloud_uid` 必须建索引** —— RLS 每条 SELECT/INSERT 都落在 `WHERE cloud_uid = ?` 上，没索引既慢又是 T2a 放大器。

🔴 **SQL 类交付必须在真 PG 上跑过再交**。本机无 `psql`/`docker`；用 PyPI **`embedded-postgres`**（PG 18.6）+ `psycopg[binary]`，
脚本 `.agent_work/cloud_probe/validate_p0_sql_locally.py`（含 `SET ROLE authenticated` + `request.jwt.claims` 模拟真路径，可复算）。

**已验证的云侧事实（可直接用）**：
- 本环境**自定义登录已启用**（`provider_id:"custom"` 会校验 ticket，报「无效的自定义登录token」；不存在的 provider 报 `provider X not found`）。
- 旧账号 `u261958214` 的 `sub = 2108002008697171969`，且 **JWT 载荷 `sub == user_id`** ⇒ **`sub` 就是 CloudBase 内部 uid**。
- 自定义登录 ticket 载荷 = `{env, iat, exp, uid:<customUserId>, refresh, expire}`，形如 `<private_key_id>/@@/<JWT>` ⇒ **票据把 customUserId 断言成 `uid`**。
- 🔴 **旧「用户名 + 密码」登录目前仍是活的** ⇒ **P1 必须去控制台关掉该登录方式**，否则 T1 未关。
- 🔴 `arco_matches` **没有 DELETE 策略** ⇒ 客户端删不掉自己的云端行；控制台测试的哨兵行只能靠控制台 SQL 清理。

**平台侧原生能力（2026-10-11 核实，方案 §5.3）**：
- 🔴 **CloudBase 原生限流只覆盖「云函数 / 云托管」**；`/v1/rdb/rest`（PostgREST）与 `/auth/v1/*` **无任何原生限流**
  ⇒ **P0 的 SQL 闸是 T2a 的唯一防线**（不可省）。
- 🔴 **静态托管的「IP 访问控制」对本工程无效**（未启用静态托管；且 IP 白名单对移动端不可行、IP 限频与「不误伤正常使用」互斥）。
- **安全域名 / 防盗链**只约束浏览器 `Origin`/`Referer` ⇒ **原生 App 不受约束**（反证：无 Origin 的 `urllib` 直连 `/auth/v1/signin` 得 HTTP 200）。
- **环境 API Key = 管理员级 + `BYPASSRLS`**，官方明令**禁入客户端**（泄漏 = 全库暴露）。
- 🔴 **`arco-auth` 的调用方尚未登录 CloudBase ⇒ 天然无 UserID** ⇒ 客户端维度限频只能按 ClientIP（官方自承会误伤共享 IP）
  ⇒ **主闸必须放在函数内**按 `gameUid` 计数；平台侧只配资源维度兜底。
- CloudBase PG 的 `ExecutePGSql` 执行 DDL **可能返回 `InternalError`** ⇒ 用
  `DO $w$ BEGIN EXECUTE $s$ … $s$; END $w$;` 包装（两个不同 dollar tag ⇒ 内层零转义）。

**成本与容量（2026-10-11 核实，详见 `ARCO-云侧成本与容量评估.md`）**：
- 🔴 **PostgreSQL 不按请求计费**：共享实例按 **CPU 活跃时长** —— 每 **5 分钟**一块、按 **0.5 核**统计，
  该窗口内**只要有**任何数据库访问即整块计费 ⇒ **1 个活跃块 = 14.25 点**（342 点/(核·小时)）。
  **同一窗口内 1 次请求与 1000 次请求同价**；空闲不计费。
- ⇒ **成本 = 「一天里有多少个 5 分钟窗口有活动」= 用户活跃时段铺多宽**；
  **与人数、请求次数、数据量均无关**（数据量增长不推高 CPU 成本）。
- 覆盖能力：免费 3,000 点 ≈ **35 分钟/天** · 个人版 40,000 ≈ **7.8 小时/天** ·
  标准版 330,000 ⇒ **24/7 覆盖 + 2.68× 余量**。150–200 人铺满 16h/天 ≈ **7.4–8.1 万点/月**（最坏饱和 12.3 万）。
- ✅ **结论已定（2026-10-11 用户取控制台账单定论）**：周期内 **95.06 点**中
  **PG-CU 957 核秒 = 90.9 点（95.6%）** · 容量 918 MB·时 = 0.45 点（0.5%）· 云开发 API 318 次 = 3.18 点（3.3%）
  ⇒ **假设 A（CPU 主导）成立、假设 B（存储主导）被证伪**。
  ⚠️ 一处**诚实标注的未解释项**：91 点 ÷ 14.25 = 6.4 个被计费窗口，而真机数到 35 个含同步窗口；
  **单位成本自洽但「哪些窗口被计费」未解释**（v1.1 §4.2 标「不作结论」）。**不影响结论**（两种外推都得出「免费不够」）。
- 🔴 **免费 3,000 点绝对不够**（重度单人 3.5 天烧掉 91 点 CPU）；**且免费环境不可用**。
- 🔴 **免费环境三条硬阻断**（与用量无关）：① 额度耗尽**直接停服**；② **不能开超限按量、不能加购资源包**；
  ③ **云函数超时 3s / 内存 256M 且不可修改** ⇒ 免费档下 **P1 的 `arco-auth` 上游超时必须 ≤3s**。
  续期需手动（单次 6 个月，到期前 1 个月内，**不支持自动续费**）。
- ⚠️ **（若愿付费的最优解）**升「个人版 19.9 元/月」+ 开启超限按量 —— 200 人预估 **60–105 元/月 < 标准版 199 元**。
  🔴 **已被 2026-10-11 用户裁决取代**（用户明确「不打算花钱」⇒ **换库**，见下）。

**换库选型（2026-10-11 用户裁决，详见 `ARCO-云侧换库选型评估.md`）**：
- 🔴 **换库硬约束（从既有文档推导，不是自选）**：本工程安全模型建在 **RLS + 语句级触发器（`REFERENCING NEW TABLE`）+ CHECK** 上，
  且**服务端代码 0 份**（App 直连 PostgREST）⇒ **C1 必须 PG · C2 必须有 PostgREST 式网关 · C3 必须接受外部签发 JWT · C4 必须有服务端执行点 · C5 免费额度覆盖 200 人**。
- ✅ **推荐 Supabase 免费版**：**API 请求无限**（消灭「活跃时长」痛点）· 500MB 存储 / 5GB 出网 / 50k MAU / Edge Functions 50 万次
  ⇒ 实测需求仅 **≈60MB / ≈200MB/月**（**余量 8–25×**）· **`p0-hardening.sql` 的 §1–§4/§6 基本原样可搬**（原生 PG + 同一个 PostgREST）
  · 支持导入 JWT 签名密钥（`sub` 语义不变）⇒ **客户端不再持有可离线复现凭据、`ARCO_CLOUD_SALT` 可整体删除**（安全性**提升**，正好是安全方案 §2 目标态）
  · 免费永久、无需信用卡、允许商用。
  - ⚠️ RLS 细节：Supabase 的 `auth.uid()` 返回 **uuid**，我们的 `sub` 是文本 `u<gameUid>` ⇒ **不能走 `auth.uid()`**，
    但**可继续用 `current_setting('request.jwt.claims',true)::json->>'sub'`**（需现场验证）。
- ❌ **排除 Turso / Cloudflare D1 / Atlas / Firestore 的理由是「无 RLS」（违反 C1）**，不是额度不够
  ⇒ 选了就要把鉴权搬进 Workers + 重写安全模型（Firestore 还**按读写次数**计费）。
- 🟡 **Neon** 次选（同为**时长计费**：100 CU-h/项目/月 ≈ 13.3 h/天，远好于 CloudBase 免费档；但缺原生 PostgREST）；
  **CloudBase 文档型新环境**退路（国内最快，但**无 RLS ⇒ 安全层重写**）。
- 🔴 **唯一硬伤 = 国内延迟**（第三方实测大陆 TTFB **393ms**，**非被墙**，是「慢但可用」）⇒ **必须先真机实测，不许先改客户端**。
- ⚠️ 其他：**7 天不活跃自动暂停**（配保活；恢复窗口 1 年，数据不丢）· **2026-10-30 起需显式 Postgres grants** · 数据出境 PIPL（**<10 万人豁免**）。
- 📌 **已建项目（2026-10-11）**：名 **`arco`** · 地区 **东北亚（东京）**（🔴 **创建后不可改**）·
  勾选「启用数据 API」+「自动显示新表」+「启用自动 RLS」（后两者**成对** ⇒ 忘写 policy 也只会**默认拒绝**，安全）。
  🔴 创建时生成的**数据库密码 = `postgres` 管理密码**（非客户端凭据）；客户端用 `publishable` key；`secret` key **绝不入客户端**。
- 📌 **project_ref = `auvlvmmvelfdovwbhlvv`**（`https://auvlvmmvelfdovwbhlvv.supabase.co`）。
  Supabase MCP 已写入 **`~/.workbuddy-ai/mcp.json`**（`streamableHttp`）⇒ **需在连接器页「自定义连接器」入口点「信任」才生效**；
  认证可选 OAuth 或**受限 PAT + Bearer header**（推荐）。
  官方 agent-skills（**`supabase`** + **`supabase-postgres-best-practices`**，已审计 P2 安全）已装到 `~/.workbuddy-ai/skills/`。

