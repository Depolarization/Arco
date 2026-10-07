# Arco · START-HERE（🔴 开工必读 · 每次新会话 / 每次上下文压缩后的第一件事）

> 本文件是**长任务的唯一接续入口**。它不是摘要，是**权威入口**。
> 🔴 **任何新会话、任何上下文压缩后接手，第一动作 = 读本文件；第二动作 = 更新「进度看板」再动手。**
> 进度看板与实际不一致时 → **以 `git log` / `git status` / 产物文件的实际状态为准**，并**立即修正本文件**。

> 相关文件：`ARCO-执行提示词.md`（委派说明书，由用户粘贴给主代理）·
> `ARCO-产品设计规格.md`（唯一权威规格）· `.task/DOC-INDEX.md`（材料路由）·
> `.task/PITFALLS.md`（踩坑总账）· `.task/任务清单-main.md`（协调文件）· `.task/SUBAGENT_HANDBOOK.md`（子代理必读）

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
| 包名 | **`com.gimw.arco`**（`namespace` = `applicationId`；Arco 是 GIMW 大项目的一部分；**装机后不可改**） |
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

---

## 3. 进度看板（🔴 **每次开工先更新这里，再动手**）

| 期 | 内容 | 状态 | 证据 / 备注 |
|---|---|---|---|
| — | **git 基线** | ✅ 已建立 | 基线 `1d0f480`；**当前 HEAD 见 `git log`**（M0 收尾时更新）；开工前发现工作区规格被旧草稿覆盖，已 `git stash` 备份（stash@{0}）并恢复定稿 v1.7；**每个任务区块一个/多个 commit** |
| — | 产品设计规格（权威文档） | ✅ **v1.7 定稿** | `ARCO-产品设计规格.md`（2098 行） |
| — | 数据能力取证（接口 / KV / 头像） | ✅ 完成 | `.document/evidence/kv_capture/`（90 个文件 + README 索引） |
| — | 决策点 | ✅ **18/18 闭合**（9 已裁决 + 9 默认生效） | 规格 §10 |
| **M0** | 工程骨架 + 主题 + 导航（2 项）+ 登录墙 UI + 多账号 UI + **生成 keystore** | ✅ **已完成（2026-10-07）** | T1a 骨架/T1c 导航账号UI/T1d 登录墙 + T1-smoke 13 项全过；debug+release 清构建成功；release 经 root 装机；详见各探针 |
| **M1** | 鉴权 + 网关 + protobuf + Room（6 表）+ 同步编排 | ✅ **已完成（2026-10-08 真机验收通过）** | T2a Room/T2b auth/T2c gateway/T2d sync 编排/T2e 登录接线；提交链 `12f5d64`→`5f34678`（HEAD 见 git log）。真机实测：扫码登录拿 ugc_token；首同步 **93 条**（当时窗口值）写入，四态 WIN39/LOSE38/FINISHED15/UNFINISHED1；E6 头像昵称 Oscuro 入库；**重放 0 新增=幂等**；断网启动进主页不崩、数据可读；重装保留数据。另修刷新按钮失败态禁用缺陷 |
| **M2** | 真机取证 | ✅ 已提前完成 | D-01 键名 / D-02 四态映射（规格 §10.1） |
| **M3** | 分析层（纯函数 + 单测）+ 首页四分区 + 图表 + `ArcoAvatar` | ✅ 完成（2026-10-08） | 25 单测全绿（真实 bin 15 例逐字命中 §8.3 + 边界 10 例）；首页四分区真机亮/暗验收过：101 条 48.2%/40·43/−3/KDA2.07，图表/连段/逐局全对；ArcoAvatar 五态兜底完备 |
| **M4** | 公告与赛季捕获（A1–A9）+ 时间窗口/赛季选择器 | ✅ **完成（2026-10-08 真机亮/暗验收）** | T4a 数据层（公告HTTP/HTML纯解析/A1–A9/S6接线，37单测）；T4b 赛季管理页+窗口条赛季预设。真机在线捕获「霄练赛季」ann_id21900：准备09/23~09/24、游玩09/24 10:00~11/03 03:59、展示11/03~11/04 逐字命中基准；默认窗口规则①自动切赛季全程；手选游玩期持久化（重启恢复）；主代理修复空态 ready 未置位缺陷（commit 53389c1） |
| **M5** | CloudBase 接入 + 云账号静默登录 + 跨设备下行 + 导出/导入 + `profiles` + 我的页②③ | 🔄 进行中（2026-10-08） | **T5a ✅ 导出/导入已真机亮/暗验收**：导出备份经 SAF 落 Downloads，文件核对 matches101/levelStats6/seasons1/profiles1、无凭据泄漏；导入经 SAF 选文件→二次确认（显示各表条数）→落库成功（B16：该机「下载内容」根列目录故障，走侧边栏内部存储根）。**T5b ✅ 云封装收工**：凭据派生（Base32 RFC4648 自实现/HMAC-SHA256/take32/空盐拒）、白名单出口、CloudBaseHttp/Gateway、33 云单测；提交至 `461dfeb`。全工程 **74 单测全绿**（主代理 `--rerun-tasks` 亲验）。**T5c ⬜ 未派发**（SyncOrchestrator 接入 + R1–R7 下行合并）。🔴 云现场验证仍 blocked（SALT 未配置 + 不支持纯账密静默注册） |
| **M6** | 关于页 + 文案走查 + 空/错态补全 + 真机冒烟 | ⬜ 未开始 | |

**v1 范围 = M0–M6 全部**（规格 §11.1）。**「完成」的定义 = 规格 §11.2 全表通过 + 真机（Redmi K30 5G）证据齐备 + 与设计稿无可见差异。**

---

## 4. 在跑的子代理（🔴 每次派发/收工都要更新；上下文压缩前必写）

| 任务 ID | 通道 / 模型 | pid | 独占文件 | 探针 | 状态 |
|---|---|---|---|---|---|
| — | — | — | — | — | ✅ **当前无在跑子代理**（T5a/T5b 均已收工并独立复算；下一步派发 T5c） |

> 🔴 M5 云现场 4 验证 blocked：ARCO_CLOUD_SALT 全级未配置 + CloudBase 不能纯用户名密码静默注册（signup 501/error_code12）。T5a/T5b 已收工（T5a 真机验收、T5b 云封装 33 单测），T5c 待派发。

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
| CloudBase Android SDK 的依赖坐标与 API 名 | 🔴 **未验证** —— 施工时查腾讯云官方文档，并按规格 §12.5 现场验证 4 件事后回报 |
| `f2 = 3 → 未完成` | 🟡 排除法推定（不阻塞）；游戏内看一眼 `2026-10-05 23:36` 那局即可坐实 |
| 应用正式图标 | 🟡 待用户给设计稿；M0 先用纯几何占位矢量图 |
| 真机 root / 调优 | 🟡 若需按 `android-adb-testbed-tuning` 调优（ACC 充电上限等）再动手，**未确认前不要改真机设置** |

**当前没有任何阻塞开工的事项。**
