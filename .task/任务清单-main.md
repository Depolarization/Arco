# Arco · 唯一权威协调文件

> 本文件是**跨会话、跨子代理的唯一协调真相源**。
> 规则：**事件总表只追加**；文件占用锁**行不删**（解锁就把 🔒 改成 🔓）；任务区块必须先写「完成标准」再开工。
> 与 `START-HERE.md` 的分工：START-HERE 管**接续与看板**，本文件管**协调与事件**。

---

## 1. 事件总表（只追加，倒序；最新在最上）

> 格式：`| 时间 | 主体 | 事件 | 证据 / commit |`
> 「主体」= `主代理` 或子代理的任务 ID。

| 时间 | 主体 | 事件 | 证据 / commit |
|---|---|---|---|
| 2026-10-11 00:42 | 主代理 | **首份正式（release）包**：`assembleRelease` 成功（3m20s，`app-release.apk` 16.9MB / versionCode 1 / versionName 0.1.0，`isMinifyEnabled=false`）；**正向自检** `apksigner verify` 证书 SHA-256 = keystore 指纹（v2 方案，`CN=Arco`）✅；**负向自检** 去口令 ⇒ `GradleException` + setx 指引、`BUILD FAILED in 3s`、未产出 APK ✅；交付到桌面 `C:\Users\oscur\Desktop\Arco-v0.1.0-release.apk`（MD5 与源一致）；规格 §12.6.2 指纹表由占位符填实。⚠️ 工程外暂无 keystore 备份（仅仓库根 `.bak-20261007`） | `ARCO-产品设计规格.md` §12.6.2 / `.agent_work/release-build.log` |
| 2026-10-11 00:20 | 主代理 | **T11e 段位收尾（三项待用户回执）**：① **CHANGED 真机路径 ✅ 已证**——冷启动 `ArcoSync: probe requests full sync: CHANGED` → 全量同步，库 177→179 局（新增用户 10-10 23:55:17 WIN / 10-11 00:02:20 WIN），`sync_state.lastSyncAt=00:07:53`；③ **「最长连胜」口径 ✅ 统一**——设计 §3.3 卡2「与我的页同口径（忽略完成局开关生效）」+ 示例值 6（窗口值）+ 同表卡1 明写「全部本地记录」而卡2 不写 ⇒ 定案窗口口径；新增共享 `data/window/WindowResolve`（`toSeasonShape`+`resolveEffectiveWindow`），段位页按生效窗口过滤，首页去重复用；真机复验 **段位页=首页=6 场**（修复前段位页 7）；④ **0 场空态**（无空态账号）以纯函数单测证明。闸门 **211 用例全绿、lint 0 error、APK 26.2MB**。🔴 仅余 B 切号（需第二账号） | commit `a7c9f50` / 探针 T11e / `.agent_work/db_before`·`db_after`·`t11e_rank_light.png` |
| 2026-10-10 22:50 | 主代理 | **T11d 交付 + T11 段位系统收官**：派 T11d 子代理（qoderclicn/Qwen3.8-Flash）产出 6 commit（徽章 14 PNG / 段位页 / 导航第 4 tab / 主页删横向条 / 关于页+strings / 自查）；🔴 主代理闸门抓出 `RankContract.kt:77 maxByOrNull(Long?)` 编译错并修复 `efde385`；复验 **25 XML/207 用例全绿、lint 0 error、APK 26.0MB**；真机 2162f16c 亮/暗验收（段位页数值与 locate/继承表复算自洽、下拉圆圈、主页无横向条、关于页三要素）；T11a 两处 TEMP 日志回滚。🔴 三项待用户：CHANGED 路径/B 切号/连胜口径 | 探针 T11d / `efde385` / `.agent_work/t11d_*.png` |
| 2026-10-10 22:00 | 主代理 | **T11d 段位 UI 开工**：读 Trae 分享 transcript 接续（其止于设计批准，repo 实际已到 T11c）；核对 git=权威：T11a/b/c 全交付、工作区仅剩 T11c 探针+看板未提交+T11a 两处 TEMP 计数日志（保留至段位收尾）。补派单前置（改前闸门/禁 git 写/预存 dirty 说明/完成标准），派发 T11d（段位页+导航+14 徽章+主页加载态改造+关于说明） | `.task/dispatch/T11d.txt` / 探针 T11d |
| 2026-10-10 21:40 | 主代理 | **T11c 交付**：复审子代理 4 commit 后修正 full/info 两处——①真实信封 `data.resp_map.game_record.data.get_game_record_response`（派单「data.game_record」为简写）；②cookie 子集 8 组对照实测该端点只认 **cookie_token+account_id**（ltoken/ltuid、V2 系、裸 cookieString 均内层 -100），provider 改 `creatorCallCredential().cookie`；补 x-rpc-* 头。闸门 **25 XML/207 用例**、lint 0、APK 24.6MB；4.json 入库；真机 v3→v4 迁移通过：played_cnt=3638/left=2009905，tier_scores=幻演 1100/0/1100、霄练 500/+3140/3640，登录态完好；诊断日志已回滚。T11d 派单就绪待派发 | commit `7ce2718` / 探针 T11c / `.task/dispatch/T11d.txt` |
| 2026-10-10 20:40 | 主代理 | **T11b 完成并转 T11c**：domain/rank 五文件（常量/locate/inherit 33 条/simulate/streak）+ 25 测试；闸门 **25 XML/207 用例**全绿（主代理编译时抓出 inheritedStartScore 参数接线错并修复）、lint 0/APK 24.6MB；子代理对巨匠继承矛盾的处置（巨匠→1000、传奇→1100）复核采纳；T11c（tier_scores 表+DB v4、full/info、recompute 挂载、幻演补录）派工 | 探针 T11b / `.task/dispatch/T11c.txt` |
| 2026-10-10 20:10 | 主代理 | **T11a 交付 + P1 设计批准 + 段位施工派单**：T11a 五 commit（`696604f`→`393fc4d`），构建闸门 21 XML/**182 单测**绿/lint 0/APK 24.6MB，覆盖安装保登录态；真机取证：无变化冷启动**仅 1 探测请求**、90s 内 **0 请求**、强制全量 6 请求；🔴 CHANGED 路径（需实玩一局）与 B 切号（机内仅 1 账号）用户暂无法协助，挂起待补；P1 brainstorming 十项裁决定稿（第 4 tab「段位」/单页滚动/统一文字星数/三小卡/历届单行/0 场空态/上限/下拉刷新无横条/徽章内置/赛季剩余时间），设计文档 `143a6e7` 已批准；T11b/c/d 派单落盘，T11b 开工 | `T11-段位系统-UI设计.md` / `.task/dispatch/T11b.txt`·`T11c.txt`·`T11d.txt` / 探针 T11a |
| 2026-10-10 | 主代理 | **进入 T11 段位系统**：官方已删猛弓段位，须用本地逐局+官方映射表自还原。数据文档已就绪（§6 四裁决完成、14 图标已取得、幻演赛季边界可人工补录）；P0 复核 §10 两问题（自动更新方案/多账户保活切号）并答复用户；🔴 P1 必须先 brainstorming 定稿段位展示方案再施工；另修详情对话框关闭按钮位置 `0bb6ca8` | `ARCO-段位系统-执行提示词.md` / `ARCO-段位系统-数据获取技术文档.md` |
| 2026-10-10 19:05 | 主代理 | **T10 完成并真机验收**：四组串行交付 T10a `83a794d`（图表实测左距/6 锚点/卡间距）→T10c `b008152`（保存二维码+登录成功自动删除+文案）→T10b `39e4f0a`（天分界撑宽+忽略完成对局）→T10d `c9dc43a`（卡片删同玩、详情删原始字段、玩家行删结果标签）。**20 XML/172 用例全绿、lint 0 error、APK 25.7MB**；亮/暗逐条核对；R-06 两态实测 119↔162；R-07 PNG 落盘且为有效二维码；🔴 R-08 E2E 待真机扫码（删除链路代码+单测已证）；🔴 连段口径两值并列（最长连败 8↔7、当前连败 2↔无），报用户裁决 | commits 同上 / 探针 T10a–d / 设计文档 D5·§6.2·D7 |
| 2026-10-10 | 主代理 | **进入 T10**：12 条追加需求 R-01～R-12（图表坐标框架/我的页/登录二维码/逐局精简）；调研完成，T10a→T10c→T10b→T10d 串行派单（strings.xml、HomeScreen 串行共享） | 需求清单（附件）/ 本文件 T10 区块 / `.task/dispatch/T10a.txt` |
| 2026-10-08 23:20 | 主代理 | **T9 完成**：P0–P8 全验收；时间对话框（昨天/对钩/赛季合并行）、总览 8 格+总/场均 KDA、趋势 nice ticks/纵轴、节奏两卡、逐局记录新页（dock+palette+详情）、天分界 0/4 时、关于全宽波纹+@Dexphase；启用核心库脱糖；**18 XML/165 用例、lint 0 error、release 16.9MB**；亮/暗真机全清单+杀进程持久化 | 967cfa6→…→c0584ac·4282313·69eba09·950b74f·8634ed7·6fa4497（HEAD 见 git log） |
| 2026-10-08 | 主代理 | **进入 T9**：brainstorming 完成（12 决策），设计 + 实施计划获批；P0 游戏天基础派 T9a | `T9-游玩页改版与逐局记录-设计.md`·`T9-实施计划.md`·`.task/dispatch/T9a.txt` |
| 2026-10-08 19:15 | 主代理 | **T8 完成**：我的页改版（账号管理卡照抄 GIGI，删同步/赛季/备份三卡）+ 开机自启 + 关于页精简 + 启动自动检查更新（三路径端到端真机验证）；DB v2 迁移 101 场不丢；🔴 debug 固定走共存包 com.gimw.arco.debug + DebugCredentialInjector 跨包转移登录态（参照 GIGI） | `72b7f5a`·`4c91ce6`·`7c79f21`·`ed7e4fb`·`83c2a33` |
| 2026-10-08 17:00 | 主代理 | **M7 收尾**：重启持久化闭环（permmgr 方法 6 + Magisk 开机脚本，三次重启复证）；worker 真机实跑 4.3s SUCCESS；亮/暗截图；规格 §3.4、T7b 探测脚本入库 | commits 见 `git log`（M7: 前缀） |
| 2026-10-08 13:10 | 主代理 | **进入 M7「无感保活」**：T7 区块落盘；T7a 派单准备（WorkManager 2.10.2 日粒度、复用 Orchestrator 单例、零文案零权限）；T7b 每日探测脚本与 T7c §3.4 文档并行 | 本文件 T7 区块 / `.task/dispatch/T7a.txt` |
| 2026-10-08 13:00 | 主代理 | **只读审查「authkey / ugc_token 自动续签」**：代码侧已实现（`AuthManager.ensureFreshTokenDetailed`，含单飞/墙钟回拨/自愈）；**缺口＝全工程无任何后台调度**（>5 天不开 App 需重扫）+ 规格无「令牌生命周期」专节。产出改造提示词（零新增文案、用户无感） | `ARCO-保活提示词.md` · 结论见 `.workbuddy-ai/memory/2026-10-08.md` |
| 2026-10-08 00:30 | 主代理 | **M1 真机总验收通过**：release root 装机；扫码登录拿 ugc_token；首同步 93 条（四态齐全）、E6 头像昵称入库；重放 0 新增（幂等）；断网启动不崩、本地可读；重装保留数据；修刷新按钮缺陷 | `5f34678`（HEAD）/ 探针 T2a–T2e |
| 2026-10-08 00:25 | 主代理 + T2e | T2e 真实登录接线 + 同步分区（Step1–8 + 编译修复）；主代理逐文件复审 + 亲跑构建 | `6544455`→`589e11e` |
| 2026-10-08 00:05 | 主代理 + T2d | T2d 字段映射 + Noop 云桩 + S0–S7 编排；主代理复算修正 4 处（L2 留痕/禁吞错/完整信号/新增行精确过滤） | `8ac9d56`→`ab7964c` |
| 2026-10-07 23:50 | 主代理 + T2c | T2c 网关层移植（ProtoCodec/GatewayClient/Models/OwnRecordsClient 5 方法）；主代理修正未知二进制字段 b64 保形 | `3bce043`→`5e07876` |
| 2026-10-08 06:20 | 主代理 | **进入 M1**：T2 区块落盘（T2a∥T2b→T2c→T2d，含完成标准）；派单 T2a/T2b 落盘，准备并行派发 | 本文件 T2 区块 / `.task/dispatch/T2a.txt`·`T2b.txt` |
| 2026-10-07 21:15 | 主代理 | **git 建仓 + 基线提交**（208 文件；`session.json`/`device_id`/签名资产/构建产物/取证大产物已排除；补 `.gitattributes` 统一 LF） | `1d0f480` |
| 2026-10-07 21:10 | 主代理 | `.gitignore` 收紧：`.agent_work/` 由整目录忽略改为**脚本与结论文档入库、产物与凭据不入库**（复用资产不再脱离版本控制） | `.gitignore` |
| 2026-10-07 21:00 | 主代理 | 规格 v1.7 定稿（施工准备 / 打包签名 / 18 项决策点闭合） | `ARCO-产品设计规格.md` |
| 2026-10-07 21:05 | 主代理 | 建立 `.task/` 长任务基建（START-HERE / 本文件 / HANDBOOK / DOC-INDEX / PITFALLS）+ 写执行提示词 | `.task/` |

---

## 2. 文件占用锁（🔒 占用中 / 🔓 空闲；**行不删**）

| 锁 | 路径 / 范围 | 占用者 | 占用起始 | 状态 |
|---|---|---|---|---|
| 1 | `ARCO-产品设计规格.md` | 主代理 | 2026-10-07 | 🔓 （权威文档，**子代理一律只读**，不得改） |
| 2 | `.task/**` | 主代理 | 2026-10-07 | 🔓 （子代理只写自己的 `progress/<ID>.md`） |
| 3 | `app/**` | — | — | 🔓 |
| 4 | `data/sync/{SyncOrchestrator.kt,SyncOutcome.kt}`、`domain/sync/**` | T11c | 2026-10-10 | 🔒（T11c：full/info 接线 + recompute 挂载） |
| 5 | `data/local/**`（ArcoDatabase/Dao、LocalRepository） | T11c | 2026-10-10 | 🔒（tier_scores 表 + level_stat 两列 + v4 迁移） |
| 6 | `ui/login/AppGate.kt` | T11a | 2026-10-10 | 🔓 |
| 7 | `app/src/test/.../domain/sync/**` | T11a | 2026-10-10 | 🔓 |
| 8 | `domain/rank/**` | T11b | 2026-10-10 | �（207 用例闸门全过） |
| 9 | `app/src/test/.../domain/rank/**` | T11b | 2026-10-10 | 🔓 |
| 10 | `data/gateway/LevelFullInfoClient.kt`（新）、`data/season/ManualSeasonSeed.kt`（新） | T11c | 2026-10-10 | 🔒 |

> 🔴 **硬约束**：同一文件**即使改动区域不同**，也不允许两个代理并行。
> 🔴 **权威文档与 `.document/`（含两个参考工程）为只读区**，任何代理不得写入。

---

## 3. 任务区块

### T0 · 长任务基建（主代理自做）

- **范围**：`.task/` 五个文件 + `ARCO-执行提示词.md`
- **完成标准**：① 五份文件齐备且互相引用正确；② `START-HERE` 含看板/在跑代理表/交接要求；③ 提示词含必读顺序、派发铁律、验收标准、停止条件；④ 全文引用的路径**逐条落地存在**。
- **状态**：✅ done（2026-10-07）

---

### 待建区块（按规格 §11.1 的 M0–M6 展开；**开工前必须先补齐「完成标准」**）

> 🔴 每开一个新任务区块，按下面的模板填，**不许留空**：

```
### T<ID> · <一句话目标>

- **档位**：<0/1/2/3>（判据见 skill task-execution §2）
- **独占文件**：<路径清单；跨文件则按归属切块>
- **参照物（绝对路径）**：<派单里必须给全>
- **完成标准（全部满足才算完成）**：
  ① <客观判据或检查命令，写清"应全 0"之类>
  ② <真机证据要求：截图 / logcat / 探针路径>
  ③ <commit 与署名要求>
- **验收方式**：<由谁独立复算；复算命令>
- **派单文件**：`.task/dispatch/<ID>.txt`
- **探针**：`.task/progress/<ID>.md`
- **状态**：⬜ pending / 🔄 doing / ✅ done / ⛔ blocked
```

| 区块 | 对应规格 | 状态 |
|---|---|---|
| T1 · M0 工程骨架 + 主题 + 导航 + 登录墙 UI + 多账号 UI + keystore | §11.1 M0 / §12.2 / §12.6 | ✅ done（2026-10-07；T1a/T1c/T1d + T1-smoke 13 项全过，debug+release 构建成功，真机已装） |

### T1 · M0 工程骨架 + 主题 + 导航 + 登录墙 UI + 多账号 UI + keystore

- **档位**：2–3 档（全新工程，多文件，按归属切 3 块：T1a 串行先行 → T1c∥T1d）
- **独占文件**：
  - T1a：`settings.gradle.kts` / `build.gradle.kts` / `gradle.properties` / `gradlew` / `gradlew.bat` / `gradle/**` / `app/build.gradle.kts` / `app/proguard-rules.pro` / `app/src/main/AndroidManifest.xml` / `app/src/main/java/com/gimw/arco/{ArcoApp.kt,MainActivity.kt}` / `domain/ArcoConstants.kt` / `ui/theme/**` / `ui/login/{AppGate.kt(临时桩),AccountContract.kt}` / `app/src/main/res/**`
  - T1c：`ui/navigation/ArcoNavHost.kt` / `ui/components/ArcoAvatar.kt` / `ui/screens/home/HomeScreen.kt` / `ui/screens/my/MyScreen.kt`
  - T1d：`ui/login/{AppGate.kt(覆写桩),LoginScreen.kt,LoginViewModel.kt}` / `data/login/DemoLoginGateway.kt`
- **参照物（绝对路径）**：`D:\AndroidStudioProjects\GIGI`（gradle/theme/nav/login/多账号骨架，只读）· `ARCO-产品设计规格.md` §8/§9/§12（只读）
- **完成标准（全部满足才算完成）**：
  ① `./gradlew :app:assembleDebug` 与 `:app:assembleRelease` 均成功；`AndroidManifest.xml` 含 `INTERNET` 权限、`allowBackup=false`；`git status --short` 无 keystore/apk 出现（应全 0）
  ② 真机（2162f16c）：release 包可 `adb install -r` 安装；亮/暗两档对「登录墙 / 游玩页 / 我的页（含账号列表、切换、添加账号叠加层、登出确认框）」逐页截图落盘；两页可切换
  ③ 三个子任务各自分步 commit，前缀 `M0:`；keystore 已生成（口令走环境变量，不入库）、SHA-256 指纹落 `.task/progress/T1-keystore.md`；仓库根 bak + 工程外备份各一份
- **验收方式**：主代理独立复算（不派修复代理同改）：`git show` 逐行审三个 commit；`apksigner verify --print-certs` 比对指纹；派 1 个只读 CLI 冒烟子代理按口径做真机逐页走查 + 截图，主代理抽验一处
- **派单文件**：`.task/dispatch/T1a.txt` · `T1c.txt` · `T1d.txt`
- **探针**：`.task/progress/T1a.md` · `T1c.md` · `T1d.md` · `T1-keystore.md` · `T1-smoke.md`
- **状态**：✅ done（2026-10-07）。实现 commit：8a988f8→baeb9cb→69d9404（T1a 骨架）/ 51104da（T1c）/ 2ade700（T1d）；keystore 95b11a8；主代理独立复算：clean 后 debug+release 双构建成功，apksigner 指纹与 T1-keystore 记录一致，root 装机启动正常，抽验 L1/L8/D1 截图属实

| 区块 | 对应规格 | 状态 |
|---|---|---|
| T2 · M1 鉴权 + 网关 + protobuf + Room(6 表) + 同步编排 | §11.1 M1 / §4 / §5 | ✅ done（2026-10-08 真机验收） |
| T3 · M3 分析层（纯函数 + 单测）+ 首页四分区 + 图表 + `ArcoAvatar` | §11.1 M3 / §6 / §8.3 | ✅ done（2026-10-08；真机亮/暗验收） |
| T4 · M4 公告与赛季捕获 + 时间窗口/赛季选择器 | §11.1 M4 / §7 | ✅ done（2026-10-08 真机亮/暗验收） |
| T5 · M5 CloudBase + 跨设备下行 + 导出/导入 + 我的页②③ | §11.1 M5 / §4.2 / §5.6 / §12.5 | 🔄 doing（2026-10-08；T5a∥T5b → T5c；🔴 云现场验证 blocked：缺 ARCO_CLOUD_SALT + 账号预置待确认） |
| T6 · M6 关于页 + 文案走查 + 空/错态 + 真机冒烟 | §11.1 M6 / §9 | ⬜ pending（部分内容已被 T8 取代：关于页改版） |
| T7 · M7 无感保活 | §11.1 M7 / §3.4 | ✅ done（2026-10-08 真机验收） |
| T8 · 我的页改版 + 检查更新 + debug 共存 | 用户裁决（2026-10-08） | ✅ done（2026-10-08 真机三路径验证） |
| T9 · 游玩页改版（对话框/总览/趋势/节奏）+ 逐局记录新页 + 天分界 | 用户裁决（2026-10-08） | ✅ done（2026-10-08 真机亮/暗验收；P0–P8，165 用例，lint 0 error） |
| T10 · 追加体验优化（R-01～R-12：图表坐标框架/我的页/登录二维码/逐局精简） | 用户追加清单（2026-10-10） | ✅ done（2026-10-10 真机亮/暗验收；172 用例、lint 0 error；🔴 R-08 扫码 E2E 与连段口径裁决待用户） |
| T11 · 段位系统（本地推算还原官方同构段位 + §10 自动更新/多账户复核） | 用户裁决（2026-10-10 执行提示词） | ✅ done（**T11a/b/c/d/e 全交付**：两段式同步 / 算法 25 单测 / 数据层+DB v4 / 段位 UI / 口径统一；211 用例全绿、lint 0 error、真机亮/暗+CHANGED 路径验收通过；🔴 仅余 B 切号（需第二账号）待用户） |

### T11 · 段位系统（本地逐局 + 官方映射表自还原）

- **档位**：3 档；**两阶段**：P0（只复核答复，不改代码）→ P1（brainstorming 定稿展示方案 → 写设计文档+流程图 → 用户批准 → 施工）
- **权威输入（只读）**：`ARCO-段位系统-执行提示词.md` / `ARCO-段位系统-数据获取技术文档.md`（§3 三表/§4 算法/§6 四裁决/§9 清单/§11 文案红线）；14 图标在 `D:\Agent\session\rank-capture-20261009\段位图标_原始资源\`
- **P0 范围**：对照当前代码复核数据文档 §10.1 现状（autoSync/12h 节流/切号不触发同步/sync_state 是否按账户隔离）→ 实测单关 play_time 体量 → 答复用户两问题 + 保活共用同步/段位重算时机建议，与用户确认优先级范围，不擅自施工
- **P1 范围（定稿后）**：① 三表常量+locate/inherit/逐局模拟纯函数+单测；② 14 PNG 内置 res/drawable-nodpi；③ tier_scores 新表（DB 迁移，禁 destructive）+ 幻演赛季人工补录 1 条；④ level/full/info（米游社域）同步 played_cnt/season_status_left_time + §10.2 两段式同步（若用户批准）；⑤ 段位 UI（呈现格式「xx 段位 xx 星，xx 分」、距下一星进度、记录内最高两项、赛季切换）；⑥ 关于页数据说明
- **完成标准（全部满足才算完成）**：
  ① §10 两问题书面答复用户并获范围确认；段位展示设计文档+流程图经用户批准（brainstorming 产物）
  ② 全量单测全绿（记录新总数，含官方 7360→43 星断言、新手保护逐局模拟、继承/递推）；`:app:lintDebug` 0 error；`:app:assembleDebug` 成功；grep 无「历史最高」
  ③ 真机 2162f16c：段位页亮/暗截图；残缺数据照常展示无额外提示；关于页数据说明到位；§10 方案（若批准）真机验证进软件及时更新、切号刷新
  ④ 规格按数据文档 §7 修订 6 处；分步 commit 前缀 `T11:`
- **验收方式**：主代理独立复算（git show + 串行构建 + 真机证据）；不采信子代理自述
- **施工派单**：T11a（两段式同步+切号同步，✅ `393fc4d`）→ T11b（domain/rank 算法+单测，✅ `f2cfd39`）→ T11c（数据层+full/info+重算+幻演补录，✅ `7ce2718`）→ **T11d（段位 UI+导航+徽章+主页加载态改造+关于说明，✅ `ba9c907`→`60e1de0`+闸门修复 `efde385`）** → **T11e（段位页「最长连胜」统一首页口径 + 4 单测，✅ `a7c9f50`）**；派单 `.task/dispatch/T11b.txt`·`T11c.txt`·`T11d.txt`，探针 `.task/progress/T11b.md` 等
- **状态**：✅ done（2026-10-11；T11a–e 全交付并闸门全过（211 用例/lint 0/真机亮暗+CHANGED 路径验收）、P1 设计已批准 `143a6e7`、T11a 两处 TEMP 日志已回滚。🔴 待用户仅一项：B 切号（需第二账号））

### T10 · 追加体验优化（R-01～R-12）

- **档位**：2 档（4 组**串行**：T10a 图表 → T10c 登录 → T10b 设置 → T10d 逐局；strings.xml、HomeScreen 串行共享）
- **独占文件**：
  - T10a（R-01～R-04）：`ui/components/ArcoCharts.kt`；`ui/screens/home/HomeScreen.kt`（仅 RhythmSection）
  - T10c（R-07～R-09）：`ui/login/{LoginScreen.kt,LoginViewModel.kt,QrImageSaver.kt(新)}`；`AndroidManifest.xml`；strings.xml（仅登录键）；`QrSaveTest.kt(新)`
  - T10b（R-05～R-06）：`data/settings/SettingsPreferences.kt`；`ui/screens/my/MyScreen.kt`；`ui/screens/home/{HomeViewModel.kt,HomeScreen.kt}`；`ui/screens/records/{RecordsViewModel.kt,RecordsContract.kt}`；strings.xml（仅两个新键）；`VisibilityFilterTest.kt(新)`
  - T10d（R-10～R-12）：`ui/screens/records/{RecordsScreen.kt,RecordsContract.kt,RecordsContractTest.kt}`；strings.xml（删 records 三键）
- **参照物（绝对路径）**：
  - 需求清单：`c:\Users\oscur\.trae-cn\attachments\befe56cb-97ef-4185-af56-a3aac35cf8ca_fcae1ab5-aea5-49d3-bb7e-54b716a2e14d_ARCO-追加需求清单.md`
  - GIGI：`D:\AndroidStudioProjects\GIGI`（登录二维码落盘链路，只读）
- **完成标准（全部满足才算完成）**：
  ① 全量单测 ≥165 全绿（新增用例记录新总数）；`:app:lintDebug` 0 error；`:app:assembleDebug` 成功
  ② 真机 2162f16c：R-01～R-05、R-10～R-12 亮/暗两档截图逐条核对；R-06 开关两态各验；R-07 相册出现 PNG、R-08 登录成功后相册条目消失（相册实证）
  ③ T9 设计文档 D5 / §6.2 显式作废并留痕（含原因）；分步 commit 前缀 `T10:`
  ④ 🔴 连段口径：本批在「过滤后可见序列」上计算；主代理另算「含完成局」口径，两数值若不同则在完成报告中并列、请用户裁决（不阻塞入库）
- **验收方式**：主代理独立复算：逐文件复审 + 串行构建 + 真机清单
- **派单文件**：`.task/dispatch/T10a.txt` · `T10c.txt` · `T10b.txt` · `T10d.txt`
- **探针**：`.task/progress/T10a.md` · `T10c.md` · `T10b.md` · `T10d.md`
- **状态**：✅ done（2026-10-10 真机亮/暗验收）。遗留两项交用户：① R-08「登录成功删除」需真机扫码 E2E（删除链路代码/单测已证）；② 连段口径并列裁决——忽略=ON（默认）：场次 119、最长连胜 6、最长连败 8、当前连败 2；忽略=OFF：场次 162、最长连胜 6、最长连败 7、当前无连段。另：本机数据集无同玩行，R-12 peer 行视觉以 diff+单测为证

### T2 · M1 鉴权 + 网关 + protobuf + Room(6 表) + 同步编排

- **档位**：2–3 档（移植 + 重写混合，按归属切 5 块；**依赖顺序**：T2a∥T2b → T2c → T2d → T2e）
- **子任务独占文件**：
  - **T2a Room 本地层**：`build.gradle.kts`（根，加 kapt 插件）/ `app/build.gradle.kts`（加 kapt 插件 + Room 依赖 + kapt schemaLocation）/ `app/src/main/java/com/gimw/arco/data/local/**`（6 Entity + DAO + ArcoDatabase + LocalRepository）/ `app/schemas/**`（Room 导出，入库）
  - **T2b 鉴权移植**：`app/src/main/java/com/gimw/arco/data/auth/**`（7 文件）。🔴 **本任务禁止跑 gradlew / 任何构建命令**（与 T2a 构建锁互斥），靠逐行比对原文自检，构建由主代理合并后统一执行
  - **T2c 网关移植**：`app/src/main/java/com/gimw/arco/data/gateway/**`（ProtoCodec/GatewayClient/OwnRecordsClient/GatewayModels + 新增 E6 `creator/home_info` 方法与模型）
  - **T2d 同步编排**：`app/src/main/java/com/gimw/arco/data/sync/**`（SyncOrchestrator 按 §5.2 S0–S7 + §5.3 失败分级 + SyncResult 等类型）/ `data/cloud/**`（CloudGateway 接口 + NoopCloudGateway）/ `domain/model/LevelFieldMapping.kt`（§4.3 常量表 + 键名归一化/三级匹配/斜杠取值纯函数）
  - **T2e 真实登录与同步接线**：`ui/login/{AppGate.kt,LoginViewModel.kt}`（真实 AuthManager/QrLoginSession 替换 DemoLoginGateway，保留叠加层机制与 AccountContract 既有签名）/ `ui/sync/SyncViewModel.kt`（新建：同步状态 + 立即同步）/ `ui/screens/my/MyScreen.kt`（加最小「数据同步」分区：状态行+按钮；M5 再扩②③）/ `app/src/main/res/values/strings.xml`（只加同步文案新键）/ `data/login/DemoLoginGateway.kt`（删除）
- **参照物（绝对路径）**：
  - `D:\AndroidStudioProjects\GIMW\app\src\main\java\com\gimw\app\data\auth\`（7 文件，只读）
  - `D:\AndroidStudioProjects\GIMW\app\src\main\java\com\gimw\app\data\gateway\`（只读；只参考 ProtoCodec/GatewayClient/OwnRecordsClient/GatewayModels 四个）
  - `D:\AndroidStudioProjects\GIMW\app\src\main\java\com\gimw\app\data\local\LocalRepository.kt`（只读；表结构与本工程不同，**字段一律以规格 §4.1 为准**，只借写法）
  - `ARCO-产品设计规格.md` §4.1（6 表全文）/ §4.3（映射）/ §5.2（S0–S7）/ §5.3（失败分级）/ §12.3（移植映射）
- **完成标准（全部满足才算完成）**：
  ① 全工程 `$env:JAVA_HOME=...; $env:ANDROID_HOME="D:/AndroidSDK"; ./gradlew clean :app:assembleDebug` 成功，0 warning 级 Room schema 报错；`app/schemas/com.gimw.arco.data.local.ArcoDatabase/1.json` 存在且含 6 张表；ArcoDatabase `version=1`、`exportSchema=true`，grep 确认**无** `fallbackToDestructiveMigration`
  ② 代码 grep：auth 包常量前缀全部 `arco_`（无 `gimw_` 残留）；令牌链 5 步顺序与 GIMW 一致；gateway 主机白名单 `ugc-api.mihoyo.com` 保留；E1/E2/E3/E6 方法齐备；retcode 类型能表达负值（Long 有符号）
  ③ 真机（2162f16c，root）：release 包装机；真实米哈游扫码登录成功（凭据落 Keystore）；触发一次同步后，主代理经 root 直查 `/data/data/com.gimw.arco/databases/arco.db`：`matches` 条数 = 当时窗口内条数（76 或当时值），`level_stats/profiles/sync_state/sync_log` 各有对应行；**重放第二次同步，matches 条数不变**（幂等）；断网启动不崩溃、本地数据可读
  ④ 子任务分步 commit，前缀 `M1:`；探针 T2a–T2e 全 done；DemoLoginGateway 已清除；AppGate 由真实 AuthManager 驱动
- **验收方式**：主代理独立复算：每块收工 `git show --stat` + 抽审 diff + 亲跑构建；M1 总验收到真机上独立完成（不采信子代理自述）
- **派单文件**：`.task/dispatch/T2a.txt` · `T2b.txt` · `T2c.txt` · `T2d.txt` · `T2e.txt`
- **探针**：`.task/progress/T2a.md` · `T2b.md` · `T2c.md` · `T2d.md` · `T2e.md`
- **状态**：✅ done（2026-10-08 真机验收通过）

---

### T3 · M3 分析层（纯函数+单测）+ 首页四分区 + 图表 + ArcoAvatar（已存在）

- **档位**：2–3 档；**依赖顺序**：**T3a ∥ T3b（可并行，目录互不相交）→ T3c**
- **子任务独占文件**：
  - **T3a 分析层纯函数 + JUnit 单测**：`app/src/main/java/com/gimw/arco/domain/model/TimeWindow.kt`（新建：§7.1 闭区间 LocalDate + 边界 epoch 转换，Asia/Shanghai）/ `app/src/main/java/com/gimw/arco/domain/stats/**`（`Match` 领域入参模型 + 全部 §6.1 指标纯函数；**不碰 Room/网络/Android Context**）/ `app/src/test/java/com/gimw/arco/domain/stats/**`（单测）/ `app/src/test/resources/P1_game_records_menggong.bin`（从 `.document/evidence/kv_capture/` 复制真实 bin，禁改内容）/ `data/gateway/GameRecordsDecoder.kt`（新建：f4容器→f1条目的**纯**解码器，零 Android 依赖）+ `OwnRecordsClient.kt`（小改：gameRecords 委托解码器；保留 Log 与信号逻辑）。🔴 **禁止改 `ui/**` 与 `strings.xml`**
  - **T3b 设计系统组件**：`app/src/main/java/com/gimw/arco/ui/components/**`（新建 `ResultTag.kt`/`KpiTile.kt`/`ArcoCharts.kt`/`SegmentedBar.kt`/`Modifiers.kt`；ArcoAvatar.kt 只读勿改）。🔴 **禁止改 strings.xml、domain/**、HomeScreen**；所有文案由调用方以参数传入（组件不带中文字面量）
  - **T3c 首页四分区**：`app/src/main/java/com/gimw/arco/ui/screens/home/**`（重写 HomeScreen + 新建 HomeViewModel/HomeContract）/ `data/local/dao/MatchDao.kt`（加按 uid+level 有序查询 Flow）、`LocalRepository.kt`（加对应方法）/ `app/src/main/java/com/gimw/arco/data/window/WindowPreferences.kt`（新建：DataStore 存窗口选择，默认近30天）/ `strings.xml`（只加新键）
- **参照物（绝对路径）**：
  - 规格 §6.1（指标字典逐字口径）/ §6.2（禁止指标）/ §7.1–7.2（窗口模型与预设；M3 无赛季数据 ⇒ 只出 今天/近7天/近30天/全部/自定义）/ §8.0（色板/间距/圆角字体/图表规范）/ §8.3（首页四分区 + 验收基准表）/ §8.3.1（连段边界）
  - `D:\AndroidStudioProjects\GIGI` 与 `D:\AndroidStudioProjects\GIMW` 的统计/图表/首页实现（只读，仅借写法；数字口径**一律以规格 §6.1/§8.3 为准**）
- **完成标准（全部满足才算完成）**：
  ① **T3a 纯函数**：全部 §6.1 指标齐备，函数为纯函数（入参 `List<Match>` + TimeWindow，无 Android/Room/网络依赖）；JUnit 单测用 76 局 fixture 断言规格 §8.3 验收基准表**逐字命中**（N=76；胜33/负27/完成15/未完成1/未知0；胜率55.0%；净胜+6；ΣK/D/A=418/386/355；场均7.0/6.4/5.9；KDA2.00；最长连胜6/连败4/当前连胜2；活跃5天；最高击杀18；最佳KDA10.50；24 桶 `11,15,8,0,0,0,0,0,0,0,0,0,0,0,0,0,7,8,6,0,0,2,9,10`；跨度 10-01 16:27~10-07 02:46）
  ② **T3a 边界单测**（§11.2）：空集 / 全为完成或未完成 / 死亡为0（KDA 分母取1）/ 缺值局 / 单局 / 含未知枚举值；断言 胜率分母不含完成未完成未知、场均 KDA 分母不含完成未完成、连段被完成/未完成/未知中断；窗口边界日 00:00/23:59 命中
  ③ **T3b ResultTag**：五态（WIN/LOSE/FINISHED/UNFINISHED/UNKNOWN）文字+矢量图标齐备（material-icons-extended，禁文字字形）；语义色仅前景；透明底 1dp 描边胶囊，UNFINISHED 虚线；组件内部不出现 §6.2 禁止指标；复用现有 LocalSemanticColors
  ④ **T3b 图表**：Canvas 自绘无三方库；柱图（场次 160dp/柱宽8/圆角4）、折线（胜率/KDA 160dp/2dp、胜率图含 50% 虚线基准）、24 桶活跃柱（96dp、当前小时桶高亮）、四态分段条（12dp 高、四段按比例）、对局色块条（40dp、6dp 竖块）；空数据显示占位不画空轴
  ⑤ **T3c**：首页单条 LazyColumn 四分区 A总览/B趋势/C节奏/D逐局；窗口条 + ModalBottomSheet（无赛季预设；默认近30天）；D 区默认 20 条 + 加载更多每次20 + 按天 sticky + 点项展开原始 kv；下拉刷新走 SyncOrchestrator(force=true)；全部六种状态（首加载/刷新中/两空态/失败/登录失效）有对应 UI；所有数值 tnum 等宽
  ⑥ 主代理亲跑 `./gradlew :app:testDebugUnitTest` 全绿 + assembleDebug 成功；M3 真机亮/暗两档截图走查；UI 层 grep 无 §6.2 禁止指标、无 api-takumi/米游社头像字段
- **验收方式**：主代理独立复算（git show --stat + 抽审 diff + 亲跑单测与构建）；不采信子代理自述
- **派单文件**：`.task/dispatch/T3a.txt` · `T3b.txt` · `T3c.txt`
- **探针**：`.task/progress/T3a.md` · `T3b.md` · `T3c.md`
- **状态**：✅ done（2026-10-08；25 单测全绿 + 真机亮/暗验收）

---

### T4 · M4 公告与赛季捕获（A1–A9）+ 时间窗口/赛季选择器

- **档位**：2 档；**依赖顺序**：**T4a（数据层/纯解析+单测+S6 接线）→ T4b（赛季管理页 + 窗口条赛季预设）**（串行：T4b 读 T4a 的 seasons Flow）
- **子任务独占文件**：
  - **T4a 赛季捕获数据层**：新建 `app/src/main/java/com/gimw/arco/data/season/**`（`AnnouncementHttp.kt` 免鉴权 GET、`AnnouncementModels.kt` @Serializable、`SeasonHtmlParser.kt` 纯函数、`SeasonCapture.kt` A1–A9 编排）；`data/local/dao/SeasonDao.kt`（加 `observeAll(): Flow<List<SeasonEntity>>`）；`data/local/LocalRepository.kt`（加 `observeSeasons()` 委托）；`data/sync/SyncOrchestrator.kt`（S6：best-effort 调 SeasonCapture，失败不阻断，见下）；`app/src/test/java/com/gimw/arco/data/season/**`（离线单测）；测试资源（复制 raw html + annlist/anncontent JSON 到 test/resources）。🔴 **禁止改 `ui/**` 与 `strings.xml`**
  - **T4b 赛季管理 UI + 窗口条**：新建 `ui/screens/season/SeasonScreen.kt`（§8.5.1 列表 + [重新抓取] + 空态）；`ui/navigation/ArcoNavHost.kt`（加二级路由 `seasons`，从我的页进入；nav graph 加 composable，TopAppBar 标题随路由；不改一级 destinations 与 NavHost startDestination 铁律）；`ui/screens/home/HomeScreen.kt` + `data/window/WindowPreferences.kt`（窗口条加赛季两项：赛季全程/赛季游玩期，无赛季数据时不出现；默认窗口规则 §7.2 优先赛季）；`ui/screens/my/MyScreen.kt`（加「赛季管理」入口行）；`strings.xml`（只加新键）。
- **参照物（绝对路径）**：
  - 规格 §7.1–7.2（窗口模型/预设/默认规则）/ §7.3（A1–A9 逐字算法）/ §7.4（唯一官方来源、无兜底、空态文案）/ §8.5.1（赛季管理页）/ §11.2 赛季解析验收
  - 离线素材：`.document/evidence/ann-21900-season-raw.html`（官方正文 HTML）· `ann-21900-season-plain.txt`（剥标签参照）· `annlist-live-20261008.json` / `anncontent-live-20261008.json`（在线实证全量）
- **完成标准（全部满足才算完成）**：
  ① **离线单测**：从 `ann-21900-season-raw.html` 解析出三段赛程，断言 **游玩期 = 2026/09/24 10:00 ~ 2026/11/03 03:59**（epoch，Asia/Shanghai）；准备期上界 2026/09/24 09:59、下界由版本公告 start_time 填；展示期下界 2026/11/03 04:00、上界由版本公告 end_time 填。
  ② **A1–A9 端到端**：用 test/resources 的 annlist/anncontent（或注入 fake client）跑 SeasonCapture：type_id=26 分组 → 标题「(.+?)赛季开启公告说明」得 annId=21900、name=`霄练赛季`；游戏公告组版本条目得 versionLabel=`7.1`；seasonKey=`7.1-霄练赛季`；wholeStart/wholeEnd=版本公告 start/end；产出的 SeasonEntity source 恒 `"OFFICIAL"`、parsedBy≥1；upsert 幂等（跑两次 seasons 行数不变）。
  ③ **HTML 纯函数边界**：`<t>` 标签替换保留 inner；其余标签剥离；`&lt;/&gt;/&amp;` 实体解码；开放式端点「7.1版本更新后/结束」识别并用版本 start/end 填补，仍缺存 null；块截取严格限定「〓赛季时间〓」到下一「〓」。
  ④ **S6 接线**：SyncOrchestrator 在主数据落库后 best-effort 执行赛季捕获；失败只 Log、保留既有赛季、不改变同步成功结果（§7.3 降级）。
  ⑤ **T4b UI**：赛季管理列表（名/版本/三段日期/`官方`+ann_id）+[重新抓取]；空态「尚未捕获到赛季」+上次时间+[重新抓取]，**无**手动创建/敬请期待；窗口条在有进行中赛季时出「赛季全程/赛季游玩期」两项，默认窗口按 §7.2 优先赛季，用户手选优先恢复；主代理真机亮/暗截图走查。
  ⑥ 主代理亲跑 `./gradlew :app:testDebugUnitTest` 全绿 + assembleDebug；UI grep 无「手动创建/即将/敬请期待」。
- **验收方式**：主代理独立复算（git show --stat + 抽审 + 亲跑单测构建）+ 真机截图；不采信子代理自述
- **派单文件**：`.task/dispatch/T4a.txt` · `T4b.txt`
- **探针**：`.task/progress/T4a.md` · `T4b.md`
- **状态**：✅ done（2026-10-08，真机亮/暗验收；主代理修复空态 ready 缺陷 53389c1）

---

### T5 · M5 CloudBase 接入 + 跨设备下行 + 导出/导入

- **档位**：3 档；**依赖顺序**：**T5a ∥ T5b（目录互不相交）→ T5c**（T5c 改 MyScreen/SyncOrchestrator）
- 🔴 **外部阻塞（不依赖代码）**：`ARCO_CLOUD_SALT` 全级未配置（Process/User/Machine 实测均空）；
  CloudBase `/auth/v1/signup` 纯用户名密码返回 501 UNIMPLEMENTED（error_code=12）⇒ **不能静默注册**；
  signin 错误密码 4043（无法区分账号不存在/密码错）。故**云"现场验证 4 件事"（§12.5.3）标记 blocked**，
  代码做到"读到 SALT 即启用、读不到优雅 disabled"，等用户提供 SALT + 确认账号 `u261958214` 已在控制台预置。
- **子任务独占文件**：
  - **T5a 导出/导入（纯本地，可完整真机验收）**：新建 `data/backup/**`（BackupCodec 纯 JSON 编解码、BackupRepository：SAF 写/读、BackupModels @Serializable）/ 修改 `ui/screens/my/MyScreen.kt`（加「备份与迁移」分区：导出/导入按钮 + 二次确认 + 结果提示）/ 用 ActivityResult（CreateDocument/OpenDocument，rememberLauncherForActivityResult）/ `strings.xml`（只加新键）。
  - **T5b 云封装（代码完整，运行验证 blocked）**：`data/cloud/**`（新建 `CloudCredentials.kt` 密码派生纯函数 + SALT 提供器；`CloudBaseHttp.kt` signin/database commands EJSON；`CloudBaseGateway.kt` 实现 CloudGateway：白名单唯一出口 uploadNew + downloadAndMerge；`CloudWhiteList.kt` §4.2.1）；`test/.../data/cloud/**`（纯函数单测）。🔴 禁止改 ui/**、SyncOrchestrator。
  - **T5c 云/下行 UI 接线（T5a/T5b 后）**：`data/sync/SyncOrchestrator.kt`（云网关按 SALT 可用性选真实/Noop；接入 R1–R7 下行合并 best-effort）；`ui/sync/**`（云状态/恢复进度）；`ui/screens/my/MyScreen.kt`（数据同步区扩云状态 W-15）；`strings.xml`。
- **完成标准**：
  ① **T5a**：导出 JSON 含 schema 版本 + matches/level_stats/seasons/profiles 全量；SAF 存为 `.arco-backup.json`；清空/换机后导入恢复条数一致；导入按主键 upsert（以文件为准覆盖同主键、不删文件外记录），🔴 必须二次确认；损坏 JSON 有错误提示不崩；真机亮/暗验收。
  ② **T5b**：密码派生 `base32(HMAC_SHA256(SALT,gameUid)).take(32)` 确定性（同输入同输出、跨设备一致）单测；白名单 FORBIDDEN_KEY_PATTERN 命中 stoken/ugc_token/password 等抛异常、正常字段放行；EJSON find/insert/update 命令拼装单测；SALT 缺失时 gateway 报告 disabled（不抛）；无 SALT 时不做任何外网调用。
  ③ **T5c**：有 SALT 才静默登录并启用云；下行只追加不覆盖不删（§5.6 三铁律）；云 disabled 时按 W-15 文案 + 导出/导入兜底；下行失败不阻塞。
  ④ 主代理亲跑 `testDebugUnitTest`（37+新增）全绿 + assembleDebug；**云现场 4 验证若 SALT 仍缺则显式标 blocked，不得谎称完成**。
- **验收方式**：主代理独立复算；T5a 必须真机完成；T5b 单测；云真实验收看 SALT 是否到位
- **派单文件**：`.task/dispatch/T5a.txt` · `T5b.txt` · `T5c.txt`
- **探针**：`.task/progress/T5a.md` · `T5b.md` · `T5c.md`
- **状态**：🔄 doing（2026-10-08，T5a∥T5b 派发中；云现场验证 blocked）

---

### T7 · M7 无感保活（WorkManager 后台周期 + stoken 寿命实测 + 规格 §3.4）

- **档位**：2 档；**依赖顺序**：T7a（后台保活代码 + 任务D）→ 主代理真机验收；T7b（stoken 每日探测）与 T7c（规格文档）由主代理并行推进，互不阻塞
- **子任务独占文件（T7a）**：
  - `app/build.gradle.kts`（加 `androidx.work:work-runtime-ktx:2.10.2`）
  - 新建 `app/src/main/java/com/gimw/arco/data/keepalive/**`（KeepAliveWorker + 排程/取消）
  - `app/src/main/java/com/gimw/arco/ui/login/AppGate.kt`（登录成功/已有登录态冷启动幂等排程；最后账号登出取消）
  - `app/src/main/java/com/gimw/arco/data/auth/AuthManager.kt`（仅任务D：死代码收尾）
  - 新建 `app/src/test/java/com/gimw/arco/data/keepalive/**`
  - 🔴 禁止改：AndroidManifest、strings.xml、§9 文案总表、其他 UI
- **参照物（绝对路径）**：
  - `D:\AndroidStudioProjects\GIMW\app\src\main\java\com\gimw\app\data\sync\OwnRecordsSyncWorker.kt`
  - `d:\AndroidStudioProjects\Arco\app\src\main\java\com\gimw\arco\data\sync\SyncOrchestrator.kt`（`get(context)` 单例；`sync(force=false)`）
  - 派单全文落 `.task/dispatch/T7a.txt`（含红线）
- **完成标准（全部满足才算完成）**：
  ① **静默性可机器判定**：`git diff` 中 strings.xml/§9 无新增；无新增 Toast/Snackbar/AlertDialog 调用点；Manifest 无新增 receiver/service/权限
  ② **排程**：真机 `dumpsys jobscheduler`（grep arco）可见周期任务，重启后仍在
  ③ **保活**：作废 ugc_token 后不做用户操作，下次冷启动自动恢复，无重扫提示/错误态
  ④ **单测**：既有 96 个全绿 + 新增覆盖「后台失败不外抛、不影响主流程」
  ⑤ 真机亮/暗截图 + logcat；探针 `.task/progress/T7a.md`；commit 前缀 `M7:`
- **验收方式**：主代理独立复算（dumpsys/DB/logcat/单测亲跑）；不采信子代理自述
- **派单文件**：`.task/dispatch/T7a.txt`
- **探针**：`.task/progress/T7a.md`（T7b：`.agent_work/kv_capture/stoken_watch.md`）
- **状态**：✅ done（2026-10-08）。证据：99 单测全绿（96+3，主代理亲跑 XML 计数）；release 装机；jobscheduler 周期任务真机可见，24h/CONNECTED/EXPONENTIAL 30m。🔴 MIUI V12 重启持久化已解决：框架开机剥除直设的 op10008，正确路径=以 root 直调 permmgr provider 方法 6（permission 0x4000、action=3、flags=1），授权落 MIUI 自有 active 库；另部署 Magisk `/data/adb/service.d/99-arco-autostart.sh`（dex `/data/adb/arco/grant.zip`）每次开机重放，三次重启复证：op=allow、任务自动重排 RUNNABLE。Worker 真机实跑：4.3s 真实同步 SUCCESS、lastSuccessAt 回写。亮/暗截图齐。T7b 探测首日 rc=0，持续观测 ≥7 天

---

### T8 · 我的页改版 + 检查更新（Windows 版本轮仅评估，完整移植后续单开）

- **范围裁决（用户 2026-10-08）**：本轮只动「我的」页相关；移除赛季=仅移除我的页赛季卡片，同步/备份卡片同理，其余页面（赛季管理页、首页）不动。Windows 只出可行性评估。
- **档位**：2 档；T8a（我的页）与 T8b（更新数据层）文件不相交可并行；T8c（关于页+弹窗）依赖前两者
- **T8a 独占文件**：
  - `app/src/main/java/com/gimw/arco/ui/screens/my/MyScreen.kt`
  - `app/src/main/java/com/gimw/arco/ui/navigation/ArcoNavHost.kt`（仅去 onManageSeasons 实参）
  - 删除：`ui/screens/my/backup/BackupViewModel.kt`、`data/backup/**`、`src/test/.../data/backup/BackupCodecTest.kt`
  - `app/src/main/res/values/strings.xml`（仅删 grep 确认全工程零引用的串）
- **T8b 独占文件**：新建 `data/update/**` + 其测试；新建 `data/local/entity/AppVersionEntity.kt`、`dao/AppVersionDao.kt`；`data/local/ArcoDatabase.kt`（v1→v2 + Migration，禁 destructive）
- **T8c 独占文件**：`ui/about/AboutScreen.kt`；新建 `ui/update/**`；`ui/login/AppGate.kt`；`strings.xml`（T8a 完工后）
- **参照物（只读绝对路径）**：
  - 账号卡：`D:\AndroidStudioProjects\GIGI\app\src\main\java\com\gigi\tcg\ui\screens\my\MyRoute.kt`（SectionCard/AccountRow 48dp/Divider/AddAccountRow/LogoutRow）
  - 更新检查：`D:\AndroidStudioProjects\GIGI\app\src\main\java\com\gigi\tcg\data\github\**`（镜像回退 + 版本比较纯函数）
- **完成标准（全部满足）**：
  ① 我的页只剩：账号管理卡（GIGI 同款结构）+ 关于入口卡；同步/赛季/备份三卡消失
  ② 关于页只剩「作者」「检查更新」两行；版本说明只有版本号
  ③ 启动自动检查更新：有更新→对话框（链接按当前平台过滤，系统浏览器打开）；无更新→仅短提示；失败静默不崩不踢下线
  ④ DB v2 迁移真机不丢数据（升级后场次仍为 100）；版本信息落 app_version 表
  ⑤ 全单测绿（删除 backup 测试后总数相应变化）；真机亮/暗截图；commit 前缀 `T8:`；子代理报告 ≤200 字
- **派单**：`.task/dispatch/T8a.txt`、`T8b.txt`、`T8c.txt`；**探针**：`.task/progress/T8a.md` 等
- **状态**：✅ done（2026-10-08）。实现 commit：`72b7f5a`（我的页）→`4c91ce6`（更新数据层+DB v2）→`7c79f21`（开机自启）→`ed7e4fb`（关于页+弹窗）→`83c2a33`（debug 共存+注入器）。主代理真机独立复算：旧包 DB v1→v2 迁移 **101 场完整**；共存包冷启动直接进主页；更新弹窗自动弹出（Windows 链接被平台过滤隐藏）、点击调系统浏览器打开 GitHub；关于页手动触发同弹窗；manifest 改 0.1.0 后仅「当前已是最新版本」Toast；亮/暗截图齐；**113 单测全绿**。场次口径澄清：近 7 天窗口 100 + 窗口外 1 = 101。Windows 版：仅完成可行性评估（CMP 1.8 + Room KMP），完整实现后续单开。
  - 🔴🔴 **铁律入库**：① debug variant 固定，不许再切；② debug 走共存包 `applicationIdSuffix=.debug`；③ 禁止卸载用户已登录的包（Keystore 密钥卸载即销毁）；跨包登录态只走 DebugCredentialInjector export/import。

---

### T9 · 游玩页改版 + 逐局记录新页 + 天分界

- **档位**：3 档；阶段 P0–P8（见 [T9-实施计划.md](../T9-实施计划.md)）；设计见 [T9-游玩页改版与逐局记录-设计.md](../T9-游玩页改版与逐局记录-设计.md)
- **完成标准（全部满足才算完成）**：
  ① 全单测绿（113 + 新增）；② 真机 2162f16c 亮/暗截图覆盖全部改动页与逐局页 peek/展开/详情；③ 云端视图 arco_public_games 创建并真机验证可查；④ .task 看板/PITFALLS/事件总表更新
- **派单**：`.task/dispatch/T9a.txt`·`T9b.txt`·`T9c.txt`·`T9e.txt`·`T9f.txt`；**探针**：`.task/progress/T9.md`、`T9a–T9f.md`
- **状态**：✅ done（2026-10-08）。P0–P8 全部主代理闸门通过：18 XML/165 用例全绿、lint 0 error（启用核心库脱糖消除 118 NewApi）、release 已签名（16.9MB）；真机 2162f16c 亮/暗验收：对话框/总览/趋势/节奏/逐局 peek+palette+选天+详情/天分界切换/关于全清单；DataStore 杀进程持久化通过；云端视图 arco_public_games 已建并 PostgREST 验证。主代理验收修复：展开高/注解（4282313）、删残留脚注+详情 Surface 底板（6fa4497）。

---

## 4. Git 历史（关键节点，只记里程碑与回退）

| commit | 内容 | 备注 |
|---|---|---|
| `1d0f480` | 建仓基线：规格 v1.7 + `.task/` 工具链 + 执行提示词 + `.document/` 证据 + 复用探测脚本 | 208 文件；**一切从此点起可比对** |
| `2ade700`（及 T1a/T1c 各 commit） | ✅ **M0 完成**：工程骨架/主题/导航/登录墙/多账号 UI | 详见 T1 区块状态行；release keystore 已生成、真机已装 release 包 |
| `83a794d` → `b008152` → `39e4f0a` → `c9dc43a` | ✅ **T10 完成**：图表坐标框架/登录二维码保存与删除/天分界撑宽与忽略完成对局/逐局卡片详情精简 | 172 用例、lint 0 error；设计文档 D5·§6.2·D7 同步标注 |

**回退方法**：`git revert <hash>` 优先；**禁止** `git reset --hard` 抹掉他人提交。
**禁止**：`git push --force`、跳过 hooks、提交 `session.json` / `arco_release.keystore`。

---

## 5. 事件 ID 与探针命名约定

- 任务 ID：`T<n>`（主链）、`T<n><字母>`（并行分支，如 `T3a` / `T3b`）。
- 派单：`.task/dispatch/<ID>.txt`（**先落盘再传入**，便于换通道秒级接手）。
- 探针：`.task/progress/<ID>.md`（开工写 `doing`，每小步更新，收工写 `done`）。
- 子代理日志：`.agent_work/<ID>.log`（**已 .gitignore**）。
