# Arco · 项目长期记忆（curated）

> 工程 `D:\AndroidStudioProjects\Arco` —— 千星奇域「元素战争：猛弓」端外数据平台（Android + Windows 桌面）。
> 权威：**`ARCO-产品设计规格.md`**（v1.8）。**过程细节一律查日流水 `.workbuddy-ai/memory/2026-10-*.md` 与工程文档，本文件只留跨会话有效的约定/纪律/已定论事实。**
> Windows 移植全过程见 `ARCO-Windows版移植-最终报告-2026-10-17.md`（附录 A = 最新 P0 修复）；当前状态见 `.task/autopilot-state.md`。

## 权威层级
```
用户最新指令 > ARCO-产品设计规格.md（唯一权威）> .document/ > GIGI/GIMW 等外部标杆
```
🔴 引用外部标杆前先问「本工程对此是否已有决策」，有则不得覆盖；🔴 **代码可移植 ≠ 设计可移植**（GIMW 代码可复用，其产品设计与本工程无关）。

## 硬约束（用户明确交代）
- 只做猛弓一个关卡（`level_id = 7027512957`）；默认 `cn_gf01`；不做 i18n / 系统通知。
- 包名 `com.gimw.arco`（🔴 装机后不可改）；构建 JDK 21 `C:/Users/oscur/.jdks/ms-21.0.12.1`。
- DB **不存登录凭据**、**存玩家全量游玩历史**、**跨设备自动同步一份到本地**。
- **头像必须用千星头像**（禁米哈游/大世界头像）。
- 签名口令**只从环境变量**读（`ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`/`ARCO_KEY_ALIAS`，**无回退**）；keystore **不入 git、必须另存备份**。
- 关于页反馈 = B 站 `https://space.bilibili.com/560719483`（`ACTION_VIEW`，禁 WebView）。
- 🔴 release 必开 R8 混淆 + 资源裁剪（Android 4.28MB / 桌面 release 4.31MB）。

## 两条取证纪律（血的教训）
1. 🔴 **机制级结论必须先读权威文档**，不得从邻近代码/局部现象推断（`grep` 到的是实现片段，机制写在文档里）。
2. 🔴 **否定性结论的举证责任远高于肯定性结论** ⇒ **没有 ground truth 时写「未定」，不写「已证伪」**。
   （实例：v1.4「`f1` 不是性别枚举」被 GT 推翻；T16 无 SIM = 「未测」不是「Supabase 不通」。）

## 已验证关键事实（可直接用）
- 数据能力：E1 `levels/game_records`（**必须 `f2=2`**，仅近 ~30 天逐局）· E2 `levels/play_time`（全历史累计秒）· E3 `levels/collection/list`（累计局数，**仅收藏关卡**）· E6 `creator/home_info`（uid → 千星昵称 + 头像）。
- **留存窗口 ≈30 天，无翻页可突破 ⇒ 每次打开必须同步落库**（只追加，按 `(gameUid, levelId, playAt)` 去重）。
- 结果四态：记录级 `f2` = 1胜/2负/3未完成/**缺省=完成**。kv 键名 `击杀`/`阵亡`/`助攻`（取 kv 的 `f2`；`f3` 恒为 `"3"`，不参与计算）。
- 头像：`creator/home_info` 的 `f4.f4 = {f1,f4,f5,f6}`，优先级 **`f4`/`f5`（自定义图）> `f1`**；`f1` = 900001男/900002女/**900003 官方占位图**；三图**必须内置进 App**（接口不下发）。
- 鉴权：扫码 → `stoken`（≥5 天）→ `binding/api/genAuthKey` → `ugc_token`（48 字符，与 `device_id` 强绑定）；**纯服务端，不开游戏**。
- 🔴 **ID 命名空间（已实测定论）**：`creator/home_info` 吃 **game_uid**；米游社 `wapi/getUserFullInfo` 吃**社区 aid**；两套**无映射** ⇒ 千星昵称/头像只能走 `creator/home_info`。

## 可复用资产
- **GIMW** `D:\AndroidStudioProjects\GIMW`：鉴权链 / `DsSigner` / `GatewayClient` / ProtoCodec / Room / SyncWorker。
- **GIGI** `D:\AndroidStudioProjects\GIGI`：导航骨架 / 主题（禁动态取色）/ 扫码登录墙 / 多用户管理 / 关于页。
- 取证 `.agent_work/kv_capture/` + 证据 `.document/evidence/kv_capture/`；云侧 SQL 本地验证 `.agent_work/cloud_probe/`。

## 工程卫生
- git 基线 `1d0f480`；每区块完成即 commit；**`git log` 是进度的最终 ground truth**（看板与它冲突时以 git 为准）。
- 🔴 **commit 前自检必须输出空**：`git diff --cached --name-only | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"`
- `session.json`/`device_id.txt`/keystore **永不入库**；`.agent_work/` **选择性**入库：脚本 `*.py` + 结论 `*.md` 入，产物 `out/`、日志、凭据不入。
- 真机 Redmi K30 5G（adb 序列号 `2162f16c`）；🔴 **adb 不在 PATH**（`~/AppData/Local/Android/Sdk/platform-tools/adb.exe`）；MIUI 装机走 push + `su -c 'pm install -r --user 0'`。
- **本机坑**：无 `strings`（`strings|grep -c` 静默返 0 = **假阴性**，用 Python `bytes.count()`）；Windows 原生 Python 不认 MSYS `/tmp`（用 `cygpath -w`）；**PowerShell `$pid` 是只读变量**、**禁止从 bash 调 powershell**。

### 混淆/打包三铁律
1. 🔴 **混淆是否生效只能查产物**：① `mapping.txt` 里目标类真改成短名 ② dex 里原类名字串真消失。「配置写了/任务执行了/构建成功」三个都不是判据。
2. 🔴 **AGP 8.4+ 不混淆 debuggable 变体**（静默禁用只给警告）⇒ 要在 debug 验混淆必须同时 `isDebuggable=false`（仅冒烟，验完回滚）。
3. 🔴 每次发版归档 `mapping.txt` 到 `.agent_work/mapping/`（不入库）+ 混淆包真机全链路冒烟。

## Windows 桌面端（2026-10-16/17 收口）
- 架构：`:app`（壳 2 + 不移植清单 15 = 17 文件）· `:shared`（commonMain/jvmSharedMain/androidMain/desktopMain）· `:desktop`（应用壳）。
- 🔴 **jlink 精简运行时 ≠ 完整 JDK**：`:desktop:run` 走完整 JDK ⇒ **永远绿、复现不了运行时的坑**；W9 的 harness 只跑 `--screenshot`（不碰 DataStore）也绿。
  ⇒ **凡改动 runtime 模块集，必须用打出来的 ZIP/exe 复验，不许用 `gradlew run` 代替。**
- **回归闸** `.agent_work/verify_runtime_modules.py`（读 `runtime/release` MODULES + 扫 `app/*.jar` 的 JDK 类引用，缺模块即 exit 1 并指出肇事 jar；纯 Python 零依赖可 offline 跑）。
- **已修 P0（2026-10-17）**：`nativeDistributions { modules("jdk.unsupported") }` —— compose 插件 1.8.2 的 jlink 默认清单不含该模块，而 DataStore/protobuf-lite 与 kotlinx-coroutines 引用 `sun.misc.Unsafe` ⇒ 自动登录路径 `NoClassDefFoundError` ⇒ 弹 AWT `Error` 对话框即崩。细节见 `memory/2026-10-17.md` + 最终报告附录 A。
- **打包命令（🔴 必须带 offline 与排除项，否则 :downloadWix 会连 github 超时）**：
  `./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix`
- 桌面数据目录 `%APPDATA%\Arco`（读 `System.getenv("APPDATA")` ⇒ **可用隔离 APPDATA 做无头复现**）；凭据 DPAPI（整文件失败一律 fail-fast，不降级伪造「未登录」）；头像走 OkHttp+skia（不引 Coil 3）；`device_id` 生成规则与 Android 逐字一致。
- **改版本必须动 3 处**：`app/build.gradle.kts` defaultConfig（权威）· `PlatformEnv.desktop` 的 `DESKTOP_VERSION_*` · `desktop/build.gradle.kts` 的 `arcoVersionName`（影响 ZIP 目录名）。
- 无头崩溃检测 `.agent_work/detect-crash-dialog.ps1`（EnumWindows 找 `SunAwtDialog/Error`）；凭据注入 `:desktop:run --args="--inject-credential <session.json>"`（走与扫码完全相同的 `AuthManager.login()`）。
- 🔴 **发版交付铁律（用户 2026-10-17 明确要求）**：每次打完 Windows 包，**必须**把
  `desktop/build/compose/binaries/main/app/Arco/`（解包目录，双击 `Arco.exe` 即跑）与
  `desktop/build/greenZip/Arco-1.0.0-windows-x64.zip`（日期化改名 `…-<YYYYMMDD>.zip`）
  **各拷一份到 `C:\Users\oscur\Desktop\Arco-Windows\`**。桌面只留这一处作为「最新可测版」。
- 🔴 **启动桌面版**：从 Git Bash 用 `cmd //c start` **静默无效**（参数被吃）；用 PowerShell 工具的
  `Start-Process -FilePath <exe> -WorkingDirectory <dir>`（独立进程、跨轮存活）。bash `./Arco.exe &` 仅临时调试用（会话结束即回收）。
- 🔴 **判断在跑的是新版还是旧版必须看进程 Path**，不能看窗口标题（新旧都叫 `Arco`，`find_win()` 只取第一个）。
- 🔴 **`ui_probe.py` 的截图是「屏幕截屏」不是「窗口捕获」**（`GetDC(0)`+`BitBlt` 屏幕矩形），
  点击是 `SetCursorPos`+`mouse_event` 绝对坐标 ⇒ 当前实现必须前台；要真后台化需换
  `PrintWindow(PW_RENDERFULLCONTENT)` / DWM 缩略图 + `PostMessage(WM_LBUTTONDOWN/UP)`（客户区坐标 + `SWP_NOACTIVATE`）。

## 云侧（T13–T16，已收官）
- 权威链：`ARCO-云侧安全加固方案.md`（威胁模型/分期）→ `ARCO-云侧P0加固-执行清单.md` → `.agent_work/p0-hardening.sql`（幂等·可回滚·自带测试）。
- **换 Supabase**：`project_ref = auvlvmmvelfdovwbhlvv`（东京 region 创建后不可改）；安全模型 = RLS + 语句级触发器 + CHECK，服务端代码 0 份（App 直连 PostgREST）。
- 🔴 **RLS 一律用 `current_setting('request.jwt.claims',true)::json->>'sub'`，不用 `auth.uid()`**（后者返回 uuid，类型不符）。
- P0 = 纯 SQL 三档闸：单次 ≤500 · 每用户 ≤50000 · 全表 5,000,000 · `raw_kv` ≤4096B · `cloud_uid` 复合索引；🔴 **故意不加每分钟限流**（正常使用绝不能触发）；`arco_seasons` 无 cloud_uid 是已知缺口。
- **免费档可持续**（DB 12–14% / egress 0.8–5.6% / MAU 0.4%）；🔴 **egress 按组织累计不按项目**；真正风险是 7 天低活跃暂停 ⇒ keepalive workflow 在线；仓库 `Depolarization/Arco` 🔴 **必须保持 public**（App 更新检查四镜像依赖）。
- 🔴 **数据可见性 ground truth(2026-10-18 实测)**:表 `arco_matches` RLS **own-only**;「公开 matches」= **视图** `arco_public_games`
  (`SELECT play_at,game_uid,result_raw FROM arco_matches`,**普通视图非 security_invoker ⇒ 绕过 RLS**,anon 可全量读——同玩者功能的数据源,
  也是端外天梯服务端算分的合法输入;隐私取舍待用户裁决)。公开表仅 `arco_seasons`(read=true)。
- 段位分为纯函数模拟(domain/rank):WIN+80 / LOSE(<800 保 0,否则 -20)/ UNFINISHED -80 / 其他 0;首季 1100、后续季 locate 继承;
  **只需 胜负+时间 ⇒ 服务端 SQL 化成本极低**(天梯方案 B 的依据)。
- MCP `execute_sql` 多语句只回**最后一条** ⇒ 验中间结果用 DO 块 + `RAISE EXCEPTION` 把数字带进异常消息（异常即回滚 = 零污染线上测试法）。

## 🔴 工作量估算纪律（2026-10-16 因 Windows 移植估算偏差而立）
1. 🔴 **禁止用「文件数」当工作量代理** —— 工作量 = **平台能力数 × 每能力实现成本**。
2. 🔴 **抽样结论必须标样本量**；「只有 N 个」这类否定性结论必须**全量 grep 举证**。
3. 🔴 **兼容性结论 ≠ 工作量结论**，不得混写在一句话里。
4. 🔴 估算与汇报必须**分「搬迁 / 重构 / 新开发」三档**；任务含「平台侧本来不存在的实现」时必须先单独量化并前置告知用户。
5. 文档里的乐观结论若被推翻，**必须显式作废并留痕**（含当时的错误推理）。

## 九、桌面端两类打包坑（2026-10-17 第二轮用户实测定论）

1. 🔴 **androidx `*-jvmstubs` 桩家族**（navigation-compose JVM 变体拖入 compose 1.7.2 全家桶）会以「同包同签名顶级函数」静默遮蔽 CMP 真实现（`Path_commonStubsKt` vs `SkiaBackedPath_skikoKt`），编译零告警 ⇒ 打包运行时 NoClassDefFoundError。已在 :shared 排除 `ui-graphics-jvmstubs` + `navigation-compose-jvmstubs`。**回归闸** `.agent_work/verify_no_stub_bindings.py`（包内任何 *_commonStubsKt 引用=exit 1）；与 `verify_runtime_modules.py` 双闸必须双绿才准发布。
2. 🔴 **CMP 桌面窗口「dp」== AWT 单位 1:1**（反编译 Windows_desktopKt.setSizeImpl 实证：dp roundToInt 后裸喂 setSize；show 走 pack ⇒ frame=state+insets~37 单位）。**minimumSize 也同空间**（×density 会把窗宽撑大——已修）。窗口尺寸决策必须在 `rememberWindowState` **之前**定死：show 后改 state/setSize 都会被打回（实测×3），`setPosition` 例外会生效。修 = `clampedDefaultSize()` ≤ maximumWindowBounds×0.9。
3. 打包命令固化：`./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix`（--offline 下 downloadWix 连 onlyIf 都会炸，必须 -x）。

## 十、GitHub 双线拓扑与「上线」判据（2026-10-18 热度停摆取证得出）

- 🔴 **仓库 `Depolarization/Arco` 是「双线拓扑」**：远程 `main` = **运维线**（`45d544f` 起：`update.json`/`arco-update.json` 分发清单 + keepalive/capacity/heat 三个 workflow，**源码不入库**）；本地 `master` = **源码线**（`1d0f480` 起）。两线**无共同新提交、永不相交** ⇒ 🔴 **推 workflow/清单必须从 `origin/main` 开分支再 push，绝不把 master 推上 main**（会毁掉 App 更新检查四镜像）。
- 🔴 **「已上线」的判据 = `GET /repos/.../actions/workflows` 里真有的东西**；本地 commit 不算。实例：`heat-sample.yml` 10-15 19:38 提交后**从未推送**（本地 10-14 后停推；workflow 缺 `workflow` scope 的 token 双通道被拦）⇒ 热度采集一天都没跑过，10-15 那条 `source=gh` 实为当日 curl 手动验证（比提交早 2 分钟）。
- 🔴 **本机 GitHub token scopes = `gist,read:org,repo`，无 `workflow`** ⇒ git push 与 Contents API（返 404）都改不了 `.github/workflows/`；同 token 传普通文件 201 ⇒ scope 拦截铁证。解法：用户 PAT（`repo`+`workflow`）或网页上传。
- 热度表 `arco_level_heat`（supabase `auvlvmmvelfdovwbhlvv`）：RPC `arco_sample_heat(p_hot,p_good,p_raw_hot,p_raw_good,p_source)` 幂等 upsert（PK=level_id+sampled_day，**DB 时区 UTC ⇒ current_date 比北京晚一天边界**）；读 `arco_heat_series(p_days)`。官方源 `POST bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info`（免登录，当日实测 2895/68%）。10-18 起待 workflow 上线恢复自动采集；10-16 数据永久缺失（官方只给当前值）。
- 🔴 **PostgREST void RPC 成功 = HTTP 204 不是 200** ⇒ workflow/脚本判据必须 `200|204` 都收（热度采样首跑即踩：数据已入库却报 failure）。
- 热度 workflow `arco-heat-sample`（2026-10-18 00:52 起绿）：每日 05:05 UTC；海外 runner→bbs-api 偶发超时已加 3 次重试；出错先看 Actions 日志的 `retcode=`/`RPC HTTP=` 两行。
- GH Actions 定时在延迟几分钟~数小时内均属正常（实测 capacity-report  cron 05:00 UTC → 实际 09:07 UTC 也 success），判活看 `conclusion` 不看 `run_started_at`。

## 十一、KMP 移植后的「双端都必须真机验证」铁律（2026-10-18 装机实测立）

- 🔴 **桌面端冒烟 ≠ Android 端没问题**。Win 移植（W1–W9）全程只冒烟了桌面，Android 端 release 包**从未装机** ⇒
  W5d/W5b 把共享层工厂调用搬成无参（`SyncOrchestrator.get()` / `AppVersionRepository()`）时，
  androidMain 两个 actual 的 `require(context is Context)` 成了潜伏崩溃弹（W7 给其余 7 个工厂都加了
  `appContextOf` 容错，唯独 `SyncOrchestrator.android` / `ArcoDatabase.android` 漏网）。
  修法 = 对齐 `appContextOf(context)` 范式（传了用传入的、没传用 ArcoApp 装的 applicationContext）。
- 🔴 **装机首启必查 `logcat -b crash`**，「pm install Success」不等于能启动；崩溃堆栈是混淆名时用
  当次 `app/build/outputs/mapping/release/mapping.txt` 反混淆（类行 `orig -> obf:`），一次命中。
- 装机纪律：Git Bash 下 adb 一律带 `MSYS2_ARG_CONV_EXCL="*"`（否则 `/data/local/tmp` 被 MSYS 改写，push 假成功）。
