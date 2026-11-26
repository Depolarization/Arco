# Arco 业务事实与红线档案 · 技术交接素材（child4）

> 产出日期：2026-11-05 ｜ 调研方式：只读（docs 全文 + .agent_work SQL 底稿 + supabase/functions 源码 + shared/src 文件清单）
> 供《面向 AI agent 的技术特点与工程流程总览》取材。密钥/token/盐一律未转录，出现处均以出处标注代替。
> 引用格式：绝对路径 + 章节/行号；「规格」= D:\AndroidStudioProjects\Arco\docs\ARCO-产品设计规格.md（v1.8，2026-10-11）。

---

## 1. 产品一段话定位

**是什么**：Arco 把《原神》千星奇域关卡「元素战争：猛弓」（`level_id=7027512957`）只能保存约 30 天（外层约束，真实机制 = ≈31 天时间窗 ∧ 每关每次请求 ≤300 行，无翻页）的官方逐局记录，变成一份**永不丢失、可按任意时间窗口（含游戏内赛季）分析的个人战绩档案**（规格 §1.1，行 160；§2.2，行 229）。

**给谁用**：国服（官服 `cn_gf01`）原神玩家，玩猛弓这一关；单设备可绑多个米哈游账号；全中文、无 i18n；小圈子 200–300 人、不开源（规格 §1.2 行 164；§3.1.2 行 526；红线档案「死代码纪律」条）。

**核心功能列表**（v1 主线 + 10-15 之后迭代扩展）：
1. 逐局记录防丢失：启动即同步、只追加不覆盖、按 `(gameUid, levelId, playAt)` 去重（规格 §2.2/§4.1）；
2. 指标分析：胜率（分母只含胜负局）、KDA、连胜连败、活跃时段、四态构成（规格 §6.1）；
3. 任意时间窗口：自然日区间 + 赛季预设（规格 §7）；
4. 跨设备云恢复：新设备静默登录云账号，下行全量历史、只补不删（规格 §5.6）；
5. 端外天梯与段位还原（官方已删猛弓段位，本地推算 + 自建云榜）；
6. 好友关系拓扑（好友上报 + 离线图聚合）；
7. 关卡热度趋势曲线（每日采样累积）；
8. 周报/运营口径报表（心跳 DAU、DN 留存）。

**明确不做**（规格 §1.4 行 176）：系统通知（一律应用内）、渠道服、i18n、动态取色、云函数服务端计算、手动创建/推断赛季（赛季唯一来源 = 官方公告，§7.4）。
**注意**：§1.4 中「不做跨玩家对比/好友/排行榜/段位」是 v1.8 时点结论，其依据「HTTP 层无此数据」后来被部分推翻（`level/full/info` 给 `played_cnt`、`friend_rate` 给好友列表）⇒ 段位/天梯/好友拓扑均已实现；引用规格非目标清单时必须带此时效性标注。

**技术形态**：多模块 Gradle Kotlin（KMP：`shared`（androidMain/commonMain/jvmSharedMain）+ `app`（Android）+ `desktop`（Windows）+ `brokerprobe`），Compose Multiplatform UI；数据面 = 米哈游 ugc-api（protobuf over HTTP）+ 米游社 bbs-api + 官方公告 API；本地 Room 为唯一真源；云侧 Supabase（现网项目 ref `auvlvmmvelfdovwbhlvv`，出处 supabase\.temp\linked-project.json）做备份/跨设备/聚合榜。
⚠️ 冲突留痕：规格 §3.2/§4.2（行 766）写的云是腾讯云 CloudBase（环境 `mw-mb1-d0g66zqrs01c46114`）；现网实际为 Supabase（ARCO-数据库容量评估-2026-11-03.md §0「Supabase 免费档」；ARCO-活跃存留口径与换票心跳-取数手册-2026-10-29.md §2.2 走 Supabase Management API）。引用云侧实现时以 Supabase 为准，规格 §4.2 仅存历史。

---

## 2. 数据模型概览

### 2.1 本地 Room（唯一真源，shared\src\jvmSharedMain\kotlin\com\gimw\arco\data\local\entity\）

11 个实体（规格 §4.1 行 665 起定义前 6 个，其余为后续迭代）：

| 实体 | 主键 | 角色 |
|---|---|---|
| `MatchEntity` (matches) | (gameUid, levelId, playAt) | 逐局记录；只追加，主键即去重键；含 resultRaw 原始值 + rawKv + schemaVersion（映射表可升级重解析） |
| `LevelStatEntity` (level_stats) | (gameUid, levelId, capturedAt) | 关卡聚合快照（累计秒 f5 / 最后游玩 f4 / 官方累计局数 / 是否收藏）；漏采哨兵载体 |
| `SeasonEntity` (seasons) | seasonKey | 赛季（全局不按账号分区）；三段赛程 + wholeStart/wholeEnd + annId 溯源 |
| `ProfileEntity` (profiles) | gameUid | 千星昵称 + 头像 key（内容寻址，只存 key 不存图） |
| `SyncStateEntity` (sync_state) | (gameUid, levelId) | 同步状态 + oldestAgeDays 窗口哨兵 |
| `SyncLogEntity` (sync_log) | id | 同步日志（只追加，本地保留 500 行，只裁日志不裁战绩） |
| `TierScoreEntity` (tier_scores) | — | 段位派生表 (gameUid, seasonKey, startScore, delta, endScore) |
| `LevelHeatEntity` (level_heat) | — | 热度采样缓存 |
| `PlayProbeEntity` | — | 两段式同步的廉价探测缓存（f4/f5 比对） |
| `LadderRankingCacheEntity` | — | 端外天梯榜缓存 |
| `AppVersionEntity` | — | 版本/更新元数据 |

迁移纪律：`exportSchema = true`，禁止 `fallbackToDestructiveMigration()`（规格 §4.1 末）。

### 2.2 云侧 Supabase 表

现网 8 张业务表（ARCO-数据库容量评估-2026-11-03.md §1.2 实测行数/大小）+ 1 张水位表 + 1 个视图：

| 表 | DDL 出处 | 要点 |
|---|---|---|
| `arco_matches`（8,397 行，210 B/行，唯一增长主力） | .agent_work\ops\arco_ops_slim.sql（migration 008）+ pg-ddl.sql | 精简后 9 列：cloud_uid, game_uid, play_at, kill, death, assist, **result_raw int NOT NULL CHECK(0..3)**, schema_version, arco_added_at；PK (cloud_uid, game_uid, play_at)；上行 8 键，旧版客户端带 result/raw_kv/synced_at 会 400（预期拦截） |
| `arco_level_stats`（213 行） | .agent_work\pg-ddl.sql | 与本地同构快照 |
| `arco_accounts`（34 行） | .agent_work\pg-ddl.sql | game_uid/昵称/头像 key；**无任何凭据列** |
| `arco_seasons`（2 行） | .agent_work\pg-ddl.sql | insert policy：ann_id 非空且 parsed_by≥1（只收官方溯源行） |
| `arco_ladder_scores`（55 行） | .agent_work\ladder.sql:56 | PK (game_uid, season_key)；score CHECK 0..1000000；visible=上榜开关；部分索引 WHERE visible；RLS 无写策略，唯三写入口 = SECURITY DEFINER RPC（用 arco_accounts 反查归属，客户端无法冒名写他人行） |
| `arco_ladder_verified`（水位表） | .agent_work\ladder-authority.sql:41 | 服务端权威计分水位：校验到哪一局、当时多少分；仅 service_role；`arco_rank_step`/`arco_inherited_start_score` 与 Kotlin 逐字一致 |
| `arco_friend_level_reports`（511 行） | .agent_work\friend-reports.sql（11-01 删 level_id） | 只存 (cloud_uid, friend_uid, first_seen, last_seen)；RLS 开启且**无任何 policy**；唯一写入口 = `arco_submit_friend_reports` SECURITY DEFINER RPC（覆盖式刷新，删本次列表外的旧行） |
| `arco_usage_daily`（337 行） | .agent_work\ops\arco_usage_daily.sql | 心跳计数表：PK (day, kind, uid_hash, version, platform)；kind CHECK ('auth_ok','auth_fail')；RLS 开启无 policy + REVOKE，仅 arco-auth Edge Function 经 `arco_usage_bump` RPC 写 |
| `arco_level_heat`（17 行） | 建表经 MCP execute_sql 直接执行（.agent_work 未落底稿）；幂等键 (level_id, sampled_day)，见 heat-sample.yml 头注释 | 热度日采样 |
| 视图 `arco_public_games` | arco_ops_slim.sql ⑤ | (play_at, game_uid, result_raw)，anon/authenticated 可读——唯一公开面 |

**鉴权架构**：客户端不经 Supabase 身份体系（`auth.users` 0 行，取数手册 §1「死路」）；`arco-auth` Edge Function（supabase\functions\arco-auth\index.ts，v6 2026-10-21）收 `{cookieToken, accountId, gameUid}`，向上游米哈游验凭据与归属（gameUid 不属该账号 → 403），签发**自签 ES256 JWT**（TTL `TOKEN_TTL_SECONDS = 12h`），错误码按「谁能修」分层：上游网络/超时/5xx → 503（Transport，勿引导重扫）、上游明确拒绝凭据 → 401（真该重扫）、归属不符 → 403；60s 防重放缓存只收**确定性**拒绝（v6 教训：瞬时故障进缓存会把该账号 60 秒重试全挡回同一错）。上游预算 8s+5s 必须小于客户端 OkHttp readTimeout 20s，否则 503 送不到客户端。

### 2.3 心跳/换票机制（活跃数据的唯一可靠源）

- **换票触发**：客户端任何云端请求遇 JWT 临期即换票——`CloudAccess.kt:39 REFRESH_SKEW_SEC=300L`，判定 `expiresAtSec - skew > nowSec`（:180），取数手册 §4。
- **心跳写入**：每次换票成功/失败，arco-auth 调 `arco_usage_bump(kind, uid_hash, version, platform)` 原子 upsert（n+1, last_at=now()）；`day` 由服务端按 Asia/Shanghai 取，客户端无法伪造日期。
- **uid_hash**：`hex(HMAC-SHA256(key, gameUid))[:16]`。🔴 **线上 v7 的 key = 盐的十六进制解码字节（fromhex）；仓库 index.ts 现文是 `TextEncoder().encode(salt)`（文本字节）**——两法同盐不同 key，重部署前不改回 fromhex 会使新旧 uid_hash 序列断裂（取数手册 §2.2 全节）。盐只存 Supabase secrets（`ARCO_USAGE_SALT`），本文件不转录。
- **滞后与覆盖**：心跳 ≤12h（与有没有新局无关），覆盖 34/34 账号；`auth_fail` 行自 v7 起也带真实 uid_hash（可归因「人还在但 cookie 过期」= 流失前兆）。

### 2.4 生命周期与保留策略

- **数据方向铁律**：官方服务端只删不加（出窗即永久消失）⇒ 云端/本地一律**只追加、按 play_at 去重，任何情况下不用服务端结果覆盖本地**（规格 §2.2 行 229；§5.6 R1–R7）。
- **保留**：本地 `matches` 不裁剪、`sync_log` 留 500 行；规格 §4.2 建议 `arco_level_stats` 云侧最近 180 条/关、`arco_sync_log` 90 天（⚠️ 容量评估实测的现网 8 表中无 arco_sync_log，未建或未保留——引用保留策略时以容量评估为准）。
- **容量**（ARCO-数据库容量评估-2026-11-03.md）：13.19 MB / 500 MB（2.6%）；82.7% 是 PostgreSQL 系统开销；稳态增速 0.042 MB/天、人均 262 行 ≈ 55 KB/用户·战绩；34 用户 ≈33 年，1000 用户 ≈1 年；**比磁盘先撞的可能是出口带宽（免费 5 GB/月，全量恢复上界估算 34 用户 ≈1.7 GB/月）**；建议 300 用户时给 arco_matches 上保留策略（如 12 个月）而非优化表结构。
- **四条 GitHub Actions 定时线**（.github\workflows\）：`keepalive.yml`（每 3 天 04:00 UTC，防免费档 7 天不活动暂停）、`season-sync.yml`（每 30 分钟抓赛季公告，与客户端上报双兜底；早退不是终态判定，赛季结束前 6 小时窗口内每轮再来）、`heat-sample.yml`（每日 05:05 UTC）、`capacity-report.yml`（每日 05:00 UTC 巡检容量）。

---

## 3. 核心业务特性的技术实现要点

**热度**：官方 `level/full/info` 的 `level_detail` 只给当前单值（猛弓 hot_score=2860 / good_rate=68%），无任何历史 ⇒ `heat-sample.yml` 每日定时免登录采样（带 Referer + x-rpc-* 头，3 次重试线性退避）→ `arco_sample_heat` RPC（service_role）幂等落 `arco_level_heat`；诚实性规则：官方返回 "--" 存 NULL 不写 0，解析失败不写库并 ::warning::。客户端 `LevelHeatClient`/`data\heat\HeatParser|HeatRepository` + `HeatTrendCards.kt` 渲染；2026-11-03 卡片从「我的」页迁游玩页，2026-11-04 下沉 `jvmSharedMain` 双端共享（红线档案「死代码纪律」条 1）。坑：PostgREST 对 void RPC 返回 **204 不是 200**，首跑曾误报失败。

**好友拓扑**：数据源 `levels/friend_rate`（口径 =「玩过该关卡的好友」，上报时刻快照）；客户端静默上报经 `arco_submit_friend_reports` 覆盖式刷新（好友移除即删行）；云端只存 uid 对，**无昵称无头像**，RLS 无 policy、读仅 service_role。离线聚合：`.agent_work\friend_topo_build.py`（networkx Louvain 社区 + kamada_kawai 布局 + headless Chrome 出图）；2026-11-03 实跑 14 上报者 / 177 节点 / 716 边 / 全连通 / 6 社区 Q=0.164。隐私口径（11-03 用户裁决，比原「掩码」更严）：**无昵称一律不显示，连掩码 u1234·· 都被否**；完整第三方 uid 永不入导出物。反直觉事实：716 边互报对 = 0（好友列表会变，快照口径）⇒ 图编码设计前先验证该边型在数据里是否存在。

**段位继承**：官方已删猛弓段位（`rank_type=LEVEL_RANK_TYPE_INVALID`、`tier_card=null`）⇒ 纯本地还原：官方 7 档 31 条段位表 + 33 条继承表做成常量纯函数（`domain\rank\RankTables|RankLocate|RankInherit|RankSimulation|ScoreAfterMatch`）；每局计分 胜+80 / 负−20 / 未完成−80 / 完成 0，**<800 分失败不扣（新手保护）⇒ 必须按时间序逐局模拟，不能计数求和**；无法判 4/8 人局（记录只有 3 字段），统一按 8 人档，已知误差用户已接受。继承上限 = 中坚 3 星 = 1100（取区间下界，属约定）。**2026-11-04 规格变更（已实施）**：零对局赛季也产 `delta=0` 继承行并推进继承链（推翻 2026-10-18「零对局整季跳过」裁决），边界规则 = 首个有对局赛季之前不产出（保护 T11 的 0 场账号空态），连续空季逐季降档 5040→1100→500→200→0；实施关键坑：`ensureRanksComputed` 原早退条件使老用户永远看不到新规则，改为「最新赛季缺行就重算 + 重算出新行立即补报」。服务端 `arco_submit_ladder_score` 钳位 `hi/lo = 继承基线 ± 80×本季新增局数`，零对局时 hi==lo==base ⇒ 客户端报任意值都会被钳成继承分——**服务端早已准备好，缺的只是客户端那一行**。措辞红线：分数是推算值，禁称官方数据；禁用「历史最高」，用「有记录以来的最高」。

**周报/运营口径**：后端无昵称列，昵称补全走本地库（`profiles_from_desktop.py` 读 `%APPDATA%\Arco\arco.db` 的 profiles，缺的退回 `UID <game_uid>`，**不编名字**，取数手册 §2.2）；DAU/DN 留存配方见 §6 口径节；客户端侧落点 `ui\screens\report\ReportContract.kt`。

**同步子系统**（规格 §5）：S0 换票 → S1 play_time → S2 收藏 → S3 game_records(f2=2) → S3b home_info（容错铁律：装饰性数据失败不阻塞、保留上次成功值、只拉当前激活账号）→ S4 映射去重只追加 → S5 上行（失败不阻塞）→ S6 抓公告解析赛季 → S7 写 sync_state。两段式改造（段位文档 §10.5 定稿）：P1 廉价探测（play_time 的 f5 全历史单调不减 ⇒ 玩过必增）+ P2 按需全量 + 12h 兜底；五条派单补丁里最要紧的一条：**探测判无变化会连带跳过赛季边界刷新 ⇒ 新赛季首日段位会算错**，必须补「赛季表未覆盖今天 ⇒ 强制全量」。失败分级 L1/L2/L3，retcode 必须有符号解释（`18446744073708551183` = `-1000433`）。漏采校验唯一必实现的是**时长哨兵**（E2.f5 单调不减）；「累计局数差」只能表述为「可能缺失」，禁止「漏采 N 局」。

---

## 4. 红线清单（原文级转录）

> 出处：D:\AndroidStudioProjects\Arco\docs\ARCO-接手必读-红线与事故档案.md（下称「红线档案」）。以下为该文 §一判定口诀与 §二五条红线的原文转录（脱敏未动语义；文内设备序列号为原文所有，非凭据）。**记忆铁律：`.workbuddy-ai/memory/MEMORY.md` 内联了红线结论；两者冲突时以用户最新指令为准。**

**授权总则（红线档案 §一）**：「用户给的是**任务级**授权，不是**能力级**授权。默认全为「否」，逐项翻成「是」必须有用户当轮的原话。」改客户端源码 ❌、改服务端 ❌、编译/跑单测/gradlew ❌、装机/推包/adb 写 ❌、**adb 读操作也 ❌（读也算动设备）**、git add/commit/push/tag ❌、发版/建 Release/改 arco-update.json ❌、创建定时任务 ❌——逐项解锁条件均为用户当轮明确原话。
**判定口诀（原文）**：「用户说「解决这个问题」= 允许我**调查并给方案**，不等于允许我编译、打包、动设备、改源码、提交。「解决」到什么程度由用户下一句话决定，不由我替他决定。」

### R1 · 永不把代码送到公网（绝对红线，无例外、无冻结期区别）（原文）

> 源码只在本地 `master`。远端 `main` 是**运维线**，只有 `arco-update.json`(+`.sig`) 和 4 个 workflow。
> **绝对禁止**：`git push`、`git push --tags`、`git push --force`、`gh repo sync`、任何把代码内容上传到 GitHub / Gitee / 公网的行为。从 master 推 main 会泄露全部源码 —— **这就是过去那次严重事故的成因**。
> 更新清单只走 **GitHub Contents API**（`PUT /contents/{path}?branch=main`，只传 `arco-update.json` 与 `.sig`）；Release 的 tag 用 API 以 `target_commitish = 运维线 commit` 创建，**不得建在 master**。

### R1b · 本地 commit 由「冻结期开关」控制（原文）

> 用户 2026-10-20 定稿口径：冻结期——本地 `git add`/`commit` ❌ 一律不准，`push` ❌ 永远不准；解冻期——本地 commit ✅ 允许（按用户指令执行），push ❌ 永远不准。
> 冻结期内**连「要不要 commit」都不许问** —— 提议本身就在把红线当选项（见事故 A4）。进度留档写 `ARCO-待办清单.md` 和 `.workbuddy-ai/memory/YYYY-MM-DD.md`，**不写 git**。
> 🔴 **判断当前状态**：看 `.workbuddy-ai/memory/MEMORY.md` 的「当前状态速览」第一条。那里没有明确写「解冻」，就按**冻结**处理 —— 沉默等于冻结，不是解冻。
> （解冻只解开「本地 commit / 编译 / 改客户端 / 动真机（需点名设备）」，**不解开 R1 公网禁令**。）

### R2 · 版本冻结期内，客户端修改只进待办，不落源码（原文）

> 用户 2026-10-20 三次说过同一件事：「服务端随时可改。**客户端已发布，本版本周期内暂不改**。」「**先从后端修**这个赛季显示 bug 吧，**别编译 Windows 版了**，客户端已经发布过了。」「对客户端的修改**写进待办**，收集几天错误和反馈再开始着手下个版本，**此前不编译任何版本**。」
> 冻结期内发现的客户端缺陷，正确去处是 `ARCO-待办清单.md`（按 T 编号，含现状/影响/改法/验证/状态），不是 `shared/` 下的任何一个 `.kt`。
> 若已改（如 2026-10-20 的事故 A1），**不要自行回滚**——用户说「无需回滚」；但必须在待办里标注「源码已改，未经授权，随下个版本一起评审」。

### R3 · 不擅自编译、不擅自打包、不擅自发版（原文）

> 「编译」包含但不限于：`./gradlew` 任意 task、`:shared:compileKotlinDesktop`、`:shared:desktopTest`、`assembleDebug/Release`、`packageDistributionForCurrentOS`、`msi`/`dmg`/`zip` 任务。
> 跑单测、跑 lint、跑 `gradlew tasks` 也算。理由是：**任何构建都会污染 `build/`、可能触发签名/版本号副作用**。
> 用户说「验证一下」时，先问自己：能不能**只读**验证（读代码、查日志、查库）？能就不编译。

### R4 · 不擅自动真机（原文）

> 本机常年挂着多台设备（如 Redmi K30 5G `2162f16c` 与 Redmi Note 7 `ac9bcc9a`），**可能同时被别的 agent 使用**。
> 「读一下真机上的 SharedPreferences」「截个图」都算动设备。**读也要授权。**
> 获授权后仍需：`-s <序列号>` 显式指定设备（禁止裸 `adb`，避免命中别人那台）；先 `KEYCODE_WAKEUP` 再判定界面（锁屏/doze 会造成假象，见事故 A6）。
> 用户明确点名过的那台以外，一律不碰。

**补充业务性红线（同为用户裁决，散见各文档，交接必须带走）**：
- 登出必须保留本地战绩（只删凭据）；「删除账号数据」独立入口 + 两次确认（规格 §8.4.0）。
- 凭据与数据分离：stoken/cookie_token/ltoken/authkey/ugc_token 只存本地 Keystore+AES-GCM，**绝不上云、云里任何集合不允许出现凭据字段**，上行前字段白名单校验（规格 §3.1.1/§4.2.1）。
- 跨设备合并方向只有「补」，不做「以云为准」覆盖；首次下行纯增量（规格 §5.6）。
- 米游社 uid（通行证 aid）≠ 游戏 game_uid，两套命名空间无映射，传错会拿到同号的另一个人（规格 §C.7）。
- UI 禁止编造：追溯不到数据能力基线字段的数字禁止显示；禁止「即将上线」占位；禁止把完成/未完成的局说成「解析失败/数据缺失」；禁止显示名次（无排行榜端点）；禁用「历史最高」措辞（规格 §2.4/§2.6；段位文档 §11）。
- Arco 绝不代用户执行收藏/取消收藏（写操作改变用户游戏内状态）（规格 §5.4）。
- 密钥纪律：盐/密钥只从环境变量读，永不入库、永不打印、不落盘；临时文件落 D:/Agent/tmp（红线档案 §六）。
- 注释与暂时死代码是明确允许的形态，不得按「整洁」惯例清理；受保护死代码清前先搜「死代码纪律」标记（红线档案 §六；热度一支已于 2026-11-04 解冻为活代码，奇域详情一支仍完整保留在 :app）。

---

## 5. 事故档案 · 可泛化的教训模式

出处：红线档案 §三（A1–A12）。逐案事实请回原文核对，此处只提可迁移模式：

| # | 事故 | 可泛化模式 |
|---|---|---|
| M1 | A1–A4（冻结期改源码/编译/动真机/提议 commit，四条同犯） | 授权是任务级的：调查任务 = 只读取证 + 给方案；「解决」的深度由用户下一句话决定；冻结期连提议都算违规——**把红线当选项本身就是踩线** |
| M2 | A5（凭单张截图断言登录态掉了） | 单点弱证据不能支撑否定性/状态性结论；先查服务端状态码曲线再下断言 |
| M3 | A6 → A12（同一坑原样复发：息屏 Doze 断 WiFi 被判成网络故障/掉登录） | **环境前置检查必须固化成动手前的固定动作**，写在文档里的「事后判据」拦不住人；看到 NETWORK_FAILED/要扫码/页面空白，第一动作查 `mWakefulness`；默认配置（stay_on=0、10 分钟息屏）决定了这是必然坑不是偶发 |
| M4 | A7（认错用户、写坏他人天梯分） | **写库前两条独立指纹必须吻合**；本人身份用「高亮行」等独立锚点交叉验证；错写必须精确回滚 |
| M5 | A8（用错签名私钥致全端更新失败） | 密钥与制品必须配对验证（复验用客户端内置公钥）；同名/同用途密钥文件多套并存时，先验配对再用 |
| M6 | A9（声称已实现，实际没写进代码） | **draft 通过 ≠ 代码落地**；「已完成」的证据必须是我刚重新读过产物，不是记忆里的计划 |
| M7 | A10（把 CHECK 拦截误归因，实际 BEFORE 触发器先执行） | 故障归因按执行顺序：触发器 → 约束 → 视图 → RLS；不能只看到报错文本就近取因 |
| M8 | A11（把故障主因判给全局冷却，证据不支持） | 被推翻的结论必须**显式作废并写清当时的错误推理**，不许悄悄改口径 |
| M9 | 好友拓扑手册 §1（可行性报告触发条件满足半年，脚本一直挂着） | 甘特/触发类标记要带「到期复查」；挂起任务不会自己醒 |
| M10 | 取数手册 §2.2（仓库代码 TextEncoder 与线上 fromhex 不一致） | 「读仓库 = 读线上」不成立；部署物与源码漂移是数据口径断裂的常见源，重部署前先做序列兼容评估 |

**元教训（红线档案 §四，四道开工自检）**：改任何东西前先答四问——①这步会写什么（源码/构建产物/数据库/真机/git），逐个问用户当轮说了可以吗；②用户原话里有没有禁语（暂不改/别编译/先别发/只查/只要报告）；③我说「已完成」的证据是什么；④要动真机时屏幕亮着吗（`dumpsys power | grep mWakefulness=` 排在任何 adb 之前）。

---

## 6. 数据口径约定（活跃 / 存留 / 段位 / 时间）

### 6.1 对局结果口径（全链路统一）
- `result_raw`：**0=完成（官方缺省显式化）/ 1=胜 / 2=负 / 3=未完成**；客户端 `LevelFieldMapping` 负责 0→FINISHED 还原（arco_ops_slim.sql；精简报告 §二）。本关卡**无平局**；官方将来新增值一律 UNKNOWN。
- 胜率分母**只含胜+负**；完成/未完成/未知不计入胜率分母、不计入 ΣK/D/A；四态全部计入场次 N；连段（连胜/连败/最长）被完成/未完成/未知**中断**（规格 §6.1 行 993）。
- 只有分出胜负的局才有 K/D/A kv——是关卡作者行为，不是解析失败（规格 §2.6）。

### 6.2 时间口径
- 全工程时区统一 `Asia/Shanghai` 常量，禁止 `TimeZone.getDefault()`（规格 §6 行 989）。
- **单位陷阱**：`play_at` 是 epoch 秒；`arco_added_at`/`captured_at`/`fetched_at` 是 epoch 毫秒；`last_at` 是 timestamptz（取数手册 §2.2）。
- 逐局间隔只能叫「间隔」，禁止叫「时长」（接口无逐局时长字段，规格 §6.1）；累计游玩时长必须标注「全历史」。

### 6.3 赛季口径
- **2026-10-18 裁决（取代 §2.3 原条）**：从逻辑到 UI 的时间区间**一律统一为「赛季完整阶段」`[wholeStart, wholeEnd]` 闭区间**——赛季首尾相接 gap=0（7.0.whole_end == 7.1.whole_start == 1790118000）；按游玩期取数会把展示期+下季准备期对局丢进无主区间，线上实测 456 局丢 60 局、1 人被误判整季未玩（规格 §2.3.1）。
- **计分窗口仍用游玩期**（段位 delta 只算游玩期局，官方明文；段位文档 §4.3）；首页窗口条保留「赛季全程/赛季游玩期」双选项（查询功能不受裁决收窄）。
- 赛季来源唯一 = 官方公告流水线（getAnnList type_id=26 必带 uid → getAnnContent 正文解析三段赛程），公告只覆盖当前版本 ⇒ **必须落库累积**，历史赛季人工补录（规格 §7.3/§7.4；段位文档 §5.3.1 幻演赛季边界）。

### 6.4 活跃/存留口径（取数手册全篇，2026-10-29）
- **换票心跳（推荐）** = `arco_usage_daily.kind='auth_ok'`：≤12h 滞后、34/34 覆盖，可做 DAU/D3/D7/周 cohort。`auth_fail`（v7 起带 uid_hash）= 打开但登录被拒 = 流失前兆。
- **新增落库口径**（`max(arco_added_at)`）是「内容存留」不是「人存留」：只在有新行时前进，无新局冻结（实测最长 13.1 天），**系统性低估**——34 账号 15 个被低估 ≥1 天、6 个 ≥7 天。
- **最后游玩** = `max(play_at)`（秒）；**建档时间 `fetched_at` 不可靠**（实测比心跳首日晚 5 天），不能当 D0。
- 存留配方：D0 = `min(day)`（首次 auth_ok 自然日）；活跃日集合 = auth_ok 的 day（要含登录失败并上 auth_fail）；DAU = `count(distinct uid_hash) where kind='auth_ok'` 按 day 分组；DN 留存 cohort=周(D0)，retained=存在 day≥D0+N。实测（未剔测试号）：W1 27 人 D3=89%/D7=74%；W2 7 人 D3=71%/D7=43%。
- **四个必扣偏差**：①左删失（表建于 2026-10-15，更早活跃不存在 ⇒ 早期 cohort D0 偏晚 D7 偏高）；②测试号 Oscuro(261958214)/桜さくら猫(277195128) 先剔；③代查设备（2026-10-16 DAU 23 是一台设备跑 5 个号）；④platform/version 切分不可用（桌面端也报 1.0.2；v5 前老客户端 66 行空串）。
- **心跳盲区**：关云备份（cloud_backup_enabled=false）或全程离线的人永不换票 ⇒ 心跳口径是「用云的人」不是装机全量；真·日活需加 `app_open` 心跳（改 kind CHECK + 客户端上报，属写操作需批准）。
- **死路（别再查）**：auth.users 0 行（自签 JWT 不经 Supabase 身份）；后端无昵称列；`arco_ladder_scores.updated_at` 有 2026-10-20 同事务批量灌数常数，当时间轴必须先剔除。

### 6.5 段位/天梯口径
- 分数是**推算值**（官方 tier_card=null），禁止暗示官方数据；呈现沿用官方格式「xx 段位 xx 星，xx 分」；禁显示名次。
- 「历史最高」禁用 →「有记录以来的最高/已记录数据中的最高」；关于页数据说明必须写明推算性质与官方留存上限（段位文档 §11）。
- **段位页与排行榜口径必须一致**（2026-11-04 裁决 R1）：两处同源 `tier_scores`；本人榜上行由 `patchSelfScoreWithLocal` 覆盖为本地值——**他人行仍读云端钳位值**，全局一致需服务端回写链路（未做，已登记）。
- 上报闸门 `ladderVisible`：只有「备份开+上榜开」的用户才上报；没开上榜的用户段位页显示继承分、榜上无人——是用户选择，非口径不一致。
- 服务端钳位：`arco_submit_ladder_score` 上下界 = 继承基线 ± 80×本季新增局数（ladder-authority.sql part2）；历史事故模式：分数在战绩上传前上报 ⇒ 服务端局数偏旧 ⇒ 上限压低 ⇒ 云端分被压低（LadderViewModel.kt:470-479）。
- 排行榜排序 `score desc, game_uid asc`；同分 1100 灌满时观感接近 uid 字典序随机（7.2 赛季预期行为，已接受）。

---

## 7. shared/src 核心领域模型文件清单（相对 shared\src\jvmSharedMain\kotlin\com\gimw\arco\）

- **domain/**（纯函数层，单测覆盖）：`ArcoConstants.kt`（SYNC_MIN_INTERVAL_MS 等常量）；`model\LevelFieldMapping.kt`（关卡存档语义映射，内置常量不落库）、`model\TimeWindow.kt`；`rank\RankTables.kt | RankLocate.kt | RankInherit.kt | RankSimulation.kt | ScoreAfterMatch.kt | RankStreak.kt`（段位还原六件套）；`stats\Match.kt | MatchStats.kt`（指标计算）；`heat\DailySeries.kt | HeatSummary.kt | RateSummary.kt`；`sync\CloudSyncPolicy.kt | FriendReportDelta.kt | ProbeDecision.kt`；`time\GameDay.kt`；`util\ChartMath.kt`。
- **data/local/entity/**（Room 11 实体）：见 §2.1 表。
- **data/local/dao/**：Match/LevelStat/Profile/Season/SyncLog/SyncState/TierScore/LevelHeat/PlayProbe/LadderRankingCache/AppVersion 各 Dao + `ArcoDatabase.kt` + `LocalRepository.kt`。
- **data/** 其它子系统：`auth\`（AuthManager/AuthHttp/QrLoginSession/CredentialStore/DsSigner/DeviceIdStore 等，米哈游登录链）；`gateway\`（GatewayClient/ProtoCodec/GameRecordsDecoder/OwnRecordsClient/LevelFullInfoClient/LevelHeatClient，protobuf 编解码）；`season\`（SeasonCapture/SeasonHtmlParser/AnnouncementHttp/ManualSeasonSeed）；`cloud\`（CloudAccess/ArcoAuthClient/CloudBaseGateway/CloudBaseHttp/CloudDataMapper/CloudGateway/CloudResultStore/CloudWhiteList）；`sync\`（SyncOrchestrator/UploadMerger/EventSyncTrigger/ReplicaMatchRepairPolicy/CloudRestoreOutcome/SyncOutcome）；`peers\`（PeerRepository/PeerDataCoordinator/ProfileResolver，同玩者数据）；`heat\`（HeatParser/HeatRepository/HeatSample）；`keepalive\`（KeepAlive/KeepAliveRunner/AutostartPreference）；`transfer\`（Backup*，本地导出导入）；`update\`（UpdateChecker/UpdateApi/UpdateMirror/UpdateUrlPolicy/UpdateVersion 等）；`settings\`（AccountPool/SettingsPreferences）；`window\`；`avatar\`（WorldAvatarClient/UidCode）。
- **commonMain** 仅 platform 壳（ArcoLog/PlatformEnv/HelloScaffold）——核心域模型全部在 `jvmSharedMain`（Android/Windows 双端共享）。

---

## 8. 待证项与建议下一步

1. **规格 §4.2 的 CloudBase 时代保留策略**（level_stats 180 条/关、sync_log 90 天）与现网 Supabase 实际建表清单有出入——查 Supabase information_schema 一次对账（只读），把「规格建议 vs 现网实际」收敛成一张表。本次未连库，全部现网行数引自容量评估 2026-11-03 实测。
2. **`arco_level_heat` / `arco_sample_heat` 的 DDL 底稿未落 .agent_work**（建表疑似经 MCP 直接执行）——建议从 information_schema 导出补档，否则换库时丢 schema。
3. **周报的客户端渲染形态**未在本次必读清单内——如需展开，读 ARCO-周报月报-可行性调研-2026-10-16.md 与 ui\screens\report\ReportContract.kt。
4. **uid_hash 双口径**（TextEncoder vs fromhex）在 index.ts 现文与取数手册之间冲突——重部署 arco-auth 前必须裁决（取数手册 §2.3 给了两条路）。
5. 段位继承评估报告 §6.3 的「全局口径一致」（服务端钳位结果下行回写 tier_scores）为已登记未实施项。
