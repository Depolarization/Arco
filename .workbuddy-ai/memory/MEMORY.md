# Arco · 项目长期记忆（curated）

> 工程 `D:\AndroidStudioProjects\Arco` —— 千星奇域关卡「元素战争：猛弓」端外数据平台（Android）。
> 权威：**`ARCO-产品设计规格.md`**（v1.8）。过程细节见日流水 `2026-10-11.md`。
> 本文件只留**跨会话有效的约定 / 纪律 / 已定论事实**；细节一律查文档。

## 一、权威层级（动设计前必查）

```
用户最新指令  >  ARCO-产品设计规格.md（本工程唯一权威）
              >  .document/（千星奇域既有调研，可采信但要核实际）
              >  GIGI / GIMW 等外部标杆
```
🔴 **外部标杆纪律**：引用前必须先问「本工程对此是否已有决策」，有则不得覆盖。
🔴 **代码可移植 ≠ 设计可移植**：GIMW 的**代码**高度可复用；GIMW 的**产品设计**与本工程无关。

## 二、硬约束（用户明确交代）

- **只做猛弓一个关卡**（`level_id = 7027512957`）；不判服务器（默认 `cn_gf01`）；不做 i18n；不做系统通知。
- **包名 `com.gimw.arco`**（🔴 装机后不可改）；构建需 **JDK 21** `C:/Users/oscur/.jdks/ms-21.0.12.1`。
- 数据库**不存登录凭据**，但**存玩家全量游玩历史**；**跨设备自动同步一份到本地**。
- **头像必须用千星头像**，禁止米哈游/大世界头像。
- **签名由 agent 管理**：口令**只从环境变量**读（`ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD` / `ARCO_KEY_ALIAS`），**无任何回退**；keystore **不入 git、必须另存备份**。
- 关于页反馈 = B 站 `https://space.bilibili.com/560719483`（`ACTION_VIEW`，禁 WebView）。
- 🔴 **release 必须开 R8 混淆 + 资源裁剪**（实测 17.7 → 4.28 MB）⇒ **已作废**旧决策「不设防逆向」「v1 不开混淆」。

## 三、两条取证纪律（血的教训）

1. 🔴 **机制级结论必须先读权威文档**，不得从邻近代码 / 局部现象推断（`grep` 到的是实现片段，机制写在文档里）。
2. 🔴 **否定性结论的举证责任远高于肯定性结论** —— 说「不是 X」必须**排除所有候选假设**；只排除一个就写「不是 X」是**越级**，会**主动误导**后续接手者。
   ⇒ **没有 ground truth 时写「未定」，不要写「已证伪」。**

   实例：① v1.4 用分布检验推出「`f1` 不是性别枚举」，v1.5 被 GT 推翻。
   ② **T16：移动数据场景测不了 = 「未测」，不是「Supabase 不通」**（根因是本机两卡槽 `ABSENT` 无 SIM），写错会误导。

## 四、已验证的关键事实（可直接用）

- **数据能力**：E1 `levels/game_records`（**必须 `f2=2`**，仅近 ~30 天逐局）· E2 `levels/play_time`（累计秒，全历史）·
  E3 `levels/collection/list`（累计局数，**仅收藏关卡**）· E6 `creator/home_info`（uid → 千星昵称 + 头像）。
- **留存窗口 ≈ 30 天**，无任何翻页可突破 ⇒ **每次打开必须同步落库**（只追加、按 `(gameUid, levelId, playAt)` 去重）。
- **结果四态**：记录级 `f2 = 1` 胜 / `2` 负 / `3` 未完成 / **缺省 = 完成**（游戏内截图 8/8 核对）。
- **kv 键名**：`击杀` / `阵亡` / `助攻`（取 kv 的 `f2`；`f3` 恒为 `"3"`，**不是总值**，不参与计算）。
- **头像**：`creator/home_info` 的 `f4.f4` = `{f1,f4,f5,f6}`；优先级 **`f4`/`f5`（自定义图）> `f1`**；
  `f1 = 900001` 男 / `900002` 女 / `900003` **官方默认占位图**。三图**必须内置进 App**（接口不下发）。
  `creator/home_info` 给的是**千星昵称**，与米游社昵称不可混用。
- **鉴权**：扫码 → `stoken`（寿命 ≥5 天）→ `binding/api/genAuthKey` → `ugc_token`（48 字符，与 `device_id` 强绑定）。**纯服务端，不开游戏**。
- 🔴 **ID 命名空间（已实测定论）**：`creator/home_info` 吃 **game_uid**；米游社 `wapi/getUserFullInfo` 吃**社区 uid（通行证 aid）**。
  两套**无映射** ⇒ 千星昵称/头像**只能**用 `creator/home_info`。

## 五、可复用资产

- **GIMW** `D:\AndroidStudioProjects\GIMW`：鉴权链 / `DsSigner` / `GatewayClient` / ProtoCodec / Room / SyncWorker。
- **GIGI** `D:\AndroidStudioProjects\GIGI`：导航骨架 / 主题（禁动态取色）/ 扫码登录墙 / 多用户管理 / 关于页。
- 取证脚本 `.agent_work/kv_capture/`（`login.py` / `capture.py` / `probe_avatar*.py`）；证据 `.document/evidence/kv_capture/`（82 文件，`README.md` 索引）。
- 云侧 SQL 本地验证 `.agent_work/cloud_probe/validate_p0_sql_locally.py`（`embedded-postgres` PG 18.6 + psycopg）。

## 六、工程卫生

- **git 基线 `1d0f480`**；**每个任务区块完成即 commit**（前缀 `M<里程碑>:` 或 T 号）—— **`git log` 是进度的最终 ground truth**（看板与它冲突时以 git 为准）。
- 🔴 **commit 前自检必须输出空**：
  `git diff --cached --name-only | grep -Ei "session\.json|device_id|qr\.|keystore|\.jks|\.apk|\.aab|\.log$"`
- `session.json` / `device_id.txt` / keystore **永不入库**；`.agent_work/` 是**选择性**忽略：**脚本 `*.py` 与结论 `*.md` 入库**，产物 `out/`、日志、凭据不入库。
- 测试真机 **Redmi K30 5G**，adb 序列号 **`2162f16c`**（Android 10 / API 29）。
  🔴 **adb 不在 PATH**：`~/AppData/Local/Android/Sdk/platform-tools/adb.exe`。
  真机自带 **`/system/bin/curl`**（可直接测 HTTP TTFB，不必外推）。
- 规格每轮变更留「版本变更」痕；**被推翻的结论必须显式作废并留档**（含当时的错误推理）。

### 混淆/打包三铁律

1. 🔴 **混淆是否生效，只能查产物**：① `mapping.txt` 里目标类是否真改成短名；② dex 里原类名字串是否真消失。
   **「配置写了 / 任务执行了 / 构建成功」三个都不是判据**。
2. 🔴 **AGP 8.4+ 不混淆 debuggable 变体**（`debuggable=true` 时静默禁用，只给警告）。
   要在 debug 验混淆必须**同时** `isDebuggable = false`（仅冒烟，验完回滚）。
3. 🔴 **每次发版归档 `mapping.txt`** 到 `.agent_work/mapping/`（永不入库）+ 做**混淆包真机全链路冒烟**。

**本机取证坑**：**没有 `strings` 命令**（`strings|grep -c` 静默返 0 = **假阴性**）⇒ 查 dex 字符串一律用 Python `bytes.count()`；
Windows 原生 Python 不认 MSYS `/tmp` ⇒ 用 `cygpath -w`。

## 七、交付给下游的规矩（v1.7 起）

- 规格 §10.0 **三态**：✅已裁决 / 🟡**默认生效**（未否决即按建议实现，**不要等确认**）/ 🔴待用户输入。
  🔴 **禁止再写「未裁决不得开工」这类会全面停工的规则。**
- **§12 施工准备**是执行者第一站；🔴 **不确定的外部依赖不写进规格**（写「以官方文档为准 + 必须现场验证的 N 件事」）。
- **会赔上核心价值的缺口必须显式写死**（如：登出只删凭据、必须保留本地战绩）。
- 交付前做**验收基准表**（用证据 `.bin` 重算的精确数字），让下游能写成纯函数单测。

## 八、云侧（T13–T16）

**权威链**：`ARCO-云侧安全加固方案.md`（威胁模型/分期）→ `ARCO-云侧P0加固-执行清单.md`（手工执行）→ `.agent_work/p0-hardening.sql`（幂等·可回滚·自带测试）。
**两个目标**：G1 别让人翻别人的战绩（T1 越权）/ G2 别让数据库被打挂（T2 资源耗尽）。
🔴 **P0 只治 T2** —— 盐（`ARCO_CLOUD_SALT`）仍在 release dex 明文；**T1 只能靠 P1**。
P0 = 纯 SQL 三档闸：单次批量 ≤500 · 每用户 ≤50000 · 全表硬闸 5,000,000 · `raw_kv` ≤4096 B · `cloud_uid` 复合索引。
🔴 **故意不加「每分钟速率限流」**（用户要求正常使用绝不能触发）；阈值一律按实测 × 大余量。

### 已定论（CloudBase）

- 🔴 **PG 不按请求计费**：按 **CPU 活跃时长**（每 5 分钟一块 × 0.5 核 ⇒ **14.25 点/块**，342 点/(核·小时)）。
  **同一窗口内 1 次与 1000 次请求同价** ⇒ 成本 = 「一天有多少个 5 分钟窗口有活动」，**与人数/请求数/数据量无关**。
- ✅ 实测账单 95.06 点：**PG-CU 957 核秒 = 90.9 点（95.6%）** · 容量 0.45 点 · API 3.18 点
  ⇒ **CPU 主导成立、存储主导被证伪**。⚠️ 未解释项：91÷14.25 = 6.4 个计费窗口 vs 真机数到 35 个 ⇒ **「哪些窗口被计费」未定**（不影响结论）。
- 🔴 **免费环境不可用**（三条硬阻断：额度耗尽即停服 / 不能开超限按量或加购 / 云函数 3s·256M 不可改）⇒ **用户裁决不花钱 ⇒ 换库**。
- 平台侧：CloudBase 原生限流**只覆盖云函数与云托管**，PostgREST 与 `/auth/v1/*` **无原生限流** ⇒ **SQL 闸是 T2a 的唯一防线**。
- 已验：自定义登录已启用；`sub == user_id`；🔴 旧「用户名+密码」登录**仍活着** ⇒ P1 必须关掉；🔴 `arco_matches` **无 DELETE 策略**（哨兵行只能控制台清）。

### 🔴 换 Supabase（已建库，T16 落地）

- **为什么能换**：安全模型建在 **RLS + 语句级触发器（`REFERENCING NEW TABLE`）+ CHECK** 上，且**服务端代码 0 份**（App 直连 PostgREST）
  ⇒ 硬约束 = **必须 PG · 必须有 PostgREST 网关 · 必须接受外部签发 JWT · 必须有服务端执行点 · 免费额度覆盖 200 人**。
  **排除 Turso / D1 / Atlas / Firestore 的理由是「无 RLS」，不是额度不够**。Neon 次选（同为时长计费）。
- **project_ref = `auvlvmmvelfdovwbhlvv`**（`https://auvlvmmvelfdovwbhlvv.supabase.co`，**东京 region 创建后不可改**）；
  Supabase MCP 已写入 `~/.workbuddy-ai/mcp.json`（`streamableHttp`，**须在连接器页点「信任」**）；官方 agent-skills 已装（审计 P2）。
- ✅ **实测（2026-10-11）**：真机家宽 WiFi `curl`×20 ⇒ **P50 391 ms / P95 473 ms / max 689 ms**（ICMP RTT 90 ms），与第三方 393 ms 吻合 ⇒ **唯一的一票否决项通过**。
  ⚠️ **移动数据未测**（本机 `gsm.sim.state=ABSENT,ABSENT` 无 SIM）⇒ 上线前用带 SIM 的手机补测。
- ✅ **四次 migration 已入项目历史**：`arco_init_schema`（5 表 + 主键 + 4 索引 + **显式 GRANT** + `arco_public_games` 视图）·
  `arco_init_rls`（8 条 policy）· `arco_p0_guards`（`p0-hardening.sql` §1/§3/§4 **原样移植**）·
  `arco_level_stats_retention`（2026-10-12，**第 004 条**：每 `(cloud_uid,game_uid)` 只留最新 180 行，触发器在役，回滚见 SQL §5）。
- ✅ `cloud_uid` = JWT `sub`（P1 后 = `u<gameUid>` 文本）⇒ 🔴 **RLS 一律用 `current_setting('request.jwt.claims',true)::json->>'sub'`，
  不用 `auth.uid()`**（后者返回 **uuid**，类型不符）。
- ✅ **§0 预检全过**：PG **17.11** · `editor_role = matches_owner = postgres` · `bypassrls = true` · `force_rls = false`
  ⇒ **SECURITY DEFINER 守卫函数可见全表、全表硬闸有效**（⇒「原样可搬」这个核心赌注已兑现）。
- ✅ **7 条正负向测试全过**（C1 写自己 / C2 写别人被 RLS 拒 / C3 501 行被批量闸拒 / C4 4097B 被 CHECK 拒 / C5 500 行通过 / C6 跨 uid 被拒 / C7 四表零残留）。细节见换库文档 §10.5。
- ⚠️ **已知缺口**：`arco_seasons` **无 `cloud_uid` 且不挂守卫闸**（对齐 p0-hardening §4 原文）⇒ P1 上线后**必须复查无限插入风险**。
- 🔴 **下一步顺序（不可颠倒）**：① P1 把 `arco-auth` 改 **Supabase Edge Function**（Deno，**非对称私钥**签 JWT，`sub=u<gameUid>`，`role=authenticated`）
  → ② 客户端改造（base URL → `https://auvlvmmvelfdovwbhlvv.supabase.co`、路径 `/v1/rdb/rest/{t}` → `/rest/v1/{t}`、新增 `apikey` 头、🔴 **删除 `ARCO_CLOUD_SALT` 与密码派生**）
  → ③ 数据迁移（现 CloudBase 1 个用户 ≈200 行）+ **端到端真机复测**（走真实 REST，不只是 SQL 模拟）
  → ④ 配保活（7 天不活跃会暂停）+ 按 Supabase 重做平台侧能力核查。
  **① 未完成前不许动客户端**（客户端没有 JWT 来源，改了也连不上）。

### 🔴 免费档运营事实与两份报告（2026-10-12 定论）

- **两问题报告** `ARCO-数据库问题报告-2026-10-12.md`：① level_stats 无界累积（已修，004）② 全量拉取 egress 41–280 MB/月 ≪ 5 GB，优化只做**增量游标+定期全量对账**（gzip/列瘦身已证伪：raw_kv 省不掉）。
- **长期运营评估** `ARCO-数据库长期运营评估-2026-10-12.md`：DB 12–14% / egress 0.8–5.6% / MAU 0.4% ⇒ **免费档可持续**；🔴 **egress 按组织累计不按项目**（官方文档）；真正风险是 **7 天低活跃暂停 ⇒ 保活 cron 必做**；DB 容量可 Actions 全自动告警、**egress 无 API 只能半自动**（客户端台账+Dashboard 巡检，任何「日志精确算 egress」的说法都是假的）；**「新增免费库+自动路由」四轴全输 ⇒ 不推荐**（免费项目上限 2 / 备库 7 天即暂停 / 拆公开墙），正解=单项目治理+Pro 预案（$25/月≈$0.125/人/月）。
- **MCP execute_sql 坑**：多语句只返回**最后一条**结果 ⇒ 要验中间结果用 DO 块 + `RAISE EXCEPTION` 把数字带进异常消息（异常即回滚=天然零污染线上测试法）。
- **Write 工具坑（复发 2 次）**：大 content 会丢 content 参数 ⇒ 大文件用 `cat >> <<'EOF'` 分段写（quoted heredoc 防插值）。

### 🔴 当前位置与下一步（2026-10-12 晚 · 新会话先读这条）

- **数据库三件事已收官**：报告 A/B 入库；migration 004（level_stats 保留策略）已上生产并零污染验证。
- **Cookie Inject 路径 B 直写版已写+编译过+已提交**（commit `078c19a`）：注入器零 app 调用，`compileReleaseAndroidTestKotlin` BUILD SUCCESSFUL。
- ✅ **Cookie Inject 全链路已绿**（2026-10-12 夜）：`am instrument -w -e action import com.gimw.arco.test/com.gimw.arco.debug.DebugCredentialInjector` ⇒ `status=imported, uid_masked=27*****28`；冷启动保持登录；export 往返 882 B。验收基线已达成（`active_account` = `6b7e0a32…` = 注入账号 277195128，尾号 5128；旧 release 自登录账号 `c1edea6a…` = 261958214）。脚本 `.agent_work/cookie_inject_e2e.sh` 可复跑。
- 🔴 **androidTest R8 纪律第 6 条（新）**：测试侧**不许用任何 stdlib 非内联扩展/顶层函数**（`isNullOrBlank`/`isBlank`/`take`/`trim`/`String.format`…）——R8 会把 app dex 里该方法在自己调用点内联后**整条删除**，测试 dex 引用落空 ⇒ `NoSuchMethodError`。「app 自己也在用」不构成幸存证据。空白判断等一律自实现（`isBlankJava`）。
- 🔴 **MIUI 装机路径**：`adb install` 被 `INSTALL_FAILED_USER_RESTRICTED` 拦（USB 安装限制；锁屏系统对话框 shell 身份注入不了 input）⇒ 已 root 设备走 **push + `su -c 'pm install -r --user 0'`**。

### 🔴 v0.1.0 首发状态（2026-10-13）

- **评估结论**（`ARCO-首发可行性评估-2026-10-13.md`）：**可发布**；上线前 P0 保活 cron + P1 DB 容量日报（约 1 人天）；200 人免费档可支撑 6 个月+。
- **推包位置**：`C:/Users/oscur/Desktop/Arco-0.1.0-release.apk`（4.12 MB，versionCode 1，315 单测全过，mapping 已归档 `.agent_work/mapping/` 不入库）。
- **图表轴标签最终算法**（ArcoCharts.kt）：抽样 = 等分取整 `round(j*(count-1)/(n-1))`；绘图区两端按首末标签半宽 inset ⇒ 边缘标签也锚点居中（旧 clamp 会把首末内推半字宽 ⇒ 两端间距紧 ~25%）。像素取证法：`adb pull` + PIL 量标签盒中心距。
- **逐局记录双侧色条均已删**（左=胜负语义色冗余、右=完成/未完成灰字冗余）⇒ 左右边距均 16dp。

### 🔴 上线前运维已全链路上线（2026-10-13/14，commit `a8809af`→`fa49eb8`）

- **全部完成**：migration 007 `arco_ops_capacity`（`arco_capacity_snapshot()`，🔴 分子必须用 pg_database_size，业务表 SUM 会低估 20 倍）+ keepalive（每 3 天）/ capacity-report（每日，≥60% WARN issue / ≥80% CRIT+红叉，同级 open 去重）两 workflow **已在线**；3 Secrets 已配；告警链路实测过（WARN_PCT=1 → Issue #1 建出 → 调回 60 → 无重复）。
- **仓库 `Depolarization/Arco`**：完整历史上 main（远端 T8 的 update.json 提交经 unrelated-histories merge 保全）；🔴 **必须保持 public**——App 检查更新四镜像（jsDelivr+3 个 raw 代理）依赖 public，转 private 会打断存量 0.1.0 更新检查；origin 已设官方 URL（用户原 ghfast.top 镜像 push 不可用，其全局 insteadOf 加速配置未动）。
- 🔴 **本机网络四坑**：github.com HTTPS git 被重置但 ssh 22/443 通、api.github.com 恒通；deploy key 与无 `workflow` scope 的 token 都推不了 workflow 文件（须 classic PAT repo+workflow）；Clash 7897 开启后 `git -c http.proxy` 直推成功；用户全局 `url.ghfast.top.insteadOf` 会重写一切 github.com URL，绕过用 `GIT_CONFIG_GLOBAL=/dev/null`。
- 唯一人工项：egress 周度巡检（抄 Dashboard 三数入执行文档 §4 台账）；执行入口 `ARCO-上线前运维落地-2026-10-13.md`。

### 写 PG 守卫的三铁律

1. **函数必须 `SECURITY DEFINER`** —— 否则函数里 `count(*)` 受调用者 RLS 限制只看得到自己那几行，**全表闸形同虚设**；
   且要求函数属主 = 表属主（或 `BYPASSRLS`）、表未 `FORCE ROW LEVEL SECURITY`。
2. **空批必须放行**（`IF v_incoming = 0 THEN RETURN NULL`）—— PostgREST `resolution=ignore-duplicates` 全落空时转换表为空。
3. **`cloud_uid` 必须建索引** —— RLS 每条 SELECT/INSERT 都落在 `WHERE cloud_uid = ?` 上。
   🔴 **SQL 类交付必须在真 PG 上跑过再交**（本机无 `psql`/`docker` ⇒ 用 `embedded-postgres`）。


## 🔴 工作量估算纪律（2026-10-16 因 Windows 移植估算偏差而立，长期有效）

**背景**：Windows 移植的工作量被低估——文档写了「UI 零迁移」，实际 UI 层需 3 个 ViewModel 去 `AndroidViewModel` + 7 处 `LocalContext` 收敛 + 7 个工厂签名容错化；且 Task 7 的「新开发」清单一直存在却从未量化。用户当场问责。
详见 `ARCO-Windows移植-工作量估算不一致性说明-2026-10-16.md`。

**四条硬规则**：
1. 🔴 **禁止用「文件数」当工作量代理**。工作量 = **平台能力数 × 每能力的实现成本**。
   （反例：80 个文件 import android.* 听起来像「80 个文件要改」，真实成本是「多少个**平台能力**要各造一套实现」。）
2. 🔴 **抽样结论必须标注样本量**；「只有 N 个」这类**否定性结论必须全量 grep 举证**
   （与既有纪律「否定性结论举证责任更高」一致。反例：只看了一个 `GateViewModel` 就写「ViewModel 去 AndroidViewModel」，实际 3 个。）
3. 🔴 **兼容性结论 ≠ 工作量结论**，两者**不得混写在一句话里**。
   （反例：「CMP 与 compose-bom 同代，UI 零迁移」——前半是版本兼容性，后半被读成工作量承诺。）
4. 🔴 估算必须**分「搬迁 / 重构 / 新开发」三档**给出，**不得只给单一总量**；汇报时也按这三档报。

**流程要求**：
- 动工前，若任务含「平台侧本来不存在的实现」，必须**单独列出并量化**，前置告知用户。
- 文档里的乐观结论若被推翻，**必须显式作废并留痕**（含当时的错误推理）。
