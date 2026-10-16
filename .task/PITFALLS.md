# Arco · 踩坑总账（PITFALLS）

> 🔴 **每条必须写「本可如何避免」** —— 只记现象是日记，记对策才是资产。
> 🔴 **同一个坑出现第二次 = 维护失败**，要重写那条记录（并说明为什么第一次的对策没生效）。
> 新增格式：`| 现象 | 根因 | 出处 | 本可如何避免 |`

---

## A. 取证 / 结论类（本工程已发生，代价最高）

| # | 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|---|
| A1 | 把 `uid 221445043` 在米游社查到「听露丫」写成"此人在米游社叫听露丫" | 🔴 **混淆两个 ID 命名空间**：米游社 uid = 通行证 `aid`；原神/千星 `game_uid` 是另一套，**无映射** ⇒ 查到了**同号的另一个人** | 规格 §C.7 / `probe_namespace.py` | 🔴 **看到"同一个人两处资料不一致"时，第一反应必须是"会不会根本不是同一个 ID 体系"，而不是"这是两套昵称系统"**。用**自己**的两个 ID 做对照实验即可 5 分钟定论 |
| A2 | v1.4 写"`f1` **不是**性别枚举"，v1.5 被 GT 推翻 | 🔴 **举证越级**：分布检验只能证「`f1` ≠ 三选一开关」，**推不出**「≠ 男女档」 | 规格 §2.7.2 | 🔴 **否定性结论的举证责任远高于肯定性结论** —— 说"不是 X"必须**排除所有候选假设**。**没有 ground truth 时写「未定」，不要写「已证伪」** |
| A3 | v1.3 由"`f1` 恰好 3 个值 + 头像恰好 3 种"推出「`f1` = 男/女/自定义」 | **取值个数吻合 ≠ 语义吻合** | 规格 §C.4 | 判枚举语义必须做**分组分布 + 内容实证**，不能只看值域大小 |
| A4 | 「不带 uid 查公告接口只有 4 条」⇒ 差点写成"赛季来源不可靠" | 参数不全（`getAnnList` **必带 `uid`**） | 规格 §2.3 | 🔴 **宣布"接口给不了"之前，先自检参数是否齐**（用户当场纠正过一次） |
| A5 | 曾把"K/D 统计倾向"当成 `f2` 是胜负的旁证，还举了"反例" | 个人 K/D 与团队占点玩法的胜负**无关**；核对后发现那个"反例"恰恰是正例 | 规格 §10.1 | 用**统计倾向**支撑枚举语义是弱证据；**必须等 ground truth** |

## B. 工程 / 工具类

| # | 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|---|
| B1 | `raw.githubusercontent.com` 在本机 DNS 解析失败（`getaddrinfo failed`） | 沙箱/网络环境限制 | 本次会话实测 | 需要 GitHub 原始文件时改用 `gh api` 或 `gh.exe`（见 skill `local-dev-env`），**别用 `curl raw.…`** |
| B2 | Grep 工具在 `C:\Users\oscur` 下报 `ripgrep exited with code 2`（`nul`、OneDrive 占位文件） | 非法文件名/云占位文件 | 本次会话实测 | 搜索时**指定具体子目录**，或改用 Python 扫描；不要对整个用户目录跑 ripgrep |
| B3 | `bbs-api.miyoushe.com` 一律 403 `Forbidden` | 🔴 **缺 `Referer: https://www.miyoushe.com/`**（不是缺签名） | `probe_holder2.py` 实测 | 米游社免鉴权接口撞 403 时，**先补 `Referer`/`Origin` 再怀疑鉴权** |
| B4 | 米游社 `getUserFullInfo` 忽略 `ann_id` 之类的过滤参数，一次返回全部 | 端点设计如此 | 规格 §2.3 | 这类"过滤参数无效"的端点，**客户端自行索引**，别指望服务端过滤 |
| B5 | 本地时间换算时给时间戳又 `+8h`，导致"活跃天数"算成 4（实际 5） | 🔴 本机 `time.localtime` **已经是 UTC+8**，再加 8 小时＝双重偏移 | 本次会话实测 | 一律用 `ZoneId.of("Asia/Shanghai")` / `timezone(timedelta(hours=8))` **显式指定**，禁止"依赖本机时区 + 手动偏移" |
| B6 | adb install 报 `INSTALL_FAILED_USER_RESTRICTED: Install canceled by user`（重试/pm install/改 installer 均无效） | MIUI 的「USB 安装」开关未开，系统层拦截，非确认弹窗 | 2026-10-07 T1 验收实测 | 真机已 root：`adb push xxx.apk /data/local/tmp/` 后 `adb shell "su -c 'pm install -r /data/local/tmp/xxx.apk'"` 直接成功；别再反复重试普通通道 |
| B7 | `adb shell input tap/keyevent` 报 `SecurityException: INJECT_EVENTS` | MIUI 未开「USB 调试(安全设置)」 | T1-smoke 实测 | 走 root：`adb shell "su -c 'input tap x y'"` / `su -c 'input keyevent 4'` |
| B8 | 构建报 `SDK location not found`（工程根无 local.properties） | 本工程不入库 local.properties | T1a/T1c 两次踩 | 所有构建命令显式带 `$env:ANDROID_HOME="D:/AndroidSDK"`（PowerShell），不要新建/依赖 local.properties |
| B9 | 首次 su 触发 MIUI toast「Shell 已被授予超级用户权限」盖住截图内容 | 授权提示覆盖在截图上 | T1-smoke 实测 | 涉及截图的流程：先空跑一条 su 命令完成授权，等 toast 消失后再正式截图 |
| B10 | 测试里手写日期，一部分斜杠一部分连字符，同一份代码「一处 PASS 一处 NPE」；Read/grep 肉眼看不出差异 | 🔴 **写入通道对日期字面量分隔符做了归一化** ⇒ 会话里显示的源码与磁盘字节不一致（定位：python 打印每个日期 token 的 ord，47 斜杠 / 45 连字符） | T4a Step2 HtmlParserTest | 🔴 **含日期的断言一律用整数参数表达**（`ZonedDateTime.of(y,mo,d,h,mi,…)`），源码里不出现 `yyyy/MM/dd` 字面量；核对文本时**用字节/码点比对，不信终端与编辑器显示** |
| B11 | 为说明 grep 规则，把「禁止出现的词」原样写进注释，结果注释自己成了 grep 命中 | 派单的 grep 是全工程文本匹配，不区分代码/注释/文案 | T4b SeasonScreen | 🔴 写「禁止出现的字串」时**不要用原词举例**，改用「§7.4 不提供自建/占位入口」这类指针式表述 |
| B12 | 给枚举加值后，`Enum.values()` 驱动的选择 UI 冒出无 key 的空行 | 枚举顺序扩展＝现有 forEach 列表的隐性契约变更 | T4b HomeScreen.WindowSheet | 预设列表 UI 用**显式白名单**（fixedPresets），不要直接吃 `values()` |
| B13 | `import androidx.sqlite.db.Cursor/SimpleQuery` 报 Unresolved，同包 `SupportSQLiteDatabase` 却可解析 | Room 2.7.1 为 KMP，`Cursor`/`SimpleQuery` 源码级名不可直接 import（其成员可用推断类型访问） | T5a BackupViewModel | 裸 SQL 读表用 `db.openHelper.readableDatabase.query(sql, arrayOf<Any?>(uid))` + **推断类型游标 + try/finally `close()`**，不要命名 `Cursor`/`SimpleQuery`；写侧 `insert(table, CONFLICT_REPLACE, ContentValues)` 不受影响 |
| B14 | 派单假设「既有 `upsertMatch REPLACE`」存在，实际不存在 | `MatchDao`/`LevelStatDao` 只有 `OnConflictStrategy.IGNORE` 且无按 uid 全表查询，DAO 禁改 | T5a 派单 §三 vs 代码 | 派发前用 grep 核对「既有 upsert」是否真存在、冲突策略对不对；REPLACE 语义缺失时走 `SupportSQLiteDatabase.insert(CONFLICT_REPLACE)` 或复用已有的 REPLACE 仓储（seasons/profiles） |
| B15 | 全模块编译被另一代理未提交的 cloud 语法错阻断 | master 并发共享同一工作树，两代理同分支 | T5a Step4 | 只 `git add` 自己的文件提交；编译出错先按文件来源归属判定是否本任务所致，非本任务只登记不动手 |
| B16 | OpenDocument/SAF 进「下载内容」根恒显沙漏「暂时无法加载内容」，force-stop provider 重启仍不恢复；CreateDocument 同根却正常 | 该机 MIUI `DownloadsStorageProvider` 列子文档持续故障（环境/ROM，非 Arco）；ExternalStorageProvider（侧边栏「Redmi K30 5G」）列目录正常 | 2026-10-08 T5a 真机验收 | 真机自动/手动选文件遇「下载内容」沙漏时：开左上汉堡 → 选设备名（内部存储根）→ 导航到具体目录点文件；导出/导入代码本身标准无需改 |
| B17 | 规格密码公式 `base32(HMAC).take(32)` 在 CloudBase 控制台无法建号 | 平台策略：小写/大写/数字/特殊符四类至少含三类、8–32位、不得特殊符开头；base32 只含大写+数字两类 | 2026-10-08 T5d 云建号 | 🔴 **涉及第三方平台的凭据公式，必须先用官方策略文档核对字符类别**，别把规格当已验证事实；已由用户裁决改 `"Aa1"+base32.take(29)` |
| B18 | App 静默上云失败、本地却报「同步成功」 | 🔴 **该环境无文档数据库实例，只有 PostgreSQL**；文档命令端点一律 404（`DATABASE_COLLECTION_NOT_EXIST`），best-effort try/catch 把错误吞掉 | 2026-10-08 T5d 现场 | 新 CloudBase 环境先判类型（PG 模式 vs 传统模式，🔴 PG 仅新建环境支持且不可降级）；云失败必须独立留痕+UI 独立呈现（CloudResultStore），「吞错」不等于「无错」 |
| B19 | 切 PG 通道后只有 level_stats/accounts/seasons 上云，arco_matches 0 行 | 上行只发「本次同步新插入」的局（newEntities），PG 上线前的 101 局存量无补推路径 | 2026-10-08 T5d E2E | 🔴 **任何"只推新增"的上链设计，都必须配套"存量回填"路径**（pendingCloudMatches：cloudSynced=0 全量补推），并在确认落云后回写标记 |
| B20 | 用合成 ClipboardEvent 向 Monaco 灌 SQL，内容错位重入（长度≈2 倍、字符交错） | 合成 paste 经 Monaco 输入栈被重复处理；且 `monaco.editor.getEditors()` 返回 0，不能用编辑器实例写值 | 2026-10-08 控制台 DDL | 🔴 Monaco 自动化首选 `monaco.editor.getModels()[0].setValue(sql)`（模型可直接拿到）；不要用合成 paste；执行按钮在快照里按文本取 ref |
| B21 | `content call --extra k:i:1` 整型到了 provider 变 Long，`getInt()` 抛 ClassCastException、全部字段走默认值=静默空操作；shell/root 均如此 | 🔴 此 MIUI 版本 `content` 命令序列化 int 为 Long（logcat 才可见，stdout 无错） | 2026-10-08 M7 持久化排查 | 🔴 用 content 命令调 provider 的 int 入参前先看 logcat 类型异常；可靠做法=d8 编 dex 经 app_process 构造正确类型 Bundle（[GrantAutoStart.java](file:///d:/AndroidStudioProjects/Arco/.agent_work/grant/src/GrantAutoStart.java)） |
| B22 | `cmd appops set <pkg> 10008 allow`（含 `su 1000`）内存生效、appops.xml 落盘，但重启即被框架剥除 | MIUI 框架开机按默认值重建第三方 app 的 op10008，直设 appop 只是临时语义 | 2026-10-08 M7 三次重启实测 | 🔴 MIUI 自启授权必须走 LBE permmgr provider 方法 6（0x4000/action=3/flags=1）落其 active 库；直设 appop 不算持久化成功，判据=重启后 `cmd appops get` |
| B23 | 🔴🔴 **为验证 DB 迁移执行 `pm uninstall`，用户登录态彻底丢失、被迫重扫码**（C3 预警过的坑的变体） | Android Keystore 密钥按 app uid 绑定，**卸载即被系统销毁**；密文即使随备份保留也永不可解 | 2026-10-08 T8（用户重扫恢复） | 🔴🔴 **禁止卸载用户已登录的包**：① 验 Room 迁移直接装同包名同签名新版覆盖启动即可；② 必须换包名/签名（共存）时，先 instrumentation `export` 凭据，新包装好后 `import`（DebugCredentialInjector）；③ 任何卸载操作前先确认登录态已导出 |
| B24 | 多个子代理同时跑 Gradle，输出目录互相覆盖、daemon 反复重启形成争抢循环 | 同一工程共享 build 目录，Gradle 构建间无跨进程排队 | 2026-10-08 T8 | 🔴 同一工程同时只允许一个构建；子代理派单默认禁止跑 gradlew，构建由主代理独占串行 |
| B25 | 仓库 `update.json` 已改回 0.1.0，app 冷启动仍弹 0.2.0 更新窗 | jsDelivr 边缘节点缓存 gh 资源，TTL 未到 | 2026-10-08 T8 E2E | 主动访问 `https://purge.jsdelivr.net/gh/<owner>/<repo>@<branch>/<file>` 刷新（本机 TLS 不通时从真机浏览器发起）；端到端测试预留 CDN 收敛时间并 purge 后再验证 |
| B26 | `cmd uimode night yes` 在 MIUI 返回 `Night mode: no`，暗色模式切不过去 | MIUI 接管夜间模式控制权（设置→显示→深色模式），忽略 AOSP UiModeManager | 2026-10-08 T8 截图 | MIUI 真机暗色截图：`am start -a android.settings.DISPLAY_SETTINGS` → 深色模式开关，UI 自动化点按；截完原路关闭 |
| B27 | 逐局详情对话框文字悬浮在 scrim 上、无底板 | **`BasicAlertDialog` 只是定位+窗口装饰，不提供 Surface**（与 AlertDialog 不同），内容需自己包 `Surface(AlertDialogDefaults.shape/containerColor/TonalElevation)` | 2026-10-08 T9 P5 真机 | 用 BasicAlertDialog 时模板固定：内部第一节点就是 Surface；子代理交付的对话框 UI 必须真机（或截图）过目，静态自审看不出底板缺失 |
| B28 | lint 首跑报 118 个 NewApi（java.time，minSdk24），工程此前从未 lint | 核心库脱糖从未启用；真机 API29 运行不触发，问题被高版本设备掩盖 | 2026-10-08 T9 P8 | 🔴 工程脚手架阶段就该 `isCoreLibraryDesugaringEnabled=true` + desugar_jdk_libs，并把 lint 纳入每个阶段闸门；只在目标高版本真机验证 ≠ minSdk 可运行 |
| B29 | `adb install -r` 报 INSTALL_FAILED_USER_RESTRICTED（MIUI 拦 USB 安装） | MIUI「USB 安装」需交互确认/受开发者选项限制；但 **root shell 执行 `pm install -r` 绕过该拦截** | 2026-10-08 T9 P8 | root 真机标准安装法：push APK 到 `/data/local/tmp/`，`su -c 'pm install -r /data/local/tmp/x.apk'`；不必翻开发者选项 |
| B30 | B26 对策更新：root 身份执行 `su -c 'cmd uimode night yes/no'` 在 K30 MIUI **实测生效** | 普通 shell 的 UiModeManager 调用被 MIUI 忽略，root/system 身份调用被接受 | 2026-10-08 T9 暗色截图 | 暗色切换优先试 root `cmd uimode`；失败再走 B26 的显示设置 UI 路径 |
| B31 | 协程/普通 lambda 里调 `stringResource(...)` 编译失败 | `stringResource` 是 @Composable 函数，只能在组合上下文用；Arco 无 GIGI 的 LocaleStrings 设施 | 2026-10-10 T10c Snackbar 回调 | 非组合回调要文案：组合期先 `val ctx = LocalContext.current`，回调里 `ctx.getString(R.string.x, args…)`；派单写「toast 文案」时要注明取字符串的通道 |
| B32 | 截图连续得到 10KB 纯白 PNG，一度误判为 App 白屏故障 | 设备已休眠锁屏（`mWakefulness=Asleep`，Activity `hasBeenVisible=false`）；另：PowerShell 的 `>`/`Out-File` 按文本编码写管道，会损坏 PNG 二进制 | 2026-10-10 T10 真机验收 | 截图流程固定：① 开工先 `su -c 'svc power stayon true'` + `settings put system screen_off_timeout 600000`；② 截前查 `dumpsys power | grep mWakefulness`；③ `screencap -p /sdcard/s.png` 落设备再 `adb pull`，禁止 PowerShell 重定向接二进制 |
| B33 | 派单要求往「HomeUiState」加字段，实际该类定义在 HomeContract.kt（不在允许改动清单） | 数据类归属与派单假设不符；子代理若按字面改就越权 | 2026-10-10 T10b | 派单涉及「给某 state 加字段」时，先 grep 出类型定义文件并列入白名单；白名单与需求冲突时子代理不得静默改文件，改用等价结构（独立 StateFlow）并上报主代理 |
| B34 | 🔴 **给 `debug` 加 `isMinifyEnabled = true` 后，"真机冒烟通过"，但实际根本没混淆**（`mapping.txt` 全是 `X -> X`，dex 里 `SyncOrchestrator` 原类名 41 处）⇒ **一次无效验收** | **AGP 8.4.0 起**：buildType 同时 `debuggable = true` **且** `isMinifyEnabled = true` 时，AGP **静默禁用**压缩/优化/混淆（只给一条警告）。**即使显式挂 `proguardFiles` 也一样** | 2026-10-11 T12 实测（`minifyDebugWithR8` 任务确实执行、`-printconfiguration` 转储里也没有 `-dontobfuscate`，但产物就是没改名） | 🔴 **混淆是否生效，唯一可信判据是"查产物"**：① `mapping.txt` 里目标类是否真的改成了短名；② dex 里原类名字串是否真的消失。**"配置写了 / 任务执行了 / 构建成功" 三个都不是判据。** 要在 debuggable 变体上验混淆，必须**同时** `isDebuggable = false`（仅冒烟用） |
| B35 | 🔴 以为开了 R8 就"防外传"了，实际 **`ARCO_CLOUD_SALT`（64 字符）在 release dex 里明文可搜到**，连同云环境 ID / 网关域名 / 表名 | **R8 只改名，不改字符串常量**（`-adaptclassstrings` 只处理类名相关串，普通字符串原样保留） | 2026-10-11 T12 实测（Python 扫 dex 字节命中） | 🔴 **混淆 ≠ 保密**。凡是"写死在客户端且需要保密"的值（盐、密钥、API token），混淆**一律保护不了**；必须在设计阶段就判断该值能否放客户端，不能放就得挪到服务端（规格 §12.6.4.4 方案 B/C） |
| B36 | 写了「全表行数硬闸」，但 `count(*)` 永远算不出真实总量 ⇒ 闸门形同虚设 | 🔴 触发器函数默认 `SECURITY INVOKER`：函数体里的 `SELECT count(*)` **受调用者 RLS 约束**，`authenticated` 只看得到自己那几行 | 2026-10-11 T13 写 P0 SQL 时（参考实现漏了 SECURITY DEFINER） | 🔴 **凡在触发器/函数里做"跨用户聚合"（计数、求和、排重），函数必须 `SECURITY DEFINER`**，且函数属主 = 表属主（或具 `BYPASSRLS`）、表未 `FORCE ROW LEVEL SECURITY`。落地前先查 `relowner` 与 `relforcerowsecurity` 确证 |
| B37 | `CREATE TABLE clone (LIKE src INCLUDING ALL)` 报「relation already exists」 | `INCLUDING ALL` 含 `INCLUDING INDEXES`，而**索引名在同一 schema 内必须唯一** ⇒ 撞上源表的 `*_pkey` / 自定义索引名 | 2026-10-11 T13 设计克隆表测试时 | 克隆表只要 `DEFAULTS`/`CONSTRAINTS` 就用 `INCLUDING DEFAULTS INCLUDING CONSTRAINTS`；**CHECK 约束名可以重复**（不建索引），但索引/PK 名不行 |
| B38 | 语句级触发器在「全部行都因 `ON CONFLICT DO NOTHING` 被忽略」时报 `batch must target exactly one cloud_uid (got 0)` | 转换表（`NEW TABLE`）里没有实际写入的行时 `count(DISTINCT cloud_uid)` = 0，而判据写的是 `<> 1` | 2026-10-11 T13 写守卫函数时 | 语句级守卫**必须先处理空批**：`IF v_incoming = 0 THEN RETURN NULL;`。PostgREST 的 `Prefer: resolution=ignore-duplicates` 会常态触发这条路径 |
| B39 | 想本地验 SQL，`pip install pgserver` 报 "No matching distribution"；本机也没有 `psql`/`docker` | `pgserver` 无本平台 wheel | 2026-10-11 T13 建验证台 | 🔴 **SQL 类交付必须在真 PG 上跑过再交**。本机可用 PyPI **`embedded-postgres`**（含 PG 18.6 二进制）+ `psycopg[binary]`；脚本 `.agent_work/cloud_probe/validate_p0_sql_locally.py` 可复算（含 `SET ROLE` + `request.jwt.claims` 模拟真路径） |

| B40 | 把「静态托管的 IP 访问控制」当成云开发的**通用**防护，准备据此加固 | 该能力**只保护静态网站托管的 CDN 域名**（`env-id.tcloudbaseapp.com`）；本工程**未启用静态托管**，流量全走 `api.tcloudbasegateway.com` ⇒ 配了也拦不到任何真实请求 | 2026-10-11 用户提供 `docs.cloudbase.net/hosting/manage#ip-访问控制`，核对官方文档后裁定不采用（方案 §5.3.2） | 🔴 **看能力必须先确认「作用域 / 作用对象」**：同一平台里"IP 黑白名单"可能只对某一个产品生效，判据是文档写的**生效对象**而非能力名字。另：**IP 白名单对移动端不可行**（运营商动态 IP + NAT + 漫游）；**IP 限频与"不误伤正常使用"互斥**（官方原文自承可能误伤） |
| B41 | 以为「大厂云平台一定有网关级限流」兜底，P0 的 SQL 闸可以先缓缓 | CloudBase 的**原生限流只覆盖云函数 / 云托管**；PostgREST 数据网关与 auth 网关**没有任何原生限流 / 配额** | 2026-10-11 核对 `docs.cloudbase.net/envconfig/ratelimit/intro` + `database/postgresql/initialization` | 🔴 **平台能力必须按「请求面」逐条核对**（我方有哪些入口 → 每个入口平台给不给防护），不能按"平台整体"假设。结论：`…/v1/rdb/rest/*` 无原生限流 ⇒ **SQL 闸是唯一防线**（反向加强了 P0 的必要性） |
| B42 | 以为「安全域名白名单 / 防盗链」能挡住非授权客户端 | 二者都基于**浏览器 Origin / Referer**，只对 Web SDK 生效；原生 Android App **不发这两个头** | 2026-10-11 实测：Python `urllib`（无 `Origin`、无 `Referer`）直连 `/auth/v1/signin` 返回 **HTTP 200** | 判定一个防护是否对我们有效，先问「**它检查的字段我们会不会发**」。没有该字段 = 不构成防护（不是"默认放行"，而是根本没有拦截点） |
| B43 | 在控制台执行 P0 的 DDL 可能报 `InternalError`，一度以为 SQL 写错了 | CloudBase PG 的 `ExecutePGSql` 对部分 DDL（CREATE / ALTER / DROP / GRANT / REVOKE / TRUNCATE）**直接执行会返回 `InternalError`**，需包装成匿名代码块 | 2026-10-11 核对 `docs.cloudbase.net/database/postgresql/initialization` | 用 `DO $w$ BEGIN EXECUTE $s$ … $s$; END $w$;` 包装 —— **两个不同的 dollar tag ⇒ 内层零转义**（官方示例的 `''` 写法遇到含 `$$`/`''` 的函数体会翻车）。模板 + 真 PG 演示见 `.agent_work/p0-hardening.sql` §8 |
| B44 | 探针跑完看不到「核对 SELECT」的结果，无法证明对象真的建出来了 | psycopg 的 `cur.execute("多语句")` **只返回最后一条语句的结果集**；核对 SELECT 后面还跟着 DROP ⇒ 拿不到行 | 2026-10-11 给验证台加「打印 SELECT 结果」时 | 🔴 **要让一条 SELECT 成为证据，它必须是所在批次的最后一条**（或单独成段）。已把 §8 的核对拆成独立段，并让验证台自动打印每个段的 SELECT 行 |

| B45 | 评估云成本时按「请求次数」估：担心「200 人 × 每天 5–10 次查询」把数据库打挂/烧光额度 | 🔴 **CloudBase PostgreSQL 不按请求计费**：共享实例按 **CPU 活跃时长**（每 5 分钟为一个单位、按 0.5 核统计，任何一次访问即整块计费 = **14.25 点/块**）+ **存储**（12 点/GB/天）。**一个 5 分钟窗口内 1 次请求和 1000 次请求同价** | 2026-10-11 用户问「免费 3000 点够不够 200 人」，核对 `876/120713` 计量方式 | 🔴 **算容量前必须先读「计量口径」文档，不能只看价目表** —— 价目表只给单价，不给「怎么计」。同一张价目表里，**PostgreSQL 按时长、文档型数据库按调用次数**，两者对「低频但时段分散」的应用可差 **~100 倍** |
| B46 | 用「理论模型 + 局部实测」就倾向下成本结论 | 我用真机 `sync_log` 数出 35 个活跃块 ⇒ 模型预测 499 点，而用户实际只用了 ~100 点，**差 5 倍**；我却已经准备写「CPU 时长是主项」 | 2026-10-11 做容量评估时（`ARCO-云侧成本与容量评估.md` §4） | 🔴 **成本类结论的 ground truth 是「账单分项」，不是模型**。模型只配用来做敏感性分析。**模型与实测矛盾时，先找矛盾原因，不要挑一个信**；拿不到账单就写「未定 + 给出 30 秒判定法」，不要用模型冒充结论 |
| B47 | `./gradlew` 报 `SDK location not found`（`Could not determine the dependencies of task ':app:compileDebugKotlin'`） | 本机 **没有** `ANDROID_HOME` / `ANDROID_SDK_ROOT` 环境变量，`C:/Users/oscur/AppData/Local/Android/Sdk` 下**只有 `platform-tools`**（不是完整 SDK），工程里**也没有 `local.properties`**；真实 SDK 装在 **`D:\AndroidSDK`**（含 platforms/build-tools/ndk） | 2026-10-11 T17 阶段 1 首次命令行构建，白跑 46 秒才看到报错 | 🔴 **命令行构建前先确认 SDK 三件事**：① `local.properties` 是否存在；② 有没有 `ANDROID_HOME`；③ 候选目录里有没有 `platforms`/`build-tools`（**只有 `platform-tools` 的不算 SDK**）。已补 `local.properties`（`sdk.dir=D:\AndroidSDK`，git 已忽略该文件）。**换机器只需改这一行** |

| B48 | 打桌面绿色包时 `./gradlew --offline :desktop:createDistributable` 报 `Could not evaluate onlyIf predicate for task ':downloadWix'`，**连"要不要跳过"都判不出来** | CMP 插件默认 `targetFormats` = 当前 OS 全部格式（Windows ⇒ Msi+Exe），把根任务 `:downloadWix`（WiX 工具集，**只有安装包才用**）拉进任务图；而该任务的 offline 守卫写在 `onlyIf` 里，离线时**直接抛异常**而不是返回 false | 2026-10-17 W9 打包实测 | 只要 app-image 就**显式** `targetFormats(TargetFormat.AppImage)`（留空集合会被插件拒 `Collection is empty`）；配合 `-x :downloadWix -x :unzipWix`。**"我不产出 MSI"≠"插件不会为 MSI 准备工具链"** |
| B49 | 只剩 AppImage 之后，`createDistributable` 仍报输入目录 `build/wix311` 不存在 ⇒ 任务无法执行 | 插件在 Windows 上**无条件**把 `wixToolsetDir` 声明为 jpackage 任务的 `@InputDirectory`，而 app-image 类型根本不读 WiX | 2026-10-17 W9 | 建**空目录占位**即可（jpackage 不会碰它）。🔴 但必须用「前置任务 `dependsOn`」而不是 `doFirst`：Gradle 在**执行任务动作之前**就快照/校验输入，`doFirst` 里 mkdirs 来不及 |
| B50 | `:desktop:checkRuntime` 离线报 `No cached version of org.jetbrains.compose:gradle-plugin-internal-jdk-version-probe:1.8.2` | CMP 插件用一条**内部探针构件**探测 JDK 版本来决定 jlink 模块集；该构件不在常规依赖图里，**首次打包必然不在本地缓存** | 2026-10-17 W9（唯一一次破例联网） | 打包首跑允许不带 `--offline`（拉完即入缓存，之后全程离线可复跑）。🔴 派单写「全程 --offline」时，**遇到插件内部构件要单独甄别**：它不是项目依赖、不改任何版本，与"引入新依赖"是两回事——但必须在探针里写明破例范围 |
| B51 | 桌面 app-image 170MB、ZIP 后 103MB，**远超 NFR-6 的 80MB**，第一反应是"JRE 太大、砍不动" | 真凶不是运行时：**`material-icons-extended-desktop` 单 jar 37MB / 11,105 个图标类**，而桌面 UI 实际引用到的 extended-only 类只有 **14 个**；jar 已 deflate ⇒ 进 ZIP 后原样占 36.1MB，压不动 | 2026-10-17 W9（`unzip -v` 按压缩后体积排序，第一名即它） | 🔴 **体积问题先看「ZIP 内每条目的压缩后大小」排行榜**，别按目录大小猜。收敛法 = **扫 class 常量池按引用裁剪**（构建期生成、每次重算 ⇒ 不是手工清单）；🔴 裁剪时**必须排除被裁对象自身**（extended 内部 `AllIcons` 自引用 11,118 处，否则子集退化成整包）；再加**空结果即失败**的兜底断言，宁可不产出也不交付"图标全崩"的包 |

## C. 待观察（还没踩，但风险明确）

| # | 风险 | 本可如何避免 |
|---|---|---|
| C1 | CloudBase SDK 用法凭记忆写 | 🔴 **必须查官方文档** + 现场验证规格 §12.5 的 4 件事后才算完成 |
| C2 | 两个子代理改同一文件（哪怕区域不同） | 派发前查 `.task/任务清单-main.md` 占用锁；同文件一律串行 |
| C3 | 先用 debug 签名装机、后换 release 签名 | 🔴 **M0 通过后立刻生成 keystore**（规格 §12.6.2）——否则用户被迫卸载重装、本地战绩全丢 |
| C4 | 把"更好的做法"顺手做掉（自我扩张） | 🔴 **任务边界由用户完成标准定义，不由"系统还在催"定义**；延伸项列出来让用户裁决 |
