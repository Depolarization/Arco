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
| T2 · M1 鉴权 + 网关 + protobuf + Room(6 表) + 同步编排 | §11.1 M1 / §4 / §5 | 🔄 doing（2026-10-08；T2a∥T2b 先行 → T2c → T2d） |
| T3 · M3 分析层（纯函数 + 单测）+ 首页四分区 + 图表 + `ArcoAvatar` | §11.1 M3 / §6 / §8.3 | ⬜ pending |
| T4 · M4 公告与赛季捕获 + 时间窗口/赛季选择器 | §11.1 M4 / §7 | ⬜ pending |
| T5 · M5 CloudBase + 跨设备下行 + 导出/导入 + 我的页②③ | §11.1 M5 / §4.2 / §5.6 / §12.5 | ⬜ pending |
| T6 · M6 关于页 + 文案走查 + 空/错态 + 真机冒烟 | §11.1 M6 / §9 | ⬜ pending |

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
- **状态**：🔄 doing（2026-10-08）

---

## 4. Git 历史（关键节点，只记里程碑与回退点）

| commit | 内容 | 备注 |
|---|---|---|
| `1d0f480` | 建仓基线：规格 v1.7 + `.task/` 工具链 + 执行提示词 + `.document/` 证据 + 复用探测脚本 | 208 文件；**一切从此点起可比对** |
| `2ade700`（及 T1a/T1c 各 commit） | ✅ **M0 完成**：工程骨架/主题/导航/登录墙/多账号 UI | 详见 T1 区块状态行；release keystore 已生成、真机已装 release 包 |

**回退方法**：`git revert <hash>` 优先；**禁止** `git reset --hard` 抹掉他人提交。
**禁止**：`git push --force`、跳过 hooks、提交 `session.json` / `arco_release.keystore`。

---

## 5. 事件 ID 与探针命名约定

- 任务 ID：`T<n>`（主链）、`T<n><字母>`（并行分支，如 `T3a` / `T3b`）。
- 派单：`.task/dispatch/<ID>.txt`（**先落盘再传入**，便于换通道秒级接手）。
- 探针：`.task/progress/<ID>.md`（开工写 `doing`，每小步更新，收工写 `done`）。
- 子代理日志：`.agent_work/<ID>.log`（**已 .gitignore**）。
