# Arco · 项目长期记忆

> 工程 `D:\AndroidStudioProjects\Arco` —— 千星奇域「元素战争：猛弓」端外数据平台（Android + Windows）。
> 权威：**`ARCO-产品设计规格.md`**（v1.8）。**本文件只留跨会话硬约束/定论；过程细节查日流水 `.workbuddy-ai/memory/2026-10-*.md`。**
> 层级：`用户最新指令 > 规格 > .document/ > GIGI/GIMW 等外部标杆`。引外部标杆前先问「本工程是否已有决策」，有则不得覆盖；**代码可移植 ≠ 设计可移植**。

## 硬约束
- 只做猛弓一关（`level_id=7027512957`）；默认 `cn_gf01`；不做 i18n / 系统通知。
- 包名 `com.gimw.arco`（装机后不可改）；JDK 21 `C:/Users/oscur/.jdks/ms-21.0.12.1`。
- DB **不存登录凭据**、**存全量游玩历史**、**跨设备自动同步到本地**。
- 头像必须用千星头像；关于页反馈 = B 站 `space.bilibili.com/560719483`（`ACTION_VIEW`，禁 WebView）。
- 签名口令**只从环境变量**读（`ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`/`ARCO_KEY_ALIAS`，**无回退**）；keystore 不入 git、必须备份。
- 🔴 release 必开 R8 混淆 + 资源裁剪。

## 🔴 取证纪律
1. 机制级结论**必须先读权威文档**，不得从邻近代码推断。
2. 否定性结论举证责任远高于肯定性 ⇒ 无 ground truth 写「未定」，不写「已证伪」。
3. **「查不到」≠「不存在」**：`/rest/v1` 走 RLS，anon 返 `*/0`+200 是**权限**不是空表；查真实数据用 `mcp__supabase__execute_sql`。
4. 找到一个 bug 就问「同一模式还有谁」。
5. 被推翻的结论**必须显式作废并留痕**（含当时的错误推理）。
6. 文件数 ≠ 工作量；抽样结论必标样本量；分「搬迁/重构/新开发」三档，平台侧不存在的能力须先量化并前置告知。

## 已验证事实
- 数据能力：E1 `levels/game_records`（**必须 `f2=2`**，仅近 ~30 天逐局）· E2 `levels/play_time` · E3 `collection/list`（仅收藏）· E6 `creator/home_info`（uid→昵称+头像）。
- **留存窗 ≈30 天不可突破 ⇒ 每次打开必须同步落库**（只追加，按 `(gameUid,levelId,playAt)` 去重）。
- 结果四态：`f2`=1胜/2负/3未完成/**缺省=完成**；kv 键 `击杀`/`阵亡`/`助攻`（取 kv 的 `f2`）。
- 头像：`f4.f4={f1,f4,f5,f6}`，优先级 **`f4`/`f5` > `f1`**；`f1`=900003 占位图；三图**必须内置**。
- 鉴权：扫码→`stoken`→`genAuthKey`→`ugc_token`（48 字符，绑 `device_id`）；**纯服务端，不开游戏**。
- **ID 命名空间**：`creator/home_info` 吃 **game_uid**；米游社 `wapi/getUserFullInfo` 吃**社区 aid**，两套无映射。
- **赛季节奏（实测）**：42 天/版本、周三维护、**无缝衔接 gap=0**（7.0 whole 08-12 06:00→09-23 07:00；7.1→11-04 北京）。**没有任何 GitHub Actions 在自动更新赛季**（旧认知已作废）。

## 段位/天梯（唯一规则源 `domain/rank`）
- WIN **+80** / LOSE（分 **<800 保 0** 否则 **-20**）/ UNFINISHED **-80**（保护**不豁免**）/ 其他 0。`TIER_BASE=[0,400,800,1300,1800,2400,3000]`、`TIER_MAX_STAR=[3,3,4,4,5,5,999]`。
- 🔴 **首季 = 初程 0 星 = `FIRST_TRACKED_SEASON_START_SCORE = 0`**（旧值 1100 已作废）；语义 = 没玩就是没玩。后续季 `inheritedStartScore(locate(上季末分))`，上限中坚3星 = 1100。
- 🔴 **改起点常量必须同步** `domain/rank` 三个 .kt / 两个单测 / `.agent_work/ladder_sim.py` / `ladder-init.sql`（递归 CTE、plpgsql、校验段**三份**锚点）。
- 🔴 **对局归属赛季按 `whole`（准备期起~展示期止），不是游玩期**（10-18 裁决）；`wholeStart/wholeEnd` 缺失才退化 play。踩过：只按 play 取数丢 90/456 局、7 人误判。
- 🔴 **必须逐局模拟**（保护依赖当前分），**禁止计数求和**。
- 🔴 **零对局赛季不产出行、也不推进继承链**（旧实现把新用户拉到 500 起步 + 上报假条目）。
- 🔴 **7.0 只有最后 5.2 天有数据**（留存窗起点 09-17）⇒ 88% 永久丢失。区分「真没玩」vs「数据已删」只能靠 E2/E3 漏采校验。
- 🔴 **上报挂点 = `recomputeRanks()` 之后、`UploadMerger` 之外**。旧纪律「备份失败就不上榜」已作废；保留 `cloudBackupEnabled` 总闸。
- 🔴 `UploadMerger` 是 **debounce 非 throttle**、`flushNow` 零调用方 ⇒ **任何「必须发生」的动作都不许挂进它的闭包**。
- 🔴 **榜 = 头像 + 昵称**：`arco_profiles(game_uid PK, nickname, avatar_type, avatar_thumb_key, updated_at)` 公开读、写全关，只走 `arco_submit_profile(...)`（claims.sub 反查 `arco_accounts` ⇒ **只能报自己**，报别人 42501）。昵称/头像**无法代他人上报** ⇒ 各端报自己 + 本端 `creator/home_info` 补拉别人（只落本地缓存，不写云）。
- 🔴 **返回列变化必须 `DROP FUNCTION` + `CREATE`**（`CREATE OR REPLACE` 改不了 OUT 列），DROP 后**权限要重授**。
- 🔴 **云端恢复水位必须在「抓取/落库之前」快照**（`4360f5b`）：否则「本机无数据 ⇒ 全量」分支永远不可达，重装只补回 1 天。修法 = `restoreSinceOf(watermarkBeforeFetch, overlap)` + 调用方传 since。
- 🔴 **P0-① 天梯分服务端把关已上线（10-19）**：**不是**全量重算，而是可达上下界钳位 `hi = base + 80×新增局数`、`lo = max(base − 80×新增, 0)` —— 全量重算会因云端 matches ⊂ 本地而扣掉 14/42 人的分（实测最多 −620），已放弃。作弊实测已挡：`score=1000000 → 8660` 不变。水位表 `arco_ladder_verified`。详见 `.agent_work/ladder-authority.sql`。
- **UI 口径**：赛季卡固定不滚动、无赛季 chip 行、切赛季走卡片→`ModalBottomSheet`；榜单扁平行 + `HorizontalDivider`；段位徽章 32dp、**排在文字右侧**（`[名称][徽章]` 才能固定徽章右边界，`[徽章][名称]` 随名称长度漂移）。

## 云侧（Supabase `auvlvmmvelfdovwbhlvv`）
- 模型 = RLS + 触发器 + CHECK，服务端代码 0 份。
- 🔴 **RLS 用 `current_setting('request.jwt.claims',true)::json->>'sub'`，不用 `auth.uid()`**（后者返 uuid 类型不符）。
- 🔴 **`arco_matches` 只 9 列**：`cloud_uid,game_uid,play_at,kill,death,assist,result_raw,schema_version,arco_added_at`；**无 `level_id`/`synced_at`/`raw_kv`**。主键 **`(cloud_uid,game_uid,play_at)`**；`arco_added_at`=入库时刻（**非对局时间**）。
- `result_raw`：`0=完成/1=胜/2=负/3=未完成`；RLS **own-only**；公开 matches = 视图 `arco_public_games`。
- P0 三档闸：单次≤500 · 每用户≤50000 · 全表 5,000,000；🔴 **故意不加每分钟限流**。
- 🔴 egress 按**组织**累计；仓库 🔴 **必须 public**（更新检查四镜像依赖）。
- 🔴 **PostgREST void RPC 成功 = 204** ⇒ 判据 `200|204` 都收。`execute_sql` 多语句只回最后一条 ⇒ 用 DO 块 + `RAISE EXCEPTION` 验中间值。
- 🔴 `arco_ladder_scores.visible` 是 **`smallint(0/1)` 不是 boolean** + `CHECK IN (0,1)` + partial index `WHERE visible = 1`；`arco_set_ladder_visibility` **只有 `p_visible smallint` 一个签名**。客户端 `setLadderVisibility` 入参 **`Int`**；布尔→0/1 映射**只允许在 `SyncOrchestrator.setLadderVisibility` 一处**。传 Bool 会 42883/PGRST202。
- 🔴 **手写 PG 脚本 6 个坑**：改类型被 partial index 谓词卡死 / plpgsql 变量遮蔽表别名 / `generate_subscripts` 取下标 / `WITH` 只装饰一条语句 / 递归 CTE 多 `UNION ALL` 左结合 / 递归锚点不能用全表首段 —— 报错码见 `2026-10-18.md` 第六轮，**写 SQL 前必查**。
- 🔴 **「两套独立实现互证」必须真跑一次**：`ladder-init.sql` 标「未执行」，实际含 6 个必崩缺陷。

## 云侧安全（10-19 线上实测）
- 🔴 **`arco_public_games` 是可自动更新视图**（owner=postgres、无 `security_invoker`）⇒ 对它 DML 绕过基表 RLS 落到 `arco_matches`。已迁移 `revoke_dml_on_public_games_view` 收回 anon/authenticated 的 DML。**新增视图/表后必须核对 `has_table_privilege`，不能只看 SQL 文本**（`pg-ddl.sql` 是过期快照）。
- 🔴 **`anon` 有表级 INSERT/UPDATE 权限 ≠ 能写**：策略按 `TO authenticated` 限定后 anon 会被 42501 挡；**判权限要同时看 `pg_policies.roles` + `role_table_grants` + 实测**。
- 🔴 **`arco-auth` 401 = 凭据被服务端拒**（不是网络）：伪短 token 返 400（格式先校验），格式合法的真 token 才 401 ⇒ 需重新扫码；此时**所有云端写入静默失败**（只 `ArcoLog.w` 不冒泡）。
- ⚠️ 待办：`arco_matches` 缺 `cloud_uid ↔ game_uid` 绑定；`authenticated` 可插任意赛季行（P0-② 待改）；`.arco` 备份口令是 6 段明文拼片、PBKDF2 100k（建议 ≥600k）。

## 登录态（10-19 根因定论）
- 🔴 **判活口径必须与鉴权层一致**：`AuthManager` 用 `stokenCookie ?: cookieString`，旧 `SyncOrchestrator` 只查 `cookieString` ⇒ 只有 stoken 的扫码账号被判死 → `ReloginRequired` → 扫码墙（一次网络失败即触发）。已修。
- 🔴 **凭据落盘/解密失败不许 `deleteEntries()`**（旧实现两条静默销毁路径）⇒ 已改为只记日志、保留旧密文。

## 工程卫生
- **`git log` 是进度最终 ground truth**；每区块完成即 commit。
- 🔴 **commit 前自检必须输出空**：`git status --porcelain | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"`
- 真机 Redmi K30 5G（`2162f16c`）；🔴 **adb 不在 PATH**（`/c/Users/oscur/AppData/Local/Android/Sdk/platform-tools/adb.exe`）；Git Bash 下 adb 带 `MSYS2_ARG_CONV_EXCL="*"`。
- 🔴 **gradle**：必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`；测试任务名 **`:shared:desktopTest`**。
- **本机坑**：无 `strings`（静默返 0 = 假阴性）；原生 Python 不认 MSYS `/tmp`；**禁止从 bash 调 powershell**。

## 混淆/打包三铁律
1. 🔴 **混淆生效只能查产物**（mapping 真改短名 + dex 原类名消失）；「配置写了/构建成功」都不是判据。
2. 🔴 **AGP 8.4+ 不混淆 debuggable 变体** ⇒ debug 验混淆须 `isDebuggable=false`（验完回滚）。
3. 🔴 每次发版归档 `mapping.txt` 到 `.agent_work/mapping/` + 混淆包真机全链路冒烟。

## Windows 桌面端
- 🔴 **jlink 运行时 ≠ 完整 JDK** ⇒ 改 runtime 模块集必须 **ZIP/exe 复验**，不许用 `gradlew run`。双闸双绿才发布：`verify_runtime_modules.py`、`verify_no_stub_bindings.py`。
- 🔴 **androidx `*-jvmstubs`** 同签名顶级函数静默遮蔽 CMP 真实现（编译零告警、运行期崩）⇒ 已排除 `ui-graphics-jvmstubs` + `navigation-compose-jvmstubs`。
- 🔴 **CMP 窗口 dp == AWT 单位 1:1**；尺寸必须在 `rememberWindowState` **之前**定死。
- **打包**：`./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix`。**改版本动 3 处**：`app/build.gradle.kts` defaultConfig（权威）· `PlatformEnv.desktop` 的 `DESKTOP_VERSION_*` · `desktop/build.gradle.kts` 的 `arcoVersionName`。
- 🔴 **发版交付**：解包目录 `app/Arco/` 与 `greenZip/*.zip`（日期化）各拷到 `C:\Users\oscur\Desktop\Arco-Windows\`。**启动**用 `Start-Process -FilePath <exe> -WorkingDirectory <dir>`；**判新版看进程 Path 不看标题**。
- 数据目录 `%APPDATA%\Arco`；凭据 DPAPI fail-fast；`device_id` 与 Android 逐字一致。
- 🔴 **签名现状**：Android 已签名；**Windows 无代码签名** ⇒ SmartScreen 首跑弹「未知发布者」、无法防篡改 ⇒ **每次发版必附 SHA-256**。未签名的 20 个可执行文件全部可溯，**不是**可疑二进制。OV 签名 = 待办（流程见 `ARCO-发版与分发标准流程.md`）。
- 🔴 **更新清单签名口径（10-19 用户授权我定算法）**：**ECDSA P-256 / SHA-256（DER）**，不用 Ed25519（minSdk 24 平台 JCA 无此算法、API 29–32 也不可靠；验签失败会退化成「永远找不到更新」）。清单配独立 `.sig` + `keyId` 双公钥轮换 + links host 白名单 + 与 `fetchLatestRelease()` 交叉约束。

## 双端都必须真机验证
- 🔴 **桌面冒烟 ≠ Android 没问题**：`androidMain` 的 `actual` 若 `require(context is Context)` 而调用点改无参 ⇒ 潜伏崩溃弹。修法 = 对齐 `appContextOf(context)`。
- 🔴 **装机首启必查 `logcat -b crash`**；混淆堆栈用当次 `mapping.txt` 反混淆。
- 🔴 **冒烟派单不许写「步骤0：卸载旧版」**：卸载销毁登录态，重装落扫码墙，需登录的校验全部作废。正确 = **先 `pm install -r` 覆盖安装保登录态**。
- 🔴 **`DebugCredentialInjector` 免扫码方案已废弃**：release R8 重命名 `org.json.JSONObject` 并裁掉 `<init>(String)` ⇒ 测试包 `NoSuchMethodError`；修它需削弱混淆，**裁决不做**。

## 冒烟方法论（10-19 用户明令返工后固化）
- 🔴 **冒烟必须看图**：只看代码/logcat 就写「通过」= 无效冒烟。用户原话「冒烟测试必须查新功能的可用以及新布局的视觉效果」。
- 🔴 **子代理可以自己读 png**（space-bunny 的 Read 支持图片）⇒ 派单写「自己 `screencap` → 自己 `Read` 判断」。
- 🔴 **`opencode run -f <png>` 必须放在 message 之后**：`-f` 是 array，放前面会把 message 当文件名吞掉。
- 🔴 **本机 `adb shell input` 全线失效**（`SecurityException: INJECT_EVENTS`；`tap`/`keyevent`/MCP `adb_tap` 全挂）⇒ 唯一姿势 `adb shell "su -c 'input tap X Y'"`（设备 Magisk root）。
- 🔴 **设备休眠会让 `screencap` 得到全白图**（不是全黑）⇒ 开工先 `su -c 'svc power stayon true'` + `settings put system screen_off_timeout 1800000`。
- 🔴 **坐标只从 `uiautomator dump` 的 bounds 取**（截图 484×1050 是缩放图，设备 1080×2340，换算必点偏）。`input swipe x y1 x y2`，y 变小 = 列表往后翻。
- 🔴 **派单里的「附带发现」必须主代理独立复测**：V5 冒烟子代理报的 3 条里 2 条是假阳性（ProgressBar 实为下拉刷新指示器；BottomSheet 是我自己点开的）。

## GitHub 双线拓扑
- 🔴 远程 `main` = **运维线**（`update.json`+workflow，**源码不入库**）；本地 `master` = **源码线**。⇒ **推 workflow/清单必须从 `origin/main` 开分支，绝不把 master 推上 main**。
- 🔴 **「已上线」判据 = `GET /repos/.../actions/workflows` 真有的东西**；本地 commit 不算。本机 token 无 `workflow` scope ⇒ 改不了 workflows（用用户 PAT 或网页上传）。
- 热度表 `arco_level_heat`（**DB 时区 UTC，比北京晚一天边界**）；官方源 `bbs-api.miyoushe.com/.../level/full/info`（免登录）。GH Actions 延迟属正常，**判活看 `conclusion` 不看 `run_started_at`**。
