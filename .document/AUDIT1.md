# GIMW 端点全集 · 文档覆盖审计

> 🔴🔴 **2026-09-30 事后警示（阅读前必看）**：本审计对 `levels/publish_trend/list` 的定性
> 「**全站**更新/首发动态流，与用户无关」**已被推翻** ⇒ 实为「**我订阅的作者的动态流**」。
> 判据：流内作者集合 A ⊆ `subscribe_level/batch` 入参集合 B，且 A − B = ∅（零例外）。
> 本文件中凡出现"全站"处（§结论摘要第 5 条、§4 表第 4 行、§5 相关段落）**均为当时的错误认知**，保留原文仅作审计留痕。
> 正确结论见 `.agent_work/UGC_CAPABILITY.md` §8.39-D / `千星奇域-抓包接口全量字典.md` §7 第 6 行。
>
> 🔴 **另注**：本审计的「45 端点 / 502 次」是**单文件**口径；全量口径为 **855 端点 / 94 host，
> 其中真 API 端点 121 个（7 个 API host）**（详见 `千星奇域-抓包接口全量字典.md` §2）。

> 审计对象：`GIMW-产品设计报告.md`（v3.2，886 行） 对 `endpoint_full.json`（45 端点 / 502 次 / 三抓包合并）的覆盖度
> 审计方式：**纯文档 + 本地抓包落盘产物重解**（`.agent_work/pccap/gcg/hits.jsonl` 自研 wire-format 解析），**零网络请求、零既有文件修改**
> 审计日期：2026-09-30
> 证据等级沿用 gcg 报告口径：【实证】/【高置信推断】/【未验证】

---

## 结论摘要

1. **主代理的 `missing_in_gimw` 17 项全部为真，0 假阳性**（含提示里怀疑的 `comment/hots` —— 逐行核对确认 GIMW 全文 `grep hots` = 0 命中，§2.2 L180 讨论的 "HOT 池" 是**网页版**排序池，不是游戏端端点）。
2. **但主代理漏判了 9 项**：`levels/collection/tiny_info`(7)、`comment/user`(4)、`bbs/detail`(4)、`bbs/like`(3)、`bbs/list`(2)、`bbs/comment`(2)、`comment/reply`(2)、`levels/collection/collect`(2)、`web/ugc_token`(1)。原因是自动匹配退化为裸名子串，撞上了 GIMW 正文里的英文词（list / detail / like / comment / reply / user / collect / status / ugc_token）。
3. **真实完全未覆盖 = 23 个端点 / 128 次请求（25.5%）**；另有 3 个 `levels/achievement/*` 被 L215 的 `levels/achievement/*` 通配**空洞覆盖**（一行"玩家成就"，无字段、无产品含义）。
4. **用户点名项 A「获取我订阅的奇匠列表」：服务端不存在该端点。** `users/subscribe_level/batch` 是**按 uid 查状态**的状态查询器（入参 packed uids），不是列表源；订阅名单只能由客户端把"关卡 → 作者 uid"本地去重得出。
5. **用户点名项 B「最新订阅动态」：≠ `levels/publish_trend/list` 的订阅流。** 该端点是**全站更新/首发动态流**（3 个 tab：`All` / `FirstPublish` / `Mine`），实测流里全是与用户无关的陌生作者、时间戳跨 3 个月 ⇒ **与"订阅"无关**；真正与订阅的耦合只在"逐条渲染订阅按钮"这一层。

---

## 1. 真实缺口表（去伪存真后）

### 1.0 覆盖度核算方法与三个数字

| 口径 | 数值 | 依据 |
|---|---|---|
| 端点全集 | **45 个 / 502 次** | `endpoint_full.json` `all`（45 键，值求和 502） |
| GIMW **精确**命中（路径原样出现） | 19 个 | 逐端点 `endpoint_path in GIMW全文` |
| 剔除 1 个假阳性后真实覆盖 | **18 个** | `comment`（裸端点）命中的全是 `comment/floor`、`FetchAllComments`、`comments/*.jsonl` 子串 → GIMW L181/182/183/490/765/816 |
| GIMW **精确**未命中 | **26 个** | 下表 |
| 其中被通配空洞覆盖 | 3 个 | GIMW L215 `levels/achievement/*` |
| **真实完全未覆盖** | **23 个 / 128 次（25.5%）** | 26 − 3 |

**「自动匹配器漏判」9 项的逐条证伪**（裸名命中全部为子串误撞）：

| 端点 | 次数 | 裸名 | GIMW 全文实际命中情况 |
|---|---:|---|---|
| `levels/collection/tiny_info` | 7 | `tiny_info` | L216 只有 `static/levels/tiny_info`（**静态网关变体**），登录态变体未列 |
| `comment/user` | 4 | `user` | L211/L677 的 "uid" 属他人词；`comment/user` = 0 命中 |
| `bbs/detail` | 4 | `detail` | L204 `levels/detail`；`bbs/*` 全文 = 0 命中 |
| `bbs/like` | 3 | `like` | L182 `reply/like`、`comment/like`；`bbs/*` = 0 命中 |
| `bbs/list` | 2 | `list` | 同上 |
| `bbs/comment` | 2 | `comment` | 同上 |
| `comment/reply` | 2 | `reply` | L182 `reply/like`（**网页版**）、L181 `sub_replies`；游戏端 `comment/reply` = 0 命中 |
| `levels/collection/collect` | 2 | `collect` | L205/L208/L317/L341 的"收藏"全部指 `levels/collection/list`；`collect` 端点 = 0 命中 |
| `web/ugc_token` | 1 | `ugc_token` | L158/L507/L645 讲的是 `ugc_token` **概念**，未点名 `web/ugc_token` 端点 |

### 1.1 真实缺口表（23 端点，按抓包次数降序）

| # | 端点 | 次数 | 一句话语义 | 已有结论出处 | GIMW 是否覆盖 | 产品价值 |
|---|---|---:|---|---|---|---|
| 1 | `levels/trend/user_friend_trend` | **33** | **某关卡**最近 N 天有哪些好友玩过（按日期分组的**好友 uid** 列表） | gcg §4.1 L274；`UGC_ENDPOINTS_UNPACKED.md` L19/L729-L728 字段树；memory 09-30 L205/L221 | ❌ 未覆盖 | ★★★（数据）/ 合规须登记 PII |
| 2 | `level_rec/lib_level_list` | 14 | 关卡库列表入口（`f4='5001'`），**实测两场均返回空** | gcg §4.2 L285；`UGC_ENDPOINTS_UNPACKED.md` L893-L920 全字段；`endpoint_census.md` L68 | ❌ 未覆盖 | ★★ |
| 3 | `comment/hots` | 11 | **游戏端关卡热评列表**（`f3={游标,20,sort=1}`），评论模块首页入口 | gcg §4.3 L295 + 附录A L644-L645 评论项字典；`UGC_CAPABILITY.md` L332（rc=0 + 纯服务端复现）；`PC_CLIENT_API.md` L160 | ❌ 未覆盖（GIMW 全文 `hots`=0；L180 的 "HOT" 指网页版排序池） | **★★★**（产品第一功能） |
| 4 | `levels/publish_trend/list` | 9 | **全站关卡更新/首发动态流**，3 个 tab：`All` / `FirstPublish` / `Mine` | gcg §4.2 L288；`gcg/hits.jsonl` 18:32:41-53 本次重解（见 §3）；memory 09-30 L204/L208-L210 | ❌ 未覆盖 | **★★★**（种子源）/ 须登记 PII |
| 5 | `levels/get_lang_data` | 7 | 关卡**多语言文案资源包 `.bytes` 直链** | gcg §4.1 L270；`hits.jsonl` 18:21:45 REQ/RESP（`f2=236/25`、`f4='<level>_<id>'` → `f4.f1=<ugc-upload .bytes URL?auth_key>`）；`endpoint_census.md` L111 | ❌ 未覆盖 | ★★ |
| 6 | `levels/collection/tiny_info` | 7 | **"我的关卡库"**：`[{level_id, ts}]`（20+ 条） | gcg §4.1 L267；`UGC_ENDPOINTS_UNPACKED.md` L27（req 30B/resp 347B） | ❌ 未覆盖（只列了静态变体 L216） | ★★★（书架地基） |
| 7 | `levels/collection/user_latest_play_trend_info` | 6 | 关卡库页的**最近游玩卡片**（`f3='RequestLevelLibraryPage/<ms>_<n>'`） | gcg §4.4 L310；`UGC_ENDPOINTS_UNPACKED.md` L21/L800 | ❌ 未覆盖 | ★★★ |
| 8 | `levels/publish_trend/unread_count` | 6 | 动态红点**未读数**（请求 0 字节，响应 `f2='success'` + `f4=''`） | gcg §4.2 L289 + §7 C档 L546；`UGC_ENDPOINTS_UNPACKED.md` L955-L971 全字段 | ❌ 未覆盖 | ★ |
| 9 | `levels/event_schedule_name` | 6 | **官方活动名字典**：`{1001,'千星之约·奇域创作大赛'}` | gcg §4.5 L336；`UGC_ENDPOINTS_UNPACKED.md` L1080-L1097 全字段 | ❌ 未覆盖 | ★★ |
| 10 | `comment/user` | 4 | 我在该关卡发过的评论（锚点 `OpenCommentPage_<id>`/`Settle_<id>`） | gcg §4.3 L297；`UGC_CAPABILITY.md` L337 | ❌ 未覆盖 | ★★★（"我的评论"） |
| 11 | `bbs/detail` | 4 | 米游社帖子详情 + **关联关卡列表**（种子金矿） | gcg §4.6 L370 + §5.3 L480-L481 | ❌ 未覆盖 | ★★ |
| 12 | `bbs/like` | 3 | 米游社帖子点赞【写】 | gcg §4.6 L371 + §六 L498/L502-L503 | ❌ 未覆盖 | ☆（只读产品不用） |
| 13 | `client/ugc_token` | 3 | UGC token 换取（`GET /ugc_login/v1/client/ugc_token`） | `UGC_CAPABILITY.md` L258/L380-L381/L825-L827（rc=0，48 字符/TTL 43200s/uid=261958214）；`PC_CLIENT_API.md` L163；`endpoint_census.md` L94 | ❌ 未点名（只讲 `ugc_token` 概念） | ★★（鉴权链已在 §2.1 讲清，端点名可补） |
| 14 | `levels/collection/user_play_trend_info_page` | 2 | **游玩记录分页**（`f3='PlayActivity/1'\|'/2'`, `f4=页码`）→ 返回关卡卡片数组 | gcg §4.4 L311；`hits.jsonl` 18:21:44/47 REQ+1645B RESP | ❌ 未覆盖 | ★★★（"我的记录"） |
| 15 | `levels/collection/collect` | 2 | 收藏单个关卡【写】 | gcg §4.4 L307 + §六 L497/L501 | ❌ 未覆盖 | ☆（只读产品不用） |
| 16 | `bbs/list` | 2 | 米游社「千星奇域」板块帖子列表（单次 23 KB） | gcg §4.6 L369 + §7 B档 L534 | ❌ 未覆盖 | ★★ |
| 17 | `bbs/comment` | 2 | 米游社发评论【写】 | gcg §4.6 L372 + §六 L499/L504 | ❌ 未覆盖 | ☆ |
| 18 | `comment/reply` | 2 | **回复评论 / 楼中楼发评**【写】 | `UGC_CAPABILITY.md` L335（v3.6 新增，"推翻 v3.1"，rc=0 实测 2 次） | ❌ 未覆盖（GIMW L181 只写网页版 `sub_replies` + `comment/floor`） | ☆（写）；但**是楼中楼链路的一环**，应在 §2.2 登记存在性 |
| 19 | `bbs/agreement/status` | 1 | 用户协议勾选状态（**唯一返回 JSON 的 ugc_gateway 接口**） | gcg §4.6 L373 + §7 B档 L537；`hits.jsonl` 18:30:14 `{"retcode":0,"message":"OK","data":{"is_agree":true}}` | ❌ 未覆盖 | ☆（合规前置） |
| 20 | `levels/collection/batch_collect` | 1 | 批量收藏【写】（实测一次 9 个） | gcg §4.4 L308 + §5.3 L480-L481 + §六 L500 | ❌ 未覆盖 | ☆ |
| 21 | `level_rec/index_redpoint` | 1 | 推荐位**红点** | `PC_CLIENT_API.md` L186；`endpoint_census.md` L95 | ❌ 未覆盖 | ☆ |
| 22 | `web/ugc_token` | 1 | 网页版 UGC token 换取 | 未查到字段级结论（见 §6） | ❌ 未覆盖 | ★ |
| 23 | `levels/info/resource` | 1 | 关卡**资源包状态**（loading 图 / DLC / 奖励资源 + `has_red_point` + `resource_url[]`），**返回 JSON** | `UGC_ENDPOINTS_UNPACKED.md` L1149-L1180 全字段；memory 09-29 L66 | ❌ 未覆盖 | ☆（疑似编辑器域，见 §5-C4） |

### 1.2 「空洞覆盖」3 项（GIMW 提到了，但只有一行通配，无字段无产品含义）

| 端点 | 次数 | GIMW 出处 | 已有结论出处 | 缺什么 |
|---|---:|---|---|---|
| `levels/achievement/level_multi_info` | 5 | L215 `levels/achievement/*` → "玩家成就" | gcg §4.5 L333；`UGC_ENDPOINTS_UNPACKED.md` L568-L600（`f4.f1×14`：`f2=level_id` / `f3=名` / `f5={封面}` / `f6=资源URL` / **`f7=6…33 成就数`**） | 缺"批量取 N 关的成就总数"这一可产品化能力 |
| `levels/achievement/level_achievement_unlock_info` | 4 | 同上 | gcg §4.5 L334；`UGC_ENDPOINTS_UNPACKED.md` L977-L1000（`f4.f1×6~8`：`f2=档位` / `f3=数值`，实测 `[1:51, 2:1370, 3:322, 4:118, 5:784, **6:10000**]`） | 缺"6 档成就进度"这一内容深度指标；**`10000` 是满分基数**（同 `好评率 f5=10000`）未写明 |
| `levels/achievement/user_level_max_achievement_count` | 1 | 同上 | gcg §4.5 L335；`endpoint_census.md` L112（★★★ 评级）；`UGC_CAPABILITY.md` L479 | 实测响应 `f4=''` **空**，语义未验证；GIMW 也没标这条"未测" |

### 1.3 复核通过的部分（原 17 项里被怀疑的假阳性，全部坐实为真缺口）

| 怀疑对象 | 核对方式 | 结论 |
|---|---|---|
| `comment/hots` "其实在 §2.2 提过" | GIMW 全文 `grep -i hots` → **0 命中**；`HOT` 仅出现在 L180，指**网页版** 21 候选排序里的 HOT 池 | **真缺口**，且是产品第一功能的入口缺失 |
| `bbs/agreement/status` | `agreement` 全文 0 命中 | **真缺口** |
| 其余 15 项 | 逐条精确 + 裸名 + 通配三重匹配，全 0 | **真缺口** |

---

## 2. 用户点名项：订阅奇匠列表

### 2.1 直接回答

> **「获取我订阅的奇匠列表」在 HTTP 层没有对应端点。**
> `users/subscribe_level/batch`（42 次，全集第 3 高频）**不是列表源，是"按 uid 批量查状态"的状态查询器**。
> 订阅名单**只能由客户端在本地把「关卡 → 作者 uid」去重聚合得出**。

依据（分级标注）：

- **【实证】入参是 uid，不是 level_id**：gcg §4.4 L312「`f1=packed uids` · 维度=**作者(uid)** · 语义=**读**：批量查询订阅状态」，并给出 hex 级证据（`0a04c6d4f47c` → 261958214 = 自己；`0a0484efe933` → 108689284 = 饭团Fine）。`endpoint_census.md` L113 与 memory 09-30 L192 独立复现同一结论。
- **【实证】响应只回 uid + 一个状态码**：`hits.jsonl` 26 条 RESP 全为 `f2='success'` + `f4={f1:{f1=uid, f2=状态码?}}`（89 B 的 9-uid 批次见 §2.3）。**响应里没有任何"名单"结构**。
- **【实证】不存在"返回我的订阅列表"的端点**：45 个端点全集内无此类路径；gcg §4.4 L324-L325 已给出同向反向证据（「本场**未观测到**以 level_id 为入参的订阅接口…⚠️ 严谨表述：这是**在 39 个可见路径内的穷举结果为否**，属【实证】范围内的反向证据；**不等于**服务端不存在该能力」）。
- **【高置信推断】gcg §4.4 的定性需要一处收窄**：gcg 把它写成"批量查询订阅状态"（只查不列），但 26 次请求里 `f2=0` 出现过 3 次（`hits.jsonl` 18:23:06，REQ `\n\x01\x00` → packed uid `0`，RESP `f4={f1:''}`）⇒ **入参 uid 由外部喂入，客户端有时拿不到**。若它是"读我的订阅列表"，不可能接受一个空 uid。

### 2.2 「入参的 uid 从哪来」——链路查清

本次用 `.agent_work/pccap/gcg/hits.jsonl` 逐字节重解 26 次 REQ，得到 uid 时间线：

| 时刻 | 次数 | 入参 uid | 上下文（同一时刻前后 30 s 的其他端点） |
|---|---:|---|---|
| 18:21:03 | ×2 | `261958214` | 会话开场；= 请求头 `X-Rpc-Ugc_login_uid`（**自己**） |
| 18:23:06 | ×3 | `108689284` | 18:23 前后在读 `28498621183` 心跳通讯录（作者=饭团Fine 108689284） |
| 18:23:06 | ×3 | `0` | 同一毫秒 ⇒ **取不到作者时的降级传 0** |
| 18:23:45 | ×3 | `124330981` | 18:24:37 / 18:25:07 `creator/home_info(f1=124330981)`；= 轰鸣木桩作者（gcg §四之二 A L406） |
| 18:26:39 | ×3 | `340874411` | 18:26:54 `collection/collect(level 41615708198)` |
| 18:27:59 / 18:29:28 / 18:29:32 | ×1 each | `261958214` | 自己（补状态） |
| 18:30:58 | ×3 | `342447545` | 18:30:43 `batch_collect` 9 关后 |
| 18:31:40 | ×3 | `258884804` | 18:31:39 `bbs/like` |
| **18:32:55** | **×1** | **9 个一批**：`[108690845, 112417538, 181270446, 263919815, 238702524, 112966200, 108689284, 124330981, 340874411]` | **18:32:41–18:32:53 刚跑完 `levels/publish_trend/list` 的 3 个 tab（见 §3）** |
| 18:35:08 / 18:42:50 | ×1 each | `261958214` | 自己（窗口收尾） |

### 2.3 ★ 决定性交叉验证：9-uid 批次 = 动态流作者 ∪ 会话已见作者

把 §3 解出的 `levels/publish_trend/list` 全部 4 个响应里的**作者 uid 集合**与 18:32:55 的批次对比：

| 集合 | 内容 |
|---|---|
| 动态流作者 uid（去重，**6 个**） | `108689284`(饭团Fine) `112966200`(砂塘学徒) `124330981`(高山流水) `181270446`(樱花) `238702524`(Lv.6) `263919815`(小暖树) |
| 18:32:55 批次（**9 个**） | 上述 **6 个全部命中** + `108690845` `112417538` `340874411` |
| 差集 3 个的来源 | `340874411` = 18:26:39 已单发查过；`108690845`/`112417538` = PC 抓包期已出现的 uid（`PC-CAP3.md` L29 记录 `112417538/289285471/261958214`） |

⇒ **【实证 + 高置信推断】uid 由客户端从"它已经知道的关卡作者"聚合而来**，18:32:55 这一次是把刚拿到的动态流作者**去重合并进已有集合**后批量回查状态。链路成立。

**uid 的三条来源（均有出处）**：

1. **动态流直接给** —— `levels/publish_trend/list` 的 item `f2=作者uid` + `f6=作者信息{uid,昵称,头像}`（本次实测，见 §3.2）。
2. **关卡元数据给** —— `levels/detail` / `levels/list` 等返回关卡；gcg §四之二 A L406 直接列出了从抓包得到的作者 uid 清单（`108689284` / `263919815` / `261958214` / `124330981`）。
3. **本地算（零请求）** —— GUID↔UID 反算：`uid = ((guid & 0xFFFFFFFF) - 0x9C2BFB7B) & 0xFFFFFFFF`，gcg §四之二 B L408-L420 记 4 组硬样本**差全为 0**【实证】，§4.0 L433 称"零成本补全作者"【高置信推断】。

> ⚠️ 我用同一公式反算 18:30:43 `batch_collect` 的 9 个 level_id，得到 `342567424/343979552/…`，与 18:32:55 批次**无交集** ⇒ 那 9 个 uid **不是**那批收藏关卡的作者。mapping 对这批关卡是否成立**未验证**（gcg §九-9 已把"对全部关卡是否成立"列为待验证）。此项与 §5-C1 联动。

### 2.4 对产品的直接含义

- **GIMW 若要做"我关注的奇匠"页**：数据源不是某个订阅端点，而是 `levels/collection/list`（我的收藏）→ GUID→UID 反算/接口作者字段 → 本地去重；`subscribe_level/batch` 只能给"这批人里我已订阅了谁"的状态位。
- 状态码 `f2 ∈ {1, 2, 3, 缺省}`【实证，26 条 RESP 全量枚举】：`1`(`340874411`,`342447545`,`263919815`,`238702524`,`112966200`) / `2`(`108689284`,`181270446`) / `3`(`124330981`) / 缺省(`261958214` 自己、`258884804`、`108690845`、`112417538`)。**三值的具体含义仍未验证**（gcg §九-2 L621 已登记；memory 09-30 L215 只推出"自己恒无状态码 ⇒ 不能订阅自己"）。**不得写成"已订阅/未订阅"。**
- PII：`creator/home_info` 已在 GIMW §7.2 L677 登记；本链路会把**成批他人 uid** 送进产品库，§7.2 需连带说明。

---

## 3. 用户点名项：最新订阅动态

### 3.1 直接回答

> **不是。`levels/publish_trend/list` 与"订阅"无关，它是全站的关卡「更新 / 首发」动态流。**
> 用户说的"最新动态"最接近的是它的 **`f1=1` / `f5='All'`** tab（全部更新）；`f1=2` / `f5='FirstPublish'` 是首发榜；`f1=3` / `f5='Mine'` 是**我的发布**。
> 真正的"订阅"只以**状态标注**的形式挂在每条动态上（客户端拿流里的作者 uid 去 `subscribe_level/batch` 批量查状态，见 §2.3）。

**它到底是「我订阅的作者的动态」还是「全站新发布」？—— 依据如下（本次全部为【实证】，来自 `hits.jsonl` 重解）：**

| # | 依据 | 数据 |
|---|---|---|
| 1 | **入参有 3 个 tab，`f5` 是 tab 选择器** | `f1=3,f5='Mine'` / `f1=1,f5='All'` / `f1=2,f5='FirstPublish'`；翻页时带 `f2=<base64 游标>`（`'MjU1Ng=='`="256"、`'MTcyMg=='`="1722"）、`f3=lang` |
| 2 | **流里全是与用户无关的陌生作者** | 6 个作者：小暖树 / 砂塘学徒 / Lv.6 / 樱花 / 饭团Fine / 高山流水。若是"我订阅的作者"，样本不该出现这么多陌生 uid |
| 3 | **时间戳跨 3 个月，不是"最新"** | item `f5` 实测 `1783021228`(2026-07-02 19:40) → `1790406813`(2026-09-26 07:13) |
| 4 | **同一关卡在流里重复出现 ⇒ `All` 是「更新」流不是「新发布」流** | `58693405495 灵异公司` 出现 6 次（09-26 / 09-18 / 09-17 / 08-12 / 08-09 / 07-30 / 07-29）；`24207930803 元素战争：Lite` 2 次；`28498621183 心跳通讯录` 5 次 |
| 5 | **`FirstPublish` tab 才 4 条且老** | 5,817 B / 4 条，序号 2643→112，日期 09-08 / 08-16 / 07-23 / 07-02 |
| 6 | **`Mine` tab 本账号为空** | 响应 17 B = `f2='success'` + `f3='Mine'`（回显）+ `f4=''`，**无 item 容器** |
| 7 | **`f5` 属于客户端场景锚点词表** | gcg 附录A L650 的 trace 场景前缀表里就有 `FirstPublish`、`Mine` ⇒ 与 `Settle_` / `Carousel_` / `OpenCommentPage_` 同族，是**锚点名**不是业务枚举 |

**裁决**：gcg §4.2 L288 的定性「全站新发布动态流」**方向对、措辞不准**（① 漏了 3 个 tab；② `All` tab 实为"更新"流，含同一关卡的多次更新）。memory 09-30 L204/L208/L210 沿用了"全站新发布流 / 被实测证实"的措辞，**同样不准确**。已登记为 §5-C2。

### 3.2 响应结构（本次实测补齐，gcg 报告只有一句话描述）

```
顶层: f2='success' · f3=<回显 tab 名: All|FirstPublish|Mine> · f4=<列表容器>
f4.f1 × N  = item
item = {
  f1 = 序号（实测 112 … 3282，随时间单调递减）
  f2 = 作者 uid            ← PII
  f3 = level_id / GUID
  f4 = 1
  f5 = 发布时间戳（unix 秒，字符串可读）
  f6 = 作者信息 { f1=uid, f2=昵称, f3={ f1=900002/900003, f4=头像hash, f5=头像URL_thn, f6=1 } }   ← PII
  f7 = 关卡全量元数据 {
        f1=level_id · f2=关卡名 · f3={f1=封面hash, f2=封面URL?auth_key}
        f4=热度（721 / 71481 / 279 / 6816） · f5=好评率**万分比**（10000 / 9957 / 9750 / 6755）
        f6=玩法标签id('20013'/'20016'/'20007') · f7=2 · f12=作者自述 · f13=标签id[]('30006'…)
        f14=详细描述 · f15=1 · f17=2 · f19=lang · f22=设备支持标签('80001'/'80002'/'80003') ×3 · f24=?
      }
}
```

页容量【实证】：`All` 10 / 10 / 10 条（13,471 / 19,624 / 11,636 B），`FirstPublish` 4 条（5,817 B），`Mine` 0 条。

### 3.3 `levels/publish_trend/unread_count`（6 次）是什么未读数

- **【实证】请求体 0 字节**（完全空，无任何字段）；`UGC_ENDPOINTS_UNPACKED.md` L957-L958 记 `req≤0B`，与本次一致。
- **【实证】响应恒为 11 B**：`f2='success'` + `f4=''`（空串）。3 次全同 ⇒ **本场未读数 = 空/0**。
- **【实证】调用时刻全部早于打开动态页**：18:22:55 / 18:23:28 / 18:29:54，而 `publish_trend/list` 首次出现在 **18:32:41** ⇒ 是**进模块时的红点轮询**，不是翻页时的增量。
- **【高置信推断】未读的对象就是 `publish_trend` 的动态 tab**（3 次调用与 `publish_trend` 家族同域、且都早于打开该页）。
- **【未验证】计数单位与阈值**（本场恒 0，无法从样本区分"条数"与"是否有新"）。gcg §4.2 L289 只写"未读数"、§7 L546 只写"未读数"，均无更多结论。
- ⚠️ **PII 面登记**：gcg §4.5b L349 已把 `levels/publish_trend/list`（作者 uid + 作者信息）列入 PII 清单，**GIMW §7.2 L677 只列了 2 项（`creator/home_info` / `levels/friend_rate`），漏了这一项**。见 §4 建议 3。

---

## 4. 产品报告缺口清单（按价值排序）

> 每条 = 「应补什么 + 补在哪一节 + 一句话建议」。

| 序 | 建议 | 目标小节 | 理由（价值） |
|---|---|---|---|
| **1** | **补 `comment/hots`（11 次）到评论能力表**：写明"游戏端关卡热评首页入口，`f3={游标, size:20, sort:1}`，size 上限 20 与网页版一致；是 `levels/detail` `f8` 内嵌 12 条之外**唯一能拿到热评排序**的端点" | **§2.2 L181 附近**（"楼中楼"行上方新增"热评首屏"行）+ **§2.3 L215 前** | 评论是产品第一功能（§5.2）；GIMW 现在只有网页版 `sub_replies` + `comment/floor`，**游戏端热评入口缺位**。已有 rc=0 纯服务端复现（`UGC_CAPABILITY.md` L332） |
| **2** | **补 `comment/user`（4 次）+ `comment/reply`（2 次）** 到评论能力表：「`comment/user` = 我在该关发过的评论（锚点 `OpenCommentPage_<id>` / `Settle_<id>`）」 | **§2.2 表末**（L183 后）+ **§5.3「我的记录」** | `comment/user` 直接支撑"我的评论"这一 P0 功能；`comment/reply` 虽为写操作，但**楼中楼链路缺它就不完整**，且 v3.6 已推翻 v3.1 的旧判断（`UGC_CAPABILITY.md` L335） |
| **3** | **PII 清单从 2 项扩到 4 项**：补 ③ `levels/publish_trend/list`（作者 uid + 昵称 + 头像）④ `levels/trend/user_friend_trend`（**按日期分组的好友 uid**，全集第 2 高频 33 次） | **§7.2 L677** | gcg §4.5b L349 已登记第 ③ 项；第 ④ 项是本次新识别的 PII 面，GIMW 完全未提。**33 次调用意味着这类数据在真实使用中会被大量采集**，不登记是合规漏洞 |
| **4** | **把"订阅"链路写清**：`users/subscribe_level/batch` 一行改为「★ **不是列表源**：`f1=packed uids`（单发/批量 ≤9）、响应 `f4=[{f1=uid, f2=状态码}]`，状态码实测 `1/2/3/缺省`、**语义未验证**；**HTTP 层不存在"返回我订阅的奇匠列表"的端点**」 | **§2.3 L213**（"批量查询"行）+ **§9.2 新增待测项** | 用户直接点名的问题；且现有 L213「`users/subscribe_level/batch` → 书架批量刷新」的表述**有误导性**（它查的是作者订阅，不是关卡刷新） |
| **5** | **补 `levels/publish_trend/list`（9 次）作为"种子源"**：写明 3 个 tab（`All` 更新流 10 条/页 / `FirstPublish` 首发 4 条 / `Mine` 我的发布）、item 字段表（§3.2）、`f4=热度`、`f5=好评率万分比` | **§10.2 种子发现**（现只有三层）+ **§2.3 新增"发现"行** | gcg §7 L545 给了 ★★★ 并列为"持续种子源"，且 §7 优先级建议 L560 把它排在种子源第 2 位；GIMW §10.2 完全没提 |
| **6** | **补"我的关卡库 / 游玩记录分页"三兄弟到 §2.3 或 §2.7**：`levels/collection/tiny_info`(7)「我的关卡库 `[{level_id,ts}]`」、`levels/collection/user_latest_play_trend_info`(6)「关卡库页最近游玩」、`levels/collection/user_play_trend_info_page`(2)「`PlayActivity/1\|2` 游玩记录**关卡级**分页」 | **§2.3 L205 之后** 或 **§2.7.1 三档表加第 ④ 档** | GIMW §2.7.1 只列了 `game_records`/`play_time`/`collection/list.f2` 三档；这三兄弟是**同一产品面的另一半**（关卡库视角），且 `user_play_trend_info_page` 与 `game_records` 的粒度差异必须写清，否则实现会选错端点 |
| **7** | **补米游社 `bbs` 域（4 端点 / 12 次）为独立小节**：`bbs/list`(2) 帖子列表 23 KB · `bbs/detail`(4) **帖子 → 关联关卡列表** · `bbs/like`(3)/`bbs/comment`(2) 写 · `bbs/agreement/status`(1) 唯一 JSON | **§2 新增 §2.8「米游社社区域」** | gcg §4.6 整节 + §7 B档；`bbs/detail` 的关联关卡是 gcg §5.3 实证的"种子金矿"（用户 18:30 走通"帖子→批量收藏 9 关"）；GIMW 全文"帖子"= **0 命中** |
| **8** | **补 `level_rec/lib_level_list`(14) + `level_rec/index_redpoint`(1) + `levels/publish_trend/unread_count`(6) 到 §2.3 末行**，并**标注 `lib_level_list` 实测两场均返回空**（`f2='success'` + `f3.f2=1` + `f4='5001'`，19 B） | **§2.3 表末** | `lib_level_list` 是全集第 6 高频却是死路（必须写"返回空"，否则会被误当种子源）；红点类用于还原客户端"哪些 tab 有新"的产品行为 |
| **9** | **把 `levels/achievement/*` 从一行通配展开为 3 行**：`level_multi_info`(5) 批量取 `f7=成就数`(6…33) · `level_achievement_unlock_info`(4) **6 档**进度、**`10000`=满分基数** · `user_level_max_achievement_count`(1) 实测 `f4=''` **空、语义未验证** | **§2.3 L215** | 现在一行"玩家成就"把 3 个可产品化能力和 1 个未验证项混在一起；`endpoint_census.md` L112 已给 `user_level_max_achievement_count` ★★★ 评级 |
| **10** | **补 `levels/trend/user_friend_trend`(33) 的字段级描述**（`f1=level_id, f2=lang, f4=1, f5=10, f7='1'` → `f4.f1=level_id, f4.f2=[{f1='YYYY-MM-DD', f2=[{f1=好友uid, f2=5, f7=1}]}]`，实测含自己 261958214） | **§2.3 L210 `levels/friend_rate` 行之后** | 全集第 2 高频；gcg §4.1 L274 只写"好友游玩趋势"4 个字，字段表在 `UGC_ENDPOINTS_UNPACKED.md` L719-L728；**必须与 §7.2 PII 同批补** |
| **11** | **补 `levels/get_lang_data`(7) / `levels/event_schedule_name`(6) / `levels/info/resource`(1)** 到 §2.3 末：前者=多语言 `.bytes` 直链（`f2=数字语言id`、`f4='<level>_<id>'`）· 后者=活动名字典（`{1001,'千星之约·奇域创作大赛'}`）· 第三者=资源包状态（**疑似编辑器域，建议直接列入 §8 不纳入范围**） | **§2.3 表末** | 三者都是"查得到但报告没写"，属完整性缺口；`event_schedule_name` 是 contest 种子源的上游（gcg §4.5 L336 标【推断】） |
| **12** | **在 §2.1 鉴权链补两个端点名**：`GET /ugc_login/v1/client/ugc_token`（rc=0，48 字符/TTL 43200s/uid）· `web/ugc_token` | **§2.1 L154-L159 代码块** | §2.1 已把 `ugc_token` 机制讲透，只差点名端点；`client/ugc_token` rc=0 有 3 处出处 |
| **13** | **修正 §2.3 标题的"31 端点"** → 与端点全集对齐（45 端点 / 502 次），或加一句口径说明 | **§2.3 L200 标题** | `UGC_CAPABILITY.md` L328 的"31 个 API 端点（v3.6）"是 PC 抓包口径；三抓包合并后是 45，报告口径需明示，否则读者会以为已穷举 |
| **14** | **补一条 §9.2 待测项**：`users/subscribe_level/batch` 响应状态码 `1/2/3/缺省` 的语义 | **§9.2 表** | gcg §九-2 L621 已登记；本次枚举出全部取值但仍无法定性；不写进 §9.2 就会被后人当成已知 |
| **15** | **写操作归档补 4 条**：`levels/collection/collect`(2)、`batch_collect`(1)、`bbs/like`(3)、`bbs/comment`(2) | **§7.4 行为红线** 或 **附录 A** | gcg §六 已完整列出 9 条写操作取证；GIMW 附录 A 未收录，v1 只读决策下"已知协议、决定不实现"应留档 |

---

## 5. 矛盾登记

> 只登记，不裁决。

| # | 矛盾点 | A 方说法 | B 方说法 | 影响 |
|---|---|---|---|---|
| **C1** | **GUID→UID 映射是否已验证** | **gcg 报告 §四之二 B L408-L420**：4 组硬样本「差全为 0」【实证】，`K=0x9C2BFB7B` 逐位与 Octavia 一致，「魔数**无需校准，直接可用**」；§九-9 L628 同时把它降级为【高置信推断】（"样本量小"） | **GIMW §9.2 L771 第 10 项**：「GUID→UID 魔数 ⚠️ 来自 Octavia，**本轮尚未独立验证**（我手算与预期不符）」 | ★★★ 高。§2.3「零成本补全作者」与 §2「订阅名单本地聚合」两条产品链路都压在这个映射上。**本次实测补充**：用同一公式反算 `batch_collect` 的 9 个 level_id，得到的 9 个 uid 与 18:32:55 批次**零交集** —— 不能证明映射错（那 9 关的作者本就可能不在批次里），但**也没有新增正面样本** |
| **C2** | **`publish_trend/list` 到底是什么流** | gcg §4.2 L288：「**全站新发布动态流**」；memory 09-30 L204/L208/L210：「`'All'` 返回**全站最新发布流**」「gcg 报告的定性**被实测证实**」 | 本次实测：`All` tab 里 `58693405495 灵异公司` **出现 6 次**（不同时间戳）、`28498621183` 5 次 ⇒ 是**更新流**；字面叫"FirstPublish"的 `f1=2` tab 才是首发（4 条） | ★★ 中。影响"拿它当新关卡发现源"还是"拿它当更新订阅源"的产品定位 |
| **C3** | **`publish_trend/list` 的 `f3` 是什么** | gcg §4.2 L288 同一格里自相矛盾：入参列写 `f1=3, f3=lang, f5='Mine'`（对），紧接着又写「**`f3='FirstPublish'`**」（错） | 实测：`f3=lang`（`'zh-cn'`）；`'FirstPublish'` 出现在 **`f5`** | ★ 低（纯笔误），但会误导字段表编写 |
| **C4** | **`levels/info/*` 到底是哪个端点** | `PC_CLIENT_API.md` L187 + `endpoint_census.md` L98：`GET /ugc_gateway/v1/levels/info/**detail**`（1 次） | `endpoint_full.json` `all` 与 `UGC_ENDPOINTS_UNPACKED.md` L30/L1149：`levels/info/**resource**`（1 次，resp 1032 B） | ★ 低。可能是两个不同端点各 1 次，也可能是同一端点被两份文档记成不同名。**未查到**权威裁决 |
| **C5** | **`bbs/agreement/status` 是不是"唯一返回 JSON 的接口"** | gcg §4.6 L373 + §7 B档 L537：「**唯一返回 JSON 的接口**（其余为 protobuf）」 | `UGC_ENDPOINTS_UNPACKED.md` L1155-L1180：`levels/info/resource` 的响应也是 JSON（`data.dlc_resource.*` / `data.loading_resource.*`） | ☆ 低。gcg 的说法限定在其 39 个路径内（`levels/info/resource` 不在该场抓包），**属口径范围问题而非事实冲突**。引用时必须写"在 gcg 39 路径内" |
| **C6** | **`levels/play_time` 是什么** | GIMW §2.3 L206 / §2.7.1 L316：「**累计游玩时长（秒，全历史）+ 最后游玩时刻**」 | memory 09-29 L68：「`levels/play_time` = 关卡游玩**热度榜**（`f1=level_id, f2=关卡名, f3=封面, f4=unix, f5=数值`）」 | ★★ 中。字段形态（`f4=unix` + `f5=数值`）两种解释都讲得通。**本次未重解该端点，无法裁决** |
| **C7** | **GIMW 声称的若干端点不在 45 全集内** | GIMW L214 写 `level_rec/hot_list`；L182-L183 写 `comment/dislike` / `comment/edit` / `comment/delete` | 45 端点全集中**无这 4 个**（`level_rec/hot_list` 见 `endpoint_census.md` L70/L110，PC 抓包 2 次；`comment/dislike` 见 L83/L109） | ☆ 低。**不是错误**（它们来自另两场抓包），但意味着"45 = 全集"这个说法本身有口径边界，GIMW 未标注 |

---

## 6. 未查到 / 待验证

| # | 项 | 状态 |
|---|---|---|
| 1 | `users/subscribe_level/batch` 响应状态码 `1/2/3/缺省` 的**具体含义** | **未查到**。26 条 RESP 全量枚举已完成（值域确定），但无一条带可解释的对照（gcg §九-2 L621 同项未决）。唯一可推的是"自己 `261958214` 恒无状态码"（memory 09-30 L215） |
| 2 | `web/ugc_token`（1 次）的**字段与返回** | **未查到**。`UGC_ENDPOINTS_UNPACKED.md` / `PC_CLIENT_API.md` / `endpoint_census.md` 均只有 `client/ugc_token`（`ugc_login/v1/client/ugc_token`）。本次三抓包合并也未单独解出它的 REQ/RESP |
| 3 | `comment/reply`（2 次）与裸端点 `comment`（1 次）的**字段结构** | **未查到字段级**。`UGC_CAPABILITY.md` L334-L335 只有"发布评论 / 回复评论"的功能定性 + rc=0，无字段表 |
| 4 | `bbs/like` / `bbs/comment` 的**完整响应** | gcg §4.6 L371-L372 给了 REQ 字段（`f5=1` / `f5=评论正文`），**未给 RESP 字段** |
| 5 | `levels/collection/list` 与 `levels/collection/tiny_info` 的**字段口径差异** | gcg §九-12 L631 已列为待验证（「一个含全量元数据、一个只有 id+ts，**字段口径未对齐**」）。本次实测 `tiny_info` 返回 347 B / `user_latest_play_trend_info` 返回 611 B，仍**未对齐** |
| 6 | `level_rec/lib_level_list` 为何**恒返回空** | **未查到**。两场抓包（gcg 19 B / PC 19 B）响应结构相同：`f2='success'` + `f3.f2=1` + `f4='5001'`。`f4='5001'` 与 `f6=5001` 的含义（库 id？）**未验证** |
| 7 | `levels/publish_trend/list` item 的 `f1=序号`（112…3282）含义 | **未解出**。随时间单调递减，但与"距今天数""热度"均不成比例（实测 4 组：21.4d/2643、45.2d/1783、69d/931、89d/112）。gcg §4.2 L288 只写"序号" |
| 8 | `levels/publish_trend/unread_count` 的**计数单位与阈值** | **未验证**。本场 3 次恒为空串，无法区分"条数"与"是否有新" |
| 9 | `levels/get_lang_data` 的 `f2=236 / 25` 是什么 | **未查到**。`endpoint_census.md` L111 记为"语言或版本号"，`f2=7`；本次实测 `f2=236`、`f2=25`。**既不是 lang code 也不是已知版本号** |
| 10 | `levels/trend/user_friend_trend` item 里 `f2=5` / `f7=1` 的含义 | **未解出**（`UGC_ENDPOINTS_UNPACKED.md` L719-L720 标"未定"）。`f2=5` 在 8 个样本里恒为 5 |
| 11 | `levels/info/resource` 是否属**关卡编辑器域**（应否入 §8 不纳入范围） | **【推断】** 是。响应字段全是 `has_red_point` / `audit_data` / `draft_data` / `resource_id`（`UGC_ENDPOINTS_UNPACKED.md` L1157-L1180），与 gcg §8.1 已排除的 `beyond_trial_*` 编辑器通道同类。**但 `levels/info/resource` 本身未被 gcg 抓包覆盖，无直接定性** |
| 12 | `creator/home_info.f5`（82587 → 74569）语义 | **未决**（memory 09-29 L64-L65；GIMW §9.2 L766 已声明不做）。本次未涉及 |

---

## 附：本次审计的取证方法（可复算）

```powershell
# 只读，无网络
$py = "C:\Users\oscur\.workbuddy-ai\binaries\python\versions\3.13.12\python.exe"

# 1) 覆盖度核算：45 端点逐个在 GIMW 全文做精确路径匹配
#    → 19 命中（1 假阳性 `comment`）/ 26 未命中
# 2) gcg 抓包逐字节重解（26 条 subscribe REQ + 18 条 publish_trend flow）
#    输入：.agent_work/pccap/gcg/hits.jsonl（540 行 = 270 REQ + 270 RESP）
#    解析：自研 protobuf wire-format 解析（varint 长度按 LEB128，非单字节）
```

**关键复算锚点**（全部来自 `hits.jsonl`，可逐条复现）：

| 结论 | 锚点 |
|---|---|
| `subscribe_level/batch` 是状态查询器 | 18:32:55 REQ `0a25 9dfbe933 82b6cd35a…`（9 个 packed varint）→ RESP 89 B `f4{f1{f1=108690845} f1{f1=112417538} f1{f1=181270446 f2=2} …}` |
| uid=0 降级 | 18:23:06 REQ `body_text='\n\x01\x00'` → RESP 13 B `f4={f1=''}` |
| `publish_trend` 3 个 tab | 18:32:41 三条 REQ `\x08\x03\x1a\x05zh-cn*\x04Mine` / `\x08\x01…*\x03All` / `\x08\x02…*\x0cFirstPublish` |
| `Mine` 空 | RESP 17 B `\x12\x07success\x1a\x04Mine"\x00` |
| `unread_count` 空请求 | REQ `body_len=0`（3 次）→ RESP 11 B `\x12\x07success"\x00` |
| `All` 是更新流 | 19,624 B 响应内 `f3=58693405495` 出现 6 次（`f5` 六个不同时间戳） |
| `get_lang_data` | REQ `f1=24207930803 f2=236 f4='24207930803_236'` → RESP `f4.f1='https://ugc-upload.mihoyo.com/…/*.bytes?auth_key=…'` |
| `lib_level_list` 返回空 | RESP 19 B `f2='success' f3{f2=1} f4='5001'`（gcg 4 次 + PC 10 次同构） |
| `bbs/agreement/status` | 18:30:14 GET → `{"retcode":0,"message":"OK","data":{"is_agree":true}}` |
| `user_friend_trend` 结构 | 18:21:03 REQ `f1=24356922817 f2='zh-cn' f4=1 f5=10 f7='1'` → RESP `f4{f1=24356922817 f2[{f1='2026-09-29', f2[{f1=224524812, f2=5, f7=1}]}, …]}` |

---

**声明**：本审计为**只读**。未修改 `GIMW-产品设计报告.md`、`千星奇域-进度总览.md`、`.agent_work/UGC_CAPABILITY.md` 或任何其他既有工程文件；未发起任何网络请求。新增文件仅两个：`.task/progress/AUDIT1.md`（探针）与本文件 `.agent_work/ranking/AUDIT1.md`。分析用临时脚本写在 `C:\Users\oscur\AppData\Local\Temp\opencode\`，不在工程目录内。
