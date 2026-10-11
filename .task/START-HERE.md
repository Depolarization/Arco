# Arco · START-HERE（🔴 开工必读 · 每次新会话 / 每次上下文压缩后的第一件事）

> 本文件是**长任务的唯一接续入口**。它不是摘要，是**权威入口**。
> 🔴 **任何新会话、任何上下文压缩后接手，第一动作 = 读本文件；第二动作 = 更新「进度看板」再动手。**
> 进度看板与实际不一致时 → **以 `git log` / `git status` / 产物文件的实际状态为准**，并**立即修正本文件**。

> 相关文件：`ARCO-执行提示词.md`（委派说明书，由用户粘贴给主代理）·
> `ARCO-产品设计规格.md`（唯一权威规格）· `.task/DOC-INDEX.md`（材料路由）·
> `.task/PITFALLS.md`（踩坑总账）· `.task/任务清单-main.md`（协调文件）· `.task/SUBAGENT_HANDBOOK.md`（子代理必读）
>
> 二期及后续：
> `ARCO-段位系统-数据获取技术文档.md`（段位数据侧唯一权威）· `ARCO-段位系统-执行提示词.md`（二期委派说明书）·
> **`ARCO-追加需求清单.md`**（2026-10-10 用户追加的 13 条，含图表缺陷 / 忽略完成对局 / 登录页 / 逐局记录精简）·
> `ARCO-保活提示词.md` · `ARCO-好友端点调研.md`（**能力登记，用户裁决先遗留**）

---

## 0. 必读顺序（不可跳）

| # | 读什么 | 为什么 |
|---|---|---|
| 1 | **本文件**（全部） | 接续点、看板、红线 |
| 2 | **`ARCO-产品设计规格.md`** —— **先读 §0（权威层级 + 两条硬纪律）、§10.0（决策状态）、§12（施工准备）**，再读其余章节 | 施工前的**唯一权威**；§12 是开工第一站 |
| 3 | **`.task/DOC-INDEX.md`** | 「遇到某类问题该读哪份材料」的路由表（**别通读 `.document/`**） |
| 4 | **`.task/PITFALLS.md`** | 已经踩过的坑（**同一条坑犯第二次 = 维护失败**） |
| 5 | skill **`task-execution`**（`D:\Agent\skill\task-execution\SKILL.md`） | 派发/分档/验收的范式，**本工程强约束** |
| 6 | skill **`subagent-cli-ops`**（`D:\Agent\skill\subagent-cli-ops\SKILL.md`） | CLI 子代理**怎么派、怎么守、怎么救**（命令、回退链、并发上限） |
| 7 | `.task/任务清单-main.md` | 唯一权威协调文件（事件总表 / 文件占用锁 / 任务区块 + 完成标准） |
| 8 | `.task/SUBAGENT_HANDBOOK.md` | 若你要**派子代理**，把这份路径写进每份派单，要求子代理开工前必读 |

按需读（用到才读）：skill `android-mcp`（构建 + adb 操控）· `android-adb-testbed-tuning`（真机调优）· `local-dev-env`（本机环境红线）· `workbuddy-share-transcript`（从分享链接接续别人工作）· `brainstorming`（**本工程设计已定稿，不需要再用**）。

---

## 1. 工程信息与构建命令

| 项 | 值 |
|---|---|
| 工程根 | `D:\AndroidStudioProjects\Arco` |
| 包名 | **`com.gimw.arco`**（release/正式）；**debug 固定走共存包 `com.gimw.arco.debug`**（标签 Arco.debug，与正式版同机共存；`namespace` = `com.gimw.arco`；Arco 是 GIMW 大项目的一部分） |
| 关卡 | `level_id = 7027512957`（「元素战争：猛弓」，**本期唯一关卡**） |
| 云 | 腾讯云 CloudBase，环境 `mw-mb1-d0g66zqrs01c46114` |
| 测试真机 | **Redmi K30 5G**（已就位，长期可用）<br>adb 序列号 **`2162f16c`**（2026-10-07 核实已连接）· Android **10 / API 29** · arm64-v8a |
| JDK | **`C:/Users/oscur/.jdks/ms-21.0.12.1`**（必须 JDK 21） |
| Android SDK | `D:\AndroidSDK`（adb = `D:\AndroidSDK\platform-tools\adb.exe`） |
| 参考工程（**只读，禁止修改**） | `D:\AndroidStudioProjects\GIMW`（鉴权/网关/protobuf/Room/同步）<br>`D:\AndroidStudioProjects\GIGI`（导航/主题/登录墙/多账号/关于页/签名方案） |

PowerShell（本工程无 local.properties，必须显式 ANDROID_HOME）：
```powershell
cd "D:/AndroidStudioProjects/Arco"
$env:JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"
$env:ANDROID_HOME="D:/AndroidSDK"
./gradlew :app:assembleDebug          # 日常（不需要签名口令）
./gradlew :app:testDebugUnitTest      # 单测
./gradlew :app:assembleRelease        # 另需 ARCO_STORE_PASSWORD/ARCO_KEY_PASSWORD（§12.6，用户级环境变量）
```
安装（MIUI 拦普通 adb install；真机已 root，走 su）：
```powershell
$adb="D:/AndroidSDK/platform-tools/adb.exe"
& $adb -s 2162f16c push app/build/outputs/apk/release/app-release.apk /data/local/tmp/arco.apk
& $adb -s 2162f16c shell "su -c 'pm install -r /data/local/tmp/arco.apk'"
```

---

## 2. 用户硬约束（🔴 违反即返工）

- **只做猛弓一个关卡**；不做渠道服（默认官服 `cn_gf01`，登录不判服务器）。
- **不做 i18n**、**不做系统通知**、**不做动态取色**、**不做云函数**。
- **头像必须用千星头像**，禁止用米哈游/大世界头像；千星昵称/头像**只能**用 `creator/home_info`（吃 `game_uid`）。
- 🔴 **`game_uid` 与米游社 uid/aid 是两套命名空间，禁止互换**（规格 §C.7）。
- **数据库不存登录凭据**，但**存玩家全量游玩历史**；跨设备自动同步一份到本地。
- **UI 出现的每个数字都必须能追溯到规格 §2 的某个字段**；追溯不到 → 禁止显示。
- 🔴 **不用 WorkBuddy 内置 subagent / 团队类工具**（`Agent` / `SendMessage` / `TaskStop` / `TeamCreate` / `TeamDelete` 一律禁用）；
  子代理**只走 CLI 通道**（`subagent-cli-ops` 的 `$CLI`，即 `qoderclicn.exe`）。
- 🔴🔴 **构建 variant 铁律（2026-10-08 用户裁决）**：
  ① 日常**固定 debug variant，不许再切**；② debug 走共存包（`applicationIdSuffix=.debug`），产物 `com.gimw.arco.debug`；
  ③ **禁止卸载用户已登录的包**（Keystore 密钥卸载即销毁，丢登录态）；跨包转移登录态只走 DebugCredentialInjector 的 export/import（参照 GIGI）。

---

## 3. 进度看板（🔴 **每次开工先更新这里，再动手**）

| 期 | 内容 | 状态 | 证据 / 备注 |
|---|---|---|---|
| — | **git 基线** | ✅ 已建立 | 基线 `1d0f480`；**当前 HEAD 见 `git log`**（M0 收尾时更新）；开工前发现工作区规格被旧草稿覆盖，已 `git stash` 备份（stash@{0}）并恢复定稿 v1.7；**每个任务区块一个/多个 commit** |
| — | 产品设计规格（权威文档） | ✅ **v1.8**（2026-10-11 加「R8 混淆 + 盐明文残余风险」） | `ARCO-产品设计规格.md` |
| — | 数据能力取证（接口 / KV / 头像） | ✅ 完成 | `.document/evidence/kv_capture/`（90 个文件 + README 索引） |
| — | 决策点 | ✅ **18/18 闭合**（9 已裁决 + 9 默认生效） | 规格 §10 |
| **M0** | 工程骨架 + 主题 + 导航（2 项）+ 登录墙 UI + 多账号 UI + **生成 keystore** | ✅ **已完成（2026-10-07）** | T1a 骨架/T1c 导航账号UI/T1d 登录墙 + T1-smoke 13 项全过；debug+release 清构建成功；release 经 root 装机；详见各探针 |
| **M1** | 鉴权 + 网关 + protobuf + Room（6 表）+ 同步编排 | ✅ **已完成（2026-10-08 真机验收通过）** | T2a Room/T2b auth/T2c gateway/T2d sync 编排/T2e 登录接线；提交链 `12f5d64`→`5f34678`（HEAD 见 git log）。真机实测：扫码登录拿 ugc_token；首同步 **93 条**（当时窗口值）写入，四态 WIN39/LOSE38/FINISHED15/UNFINISHED1；E6 头像昵称 Oscuro 入库；**重放 0 新增=幂等**；断网启动进主页不崩、数据可读；重装保留数据。另修刷新按钮失败态禁用缺陷 |
| **M2** | 真机取证 | ✅ 已提前完成 | D-01 键名 / D-02 四态映射（规格 §10.1） |
| **M3** | 分析层（纯函数 + 单测）+ 首页四分区 + 图表 + `ArcoAvatar` | ✅ 完成（2026-10-08） | 25 单测全绿（真实 bin 15 例逐字命中 §8.3 + 边界 10 例）；首页四分区真机亮/暗验收过：101 条 48.2%/40·43/−3/KDA2.07，图表/连段/逐局全对；ArcoAvatar 五态兜底完备 |
| **M4** | 公告与赛季捕获（A1–A9）+ 时间窗口/赛季选择器 | ✅ **完成（2026-10-08 真机亮/暗验收）** | T4a 数据层（公告HTTP/HTML纯解析/A1–A9/S6接线，37单测）；T4b 赛季管理页+窗口条赛季预设。真机在线捕获「霄练赛季」ann_id21900：准备09/23~09/24、游玩09/24 10:00~11/03 03:59、展示11/03~11/04 逐字命中基准；默认窗口规则①自动切赛季全程；手选游玩期持久化（重启恢复）；主代理修复空态 ready 未置位缺陷（commit 53389c1） |
| **M5** | CloudBase 接入 + 云账号静默登录 + 跨设备下行 + 导出/导入 + `profiles` + 我的页②③ | ✅ **完成（2026-10-08 真机云端 E2E 验收通过）** | **T5a** 导出/导入亮暗验收；**T5b** 云封装；**T5c** 下行 R1–R7；**T5d 🔴 规格偏离（用户裁决）：该环境无文档库、只有 PostgreSQL**，云端层改 PostgREST（`/v1/rdb/rest/{table}`，蛇形列，同 signin token，uid 取 `sub`），4 表+RLS 由主代理控制台建成。全工程 **96 单测全绿（主代理亲跑 XML 计数）**。真机 E2E：101 局上云→独立 PostgREST 核对（101 唯一 playAt 升序、四态 40/43/17/1 一致、accounts/seasons ann21900）；清空本地 matches/level_stats 后「从云端恢复」→101 局全回、cloudSynced=1。另修：存量局补推（pendingCloudMatches）、上行后回写标记、云端成败独立显示（CloudResultStore，修复 best-effort 吞错谎报）。commits 至 `2254f8b` |
| **M6** | 关于页 + 文案走查 + 空/错态补全 + 真机冒烟 | ✅ **完成（2026-10-08）** | 关于页六段式（软件/版本 0.1.0(1)·release/提示 30 天/数据与隐私含 🔴D-15「账号隔离非强安全边界」/致谢/反馈 W-27~29）；ROUTE_ABOUT 二级路由（顶栏返回）+ 我的页入口；补 **W-03** ≥21 天未同步提醒条、**W-12** KDA 公式脚注；文案走查无禁止话术；真机亮/暗验收，反馈 ACTION_VIEW 跳系统浏览器并落地 B 站主页。✅ M5 云端 E2E 已由 T5d（PG/PostgREST 适配）闭合，无阻塞 |
| **M7** | 无感保活：WorkManager 日粒度静默同步 + stoken 寿命每日探测 + 规格 §3.4 + AuthManager 死代码收尾 | ✅ **代码/构建/单测/真机验收完成（2026-10-08）**；T7b 观测中（≥7 天） | 99 单测全绿（+3）；Manifest/strings 零改动；24h/CONNECTED/EXPONENTIAL30m 周期任务。🔴 MIUI V12 重启持久化：以 root 调 permmgr 方法 6（0x4000/action=3/flags=1，见 [GrantAutoStart.java](file:///d:/AndroidStudioProjects/Arco/.agent_work/grant/src/GrantAutoStart.java)）+ Magisk 开机脚本 `/data/adb/service.d/99-arco-autostart.sh`，三次重启复证自动重排；worker 真机实跑 4.3s SUCCESS。commits `eaaf0c1`→HEAD |
| **T8** | 我的页改版（账号管理卡照抄 GIGI、删同步/赛季/备份三卡）+ 开机自启 + 关于页精简 + 检查更新 + debug 共存 | ✅ **完成（2026-10-08 真机三路径 E2E）** | commits `72b7f5a`→`4c91ce6`→`7c79f21`→`ed7e4fb`→`83c2a33`。DB v2 迁移 101 场不丢；共存包冷启动直接进主页；有更新弹窗（按平台过滤链接、系统浏览器打开）/手动同路径/无更新 Toast 全验证；亮暗截图齐；**113 单测全绿**。Windows 版仅完成可行性评估（CMP 1.8+Room KMP），后续单开 |
| **T9** | 游玩页改版（对话框/总览/趋势/节奏）+ **逐局记录新一级页** + 天分界 0/4 时 | ✅ **完成（2026-10-08 真机亮/暗验收）** | P0–P8 全闸门；commits `967cfa6`→`c0584ac`·`4282313`·`69eba09`·`950b74f`·`8634ed7`·`6fa4497`（HEAD 见 git log）。**18 XML/165 单测全绿、lint 0 error、release 16.9MB**；启用核心库脱糖（minSdk24 实装 java.time）；真机全清单+DataStore 持久化；云端视图 arco_public_games 已建。详见 `progress/T9.md` |
| **T10** | 追加体验优化 **R-01～R-12**（图表粘连/锚点/坐标框架、天分界撑宽、忽略完成对局、二维码保存与登录后删除、逐局卡片/详情/玩家行精简） | ✅ **完成（2026-10-10 真机亮/暗验收）**；🔴 两项待用户 | commits `83a794d`（T10a）·`b008152`（T10c）·`39e4f0a`（T10b）·`c9dc43a`（T10d）。**20 XML/172 单测全绿、lint 0 error、debug APK 25.7MB**。遗留：① R-08 扫码 E2E（删除链路代码+单测已证）；② 连段口径并列裁决（忽略 ON：连败 8/当前连败 2；OFF：连败 7/当前无；场次 119↔162）。T9 设计 D5/§6.2 已显式作废、D7 标注取代 |
| **T11** | **段位系统**（官方已删猛弓段位，用本地逐局 + 官方映射表自还原同构段位） | ✅ **完成（2026-10-11 真机复验）**；🔴 仅余 B 切号待用户 | **T11a** 两段式同步+切号同步 `393fc4d`；**T11b** domain/rank（常量/locate/inherit 33 条/simulate/streak）+25 单测 `f2cfd39`；**T11c** tier_scores+DB v4 迁移+`level/full/info`+recompute+幻演补录 `7ce2718`；**T11d** 段位页+第 4 tab+14 徽章+主页加载态改造+关于说明 `ba9c907`→`60e1de0` + 闸门修复 `efde385`；**T11e** 段位页「最长连胜」统一为首页总览同口径（共享窗口解析 `WindowResolve`）+4 单测 `a7c9f50`。闸门 **211 用例全绿、lint 0 error、APK 26.2MB**；T11d 真机亮/暗段位页数值与 `locate`/继承表复算自洽、下拉圆圈、主页无横向条、关于页三要素。设计 `T11-段位系统-UI设计.md`（已批准 `143a6e7`）。**T11e 真机复验（2026-10-11）**：① CHANGED 真机路径 ✅（冷启动 `probe→CHANGED→全量同步`，177→179 局新增用户 23:55/00:02 两局）；③ 段位页「最长连胜」= 首页总览 = **6 场** ✅（修复前段位页 7 / 首页 6）；④ 0 场空态以纯函数单测证明（无空态账号）。🔴 仅余 ② B 切号（需第二账号） |

| **T12** | **R8 混淆 + 正式版打包**（用户裁决：小圈子 200–300 人 + 云端隐私数据，须提高逆向门槛） | ✅ **完成（2026-10-11）** | ① `release` 开 `isMinifyEnabled`+`isShrinkResources`，重写 `app/proguard-rules.pro`（serialization / Room / WorkManager / 枚举 / Kotlin 元数据）；② **实测 APK 17.7 MB → 4.28 MB**，`SyncOrchestrator -> h3.n`，业务类全改名，`KeepAliveWorker`/`ArcoApp`/`MainActivity`/`ArcoDatabase_Impl` 按原名保留；③ 14 个 `@Serializable` 的 `$$serializer` 全在；④ **混淆真机冒烟**：token 续期成功（序列化+网络+派生）+ `probe→CHANGED→全量同步`，matches 193→196 落库，WorkManager 按原 FQN 解析到 Worker，**零崩溃**；⑤ mapping 归档 `.agent_work/mapping/`（永不入库）；⑥ 规格升 v1.8 并**作废**「不设防逆向」「v1 不开混淆」两条旧决策。交付 `C:\Users\oscur\Desktop\Arco-v0.1.0-release.apk`（MD5 `429fc37b782a5e3e7e2d6c2d3ad85c14`） |

| **T13** | **云侧安全加固**（用户两个目标：G1 别让人翻别人的战绩 / G2 别让数据库被打挂） | 🟡 **P0 交付已就绪，待用户控制台执行**；P1 未开工 | ① 方案文档 **`ARCO-云侧安全加固方案.md` v1.1**（威胁模型 T1/T2、云函数 `arco-auth` 验证链、三道闸、**§5.3 平台侧原生能力核查**、9 条验收判据、**9 项现场待验**、P0–P2 分期）；② **P0 可执行 SQL `.agent_work/p0-hardening.sql`**（幂等·可回滚·自带正负向测试）+ 执行说明 **`ARCO-云侧P0加固-执行清单.md`**；③ 🔴 **已在真 PG 18.6 上实跑验证**（`validate_p0_sql_locally.py`：10 段全过、SQL 内 §6 测试 `P0-PASS 6／FAIL 0`、`authenticated`+RLS 真路径 5/5 通过、零污染）；④ **§7-1 实测通过**（本环境自定义登录**已启用**）；⑤ **§7-2 未实测但证据明显倾向「相同」**（假私钥签出的 ticket 载荷 `uid == customUserId`）；⑥ 🔴 **新事实：旧「用户名+密码」登录目前仍是活的** ⇒ P1 必须去控制台关掉它 |
| **T14** | **云侧成本与容量评估**（用户问：免费 3000 点够不够 100–200 人？半年后套餐过期、数据更多、还要做排行榜） | 🟡 **计费机制已查实；结论待用户取一次用量明细后定论** | 🆕 **`ARCO-云侧成本与容量评估.md` v1.0**。① 🔴 **机制纠正：CloudBase PG 不按请求计费** —— 共享实例按 **CPU 活跃时长**（每 **5 分钟**一块 × 0.5 核 ⇒ **14.25 点/块**，342 点/(核·小时)）⇒ 成本只取决于「一天有多少个 5 分钟窗口有活动」，**与人数、请求次数、数据量都无关**；② 覆盖能力：免费 ≈ **35 分钟/天** · 个人版 19.9 元 ≈ **7.8 小时/天** · 标准版 199 元 ⇒ **24/7 + 2.68× 余量**；150–200 人铺满 16h/天 ≈ **7.4–8.1 万点/月**；③ 🔴 **实测矛盾 5 倍**（真机 35 个活跃块 ⇒ 模型 499 点 vs 实际 ~100 点）⇒ **必须看控制台「用量明细」Database 分项**才能定论；④ 🔴 **免费环境硬阻断**：额度耗尽**直接停服**、**不能开超限按量/加购资源包**、**云函数 3s·256M 不可改**（⇒ P1 的 `arco-auth` 超时须 ≤3s）、续期需手动；⑤ 🟡 **架构级待裁决**：文档型数据库只按「调用次数 + 容量」计费（无 CPU 时长项，估便宜 ~100×），但**本环境库类型不可改** ⇒ 换库 = 新建环境 + 重写整套安全闸 |

**v1 范围 = M0–M6 全部**（规格 §11.1）。**「完成」的定义 = 规格 §11.2 全表通过 + 真机（Redmi K30 5G）证据齐备 + 与设计稿无可见差异。**

> 🔴 **T12 的两个必须记住的结论**：
> 1. **AGP 8.4+ 不混淆 debuggable 变体** —— 给 `debug` 加 `isMinifyEnabled = true` 是**无效**的（AGP 静默禁用，只给警告）。
>    本次因此发生过一次**无效验收**（在未混淆的 debug 包上"冒烟通过"）。判据只能是**查产物**（mapping 是否真改名 / dex 里原类名是否消失），不是看任务执行。
> 2. **R8 不改字符串常量** ⇒ `ARCO_CLOUD_SALT`（64 字符）在 release dex 里**明文可搜到**。
>    ⇒ 用户要的「防外传导致数据库被攻击」**单靠混淆达不到**；根治方案见规格 §12.6.4.4（A 接受 / B 服务端保管盐 / **C 换 CloudBase RLS 鉴权**）。

> 🔴 **T13 的三个必须记住的结论**：
> 1. **P0 不解决 T1**。P0（纯 SQL 配额/批量/长度/全表硬闸 + 索引）只把 T2 的成本抬上去；
>    **盐仍在 release dex 里明文**（实测 `classes.dex` 命中 1 次）⇒ 谁能算出密码谁就是那个用户。**T1 只能靠 P1**。
> 2. **守卫函数必须 `SECURITY DEFINER`**。默认 `SECURITY INVOKER` 下函数里的 `count(*)` 受调用者 RLS 限制，
>    只看得到自己那几行 ⇒ 「全表硬闸」形同虚设。落地前用 `.agent_work/p0-hardening.sql` §0 预检确证属主。
> 3. **P0 故意不加「每分钟速率限流」** —— 用户明确要求「正常使用不会触发限流」；总量已由配额 + 全表硬闸兜住。
>    三档阈值全部按实测数据留 2.5×–25000× 余量（余量表见执行清单 §3）。
> 4. 🔴 **平台侧没有「网关级限流」可依赖**（2026-10-11 核实官方文档）：CloudBase 原生限流**只覆盖云函数 / 云托管**，
>    PostgREST 与 auth 网关**没有任何原生限流** ⇒ **P0 的 SQL 闸是 T2a 的唯一防线**（不是锦上添花）。
>    另：静态托管的「IP 访问控制」对本工程**无效** —— 未启用静态托管、IP 白名单对移动端不可行、
>    IP 限频与「不误伤正常使用」互斥（官方原文自承会误伤）。完整裁定见方案 §5.3.2。

> 🔴 **T14 的三个必须记住的结论**：
> 1. **云平台「按什么计费」必须先读「计量口径」文档，不能只看价目表。** CloudBase PG 按 **CPU 活跃时长**
>    （每 5 分钟一块 × 0.5 核）而非请求数 ⇒ 担心的「每天 5–10 次查询」**几乎不花钱**；
>    真正的成本驱动是**用户活跃时段铺得多宽**，**与人数、请求数、数据量都无关**。
> 2. **成本结论的 ground truth 是「账单分项」，不是模型。** 本次模型（499 点）与实测（~100 点）**差 5 倍** ⇒
>    已标「未定」并要求用户取用量明细。**模型只配用来做敏感性分析，不许冒充结论。**
> 3. **免费环境不能承载真实用户**（三条硬阻断：额度耗尽即停服、不能开超限按量兜底、云函数 3s/256M 不可改），
>    且 ⇒ **P1 的 `arco-auth` 上游调用超时必须压到 ≤3s**。

---

## 4. 在跑的子代理（🔴 每次派发/收工都要更新；上下文压缩前必写）

| 任务 ID | 通道 / 模型 | pid | 独占文件 | 探针 | 状态 |
|---|---|---|---|---|---|
| — | — | — | — | — | ✅ **当前无在跑子代理**（T11e 收尾：主代理直改 4 文件 + 新增 4 单测；闸门 211 用例/lint 0；真机 CHANGED 路径 + 连胜口径双验） |

> ✅ T10 全部完成、真机可用：图表按实测标签宽度定左距、锚点 0/4/8/12/16/20、卡片 spacedBy；我的页天分界撑满 + 「忽略完成对局」默认开（纯展示过滤，数据照存照传）；登录页「保存 / 刷新二维码」并排、保存至 Pictures/Arco/二维码/扫码登录_yyyy-MM-dd.png、登录成功自动删除；逐局卡片只剩时间+结果+KDA，详情对话框玩家行无结果标签、唯一按钮「关闭」。

> ✅ T9 全部完成、真机可用：逐局记录为第三个一级 Tab（ReceiptLong），BottomSheet dock（peek 手柄+标题栏）+ palette（年月日/周X·N局）+ 卡片详情；天分界 0/4 时走 DataStore；关于页全宽行波纹 + @Dexphase。核心库脱糖已启用。🔴 其设计 D5/§6.2 已于 T10 显式作废，D7 被取代。

> T4a 已完成并独立复算（37 单测全绿、epoch 逐字命中规格基准、S6 接线正确）。T4b 完成，主代理另修复空态 ready 缺陷（53389c1）。

> 派发前先看这张表 + `.task/任务清单-main.md` 的文件占用锁，**确认目标文件未被占用**；冲突则串行。

---

## 5. 交接要求（写给下一个接手者）

1. **先读本文件 + 更新 §3 看板**，再去读规格；不要直接翻代码猜进度。
2. **看板与实际不符时以实际为准**（`git log --oneline -15` / `git status` / 产物文件），并修正本文件。
   git 基线 = `1d0f480`；**每个任务区块完成即 commit 一次**（提交信息用 `M<里程碑>: <做了什么>` 前缀），
   这样任何接手者都能用 `git log` 一眼看出真实进度，而不是读一份可能过期的看板。
3. 接手时若发现 §4 有在跑的子代理：**先判活**（三指标：进程存活 × 会话新鲜度 × 证据新增；先跑 `date` 取真实时间），
   **不要重派、不要替它提交、不要停它**。
4. 每完成一个任务区块：**更新探针 → commit → 更新本文件 §3 → 更新 `.task/任务清单-main.md` 事件总表**。
5. 上下文即将压缩时：**必须**把「总进度 + 在跑代理 + 待办 + 阻塞」写进本文件与 `.task/progress/`，作为续接点。
6. 遇到新坑：**立刻**写进 `.task/PITFALLS.md`（现象 / 根因 / 出处 / **本可如何避免**）。
   遇到新的「该读哪份材料」的路由：补进 `.task/DOC-INDEX.md`。

---

## 6. 已知的硬门槛 / 当前阻塞

| 项 | 状态 |
|---|---|
| ✅ **云现场端到端验证** | 已闭合：SALT 用户级已配置；云端经用户裁决走 PostgreSQL/PostgREST（环境 `postgres-4npzlen8`，无文档库）；用户 `u261958214` 已建（CloudBase UID 2108002008697171969）；4 表+RLS 已建；上传/恢复真机验收 |
| ✅ **云账号静默注册** | 不支持自动注册（501），由用户控制台手动建号；密码公式因平台策略调整为 `"Aa1"+base32(HMAC).take(29)`（用户裁决） |
| `f2 = 3 → 未完成` | 🟡 排除法推定（不阻塞）；游戏内看一眼 `2026-10-05 23:36` 那局即可坐实 |
| 应用图标 v1 | ✅ 已上线（2026-10-08）：「满弓」深墨底+金弓臂+浅弓弦/箭+金箭头火花；5 档密度 PNG + adaptive 矢量 + monochrome（Themed icon）；splash 深底满弓（API31+）。生成器 [tools/gen_launcher_icon.py](file:///d:/AndroidStudioProjects/Arco/tools/gen_launcher_icon.py)（单源，同 GIGI 管线）。后续微调改脚本重跑即可 |
| 真机 root / 调优 | 🟡 若需按 `android-adb-testbed-tuning` 调优（ACC 充电上限等）再动手，**未确认前不要改真机设置** |
| ✅ MIUI 开机重排 | 已闭合（2026-10-08）：root 经 permmgr 方法 6 授 0x4000（action=3）落 MIUI active 库；Magisk service.d 开机重放；重启即自动重排，无需冷启动 App |
| 🟡 stoken「滑动续期 vs 绝对 TTL」 | T7b 每日 14:07 自动探测（Windows 计划任务 ArcoStokenWatch），需持续 ≥7 天再下结论；产物 `.agent_work/kv_capture/stoken_watch.md` |

**M0–M7 + T8 + T9 + T10 全部无阻塞、真机可用。** 云端为用户批准的规格偏离（文档库 → PostgreSQL/PostgREST）。正式图标 v1 已上线；M7 代码侧全闭合，仅余 T7b 时间观测；T10 全闸门通过（172 单测、lint 0 error、亮/暗真机验收），登录态零丢失；🔴 仅余 R-08 扫码 E2E 与连段口径裁决两项待用户，其余 12 条需求全部闭合。

**T11 段位系统**：**全部交付并真机验收通过**（T11a 两段式同步 / T11b 算法 25 单测 / T11c 数据层+DB v4 迁移 / T11d 段位 UI / T11e 口径统一），闸门 211 用例全绿、lint 0 error。**T11e（2026-10-11）**：① CHANGED 真机路径已证（冷启动 `probe→CHANGED→全量同步`，177→179 局）；③ 「最长连胜」已统一为首页总览同口径（窗口+忽略完成局），真机两页一致=6；④ 0 场空态以纯函数单测证明。🔴 仅余 ② B 切号（需第二账号）待用户。T11a 两处 TEMP 计数日志已回滚，工作区干净。
