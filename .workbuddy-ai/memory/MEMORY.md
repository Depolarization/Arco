# Arco · 项目长期记忆

> 工程 `D:\AndroidStudioProjects\Arco` —— 千星奇域「元素战争：猛弓」端外数据平台（Android + Windows）。
> 权威：**`ARCO-产品设计规格.md`**（v1.8）。**本文件只留跨会话有效的硬约束/纪律/定论；过程细节查日流水 `.workbuddy-ai/memory/2026-10-*.md`。**

## 权威层级
`用户最新指令 > ARCO-产品设计规格.md > .document/ > GIGI/GIMW 等外部标杆`
🔴 引外部标杆前先问「本工程是否已有决策」，有则不得覆盖；**代码可移植 ≠ 设计可移植**。

## 硬约束
- 只做猛弓一关（`level_id=7027512957`）；默认 `cn_gf01`；不做 i18n / 系统通知。
- 包名 `com.gimw.arco`（装机后不可改）；JDK 21 `C:/Users/oscur/.jdks/ms-21.0.12.1`。
- DB **不存登录凭据**、**存全量游玩历史**、**跨设备自动同步到本地**。
- **头像必须用千星头像**；关于页反馈 = B 站 `space.bilibili.com/560719483`（`ACTION_VIEW`，禁 WebView）。
- 签名口令**只从环境变量**读（`ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`/`ARCO_KEY_ALIAS`，**无回退**）；keystore 不入 git、必须备份。
- 🔴 release 必开 R8 混淆 + 资源裁剪。

## 🔴 取证纪律
1. **机制级结论必须先读权威文档**，不得从邻近代码推断。
2. **否定性结论举证责任远高于肯定性** ⇒ 无 ground truth 写「未定」，不写「已证伪」。
3. 🔴 **「查不到」≠「不存在」**：`/rest/v1` 走 RLS，anon 返 `*/0`+HTTP 200 是**权限**不是空表；查真实数据用 `mcp__supabase__execute_sql` 直连。
4. **故障查全链路**：找到一个 bug 时问「同一模式还有谁」。
5. **被推翻的结论必须显式作废并留痕**（含当时的错误推理）。

## 已验证事实
- 数据能力：E1 `levels/game_records`（**必须 `f2=2`**，仅近 ~30 天逐局）· E2 `levels/play_time` · E3 `collection/list`（仅收藏）· E6 `creator/home_info`（uid→昵称+头像）。
- **留存窗口 ≈30 天不可突破 ⇒ 每次打开必须同步落库**（只追加，按 `(gameUid,levelId,playAt)` 去重）。
- 结果四态：`f2`=1胜/2负/3未完成/**缺省=完成**；kv 键 `击杀`/`阵亡`/`助攻`（取 kv 的 `f2`）。
- 头像：`f4.f4={f1,f4,f5,f6}`，优先级 **`f4`/`f5` > `f1`**；`f1`=900003 为占位图；三图**必须内置**。
- 鉴权：扫码→`stoken`→`genAuthKey`→`ugc_token`（48 字符，绑 `device_id`）；**纯服务端，不开游戏**。
- 🔴 **ID 命名空间**：`creator/home_info` 吃 **game_uid**；米游社 `wapi/getUserFullInfo` 吃**社区 aid**，两套无映射。

## 段位/天梯（唯一规则源 `domain/rank`）
- WIN **+80** / LOSE（分 **<800 保 0** 否则 **-20**）/ UNFINISHED **-80**（🔴 保护**不豁免**）/ 其他 0。
- 🔴 **首季 = 初程 0 星 = `FIRST_TRACKED_SEASON_START_SCORE = 0`**（2026-10-18 裁决，**旧值 1100 已作废**）。旧约定「所有人首季统一中坚3星 1100、使新季起点一致」在分赛季榜下不成立（凭空占榜 + 硬编码赛季）。语义 = **没玩就是没玩**。后续季 `inheritedStartScore(locate(上季末分))`，继承上限中坚3星 = 1100。`TIER_BASE=[0,400,800,1300,1800,2400,3000]`、`TIER_MAX_STAR=[3,3,4,4,5,5,999]`。
- 🔴 **改起点常量后必须同步三处实现 + 全部派生断言**：`domain/rank` 三个 .kt / 两个单测 / `.agent_work/ladder_sim.py` / `.agent_work/ladder-init.sql`（含 §2 递归 CTE、§3.1 plpgsql、§3.2 校验段**三份**锚点）。踩过：24 WIN 从 0 起算 = 1920 ⇒ `locate` 是宗师**1**星不是 0 星。
- 🔴 **对局归属赛季按 `whole`（准备期起 ~ 展示期止）判定，不是游玩期**（2026-10-18 用户裁决）。**赛季无缝衔接：`7.0.whole_end == 7.1.whole_start`（1790118000），gap = 0 秒**。`arco_seasons` 有完整 5 段：prep/play/show/whole。`SeasonEntity`/`SeasonInput` 都带 `wholeStart/wholeEnd`，取局优先 whole、缺失退化 play。踩过：只按 play 取数把「展示期 + 下季准备期」的对局丢进无主区间（实测 456 局丢 90 局 / 7 人误判），一度被误诊为「54h 间歇期」——**那不是 gap，是 7.0 展示期 + 7.1 准备期**。
- 🔴 **必须逐局模拟**（保护依赖当前分），**禁止计数求和**。
- 🔴 **零对局赛季不产出行、也不推进继承链**（2026-10-18 裁决）。旧实现每季无条件产一行 ⇒ 新用户被 `inherit(1100)=500` 拉到 500 起步、并上报假条目。此规则是赛季切换一致性的基石。
- 🔴 **7.0 只有最后 5.2 天有数据**：赛季全长 42 天（08-11 → 09-22），30 天留存窗起点 09-17 18:23 ⇒ **88% 的 7.0 永久丢失**。11 个账号在 7.0 零记录不是算法错，是记录已被官方删。要区分「真没玩」与「数据已删」只能靠 E2 `play_time`（全历史累计秒）/ E3 `collection/list`（累计局数，仅收藏关卡）做漏采校验。
- 🔴 **天梯上报挂点 = `recomputeRanks()` 之后、`UploadMerger` 之外**。旧纪律「备份失败就不上榜」**已作废**；保留 `cloudBackupEnabled` 总闸。
- 🔴 **`arco_submit_ladder_score` 的归属闸只反查 `arco_accounts`，不校验是否有战绩**；而 `CloudBaseGateway.uploadNew()` 里 accounts 与 matches 是**同一成功单元**（accounts 还排在 matches 之后写）⇒ 不存在「账号落了、战绩没落」的稳态；极端竞态下短暂出现「有分无战绩」的榜行，下轮幂等 upsert 自愈。
- 🔴 `UploadMerger` 是 **debounce 非 throttle**、`flushNow` 零调用方 ⇒ **任何「必须发生」的动作都不许挂进它的闭包**。
- 🔴 **天梯榜 v3（2026-10-18）= 头像 + 昵称**：云侧新表 `arco_profiles(game_uid PK, nickname, avatar_type, avatar_thumb_key, updated_at)`，公开读、写全关，只走 `arco_submit_profile(text,text,int,text)`（claims.sub 反查 `arco_accounts` 校验归属 ⇒ **只能报自己**，报别人 42501）。`arco_ladder_ranking` 返回 6 列并 LEFT JOIN 该表。
  - 🔴 **返回列变化必须 `DROP FUNCTION` + `CREATE`**（`CREATE OR REPLACE` 改不了 OUT 列），DROP 后**权限要重授**。
  - 🔴 **昵称/头像无法代他人上报** ⇒ 只能「各端上报自己」+「本端后台查 `creator/home_info` 补拉别人」；补拉结果只落本地 `profiles` 缓存，**不写云**。
  - UI 口径（用户 2026-10-18 裁决）：赛季卡**固定不滚动**、**删掉卡片下方的赛季 chip 行**、赛季切换走卡片点击 → `ModalBottomSheet`（对齐首页 `WindowBar`/`WindowSheet`）；榜单用扁平行 + `HorizontalDivider`，不是一人一张卡。
- 🔴 **云端恢复水位必须在「抓取/落库之前」快照**（`4360f5b`）：同步顺序是「抓 → 落库 → 恢复」，若在恢复时才 `local.maxPlayAt()`，刚抓的 300 条已把水位顶到最新 ⇒「本机无数据 ⇒ 全量」分支**永远不可达** ⇒ 重装/换机后只补回最近 1 天。修法 = `restoreSinceOf(watermarkBeforeFetch, overlap)` 纯函数 + 调用方传 since。

## 云侧（Supabase `auvlvmmvelfdovwbhlvv`）
- 模型 = RLS + 触发器 + CHECK，服务端代码 0 份。
- 🔴 **RLS 用 `current_setting('request.jwt.claims',true)::json->>'sub'`，不用 `auth.uid()`**（后者返 uuid 类型不符）。
- 🔴 **`arco_matches` 只 9 列**：`cloud_uid,game_uid,play_at,kill,death,assist,result_raw,schema_version,arco_added_at`。**无 `level_id`/`synced_at`/`raw_kv`**。主键 **`(cloud_uid,game_uid,play_at)`**；`arco_added_at`=入库时刻（**非对局时间**）。
- `result_raw`：`0=完成/1=胜/2=负/3=未完成`。RLS **own-only**；公开 matches = 视图 `arco_public_games`（**普通视图绕过 RLS**）。
- P0 三档闸：单次≤500 · 每用户≤50000 · 全表 5,000,000；🔴 **故意不加每分钟限流**。
- 🔴 egress 按**组织**累计；仓库 🔴 **必须 public**（更新检查四镜像依赖）。
- **PostgREST void RPC 成功 = 204** ⇒ 判据 `200|204` 都收。`execute_sql` 多语句只回最后一条 ⇒ 用 DO 块 + `RAISE EXCEPTION` 验中间值。
- 🔴 **天梯云侧已上线（2026-10-18）**：`arco_ladder_scores.visible` 是 **`smallint(0/1)`，不是 boolean** + `CHECK IN (0,1)` + partial index `WHERE visible = 1`；`arco_set_ladder_visibility` **只有 `p_visible smallint` 一个签名**（boolean 兼容重载**已按用户裁决删除**，内测期不留兼容）；`arco_submit_ladder_score.updated_at` = 该玩家**全量** `max(play_at)`（不是 now()、也不按赛季截取 —— 用户已认可初始化数据不精确，后续玩家自主更新会覆盖）。
- 🔴 **客户端 `CloudGateway.setLadderVisibility` 入参是 `Int`（0/1）**，常量 `LADDER_VISIBLE_LISTED` / `LADDER_VISIBLE_UNLISTED`；布尔→0/1 的映射**只允许存在 `SyncOrchestrator.setLadderVisibility` 一处**（该层保持 Boolean API 供 UI 用）。传 Bool 会被 PostgREST 判「找不到候选函数」42883/PGRST202。
- 🔴 **存量回填已执行**：41 行 / 26 uid（7.0 15 行 / 7.1 26 行），全部 `visible=1`。榜随玩家游玩自动变动，**无需再手工回填**。
- 🔴 **手写 PG 脚本的 6 个坑**（改类型被 partial index 谓词卡死 / plpgsql 变量遮蔽表别名 / `generate_subscripts` 取下标 / `WITH` 只装饰一条语句 / 递归 CTE 多 `UNION ALL` 左结合 / 递归锚点不能用全表首段）—— 报错码与修法见 `2026-10-18.md` 第六轮，**写 SQL 前必查**。
- 🔴 **「两套独立实现互证」必须真跑一次**：`ladder-init.sql` 标注「未经任何线上执行」，实际含 6 个**必崩**缺陷；不跑等于没有校验。

## 工程卫生
- **`git log` 是进度最终 ground truth**；每区块完成即 commit。
- 🔴 **commit 前自检必须输出空**：`git status --porcelain | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"`
- 真机 Redmi K30 5G（`2162f16c`）；🔴 **adb 不在 PATH**；Git Bash 下 adb 带 `MSYS2_ARG_CONV_EXCL="*"`。
- 🔴 **gradle**：裸 `./gradlew` 走 Java 8 会失败 ⇒ 必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`；测试任务名 **`:shared:desktopTest`**。
- **本机坑**：无 `strings`（静默返 0 = 假阴性）；原生 Python 不认 MSYS `/tmp`；**禁止从 bash 调 powershell**。

## 混淆/打包三铁律
1. 🔴 **混淆生效只能查产物**（mapping 真改短名 + dex 原类名消失）；「配置写了/构建成功」都不是判据。
2. 🔴 **AGP 8.4+ 不混淆 debuggable 变体** ⇒ debug 验混淆须 `isDebuggable=false`（验完回滚）。
3. 🔴 每次发版归档 `mapping.txt` 到 `.agent_work/mapping/` + 混淆包真机全链路冒烟。

## Windows 桌面端
- 架构：`:app`（壳）· `:shared`（commonMain/jvmSharedMain/androidMain/desktopMain）· `:desktop`。
- 🔴 **jlink 运行时 ≠ 完整 JDK** ⇒ 改 runtime 模块集必须用 **ZIP/exe 复验**，不许用 `gradlew run` 代替。
- 双回归闸双绿才准发布：`verify_runtime_modules.py`、`verify_no_stub_bindings.py`。
- 🔴 **androidx `*-jvmstubs`** 同签名顶级函数静默遮蔽 CMP 真实现（编译零告警、运行期崩）⇒ 已排除 `ui-graphics-jvmstubs` + `navigation-compose-jvmstubs`。
- 🔴 **CMP 窗口 dp == AWT 单位 1:1**；尺寸必须在 `rememberWindowState` **之前**定死。
- **打包**：`./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix`
- **改版本动 3 处**：`app/build.gradle.kts` defaultConfig（权威）· `PlatformEnv.desktop` 的 `DESKTOP_VERSION_*` · `desktop/build.gradle.kts` 的 `arcoVersionName`。
- 🔴 **发版交付**：解包目录 `app/Arco/` 与 `greenZip/*.zip`（日期化）**各拷到 `C:\Users\oscur\Desktop\Arco-Windows\`**。
- 🔴 **启动**用 `Start-Process -FilePath <exe> -WorkingDirectory <dir>`（`cmd //c start` 静默无效）；**判新版看进程 Path 不看标题**。
- 数据目录 `%APPDATA%\Arco`；凭据 DPAPI fail-fast；`device_id` 与 Android 逐字一致。
- 🔴 **交付物无代码签名** ⇒ SmartScreen 首次运行弹「未知发布者」；且无签名 = 无法防篡改 ⇒ **每次发版必须附 SHA-256**。未签名的 20 个可执行文件全部可溯（本工程 + JetBrains skiko + 本机 JDK jlink 提取，上游历来不签），**不是**可疑二进制。
- 🔴 **更新清单零校验**（`UpdateApi.fetchUpdateInfo`）：四镜像 jsDelivr→gh-proxy→ghfast.top→ghproxy.net **首个成功即采用、不交叉比对**，无 hash / 无签名 / 无 pinning，`links[].url` 原样透出。定级中偏下（产物由用户浏览器下载再装，**无静默 RCE**，形态是钓鱼）。加固优先级：清单自校验 > 收缩镜像面（可接已有 `fetchLatestRelease()` 做交叉约束）> links host 白名单。

## 双端都必须真机验证
- 🔴 **桌面冒烟 ≠ Android 没问题**：`androidMain` 的 `actual` 若 `require(context is Context)` 而调用点改无参 ⇒ 潜伏崩溃弹。修法 = 对齐 `appContextOf(context)`。
- 🔴 **装机首启必查 `logcat -b crash`**；混淆堆栈用当次 `mapping.txt` 反混淆。
- 🔴 **冒烟派单不许写「步骤0：卸载旧版」**：卸载会销毁登录态，重装后落扫码墙，所有需登录的功能校验全部作废（2026-10-18 实测踩到）。正确姿势 = **先 `pm install -r` 覆盖安装保登录态**；只有确需验首装链路时才卸载。
- 🔴 **`DebugCredentialInjector` 免扫码方案已废弃**：release 的 R8 把 `org.json.JSONObject` 重命名并裁掉其 `<init>(String)` ⇒ 测试包报 `NoSuchMethodError`；修它需给 `org.json` 加 keep 规则（削弱产物混淆强度），**裁决不做**。

## 冒烟方法论（2026-10-19 用户明令返工后固化）
- 🔴 **冒烟必须看图**：只看代码/logcat 就写「通过」= 无效冒烟。用户原话「冒烟测试必须查新功能的可用以及新布局的视觉效果」。
- 🔴 **子代理可以自己读 png**（space-bunny 的 Read 支持图片，实测能报出截图里第 4 名昵称/UID）⇒ 派单写「自己 `screencap` → 自己 `Read` 判断」。
- 🔴 **`opencode run -f <png>` 必须放在 message 之后**：`-f` 是 array 类型，放前面会把 message 当文件名吞掉（`Error: File not found: [角色]...`）。
- 🔴 **本机 `adb shell input` 全线失效**（`SecurityException: INJECT_EVENTS`；`tap`/`keyevent`/MCP `adb_tap` 全挂）⇒ 唯一姿势 `adb shell "su -c 'input tap X Y'"`（设备 Magisk root）。
- 🔴 **设备休眠会让 `screencap` 得到全白图**（不是全黑）⇒ 冒烟开工先 `su -c 'svc power stayon true'` + `settings put system screen_off_timeout 1800000`。
- 🔴 **坐标只从 `uiautomator dump` 的 bounds 取**：截图是 484×1050 缩放图，设备 1080×2340，按比例换算必点偏。
- 🔴 **点屏方向**：`input swipe x y1 x y2`，y 变小 = 列表往后翻（手指上滑）。

## 云侧安全（2026-10-19 线上实测）
- 🔴 **`arco_public_games` 是可自动更新视图**（owner=postgres、无 `security_invoker`）⇒ 对它 DML 会绕过基表 RLS 落到 `arco_matches`。已迁移 `revoke_dml_on_public_games_view` 收回 anon/authenticated 的 DML（客户端只读该视图，零功能影响）。**新增视图/表后必须核对 `has_table_privilege`，不能只看 SQL 文本**（`pg-ddl.sql` 是过期快照、环境 ID 都不同）。
- 🔴 **`anon` 有表级 INSERT/UPDATE 权限 ≠ 能写**：RLS 策略按 `TO authenticated` 限定后 anon 会被 42501 挡；**判断权限要同时看 `pg_policies.roles` + `role_table_grants` + 实测**。
- 🔴 **`arco-auth` 401 = 凭据被服务端拒**（不是网络）：伪短 token 返 400（格式先校验），格式合法的真 token 才 401 ⇒ 需要重新扫码。此时**所有云端写入静默失败**（`setLadderVisibility` 等只 `ArcoLog.w` 不冒泡）。
- ⚠️ 待裁决：`arco_matches` 缺 `cloud_uid ↔ game_uid` 绑定；天梯分服务端零校验；`authenticated` 可插任意赛季行；`.arco` 备份口令是 6 段明文拼片。

## 工作量估算纪律
1. 🔴 **禁止用「文件数」当工作量代理**（= 平台能力数 × 每能力成本）。
2. 🔴 **抽样结论必须标样本量**；否定性结论必须**全量举证**。
3. 🔴 **兼容性结论 ≠ 工作量结论**。
4. 🔴 必须分「搬迁/重构/新开发」三档；平台侧不存在的实现须先量化并前置告知。

## GitHub 双线拓扑
- 🔴 远程 `main` = **运维线**（`update.json`+workflow，**源码不入库**）；本地 `master` = **源码线**。⇒ **推 workflow/清单必须从 `origin/main` 开分支，绝不把 master 推上 main**。
- 🔴 **「已上线」判据 = `GET /repos/.../actions/workflows` 真有的东西**；本地 commit 不算。
- 🔴 本机 token 无 `workflow` scope ⇒ 改不了 workflows。解法：用户 PAT 或网页上传。
- 热度表 `arco_level_heat`（**DB 时区 UTC，比北京晚一天边界**）；官方源 `bbs-api.miyoushe.com/.../level/full/info`（免登录）。
- GH Actions 延迟属正常，**判活看 `conclusion` 不看 `run_started_at`**。
