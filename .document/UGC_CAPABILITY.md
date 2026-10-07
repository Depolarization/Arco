# 千星奇域（UGC）数据能力清单 v3.10

> **v3.10（2026-10-02）**：★★★★★★ 每日轮询已落地运行（§8.40）——
> ① 🔴 修正 `ugc_token` 与 `device_id` **强绑定**（换 token 与调网关必须同 device，否则一律 `-1000433`）；
> ② ★ 留存窗口 **W ∈ [30.9181, 31.0987) 天**（从 5.08 天宽收窄到 **4.3 小时**宽，与「整 31 天」吻合）；
> ③ ★ 「每关最多 12 条」假设**被证伪**（实测 13 条）；
> ④ 🟢 stoken 寿命 ≥ 5 天（原登记「48h」不成立）；
> ⑤ 🔴 `levels/play_time` 的 `f1` 是 packed varint、响应行在 `f4`（写错静默返回 0 行）。
>
> 实测：2026-09-27 ~ 2026-09-28　账号 Oscuro（aid=361655932 / game_uid=261958214 / region=cn_gf01 / lv=60）
> 全部响应体落盘 `.agent_work/dataset/`，本轮共 **22 个端点 retcode=0**
> **v3.0（2026-09-28）**：并入「评论与点赞体系（第二套 API）」（host=`bbs-api.miyoushe.com`），6 个只读端点 retcode=0，原始响应落盘 `.agent_work/cmt_raw/`（15 份）
> **v3.4（2026-09-28）**：★ 主代理独立复核并推翻 v3.3 两处过度结论；解开 `cngfdispatch` 外层协议（base64+protobuf）；flow 总数修正为 453。
> **v3.5（2026-09-28）**：★★★ **定位并修复一个静默分析 bug**（评论时间戳 f9 是 `string` 不是 varint，
> 被误按 varint 读取导致时间全为 None、单调性检验被跳过）⇒ 修复后**结论再次反转**：
> `sort=3` = **已实证的严格时间倒序**（20/20 严格降序）；`sort=1` = **混合排序**（非纯时间序）；
> 两 sort **数据高度重叠（交集 19/20）**，**不是两个独立数据池**（与网页版情况相反）。
> 新增 **8.29：12 小时活 token 窗口作战清单**（7 项时效性任务 + 执行纪律）。
>
> **v3.6（2026-09-28 21:16–22:15 P0-A/P0-B/P0-C 实测）**：★★★★★★ **本轮是最大一次修订**，含**两条 ⛔ 判定被推翻**：
> 1. **★★★ authkey 可纯服务端自签**（推翻 v3.5「authkey 一次性 ⇒ 离线无法续期」）：
>    `binding/api/genAuthKey` + **同账号** `game_uid` + 5 字段 stoken cookie → rc=0 → 换 token rc=0 → 业务端点 `f2='success'`。
>    **游戏零参与，全链路 0.39 s**。⇒ **§8.29 的 7 项时效性任务全部解除时效约束**。
>    🔴 上一轮的 `1016 角色还未绑定通行证账号` 根因是**跨账号**（`game_uid` 用了朋友的 `277195128`）。
> 2. **★★★ 游戏端 5 个 comment 端点全齐**（推翻 v3.1「游戏端无 comment/reply」）：
>    上一轮误判的原因是**用户没做写操作**，被动抓包永远拍不到写端点。本轮用户完整操作后
>    `comment` / `comment/reply` / `comment/like` 全部出现，**protobuf 结构全解**。
> 3. **UGC 网关调用规范定稿**：**必需头只有 4 个**（其余全可去）；token 走 `X-Rpc-Ugc_hk4e_token` **头**；
>    body 是 **protobuf**。`-1000433` 极具误导性（**缺任一必需头也报这个**）。
> 4. **新增 8.30–8.34**：五层错误码 / authkey 三形态 / 评论端点 protobuf 全解 / size·sort·跳楼三项实测 / 结算与游玩记录新端点。
> 5. **抓到 `levels/settle/rec` 结算端点**（6679 B 多人游玩明细）⇒ 结清 v3.1 遗留「`game_records` 只见空壳」。
> 6. **抓包实证规模**：57 min / 游戏请求 568 条 / `ugc_gateway` **31 端点 227 次**（上轮 25 端点）。
>
> **v3.6+（2026-09-28 23:35，LTOKEN1）**：★★★★★★ **米游社侧也打通纯服务端鉴权**（新增 §8.37）：
> `stoken`（5 字段）→ `getLTokenBySToken` / `getCookieAccountInfoBySToken` → **两条等价可用凭证路径**：
> **`ltoken`+`ltuid`** 或 **`cookie_token`+`account_id`**（cookie 名配对严格，错配一律 `1001`）。
> 🔴 含一条**方法论修正**：验证"某凭证是否生效"**必须每次新建 Session**，
> 否则 cookie jar 串味会造出假阳性（子代理原始结论即因此出错，主代理独立复算纠正）。
> 🔴 另一条修正：网页版 `reply/list` **匿名也 rc=0 + 10 条**，是**公开接口**，不能用它验证凭证。
>
> **v3.6++（2026-09-29 00:30，V2CHAIN + V2CRED）**：★★★★★★ **`_v2` 系凭证全部摸清，两项遗留结清**（新增 §8.38）：
> 1. **遗留 #1 解决**：`ltoken_v2` **可由 stoken 纯服务端换出** ——
>    `ma-cn-session/app/exchange` + `src_token.token_type=1` + **`dst_token_type=2`** + `app_id=bll8iq97cem8`
>    ⇒ 返回 `v2_` 前缀 104 字符 `ltoken_v2`（`dst=4` 另得 game token）。
>    **推翻 §8.37 E「ltoken_v2 无法由 stoken 换」**。
> 2. **遗留 #2 解决**：**`_v2` 系可用性矩阵定论** —— **V1 用「uid 名」配对，V2 用「mid 名」配对**：
>    `ltoken_v2`+**`ltmid_v2`** ｜ `cookie_token_v2`+**`account_mid_v2`**（不是 `account_id_v2`！）。
> 3. **`ds` 头既不必需也无害**，且救不了配对错误（三 salt 全测）。
> 4. **主代理独立复算 3 个脚本 / 100+ 请求**：子代理结论**无假阳性**，但**补出 4 类致命对照**
>    （仅伴生名 / 双向伪造 / 值格式跨用 / uid 参数语义）—— 详见 §8.38 B–E。
> 5. **写操作实测（#3）按用户指令暂停**（无测试账号，主账号风险过高）。
>
> **v3.8（2026-09-30，全量端点普查 + 评论域解包）**：★★★★★★ **新增 §8.39**，含**两条结论被推翻**：
> 1. **★★★ 端点全集口径修正**：原「45 端点 / 502 次」→ **6 个 flows / 3191 flow / 94 host / 855 端点**，
>    其中 **121 个 API 端点 / 7 个 API host**（原口径只覆盖单文件，漏了 3/4；⚠️ 旧写「163 个 / 8 host」是把
>    42 条 `upload-bbs` **图片直链**误计为 API，已按 §8.39-A 修正）。
>    方法：**不用正则**（`flows` 是 tnetstring 二进制且 body 内嵌大量 URL），改 `FlowReader` **流式**分级提取。
> 2. **★★ 推翻「`publish_trend/list` = 全站动态流」**：实为 **「我订阅的作者的动态流」**（判据 `A ⊆ B`，零例外）。
> 3. **★★ 推翻「用户未发布过关卡」**：用户**是创作者**，有 `24356922817 琵琶曲` / `28651890113「心之声」` 两个关卡。
> 4. **★★ 补齐游戏端评论域全端点**：`comment/hots`（此前全文 `grep hots` = 0，**产品第一功能入口缺失**）、
>    `comment/user`、`comment/floor` 语义与字段。
> 5. **★★ 新增两个可产品化字段**：**`f5` = 评价极性（1=好评 / 2=差评）**、
>    **`f11=1` = 评论者即该关卡作者**（466 条评论、9 组合**零反例**）。
> 6. **★★ 创作者更新三阶段模型**：① 上传（已抓到 `beyond_trial_upload` 7.9 MB 关卡工程，含 Lua 源码）→
>    ② 审核（未抓到）→ ③ 正式提交更新（未抓到）；②③ **优先级后置**。
> 7. **★★ 鉴别 53 个 404 探测噪声**（`api-micreator` 36 个候选端点全是探测残留），**不得写进能力清单**。
> 8. **★ 用户 uid 实证 + GUID↔UID 魔数验证通过**（`K = 0x9C2BFB7B`，四组硬样本差全为 0）。
> 9. **★ 数据版本陷阱**：抓包里的可编辑内容（评论正文 / 昵称 / 关卡名）是**某一时刻快照**，不是现状。

## 一、鉴权模型（结论：**三套体系全部可纯服务端鉴权**，v3.6+ 修正）

| 凭证 | 可打端点 | 说明 |
|---|---|---|
| **网页版 ltoken cookie** | `api-micreator.mihoyo.com` 全部端点 | 一次网页扫码，**22/27 成功** |
| **★★★ stoken cookie（5 字段）** | `binding/api/genAuthKey` → 换 `ugc_token` → **`ugc-api` 全部端点** | ★ v3.6 打通：`auth_appid=ugc_login` + 同账号 `game_uid`，**游戏零参与** |
| **★★★ stoken cookie（5 字段）** | `getLTokenBySToken` → **`ltoken`+`ltuid`** → **米游社 bbs-api** | ★ v3.6+ 打通（§8.37） |
| **★★★ stoken cookie（5 字段）** | `getCookieAccountInfoBySToken` → **`cookie_token`+`account_id`** → 米游社 / takumi binding | ★ v3.6+ 打通（§8.37） |
| `ugc_token` | `ugc-api.mihoyo.com/ugc_gateway/*` 业务端点 | ★ v3.6 修正：**业务端点认它**（上轮记「只用于自身」是因为头没发对） |

host = `api-micreator.mihoyo.com`，前缀 = `/kolugc_hch/common/v1/`

通用 query（**缺一不可**）：`lang=zh-cn` + `game_biz=hk4e_cn` + `uid=<游戏角色UID>` + `region=cn_gf01`

请求头：`x-rpc-client_type: 5`、`x-rpc-app_version: 2.102.0`、`Referer/Origin: https://act.mihoyo.com`

> 🔴 **stoken cookie 必须 5 字段齐全**：`stoken` / `mid` / `stuid` / `account_mid_v2` / `account_id`。
> 只发 `stoken`+`stuid` 会得 `rc=-100 登录状态失效`。
> 🔴 **不可加 `x-rpc-verify_*`（DS）头** —— 加了从 `rc=0` 变 `rc=-502`（与 v3.5「不需要 DS 头」一致）。
> 🔴 **`game_uid` 必须与 stoken 同账号**，否则 `1016 角色还未绑定通行证账号`。

## 二、可用端点（retcode=0，含实测参数）

| # | 端点 | 字节 | 实测参数 | 产品能力 |
|---|---|---|---|---|
| 1 | `data/get_stage_detail` | 22048 | `stage_id=24356922817` | 单关卡全量：基础信息+今日指标+30天曲线+**评论内嵌** |
| 2 | `data/get_user_info` | 15546 | （仅通用） | 创作者维度全量指标+30天趋势+订阅档位 |
| 3 | `qijiang_act/list` | 5647 | `page=1, page_size=20` | 奇将激励活动列表 |
| 4 | `creator/homepage` | 4640 | （仅通用） | 创作者首页：等级/钱包/阶段/入驻态 |
| 5 | `creator_level/check_and_update_creator_task` | 4168 | （仅通用） | 任务列表+经验+权益 |
| 6 | `creator_level/get_level_detail` | 3937 | `level=1, need_all_rewards=true` | 等级详情：权益+奖励阶梯（含 need_all_rewards） |
| 7 | `creator_level/task/question/info` | 3027 | `task_id=101` | 创作者答题题库（10题/题+分） |
| 8 | `incentive/get_incentive_act_detail` | 2262 | `act_sn=2609170001` | 激励活动详情（奖励/时间/公告） |
| 9 | `data/get_stage_list` | 2078 | `stage_name=, sort_type=1, page_index=1, page_size=20` | 关卡列表（分页/搜索/排序） |
| 10 | `config_stage_play_type_list` | 1506 | （仅通用） | 玩法类型字典（26种） |
| 11 | `agreement/config` | 974 | （仅通用） | 协议清单（入驻/分成） |
| 12 | `ra/stage/list` | 630 | `page=1, page_size=20` | 关卡列表（另一维度） |
| 13 | `creator/basic_info` | 498 | （仅通用） | 账号基础：角色/游戏信息/钱包/刷新周期 |
| 14 | `srm/list_message_preview` | 404 | `page=1, page_size=20` | 消息预览（page+page_size） |
| 15 | `abundance/detail` | 237 | `abundance_id=1` | 丰盛度详情（参与条件） |
| 16 | `creator/role_account/list` | 170 | （仅通用） | 已绑定角色列表 |
| 17 | `get_all_regions` | 126 | （仅通用） | 区服字典 |
| 18 | `message/page_info` | 84 | `page=1, page_size=20` | 消息分页+有效消息类型 |
| 19 | `message/unread_count` | 62 | （仅通用） | 未读消息数 |
| 20 | `message/list` | 55 | `page_size=20` | 消息列表（page_size） |
| 21 | `srm/get_binding_list` | 47 | （仅通用） | 绑定列表 |
| 22 | `srm/get_invitation_list` | 47 | `page=1, page_size=20` | 邀请列表 |

## 三、未通端点（参数已穷尽，属业务状态）

| 端点 | 正确参数 | retcode | 含义 |
|---|---|---|---|
| `creator_level/ra/lvfive/apply/info` | `uid`+`region` | 10010004 | Lv5 申请通道未开放 |
| `exam/question/info` | `exam_sn=<活动sn>` | 10010001 | 活动未开启 |
| `incentive/get_award_anncounce` | `act_sn=2609170001` | 12070002 | 该活动未公布 |
| `incentive/get_incentive_act_list` | `act_type`+`act_status`+`page`+`page_size` | 10010001 | 需有进行中活动 |
| `srm/get_binding_detail` | `bind_sn=<流水号>` | 10010001 | 账号无绑定记录 |

> 这 5 个**参数已确认正确**（错误参数返回 `10010001 参数错误`，正确参数返回业务码），
> 属于「活动/资格未满足」，活动上线或账号满足条件后即可直接打通，代码无需改。

## 四、核心数据结构

### 4.1 `data/get_stage_list`（关卡池）

```
query: stage_name(可空·搜索) + sort_type + page_index + page_size   ★是 page_index 不是 page
data : { total: 2, stage_list: [ { base_info: { uid, region, stage_id, stage_name,
                 cover_url(含 auth_key 时效签名), latest_online_time, ... }, ... } ] }
```

实测我的 2 个关卡：`28651890113「心之声」`、`24356922817「琵琶曲」`

### 4.2 `data/get_stage_detail`（22 KB，单关卡全景）

```
query: stage_id
stage_info          uid/region/stage_id/stage_name/cover_url/latest_online_time/game_list_status
today_stats[]       metric_type/cur/delta/cur_invalid/value_type/calculate_type
trend_data[]        4 组指标 × daily_info[30] + daily_stats[30]（含 7/30 日 delta）
comment_module_info total_comment_num + comment_list[10]（评论全文，免鉴权）
metric_groups[]     指标分组
```

### 4.3 `creator_level/task/question/info`（题库）

```
query: task_id   （不是 id！id 会返回 12060006）
data : { que_list: [{ que_key, que_title, opt_list:[{key,title}], score, is_multi }], passing_score: 80 }
```

实测 task_id=101 → 10 道题，每题 10 分，80 分及格。

### 4.4 `data/get_user_info`（15 KB，创作者全景）

```
today_stats[]  5 类指标：STAGE_HOT_SCORE_TOTAL / AVG_STAGE_GOOD_RATE /
               PLAY_SCALE_CUMULATIVE / STAGE_TOTAL / ...
trend_data[]   4 组 × daily_info[30]
subscribe_gear_config  [{gear:1,threshold:1000},{gear:2,threshold:5000},{gear:3,threshold:10000}]
```

## 五、指标字典

| value_type | 含义 |
|---|---|
| `METRIC_VALUE_TYPE_NORMAL` | 原始计数 |
| `METRIC_VALUE_TYPE_PER_TEN_THOUSAND` | 万分比（好评率） |
| `METRIC_VALUE_TYPE_SCORE` | 评分 |
| `METRIC_CALCULATE_TYPE_ROUND` | 四舍五入 |

## 六、13 个写操作端点（默认安全跳过）

`agreement/agree`　`clear_red_dot`　`creator/aid/join/submit`　`creator/join/submit`

`creator/uid/join/submit`　`creator/role_account/switch`　`creator_level/claim_reward`

`creator_level/finish_level_up_show`　`creator_level/ra/lvfive/apply/submit`

`creator_level/task/question/complete`　`exam/answer/submit`　`message/batch_read`　`srm/operate_binding`

> 采集器默认跳过；`EP_ALLOW_WRITE=1` 放行。写操作参数同样可从 bundle 的 `params:{}` 反推。

## 评论与点赞体系（第二套 API）

> v3.0 新增（2026-09-28，CMT-PROBE 实测）；为避免打乱既有章节编号，本章不参与一~九章编号序列。
> 证据：`.agent_work/cmt_result.json` / `cmt_paging.json` / `cmt_raw/`（15 份原始响应）。

**host** = `https://bbs-api.miyoushe.com`　**前缀** = `/community/ugc_community`（业务路径 = 前缀 + `/web/api/...`）

**鉴权** = 网页版 ltoken cookie（`.agent_work/qr_cookies.txt`，cookie 原文不入档）；网页前端以 `withCredentials=true` 携带。

**请求头（缺一不可）**：

| 头 | 值 | 说明 |
|---|---|---|
| `x-rpc-client_type` | `4` | web 端 |
| `x-rpc-device_id` | `<uuid>` | UUID 格式设备号 |
| `x-rpc-language` | `zh-cn` | |
| `x-rpc-game_env` | `""`（空串） | 必须显式传空串 |
| `Accept-Encoding` | `identity` | ★ 必加，否则服务端 gzip 声明与实体不符 → 解码异常 |
| `Referer` / `Origin` | `https://act.miyoushe.com` | 配常规浏览器 UA |

- Python 侧：`S.trust_env=False` ★ 必加（本机 7897 代理会污染请求）
- query 只带 `lang=zh-cn`；**业务参数全部放 JSON body**

### 只读端点（6 个 retcode=0）

| # | 端点 | 方法 | 实测参数 | retcode | 字节 |
|---|---|---|---|---|---|
| 1 | `/web/api/reply/list` | POST | `{uid, region, level_id, cursor:{next, size, sort_type}}` | 0 | 7242 |
| 2 | `/web/api/level/detail` | GET | `{level_id, region, game_uid}` + lang | 0 | 1097 |
| 3 | `/web/api/level/reply/sub_replies` | POST | `{region, level_id, uid, parent_reply_id, cursor:{next, size, sort_type:SORT_TYPE_FLOOR_DESC}}` | 0 | 1123 |
| 4 | `/web/api/reply/detail` | GET | `{reply_id, level_id, region, uid}` | 0 | 601 |
| 5 | `/web/api/level/reply/report/reason` | GET | 无业务参数（仅 lang） | 0 | 830 |
| 6 | `/web/api/global_config` | GET | 无业务参数（仅 lang） | 0 | 75 |
| — | `/web/api/reply/report/reason`（踩坑） | GET | — | 404 | 19 |

> 最后一行是**不存在**的路径（正确路径为第 5 行 `/level/reply/report/reason`）。
> bundle 另有 `GET /web/api/developer/news_list`（params 透传），本轮**未实测**。

**参数踩坑（实测纠正）**：

- `sub_replies` 必须传 `parent_reply_id` + `cursor`；传 `sub_reply_id` 会 `-1000430`
- `reply/detail` 只传 `reply_id` 会 `-1000430`，必须补 `level_id / region / uid`
- 通用 query 只带 `lang=zh-cn`，业务参数全在 JSON body

### cursor 分页机制（推翻 v2.0 旧判断）

- 请求：`cursor:{next, size, sort_type}`（`size` 可调）
- 响应：`data.cursor.{next, has_more, sort_type}`
- 翻页：把 `data.cursor.next` 回填 `cursor.next`；`has_more=false` 才停
- 首次请求 `next:""`；`has_more=true` 时 `next` 是**楼层号字符串**（实测 `"3"`）；末页 `next="0"`
- 实测复算：`size=10` 时 2 页取回 12 条（10 + 2），unique=12 / duplicates=0 ⇒ **游标有效，可连续翻页**
- `size=15` 时单页返回 12 条（total=12 < 15，一次取完）
- `sort_type` 实证值：`SORT_TYPE_HOT`（热序）、`SORT_TYPE_FLOOR_DESC`（楼层倒序）；响应会把 `sort_type` 改写为 `SORT_TYPE_FLOOR_DESC`（请求发 `HOT` 时亦然），翻页时应回填响应值

**推翻旧判断**：评论**不是**硬上限 10 条 —— 那是创作者中心 `data/get_stage_detail` 里 `comment_module_info` 的内嵌预览截断（floor_id 序列 2/7/10/11 不连续即截断证据）。真实机制是 cursor 游标分页 ⇒ **评论可完整抓取，无条数上限**。

### 评论数据结构（reply_list 元素实测字段）

```
user_info{uid, nickname, avatar}, level_id, reply_id, is_recommend, content,
is_owner, created_at, client_ip, floor_id, f_reply_id, r_user, sub_replies,
self_operation, reply_stat
```

data 层还有：`can_reply`（我能否发）、`my_reply`（我的评论，未发过为 null）、`user_play_time`、`total`、`cursor`。
（实测补充：`reply_stat` = `{like_count, reply_count}`；`self_operation.attitude` = 本人点赞态）

### 写端点（5 个，默认安全跳过）

| # | 端点 | 方法 | 完整参数（bundle 反推） | 已观测 retcode | 观测方式 |
|---|---|---|---|---|---|
| 1 | `/web/api/reply/like` | POST | `{reply_id, operation, level_id, uid, region}` | 假雪花 ID → **-4702404 评价不存在**；`reply_id="0"` → -1000430 | 探针实发无效载荷（未点赞真实评论） |
| 2 | `/web/api/reply/post` | POST | `{content, level_id, region, uid, is_recommend, reply_id}` | 空 content → -1000430 参数无效 | 探针实发空载荷（未发布内容） |
| 3 | `/web/api/subreply/post` | POST | `{content, level_id, region, uid, parent_reply_id, sub_reply_id}` | 空 content → -1000430 参数无效 | 探针实发空载荷 |
| 4 | `/web/api/subreply/delete` | POST | `{sub_reply_id, level_id, region, uid}` | **未实测**（红线：未调用任何 delete 端点） | bundle 调用侧反推 |
| 5 | `/web/api/level/reply/report` | POST | `{comment_id, reason_type, reason_text}` | **未实测**（未发送举报） | bundle 调用侧反推 |

> - `operation`：bundle 调用侧用 `1 / 2` 两分支（`operation: attitude ? 2 : 1`）；探针仅实发 `1`，`2` 的语义未实测。
> - `reason_type` 取值见 `/level/reply/report/reason` 的 `reason_list`（8 种：垃圾/广告、政治敏感、暴力色情、其他、侵权、未成年有害、骚扰/人身攻击、引战/煽动对立）。
> - 诊断价值：like 用格式合法假 ID 穿透参数校验层命中业务层 ⇒ 参数名形状正确、端点真实可用；**全程未产生任何真实数据**（produced_real_data=false）。写操作风险评估见 `.agent_work/CMT_RISK_ASSESSMENT.md`。

## 七、authkey 链（完整可复现）

```
① app 扫码  POST /account/ma-cn-passport/app/queryQRLoginStatus → data.tokens[0].token
② 换 token  POST /account/ma-cn-session/app/exchange  dst_token_type=2/4
③ 游戏角色  GET  /binding/api/getUserGameRolesByCookie  ?game_biz=hk4e_cn, Cookie=ltoken
④ authkey   POST /binding/api/genAuthKey   Cookie=stoken, DS v1
              ★ auth_appid 必须 "ugc_login"
⑤ UGC token GET /ugc_login/v1/client/ugc_token   DS v2, auth_appid=ugc_login
              → ugc_token 有效期 43200s
```

## 八、脚本清单

| 脚本 | 作用 |
|---|---|
| `ugc_client.py` | 一键取 ugc_token（`token` / `probe`） |
| `ugc_dataset2.py` | 端点全量采集（参数模板已修正） |
| `fix_failed_eps.py` | 攻坚 7 个失败端点（第一轮） |
| `fix_failed_eps2.py` | 攻坚剩余端点（bundle 实参轮） |
| `gen_report2.py` | 生成本报告 |
| `ugc_auth_matrix.py` | 20 组鉴权组合探测 |
| `cmt_probe.py` | 评论体系探测（step1 只读 / step2 翻页 / step3 写边界） |
| `cmt_result.json` | 评论体系结构化结果（只读/翻页/写边界） |
| `cmt_raw/` | 15 份原始响应（含翻页各页与写端点无效载荷响应） |

## 九、踩坑速查（v1.0 的 7 个坑全部已修）

| 项 | 错误值 | 正确值 |
|---|---|---|
| `game_uid` | 米游社 UID | 游戏角色 UID |
| `auth_appid` | webview_gacha | **ugc_login** |
| genAuthKey Cookie | cookie_token/ltoken | **只传 stoken** |
| 角色列表 | ...ByStoken | **...ByCookie** |
| 业务 host | ugc-api | **api-micreator** |
| 业务前缀 | /ugc_gateway/v1/ | **/kolugc_hch/common/v1/** |
| 分页参数 | page | **page_index**（且需 sort_type） |
| 答题任务参数 | id | **task_id** |
| 评论 Accept-Encoding | 默认 gzip | **identity**（服务端 gzip 声明与实体不符 → 解码异常） |
| 本机 7897 代理 | 环境变量代理生效 | **S.trust_env=False** |
| sub_replies 参数 | sub_reply_id | **parent_reply_id + cursor**（否则 -1000430） |
| reply/detail 参数 | 仅 reply_id | **reply_id + level_id + region + uid**（否则 -1000430） |

═══════════════════════════════════════════
## 游戏端体系（第三套 API）★ v3.1 新增

> 本章数据来源：`PC_CLIENT_API.md` / `pc_cap_result.json` / `pccap/comment_pb_decoded.json`
> 实证基础：2026-09-27 PC 客户端真实抓包 576 条 flow，含 **rc=0 的 comment/hots 完整往返**。

### 8.1 网络栈（终于搞清）
| 项 | 实测值 |
|---|---|
| 引擎 | **Unity 2017.4.30f1**（UnityWebRequest + libcurl/7.51.0-DEV） |
| 代理 | **走系统代理** + Windows 受信任根证书库 |
| 证书固定 | **无**（2026-09-27 抓包全量解开即为实证） |
| 抓包可行性 | ★ **高**（无 pinning、无反抓包检测） |
| ⚠️ 历史教训 | `_scan_cronet.py` / `diag_native.py` 等旧脚本全是针对**手机米游社 App** 的，与 PC 游戏本体无关 |

### 8.2 端点与编码　★ v3.6 已按实测修订
```
host   = ugc-api.mihoyo.com
前缀   = /ugc_gateway/v1/
编码   = ★ protobuf（Content-Type: application/x-protobuf），非 JSON
鉴权   = ugc_token（X-Rpc-Ugc_hk4e_token 头，48 字符）
```

🔴 **v3.6 定稿：必需头只有 4 个**（做头部分解会实测，其余全可去）

| 头 | 必需 | 证据 |
|---|---|---|
| `X-Rpc-device_id` | ✅ | 去掉 → `-1000433` |
| `X-Rpc-Ugc_hk4e_token` | ✅ | token 走**头**，不在 query（v3.5 认知有误） |
| `X-Rpc-Ugc_login_uid` | ✅ | 去掉 → `-1000433` |
| `X-Rpc-Ugc_login_region` | ✅ | 去掉 → `-1000433` |
| `User-Agent` / `Accept` / `Content-Type` / `X-Unity-Version` | ❌ 可去 | 逐个去掉仍 1486 B `f2='success'` |

⚠️ v3.3 记的「6 个头」是**抓包观测到的**，不是**必需的**。以本表为准。

流量实证 **31 个 API 端点**（v3.6 抓包，上轮 25），评论相关 8 个：

| 端点 | 方法 | 状态 | 用途 |
|---|---|---|---|
| `comment/hots` | POST | ★**rc=0 实测 + 纯服务端复现** | 热评列表（含 sort 排序） |
| `comment/floor` | POST | rc=0 实测（20 次） | 楼层/楼中楼（`f4=floor_id`） |
| `comment` | POST | rc=0 实测（1 次） | ★★**发布评论**（v3.6 新增） |
| `comment/reply` | POST | rc=0 实测（2 次） | ★★★**回复评论/楼中楼**（v3.6 新增，推翻 v3.1） |
| `comment/like` | POST | rc=0 实测 | 点赞 ★写 |
| `comment/user` | POST | rc=0 实测 | 查**自己**的评论（带锚点 `Settle_<level_id>`） |
| `comment/edit` | POST | 存在（rc=-2000431 业务层） | ★★**改自己评论** |
| `comment/delete` | POST | 存在（rc=-2000431 业务层） | 删评论 |

### 8.3 ★ rc=0 真实请求（可直接复用）
```
POST https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/hots
Content-Type: application/x-protobuf
X-Rpc-Ugc_hk4e_token: <48 字符>
X-Rpc-device_id: c9ed4c0e54bb0fd3bed560306cb037a99c335ca41778360265460  (53 位)
X-Rpc-Ugc_login_uid: 261958214
X-Rpc-Ugc_login_region: cn_gf01
X-Unity-Version: 2017.4.30f1
User-Agent: UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)

req_body(40B) = 08c1cba4de5a1 20057a682d636e1a 07 0a0130 1014 1801 2a10<nonce>
  f1 = level_id (varint)
  f2 = "zh-cn"
  f3 = cursor { f1:"0" offset(字符串) · f2:20 size · f3:sort }
  f5 = nonce (如 "1790502812436_16")
resp: f2="success"，641B，含真实评论
```

### 8.4 ★ 游戏端 sort 参数真实行为（v3.1 关键发现）
| 流 | 时刻 | cursor | 返回顺序 |
|---|---|---|---|
| #0 | 17:53:28 | offset=0 size=20 **sort=1** | 05:26:53 → 16:45:52 |
| #3 | 17:58:25 | offset=0 size=20 **sort=1** | 同上（重复） |
| #5 | 17:58:33 | offset=0 size=20 **sort=3** | 16:45:52 → 05:26:53 ★**顺序翻转** |

⇒ **sort=1 与 sort=3 返回同一批数据但顺序相反** ⇒ 游戏端**原生支持多种排序**，
   这正是网页版缺失的能力（网页版 21 候选穷举，只有 HOT / FLOOR_DESC / ASC 有效）。
⚠️ **真实语义待确认**：sort=1 实测呈时间升序，与"热度优先"直觉不符，勿照抄子代理的说法。
⚠️ 样本仅 2 条真评论（该关卡评论极少），**不足以定论**，需多样本复测。

### 8.5 🔴 ugc_token 鉴权链　🟒 **本节结论已被 v3.6 推翻（保留记录推理过程）**

> 🔴 **推翻点**：本节原写「`authkey` 是一次性票据 ⇒ **离线无法续期 token** ⇒ 产品要求用户每 12h 启动游戏」。
> **v3.6 实测证明这是错的** —— `binding/api/genAuthKey` 可**纯服务端自签** authkey（游戏零参与）。
> 上一轮之所以失败，根因是**跨账号**（`game_uid` 用了朋友的 `277195128`，stoken 是自己的）。
> **请以 §8.30 为准。**

```
① POST ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token
   → retcode=0, data={ugc_token(48字符), expire=43200(12h), uid, region, nickname, level}
② 用 ugc_token + 上述 6 个头打 ugc_gateway/v1/*  → rc=0
```
**8 组对照实验结论（推翻"缺设备指纹"假说）**：

| 变量 | rc |
|---|---|
| 过期 token + 游戏 53 位 device_id | -1000433 |
| 过期 token + 32 位 device_id | -1000433 |
| 过期 token + 去掉 uid | -1000433 |
| 不带 token | -1000433 |
| 去掉 X-Unity-Version | -1000433 |
| 随机伪造 token | -1000433 |
| 打 ugc-api-static（假设免鉴权） | -1000433 |
| 用抓到的 authkey 换新 token | **-1000431 登录失效** |

⇒ ~~**决定 `-1000433` 的唯一因素是 `ugc_token` 是否有效**~~ ⇒ 🔴 **v3.6 修正**：
   `-1000433`（`UGC_ERROR_UGC_TOKEN_INVALID`）**极具误导性** —— 头部分解会实测证明
   **缺任一必需头也报这个**，不一定是 token 过期。完整五层错误码见 **§8.30**。
⇒ **不需要 DS 头**（与 v3.5 一致，已复核）· **需要 4 个必需头**（§8.2）。
⇒ ~~**`authkey` 是一次性票据** ⇒ 离线无法续期 token~~ ⇒ 🔴 **v3.6 推翻，见 §8.30**。
⇒ ~~**产品含义**：写操作要求用户「每 12 小时内启动过一次游戏」，无法纯服务端完成~~ ⇒ 🔴 **v3.6 推翻**：
   服务端可自签 authkey 换 token，**写操作具备纯服务端化可能**（写端点结构已解，待实测发包）。

### 8.6 ★ 「改自己评论」链路（用户核心需求）
```
① POST comment/user { f1:level_id, f2:lang, f4:'Settle_<level_id>' }
   → 有评论：返回自己的 comment 对象（含 comment_id）★ edit/delete 的必要入参
   → 无评论：UGC_COMMENT_COMMENT_NOT_FOUND
② POST comment/edit  { f1:level_id, f2:lang, f3:comment_id, f?:content(新正文), f5:nonce }
③ POST comment/delete { ... 同骨架 ... }
```
⚠️ `edit` 的 **protobuf 字段名仍为推断** —— 米哈游用 `MHY\0` 加密了 `global-metadata.dat`，
   离线挖不出字段名。**唯一补齐办法：开一次游戏、由用户本人点「编辑自己的评论」**（子代理不得自行点击）。

### 8.7 三套体系选型结论（产品决策）　★ v3.6 已按实测修订
| 能力 | 网页版 bbs-api | 创作者中心 | ★游戏端 ugc_gateway |
|---|---|---|---|
| 读评论 | ✅ rc=0，免游戏登录 | 仅自己关卡 | ✅ rc=0，**v3.6 起纯服务端可鉴权（无需开游戏）** |
| 排序 | ⚠️ 仅 3 种有效枚举，**无时间序** | — | ⚠️ 仅 `{1,3,4}` 有效，**且三者都不是持续倒序**（§8.33） |
| 每页条数 | 🔴 硬上限 20（超限静默截断） | — | 🔴 **硬上限 20（v3.6 已实测）**；`size=-1` 会让服务端**挂起连接** |
| 点赞 | ✅ | — | ✅ |
| **改自己评论** | ❌ 无该端点 | — | ★**有** |
| **发评论 / 回复 / 楼中楼** | 🟡 网页版有 subreply/post | — | ★★★ **v3.6 起游戏端全齐**（`comment` / `comment/reply`） |
| 删评论 | ❌ | — | ★**有** |
| 编码 | JSON（好处理） | JSON | 🔴 protobuf（需自写编解码） |
| 鉴权 | ltoken cookie（稳定） | ltoken cookie | ★ **v3.6 起 stoken → authkey → ugc_token 全链纯服务端** |
| 跳楼并发 | ✅ 已证等价（16.1× 加速） | — | ✅ **v3.6 已证等价**（12 页双向差集 0） |

⇒ **v3.6 修正后的推荐**：
```
读：网页版（JSON + 稳定 ltoken）仍是日常全量缓存主路径；
    游戏端「最新」不可靠（§8.33 实测三 sort 均非持续倒序）⇒ 想按时间必须客户端按 f9 重排。
写：游戏端唯一路径，且 v3.6 起**不再要求用户每 12h 启动游戏**（服务端可自签 authkey）。
编码成本：游戏端需自写 protobuf 编解码 —— 这是唯一的真实代价，值得一次性投入。
```

### 8.8 遗留
1. `edit` 的 pb 字段名（需用户本人一次真实编辑）
2. `sort` 完整枚举与真实语义（需多样本）
3. `size` 上限是否同样为 20
4. token ↔ device_id 是否绑定（须在 12h 有效窗口内重做对照）
5. ~~`cngfdispatch.yuanshen.com` 私有协议未解~~ ✅ **v3.4 已解**（见 8.27：base64+protobuf，非自定义协议）
6. ⚠️ 归档流量含一条**上一会话产生的真实 comment/like 成功记录**（2026-09-27 17:58:27，comment_id 2104130389906845696），非本次子代理操作

═══════════════════════════════════════════
## 现场抓包实证（v3.2 突破）★ 2026-09-28 17:00-17:05

> 数据源：`pccap/pc_20260928_165742.flows`（14.3 MB / 440 flow）、`pccap/pc_20260928_165742_comment.json`（52 条）
> 场景：用户在游戏内编辑「元素战争·猛弓」（**level_id = 7027512957**）的评论。
> 本章所有字段均由主代理独立解码 `comment_pb` 流验证，非转述。

### 8.10 ★★★ comment/edit 完整字段（★ 此前唯一缺口，已补齐）
```
POST https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/edit
时间 2026-09-28 17:03:31   req 75 B   resp 38 B   → f2="success"
```
| 字段 | 类型 | 实测值 | 含义 |
|---|---|---|---|
| f1 | varint | 7027512957 | level_id |
| f2 | str | `zh-cn` | 语言 |
| **f3** | varint | 2021599861928906752 | ★ **comment_id**（雪花 ID） |
| **f4** | str | `好玩好玩` | ★★ **新正文**（用户改后的内容） |
| f5 | varint | 1 | 标志位 |
| f6 | varint | 221 | 长度/校验相关 |
| f8 | str | `7027512957/1790586201180_30` | ★ 评论唯一键 `<level_id>/<nonce>` |
| f9 | msg | `{ f1: 2 }` | 动作枚举（**2 = 编辑**） |
响应 | — | f2=`success` f3=同一唯一键 | — |

🔴 **v3.1 的"字段名仍为推断"已解除** —— 全部字段号已实证。

### 8.11 ★★ 6 个此前完全未知的端点
| 端点 | 次数 | 用途 | 价值 |
|---|---|---|---|
| **`comment/floor`** | 5 | ★★ **楼中楼 / 子回复**（网页版对应 `sub_replies`） | ★★★★★ |
| **`comment/dislike`** | 1 | ★★ **点踩**（网页版**没有**此能力） | ★★★★ |
| `users/subscribe_level/batch` | 5 | 批量取订阅关卡信息 | ★★★ |
| `level_rec/hot_list` | 2 | 推荐位热榜 | ★★★ |
| `levels/achievement/user_level_max_achievement_count` | 1 | 玩家成就统计 | ★★ |
| `levels/get_lang_data` | 1 | 语言包 | ★ |
另：`ugc_login/v1/client/ugc_token` 首次在流量中直接观察到（rc=0）。

### 8.12 sort 语义（★★ v3.5 终版：v3.3 与 v3.4 两次推断**都是错的**，此处为实测定论）

> 🔴 **判错根源（重要教训）**：评论对象的时间戳在 **f9，且类型是 `string`**（形如 `2025-11-02 23:42:03`），
> 不是 varint。v3.3/v3.4 的分析脚本按 varint 取 f9 ⇒ 时间全为 `None` ⇒ 单调性检验被静默跳过
> （脚本打印"无可解析时间戳，跳过"却没报错）。**一个 None 值让两轮结论都建立在点赞数猜测上。**
> v3.5 修正取法后重跑，结论彻底反转。验证脚本：`pccap/verify_sort_monotonic.py`

**逐页实测（每页 20 条，共 101 条）**
| sort | offset | 页内时间序 | 页内点赞序 | 时间跨度 |
|---:|---:|---|---|---|
| 1 | 0 | 非单调（逆序对 10） | 非单调 | 2025-11-02 ~ 2025-10-24 |
| 1 | 20 | 非单调（16） | 非单调 | 2025-10-24 ~ 2025-11-21 |
| 1 | 40 | **降序（19）** | **降序** | 2025-11-17 ~ 2025-10-26 |
| 1 | 60 | **降序（19）** | **降序** | 2025-10-26 ~ 2025-10-23 |
| 1 | 80 | 非单调（18） | 非单调 | 2025-10-23 ~ **2026-02-13** |
| **3** | 0 | **降序（19）** | **降序** | **2026-07-09** ~ 2026-02-12 |

**定论**
1. **`sort=3` = 时间倒序（新→旧），20/20 条严格降序，已实证。**
   —— v3.4 写的"仅 1 次样本、推测未实证"现在**升级为已实证**（虽然样本页数少，但页内 20 条零逆序对）。
2. **`sort=1` 不是时间序**（v3.4 判断正确），但**也不是纯热度序**。
   真相：offset 40/60 两页时间与点赞**同步降序**，offset 0/20/80 三页却混乱
   ⇒ `sort=1` 是**"热度为主 + 局部按时间兜底"的混合排序**（可能是分段排序后再拼接）。
   100 条整体：降序占比 87%，升序仅 13%。
3. **两 sort 数据高度重叠**：`sort=1`(100条) ∩ `sort=3`(20条) = **19 条**。
   ⇒ **不是两段独立数据池**（与网页版 `SORT_TYPE_HOT` vs `FLOOR_DESC` 完全不相交的情况**相反**）。
   ⇒ 游戏端两个 sort 是**同一评论集合的两种排序视图**。
4. **`sort=1` 存在"未来时间"异常**：offset=80 页里混入 `2026-02-13`、`2025-11-21`，
   明显晚于其余 2025-10 的主簇 ⇒ 该页混入了**被顶帖/官方置顶/编辑过**的评论，
   这也是它"非单调"的原因之一。

**点赞分布（佐证 sort=3 是热度头部）**
```
sort=1: n=100  min=2    max=2245   零赞=0
sort=3: n=20   min=2089 max=2245   零赞=0     ← 全部挤在最高赞区间
```
⇒ `sort=3` 取的是**当前最热门的那批**（2000+ 赞），不是"最新 20 条"。

★★ **产品含义（与 v3.4 相反，恢复乐观）**
- 游戏端**确实原生支持严格时间倒序**（`sort=3`），这正是网页版 21 个候选穷举都拿不到的能力。
- 对"高开低走"奇域的产品价值**直接命中**：玩家要看"最近真实评价"，1 次请求 `sort=3` 即可。
- ⚠️ 但仍有一个**未验证的关键前提**：`sort=3` 翻页（offset 20/40…）是否**持续保持时间倒序**。
  本次只抓到 offset=0 一页。**这必须放进 12 小时窗口去验**（见 8.29 第 1 项）。

### 8.13 comment/floor 完整字段（楼中楼）
```
f1 = level_id
f2 = "zh-cn"
f3 = cursor { f1:"0" offset(字符串) · f2:20 size · f3:4 sort }
f4 = ★父评论 comment_id
f6 = nonce
resp f4 = [ {f1: 子评论对象}, {f1:"2", f2:4} ]
   子评论对象: f1=comment_id, f2=正文, f3=?, f4={f1=uid, f2=昵称, f3=头像}, f5=2, f9=时间
   末尾 {f1:"2", f2:4} = 子回复计数 / 楼层号之类的汇总项
```

### 8.14 🔴 comment/user 锚点修正（v3.1 有误）
| | 锚点值 |
|---|---|
| v3.1 记载 | `Settle_<level_id>` ❌ |
| **实测 3 次全部为** | **`OpenCommentPage_7027512957`** ✅ |

返回自己的评论结构：
`f1=comment_id, f2=正文, f3=点赞数(2069), f4={f1=uid, f2="Oscuro", f3=头像}, f5=2, f8=1, f9=时间, f13=1`

### 8.15 comment/like 与 comment/dislike 字段完全同构
```
f1 = level_id    f2 = comment_id    f3 = 1    f5 = nonce
```
差异**仅在端点路径**（`like` vs `dislike`），请求体结构完全相同。

### 8.16 本次真实发生的写操作（★ 全由用户本人在游戏内操作）
| 时刻 | 端点 | comment_id |
|---|---|---|
| 17:02:19 | like | 1982829831527772160 |
| 17:02:20 | like | 1983804860419678208 |
| 17:02:25 | **dislike** | 1987075746400706560 |
| 17:03:09 | like | 2053484224677412864 |
| 17:03:10 | like | 2053659697394999296 |
| 17:03:11 | like | 2075085936894468096 |
| **17:03:31** | **edit** | 2021599861928906752（正文 → "好玩好玩"） |

### 8.17 全量 host 清单（本次 453 flow / 20 host）
> 🔴 v3.3 写"440 flow"是**统计时刻偏早**（mitmdump 收尾时仍在写），
> 主代理用 `verify_dispatch.py` 从最终 `.flows` 重算为 **453 flow**。以下 host 计数为 440 时刻值，host 集合不变。
```
103  ugc-upload.mihoyo.com              ★ 关卡/素材上传
 85  ugc-api.mihoyo.com                 ★ 业务主 API
 80  cngf01-picture-download.yuanshen.com   资源下载
 50  ys-log-upload.mihoyo.com               日志上报（非业务）
 37  h5log-api-dualstack.mihoyo.com         日志上报（非业务）
 27  ugc-api-static.mihoyo.com          ★ 静态配置
  9  sdk-log-upload.mihoyo.com              日志
  9  cnuspider.yuanshen.com                 运营后台
  8  sdk-static.mihoyo.com
  6  webstatic.mihoyo.com
  5  hk4e-ann-api.mihoyo.com               公告
  4  hk4e-sdk-s.mihoyo.com
  4  public-data-api.mihoyo.com
  4  passport-api.mihoyo.com
  2  data-abtest-api.mihoyo.com             AB 实验
  2  hk4e-sdk.mihoyo.com
  2  cngfdispatch.yuanshen.com              ★ 选服（外层已解，见 8.27）
  1  api-takumi.mihoyo.com
  1  dispatchcnglobal.yuanshen.com           ★ 选服列表（已解，见 8.27）
  1  log-upload-v6.mihoyo.com
```
唯一 host+path 组合 **230 个**。业务价值排序：`ugc-api` > `ugc-api-static` > `ugc-upload`。
（`cngfdispatch` / `dispatchcnglobal` 属选服链路，与本产品无关，已从价值排序中剔除。）

### 8.18 抓包环境（可复用配方）
```
mitmdump: C:/Users/oscur/.workbuddy-ai/binaries/python/envs/default/Scripts/mitmdump.exe
启动:     mitmdump -p 8080 --listen-host 127.0.0.1 -s .agent_work/pccap/mitm_pc.py -q
证书:     certutil -user -addstore -f ROOT ~/.mitmproxy/mitmproxy-ca-cert.cer
还原:     ProxyEnable=0x0 · ProxyServer=127.0.0.1:7897 · delstore ROOT mitmproxy
```
⚠️ **mitmproxy 12.2.3 API 变更（踩过的坑）**：
- `FlowReader.stream()` **不接受** `decode` 参数
- `from mitmproxy.flow import FlowFilter` **已移除**（ImportError）

### 8.19 🔴 v3.1 遗留问题的结清
| v3.1 遗留 | 状态 |
|---|---|
| `edit` 的 pb 字段名 | ✅ **已全部实证**（8.10） |
| `sort` 完整枚举与语义 | ✅ **v3.5 定论**：`sort=3`=时间倒序(实证) / `sort=1`=混合排序 / `sort=4`=楼中楼（8.12） |
| token ↔ device_id 是否绑定 | ⏳ 仍未验证（本次未做对照实验） |
| `size` 上限是否 20 | ⏳ 本次实测全部 =20（hots 6 次 + floor 5 次），但**被动抓包无法证上限**，需主动发包 |

═══════════════════════════════════════════
## levels/detail 字段结构（v3.3）★★ 产品价值最高的一节

> 实证：`pccap/pc_20260928_165742_comment.json` 第 1 条（17:02:07，req 33 B / resp 8911 B）
> 解码器：`pccap/decode_level_detail.py`（主代理自写，无 .proto）

### 8.20 请求体
```
f1 varint = 7027512957        level_id
f2 varint = 221               （固定值，每次请求都一样）
f3 str    = "zh-cn"           语言
f5 str    = "1790586127784_9"  nonce（毫秒时间戳_序号）
```

### 8.21 ★★ 响应 f4 顶层结构：**一个请求同时返回关卡信息 + 12 条评论**
```
f4 bytes(8882)  主体
  ├─ f1 varint = 7027512957              level_id
  ├─ f2 bytes(26)   [8 子字段]           ★ 统计块（见 8.22）
  ├─ f4 bytes(4374) [23 子字段]          ★★ 关卡主体（见 8.23）
  ├─ f5 bytes(8)                        状态类小字段
  ├─ f8 bytes(4259) [12 子字段]          ★★★ 内嵌评论列表（12 条）
  └─ f9 bytes(196)  [3 子字段]            末尾补充信息
```

### 8.22 统计块 f2（关卡热度指标）
| 字段 | 实测值 | 推测含义 |
|---|---|---|
| f1 | 7027512957 | level_id |
| f2 | **679** | 点赞数（关卡） |
| f3 | **6797** | 收藏数 |
| f4 | **419** | 评论数 |
| f5 | 1 | 标志 |
| f6 | **212663** | 游玩/下载人次量级 |
| f7 | 1 | 标志 |
| f8 | **6667** | 可能是"点赞+收藏"或另一计数 |

⚠️ 字段语义为**基于数量级与常识的推断**，尚未交叉验证（例：f4=419 与内嵌 12 条评论、
全量 100+ 条相比，应为"总评论数"）。**产品使用时需自行确认口径。**

### 8.23 ★★ 关卡主体 f4（23 字段）
| 字段 | 实测值 | 含义 |
|---|---|---|
| f1 | 7027512957 | level_id |
| **f2** | **`元素战争：猛弓`** | ★★ **关卡名** |
| f3 | bytes(227) | 封面图 {f1=图片hash(32位md5), f2={f13=116 宽?}} |
| f5 | bytes(2194) | ★ 简介/玩法说明等长文本（嵌套结构） |
| f6 | `30002` `30005` `30010` | ★ 玩法/类型标签（多值，重复字段） |
| f7 | `20007` | ★ 难度/模式标签 |
| f8 | varint 2 | 状态枚举 |
| f9 | ×4 个 bytes(227) | ★★ **预览图组**（4 张，结构同 f3） |
| f10 | bytes(508) | 嵌套图组（含 f1 封面 + f3 内嵌 2 张） |
| f15 / f16 | `zh-cn` | 语言 |
| f17 | bytes(401) | 未知 |
| f18 | `80001` `80002` `80003` | ★ 平台/标签（多值） |
| f19 | varint 2 | 状态 |
| f22 | **1761120737** | ★★ **unix 时间戳 = 2025-10-22**（关卡创建/最后更新） |
| f23 | varint 2 | 标志 |
| （另） | 深度3 f2 = 作者建议文本 | ★ 创作者寄语 |
| （另） | 深度2 f3 = `想暴富的张总` | ★★ **作者昵称** |

### 8.24 ★★★ 内嵌评论 f8（12 条，与 comment/hots 独立）
| cid | 点赞数 | 作者 |
|---|---|---|
| 1985009515208601600 | 1575 | 没名字 |
| 1987075746400706560 | 1680 | 不会取名 |
| 1983901161472380928 | 1272 | Furina |
| 1984242009598660608 | 1338 | 开拓中的绳匠 |
| 1983851772393402368 | 1249 | 漱冰 |
| 1983804860419678208 | 1238 | 云渡 |
| 1983144440730841088 | 1136 | 哄哄 |
| 1982829831527772160 | 1101 | 暮暮 |
| 1981540811737284608 | 659 | 空 |
| 1981354363406606336 | 531 | 阿汐 |

评论对象字段：`f1=comment_id, f2=正文, f3=点赞数, f4={f1=uid,f2=昵称,f3=头像}, f5=2, f7=?, f8=?, f9=时间, f13=1, f21=1`
⚠️ 注意：**这里的 f3 是点赞数（上千量级）**，而 `comment/hots` 里的 f3 位置含义不同 —— protobuf 字段号**按消息类型各自解释**，不能跨端点套用。

### 8.25 ★★ 产品含义：数据获取成本结构可能被改写（★ 但"最新"二字不成立）
| 方案 | 请求数 | 拿到什么 |
|---|---|---|
| 网页版（当前） | 1（reply/list）+ 1（level/detail，另体系） | 20 条评论 |
| **游戏端 levels/detail** | **1** | ★ **关卡名 + 封面组 + 标签 + 作者 + 时间戳 + 12 条内嵌评论（含点赞数）** |

⇒ **首屏只需 1 个请求**，即可渲染"关卡信息卡 + 一组评论列表"。
  ⇒ `comment/hots` 退化为"翻页/切换排序"的按需加载，不再是首屏必经。
⇒ 代价：需要 `ugc_token`（12 h TTL），且需 protobuf 编解码。

🔴 **v3.3 初稿的"首屏 1 个请求即可展示关卡信息 + 最新评论"已修正**：
- 内嵌 12 条评论的时间集中在 **2025-10 ~ 2025-11**。
- 而 `comment/hots sort=3` 里已出现 **2026-07** 的评论。
- 二者相差 8 个月 ⇒ 内嵌 12 条**不能称为"最新评论"**。
- 更合理的判断：**内嵌 12 条是热评 / 默认推荐池**（其点赞数普遍上千，也支持这一推测）。
- 因此若产品要"最新评论"，仍需额外调用 `comment/hots sort=3`（其时间序性质同样待验证，见 8.12）。
- `levels/detail` 的真正价值是：**用 1 个请求拿到完整关卡元数据**（名称/封面/标签/作者/时间戳），
  这部分证据充分、与评论新旧无关。

### 8.26 未解决
- 统计块 f3/f4/f6/f8 的**确切口径**未验证（需与网页版 `level/detail` 对同一关卡比数）
- f5（2194 B 长文本）内部结构未逐字段展开
- 内嵌评论的 12 条是**固定条数**还是与关卡热度相关，未观测
- 内嵌评论的**排序依据**未验证（时间明显偏旧，倾向热评，但未做多关卡对照）

### 8.27 ★★★ v3.4 新增：`cngfdispatch` 协议已破解（v3.1~v3.3 遗留项 5 结清）

> 此前文档写「`cngfdispatch.yuanshen.com` 私有协议未解」——**该判断是错的**。
> 主代理独立重解码后确认：它不是自定义二进制协议，而是 **base64 + 标准 protobuf**。
> 验证脚本：`pccap/verify_dispatch.py`（从原始 `.flows` 重算，不依赖子代理结论）

**全量 flow 类型清点（先证明没有长连接）**
```
flow 总数 453 · HTTPFlow 453 · 其他类型 0
⇒ 本次抓包窗口内不存在 WebSocket / 裸 TCP 长连接，全部是短连接 HTTP(S)。
   （注：mitmproxy 只代理 HTTP(S)，裸 TCP 本就不可见；但至少 HTTP 层无长连接证据成立。）
```

**A. `dispatchcnglobal.yuanshen.com/query_region_list`（选服列表）**
```
GET /query_region_list?version=CNRELWin7.1.0&lang=2&platform=3&binary=1&time=949&channel_id=1&sub_channel_id=1
resp 2980 B，Content-Type 谎报 text/html
实际 body = 裸 base64（无 JSON 包裹）→ 解出 2234 B protobuf
  f2 msg(84)  = { f1="cn_gf01", f2="天空岛", f3="DEV_PUBLIC",
                  f4="https://cngfdispatch.yuanshen.com/query_cur_region" }
  f5 msg(2076) = 另一组节点（无明文字符串，疑为加密/编码后的区服表）
  f6 msg(65)   = 同上
  f7 varint = 1
```
✅ **明文暴露**：`cn_gf01`（国服正式服）、`天空岛`（区服名）、`DEV_PUBLIC`（环境标识）。

**B. `cngfdispatch.yuanshen.com/query_cur_region`（当前区服）**
```
GET /query_cur_region?...&dispatchSeed=dfa443553f36a383&key_id=4&aid=361655932
resp 8905 B，JSON：{"content": "<base64, 8536 字符>", "sign": "<base64, 344 字符>"}
  Set-Cookie: aliyungf_tc=...        ← 阿里云 WAF，非米哈游业务逻辑
  content → b64 解出 6400 B，但 protobuf 顶层只有 f2 varint=13 / f1193 i64 / f216537 bad_wt
          ⇒ 6400 B 是**加密块**，非明文 protobuf（字段号爆炸 = 密文被当 protobuf 误解析）
  sign    → b64 解出 256 B  = RSA-2048 签名长度
```
⇒ **真正需要逆向的只剩 `content` 的加密算法**（region list 那层已完全解开）。
   但这属于**账号登录/选服链路**，与本产品（评论聚合）**无关**，优先级下调。

**C. 游戏端 `size` 分布（从原始 flows 重算，修正 v3.1 遗留项 3）**
| 端点 | 次数 | size 分布 | sort 分布 | offset 序列 |
|---|---:|---|---|---|
| `comment/hots` | 6 | **全部 = 20** | 1×5, 3×1 | 0,20,40,60,80,0 |
| `comment/floor` | 5 | **全部 = 20** | 4×5 | — |

⇒ 本次**未观测到 size > 20**。**不能推断"游戏端上限就是 20"** ——
   只能说"客户端实际只请求 20"。是否可传 50/100 仍需**主动发包实测**（本次是被动抓包，客户端不请求就看不到）。

### 8.28 v3.4 结清状态
| 遗留项 | 状态 |
|---|---|
| v3.1 #3 `size` 上限是否 20 | ⏳ **仍未定论**（被动抓包只看到 20，需主动发包） |
| v3.1 #5 `cngfdispatch` 私有协议 | ✅ **已解开外层**（base64+protobuf），仅剩 `content` 加密算法，且与产品无关 |
| v3.3 #1 `sort=1` 语义 | ✅ **v3.5 已定论**：混合排序（时间+热度），非纯时间序 |
| v3.3 #2 内嵌 12 条是否最新 | ✅ **已推翻"最新"**，判为热评/默认池 |
| v3.1 #2 sort 完整枚举 | ⏳ 仅观测到 1/3/4 三个值，完整枚举仍未知 |
| token ↔ device_id 绑定 | ⏳ 未验证 |

═══════════════════════════════════════════
## 8.29 ★★★ 12 小时活 token 窗口作战清单（v3.5 新增）　🟒 **v3.6 已全部结清**

> 🔴 **v3.6 状态：本节前提已被推翻** —— 原文写「`ugc_token` TTL 12h，且 authkey 是一次性票据，
> 离线无法续期 ⇒ 每项只能趁游戏开着时做」。**v3.6 实测证明服务端可自签 authkey**（§8.30），
> ⇒ **7 项任务全部解除时效约束**，任何时间都能做。下表保留为任务清单与结论对照。

### 优先级排序（按"卡住产品决策的程度"）

| # | 任务 | 为什么必须现在做 | 判定标准 | v3.6 实测结论 |
|---|---|---|---|---|
| **1** | ★★★ `sort=3` 翻页是否持续时间倒序 | 8.12 已证 offset=0 页 20/20 严格降序，**但只抓了 1 页** | 连续下拉 5 页，抓 offset=0/20/40/60/80 | ✅ **已测：非倒序**（§8.33）⇒ 游戏端**不能**替代网页版全量，规模化仍需网页版 |
| **2** | ★★★ `cursor.size` 能否 > 20 | 被动抓包永远看不到 >20 | 主动发包 size=30/50/100 | ✅ **已测：硬上限 20**，30~1000 全部静默截断；`size=-1` **挂起连接**（§8.33） |
| **3** | ★★ token 是否强绑 `device_id` | 若强绑 ⇒ 无法服务端化 | 活 token + 错 device_id | ✅ **已测：强绑**（去掉 `X-Rpc-device_id` → `-1000433`）。⚠️ 但未隔离"错值"场景，见 §8.35 遗留 |
| **4** | ★★ `comment/hots` 是否有 `has_more`/总数 | 只能靠 offset 递增探测末尾 | 翻到 offset 远超总数 | ✅ **已测**：游标 `f4.f2 = {f1:"40",f2:1,f3:1}` 给出下一页偏移；偏移可随机寻址（§8.33） |
| **5** | ★★ `sort` 完整枚举 | 只见过 1/3/4 | 主动发包穷举 sort=0..10 | ✅ **已测：仅 `{1,3,4}` 有效**，其余 8 个静默返空集（§8.33） |
| **6** | ★ `levels/detail` 统计块口径 | 679/6797/419/… 全是推测 | 与网页版同关卡比数 | 🟡 **未测**（§8.35 遗留） |
| **7** | ★ `comment/floor` 末尾 `{f1:"2", f2:4}` | 疑似子回复计数或分页汇总 | 抓子回复数 > 4 的楼层对比 | 🟡 **部分**：已解出 `f3` 是分页子消息（§8.32），末尾项语义仍未定论（§8.35 遗留） |

### 🔴 执行纪律（吸取抓包教训）
1. **必须先装 CA + 切代理，再启动游戏** —— 游戏运行中虽能动态采纳代理，但**已发出的请求不会重发**。
2. **切代理前先测 7897 是否有监听** —— 本机 `ProxyEnable=0x0` 但 `ProxyServer=127.0.0.1:7897` 是残留值，
   当时**无进程监听** ⇒ 用 `--mode upstream` 会让游戏所有请求失败。本次用直连模式。
3. **先让用户明确操作清单再开抓** —— 主动发包类任务（#2/#3/#5）需要我构造请求，
   而现场操作类（#1/#4）需要用户在游戏里操作，**两类混在一个窗口里最省时**。
4. **抓完立刻还原**：`ProxyEnable=0x0` · `ProxyServer=127.0.0.1:7897` · `delstore ROOT mitmproxy` · 停 mitmdump。
5. **不杀用户游戏进程**。

### 预期收益（若 1 和 2 都成立）
```
现状（网页版全量）：929 条 = 47 页 / 8.5 s 纯请求 / 504 KB，且需 ltoken
若游戏端 size 可放到 50 + sort=3 多页稳定：
  同样的 929 条 ≈ 19 页，且直接带时间序 ⇒ 省掉客户端本地排序
但代价：需要 ugc_token（12 h TTL）+ protobuf 编解码
⇒ 两条路可能长期并存：网页版做日常全量缓存，游戏端做"最新评论"实时补齐
```

═══════════════════════════════════════════
## 8.30 ★★★★★★ authkey 纯服务端自签已打通（v3.6，推翻 v3.5 ⛔）

> **这是本项目最重要的一次突破**：游戏端从「必须用户开游戏」变成「纯服务端可全自动」。

### 完整链路（实测 0.39 s，游戏零参与）

```
stoken cookie（米游社扫码登录产物，TTL 48h）
  │ 必须 5 字段齐全：stoken / mid / stuid / account_mid_v2 / account_id
  │ ⚠️ 不可加 x-rpc-verify_* (DS) 头 —— 加了从 rc=0 变 -502
  ↓
POST api-takumi.mihoyo.com/binding/api/genAuthKey
  body: {game_biz:"hk4e_cn", game_uid:"261958214", region:"cn_gf01", auth_appid:"ugc_login"}
  → rc=0，authkey 344 字符（0.08s）
  ↓
GET ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token
  ?sign_type=2&auth_appid=ugc_login&authkey_ver=1&authkey=<ak>&lang=zh-cn
  → rc=0，token 48 字符，TTL 43200s，uid=261958214，nickname=Oscuro
  ↓
POST ugc-api.mihoyo.com/ugc_gateway/v1/<任意业务端点>
  → f2='success' + 真实数据
```

**实测**：`levels/detail(7027512957)` → **8913 B 真实关卡数据**（"元素战争：猛弓"）。

### 🔴 上一轮失败的真正根因：跨账号（不是"接口不兼容"）

```
上一轮：stoken(自己的) + game_uid=277195128(朋友的)  → 1016 角色还未绑定通行证账号
本轮：  stoken(自己的) + game_uid=261958214(自己的)  → rc=0 ✅
```
⇒ `1016` 的语义就是**账号不匹配**，与接口兼容性无关。

### 🔴 `auth_appid` 只有 `ugc_login` 的产物能换 token

| auth_appid | 签发 | 换 token |
|---|---|---|
| **`ugc_login`** | rc=0，344 字符 | ✅ **rc=0，48 字符 token** |
| `ugc` / `beyond` / `hk4e` / `webview` / `webview_gacha` / `miliastra` / `miliastra_wonderland` / `ugc_login2` / `game_records` | rc=0，344 字符 | ❌ 全部 `-1000431` |

⇒ 签发接口对 auth_appid 不校验，**但 ugc_login 只认 `ugc_login` 签发的产物**。

## 8.31 ★★ 五层错误码（全部实证，`-1000433` 极具误导性）

| 码 | 枚举名 | 真实含义 |
|---|---|---|
| `-1000431` | — | authkey 格式/签名不被 `ugc_login` 接受 |
| `-1000432` | — | authkey 结构被接受，但已过期/已用过 |
| `-1000433` | `UGC_ERROR_UGC_TOKEN_INVALID` | 🔴 **缺任一必需头也报这个**，不一定是 token 过期 |
| `-1000430` | `UGC_ERROR_INVALID_PARAM` | 参数缺失 |
| `-2000431` | `UGC_ERROR_LEVEL_ID_INVALID` | level_id 非法 |

🔴 **头部分解会实测（决定性）**：
```
去掉 X-Rpc-device_id        → -1000433
去掉 X-Rpc-Ugc_login_uid    → -1000433
去掉 X-Rpc-Ugc_login_region → -1000433
保留 4 个必需头              → 1486 B  f2='success' ✅
```
⇒ 只看错误码会**误判成 token 过期**，实际是头缺失。**排错必须先做头部分解**。

## 8.32 ★★★★★★ 评论端点 protobuf 结构全解（v3.6，推翻 v3.1「无 comment/reply」）

> v3.1 判「游戏端没有子回复发送接口」，根因是**用户没做写操作** ⇒ 被动抓包拍不到写端点。
> 本轮用户完整操作（评论/回复/回复楼中楼/点赞×2）后，5 个端点全部出现。

**请求体结构**：
```
comment/floor    f1=level_id  f2=lang  f3=<分页子消息>  f4=floor_id  f6=trace
comment/hots     f1=level_id  f2=lang  f3=<分页子消息>            f5=trace
comment          f1=level_id  f2=lang  f3=<正文 bytes>  f4=1  f5=45  f7=trace  f8=0802
comment/reply    f1=level_id  f2=lang  f3=<正文 bytes>  f4=parent_id  f6=45  f8=trace
comment/like     f1=level_id  f2=comment_id  f3=like_flag  f5=trace
```
🔴 **`f3` 正文是 `bytes`（wire type 2）不是 string**。
🔴 **trace 字段（`f5`/`f6`/`f7`）格式 `<毫秒时间戳>_<序号>`**，如 `1790603311521_38`；
   服务端不校验内容，**但缺失返回 `-1000430`**。

**★ 分页子消息 `f3` 的结构（决定性突破）**：
```
f3 = {
  f1 (string) = 页码偏移   # "0" / "20" / "40"  ← 字符串，不是 varint！
  f2 (varint) = 每页数量   # 实测恒为 20
  f3 (varint) = 排序       # 1=hots  4=floor
}
```

**响应评论对象字段**：
```
f4.f1 (重复) = 评论对象数组
  f1  (varint) = comment_id（雪花 ID）
  f2  (bytes)  = 正文 UTF-8
  f3  (varint) = 点赞数
  f4  (msg)    = 用户 { f1=uid, f2=昵称, f3=头像子消息 }
  f5  (varint) = 状态标记
  f8  (varint) = 子回复总数
  f9  (string) = 创建时间 "2026-08-30 00:22:30"
  f17 / f18    = ?   f19 (bytes) = 空
f4.f2 = 下一游标 { f1="40", f2=1, f3=1 }
```

**✅ 纯服务端复现成功**：
```
复用抓包 f3 子消息字节 = 0a02323010141801
POST ugc_gateway/v1/comment/hots  + 4 必需头
→ HTTP 200  6125 B   f2='success'   f4 载荷 6094 B（完整评论对象数组）
```

## 8.33 ★★★ 三项遗留实测（v3.6，结清 §8.29 的 #1/#2/#5）

### A. size 上限 = 20（硬上限）

| size | 返回条数 | 响应 B | 判定 |
|---:|---:|---:|---|
| 5 | 5 | 1966 | ✅ 精确 |
| 20 | 20 | 8590 | ✅ 精确 |
| 30 / 50 / 100 / 200 / 500 / 1000 | **20** | **8590** | ❌ **静默截断**（字节数完全相同） |
| -1 | — | — | 🔴 **服务端挂起连接，永不返回** |

⚠️ 与网页版差异：网页版越界报 `-502`，游戏端**不报错**（`f2` 仍 `success`）。

### B. sort 枚举：只有 `{1,3,4}` 有效

| sort | 条数 | 响应 B | 首条时间 |
|---:|---:|---:|---|
| 0 / 2 / 5–10 | 0 | 85–86 | — |
| **1** | 20 | 8591 | 2026-09-12 15:21:19 |
| **3** | 20 | 5731 | 2026-09-28 21:11:27 |
| **4** | 20 | 9325 | 2026-08-16 15:18:57 |

### C. 🔴 三个有效 sort 都**不是持续时间倒序**（连取 5 页）

```
sort=1: 09-12 → 08-30 → 09-06 → 08-30 → 08-29   ❌
sort=3: 09-28 → 08-16 → 08-17 → 08-17 → 08-17   ❌
sort=4: 08-16 → 08-17 → 08-17 → 08-17 → 08-17   ❌（跨页仅微升）
```
🔴 **与 v3.5 §8.12 的关系**：v3.5 结论「sort=3 = 严格时间倒序」**只在 offset=0 单页成立**。
跨页实测推翻 ⇒ **产品必须客户端按 `f9` 重排**，不能依赖服务端顺序。

### D. ✅ 跳楼并发等价性（游戏端）

```
串行 12 页（offset 0..220）  = 240 条 / 1.47 s
偏移 12 页（并行同 12 个 offset）= 240 条 / 0.98 s
串行独有 = 0   偏移独有 = 0   ⇒ ✅ 完全等价
```
随机寻址抽样（offset 0/20/40/100/200/220/1000 均返 20 条）⇒ **偏移可直接跳到任意位置**。
产物：`.agent_work/pccap/p0a/p1_limit.json` / `p1h_out.txt`

## 8.34 ★★★ 结算与游玩记录（v3.6 新增，结清 v3.1 遗留）

### A. `levels/settle/rec` —— 多人游玩结算明细（6679 B）

```
请求: f1=level_id  f2=lang  f6='Settle_<level_id>'
响应: f4 = 结算块数组，每块：
  f1=玩家uid  f2=角色id  f3=uid字符串(227B)  f4=评分a  f5=评分b
  f6='20016'(等级码)  f7=职业  f9=unix时间  f13[]=成就码  f16[]=道具
  f17=?  f19=语言  f22[]='80001/2/3'  f24=?  f25=unix时间
```
🔴 **含真实玩家 PII**（uid + 角色 + 评分 + 时间戳 + 成就），做排行/开黑推荐需注意合规。

### B. `levels/game_records` —— 游玩历史（真实时间戳）

```
请求: f1=level_id  f2=1  f3=lang  f5='<uid>/<level_id>'
响应: f4 = 记录数组，每条 f1=play_at(unix)  f2=时长/难度
```
⇒ **纯服务端可查任意关卡的完整游玩史（不限自己）**。

### C. 本轮新增端点（上轮 25 → 本轮 31）

```
levels/settle/rec                                 ★ 结算（多人明细）
levels/publish_trend/unread_count                 ★ 发布动态未读
levels/batch_tiny_info                             ★ 批量关卡摘要
level_rec/index / index_redpoint                   ★ 推荐位
levels/list                                        ★ 批量查询（f1[]={level_id,f2}）
levels/event_schedule_name                         ★ 活动日程
levels/achievement/level_achievement_unlock_info   ★ 成就解锁
level_rec/search_config                            ★ 搜索配置
```

### D. 澄清：`ugc-upload.mihoyo.com` 不是上传

本轮 92 次该 host 请求全是 **GET 关卡素材图片**（`/ugcprodgf/image/cn_gf01/...`），非用户上传。

## 8.35 🔴 v3.6 未测清单（诚实边界）

| # | 未测项 | 为什么没测 | 怎么测 |
|---|---|---|---|
| 1 | **写端点纯服务端实测**（`comment` / `comment/reply` / `comment/like`） | 会**在真实数据上留痕**，用户约束禁止压测真实数据 | 用测试账号，或在用户自己刚发的评论上做 1 次最小验证 |
| 2 | **token 是否强绑 device_id（错值场景）** | 只测了"去掉头"（→ `-1000433`），**没测"错值"** | 活 token + 另一个合法但不同的 device_id |
| 3 | **`levels/detail` 统计块口径** | 未与网页版同关卡比数 | 两边同关卡对照 679/6797/419/212663/6667 |
| 4 | **`comment/floor` 末尾项语义** | 只解出 `f3` 是分页子消息 | 抓子回复数 > 4 的楼层对比 |
| 5 | **`granter/login` 服务端复现** | 9 组全失败（含抓包原样重放），sign 含时效因子 | 需逆向原生代码或 Frida hook |
| 6 | **authkey 客户端生成算法** | 全量扫描响应体**零命中** 1368 字符串 ⇒ 客户端本地生成 | 逆向原生代码。**但已无产品价值**（服务端自签路径已通） |
| 7 | **`query_cur_region` content 解密** | `dispatchSeed` / `key_id` 只是线索 | 需逆向 |
| 8 | ~~米游社 stoken → ltoken 纯服务端复现~~ | ✅ **v3.6+ 已完成**（§8.37）——两条等价路径 | — |
| 9 | **米游社 APP 抓包** | 用户明确「这轮不做但未来必做」 | 未来 |
| 10 | **游戏端全量抓取规模化实测**（1000+ 条跳楼） | 只做了 12 页等价性 | 扩到 100 页以上验证成功率与限流 |

## 8.36 ★★ 抓包环境与操作纪律（v3.6 复盘，可复用）

| 项 | 结论 |
|---|---|
| 抓包工具 | mitmproxy 12.x + 专用 addon `ak_hunt.py`（**不能用旧 `ugc_filter.py`**，它只盯 ugc-api/bbs-api，会漏 dispatch/hk4e-sdk/passport） |
| 扫密文阈值 | 🔴 **必须降到 300**（上轮设 `>=800` 漏掉了 344 档 RSA 签名） |
| 启动方式 | `launch_p0a.py --detach`（需 `CREATE_BREAKAWAY_FROM_JOB`，否则宿主会话结束时被连带杀掉） |
| 监视方式 | `p0a_watch.py --daemon`（主代理**不能阻塞等流量**，会卡死对话轮次） |
| 系统代理 | `proxy_on.ps1` / `proxy_off.ps1`；🔴 **PowerShell 5.1 按 GBK 解码无 BOM 的 .ps1 ⇒ 脚本内禁止任何中文字符** |
| CA 证书 | `certutil -user -addstore -f ROOT`（`Import-Certificate` 会因 UI 提示被拒） |
| requests 坑 | 🔴 `S.trust_env = False`（否则走系统代理，mitm CA 导致官方域名 SSL 全失败） |
| 收工必验四项 | ①进程空 ②`ProxyEnable=0` 且 `ProxyServer` 回原值 ③抓包端口无监听 ④广播 `WM_SETTINGCHANGE` |
| 停进程坑 | 🔴 清理脚本按 `CommandLine -match "mitmdump"` 枚举会**命中自己**⇒自杀（Exit -1）⇒必须排除 `$PID` |
| 分析落盘 | 🔴 `ak_hunt.jsonl` 的 `body` 多数为 `None`（只落 `body_len`）⇒ 深解包**必须回读 `p0a.flows`** |
| mitmproxy API | `HTTPFlow` 无 `.timestamp`（用 `getattr(fl,"timestamp",0)`）；`FlowReader` 不支持 `with`、无 `.close()` |

═══════════════════════════════════════════
## 8.37 ★★★★★★ 米游社 stoken → ltoken / cookie_token 纯服务端复现（v3.6+，2026-09-28 23:35）

> 任务 LTOKEN1 产出 + **主代理独立复算修正**。产物：`.agent_work/pccap/p0a/p3_ltoken.{py,json}`、
> `p3_ltoken_out.txt`、`p3_matrix.json`、`p3_verify_main.json`。

### A. 派生端点（全部实测 rc=0）

| # | 端点 | 方法 | 输入 | 产出 |
|---|---|---|---|---|
| E1 | `passport-api.mihoyo.com/account/auth/api/getLTokenBySToken` | **GET** | Cookie 5 字段 | `ltoken` 40 字符 |
| E2 | `api-takumi.mihoyo.com/auth/api/getCookieAccountInfoBySToken` | GET | `stoken`+`uid` query + Cookie 5 字段 | `cookie_token` 40 字符 |
| E3 | `api-takumi.miyoushe.com/account/auth/api/genAuthKey` | POST | body `{"game_biz":"bbs_cn"}` | **AuthKey A** 344 字符 |

🔴 **E1 的硬约束（与 `binding/genAuthKey` 同一个坑）**：
**Cookie 必须 5 字段齐全**（`stoken`/`mid`/`stuid`/`account_mid_v2`/`account_id`）。
**只发 `stoken` 单字段 → `rc=-100 登录状态失效`**（实测反证）。
🔴 E1 **必须是 GET**，POST → `HTTP 405 Method Not Allowed`。
🔴 `passport-api.mihoyo.com/.../ma-cn-session/getLTokenBySToken` → `404`（该路径不存在）。
✅ E1 在 `passport-api.mihoyo.com` / `api-takumi.mihoyo.com` 两个 host 上均可用；
加不加 `uid`/`stuid` query、加不加 `x-rpc-*` 头、加不加 DS 头，**都成功**。

### B. ★★★ 真正可用的凭证是「两条等价路径」，且 **cookie 名配对是严格的**

用**有鉴别力**的接口验证（`bbs-api.miyoushe.com/post/wapi/userPost`，
匿名返回 `rc=1001 权限不足`，可区分"凭证生效"与"接口公开"）：

| 凭证组合 | rc | 判定 |
|---|---|---|
| 无凭证（阴性对照） | 1001 | ✅ 证明接口有鉴别力 |
| 仅 `ltoken` | 1001 | ❌ **单独无效** |
| **`ltoken` + `ltuid`** | **0** | ✅ **路径 A 成立** |
| `ltoken` + `ltuid` + `ltmid` | 0 | ✅ |
| `ltoken` + `account_id` | 1001 | ❌ **名字配错** |
| `ltoken` + `stuid` | 1001 | ❌ **名字配错** |
| 仅 `cookie_token` | 1001 | ❌ |
| **`cookie_token` + `account_id`** | **0** | ✅ **路径 B 成立** |
| `cookie_token` + `ltuid` | 1001 | ❌ **名字配错** |
| `ltoken` + `cookie_token` + `ltuid` | 0 | ✅ |

⇒ **结论**：
```
路径 A：ltoken(40)       + ltuid(=account_id 数值)  → ✅
路径 B：cookie_token(40) + account_id                → ✅
两条都可纯服务端从 stoken 派生；命名严格，错配一律 1001。
```
🔴 **`ltuid` ≠ `stuid`** —— 两者数值相同（都是 `361655932`）但**服务端按名字取**，
   传 `stuid` 不被识别。这是最容易踩的坑。

### C. 🔴 方法论教训：会话 cookie jar 串味会造出"假阳性"

**LTOKEN1 子代理的原始汇报**称"派生 ltoken 打 `getUserGameRolesByCookie` rc=0、
打 `userPost` rc=0 / 30984 字节"，据此判定"ltoken 生效"。
**主代理独立复算（每次请求新建 Session）后发现**：
- 干净会话下 `ltoken` + `account_id` → **-100 / 1001**，与子代理结论相反；
- 子代理之所以测出 rc=0，是因为它**复用了同一个 Session**，
  前面调 E2 时服务端 `Set-Cookie` 已把 `cookie_token` 写进 jar，
  后续"仅带 ltoken"的请求实际**同时带着 cookie_token** ⇒ 凭证不是它以为的那个。

⇒ 🔴 **硬规则：验证"某凭证是否生效"必须每次新建 Session，禁止复用 cookie jar。**
⇒ 🔴 **硬规则：阳性结论必须配阴性对照**，且阴性对照要用**同样干净的会话**跑。
⇒ 本项目此前用 `reply/list` 验证凭证的做法**全部无效** —— 该接口**匿名也返回 rc=0 + 10 条**
   （5272 B），是公开接口，无鉴别力。

### D. `reply/list` 是公开接口（重要修正）

| 请求 | rc | 字节 | 条数 |
|---|---|---|---|
| 带 QR cookie | 0 | 5273 | 10 |
| **完全不带 cookie** | **0** | **5272** | **10** |
| 伪造 ltoken | 0 | 5272 | 10 |

⇒ 网页版 `reply/list` **不需要任何凭证**。此前若有人据此断言"ltoken 有效"或"cookie 有效"，**结论不成立**。
   需要凭证的接口要用 `userPost` / `getUserGameRolesByCookie` 这类。

### E. 未解 / 待办

| 项 | 状态 |
|---|---|
| `ltoken_v2`（`v2_` 前缀）能否由 stoken 直接换 | ✅ **v3.6++ 已解决** —— `ma-cn-session/app/exchange` + `dst_token_type=2` + `app_id=bll8iq97cem8`（§8.38 A） |
| `getRegionCollectionGameList` / `getUserGameRolesByLToken` 等旧路径 | ⚪ 该 host 已 `404`；但 `getUserGameRolesByCookie` **实测 HTTP=200/rc=0**（子代理"binding/api 全 404"说法有误） |
| 派生凭证能否打通**写**操作（点赞/评论） | 🟡 **未测**（用户约束禁止对真实数据发写请求；无测试账号 ⇒ 暂停） |
| `_v2` 系凭证 | ✅ **v3.6++ 已测** —— `ltoken_v2`+`ltmid_v2` ｜ `cookie_token_v2`+`account_mid_v2`（§8.38 B） |

═══════════════════════════════════════════
## 8.38 ★★★★★★ `_v2` 系凭证可用性 + `ltoken_v2` 换出（v3.6++，2026-09-29 00:30）

> 任务 V2CHAIN（换出链）+ V2CRED（可用性矩阵）产出 + **主代理独立复算（3 个脚本 / 100+ 请求）**。
> 产物：`p4_v2chain.{py,json}`、`p4_verify_main.{py,json}`、`p5_v2cred.{py,json}`、
> `p5_verify_main{,2,3}.{py,json}` 与对应 `_out.txt`。
> **本轮两项遗留（#1 `ltoken_v2` 能否换出 / #2 `_v2` 系可用性）全部结清。**
> 用户约束：**无测试账号 ⇒ 写操作实测（#3）暂停**，本节点到为止。

### A. ★ 遗留 #1：`ltoken_v2` **可由 stoken 纯服务端换出**（推翻 §8.37 E 第 1 行）

端点：`POST https://passport-api.mihoyo.com/account/ma-cn-session/app/exchange`
头：`x-rpc-app_id: bll8iq97cem8` + `x-rpc-client_type: 3`
体：`{"mid":"06vekffpqc_mhy","dst_token_type":N,"src_token":{"token_type":1,"token":"<stoken>"}}`

`dst_token_type` 枚举（主代理独立复算 `p4_verify_main`）：

| dst | rc | token_type | 前缀 | 长度 | 判定 |
|---:|---:|---:|---|---:|---|
| 1 | -3001 | — | — | — | 不支持 |
| **2** | **0** | 2 | `v2_` | 104 | ★ **`ltoken_v2`** |
| 3 | -3001 | — | — | — | 不支持 |
| **4** | **0** | 4 | `v2_` | 104 | ★ game token |
| 5–12 | -3001 | — | — | — | 不支持 |

🔴 `src_token.token_type` 必须为 **1**（即 stoken V2 本身）；`app_id` 必须 **`bll8iq97cem8`**
   （游戏端 `c76ync6mutq8` 不适用）。
🔴 `dst_token_type=2` 得到的就是 **`ltoken_v2`**；`=4` 是 game token（语义未在游戏侧正证）。

**有效性验证**（打 `userPost`，匿名 = 1001）：

| # | 组合 | rc |
|---|---|---|
| ① | 阴性：无凭证 | 1001 |
| ② | 阴性：伪造 `ltoken_v2` | 1001 |
| ③ | ★派生 dst=2 装 `ltoken_v2` 名 | **0** |
| ④ | 派生 dst=2 装 legacy `ltoken` 名 | **0** |
| ⑤ | 只给 token 不给 mid | 1001 |
| ⑥ | 对照：qr_cookies 里旧真值 | 1001（旧值已过期） |

**跨接口验证**（同一派生值）：`userPost` rc=0 ✅ ｜ `getUserGameRolesByCookie` rc=0（读出 `Oscuro`）✅
   ｜两者匿名对照分别 1001 / -100 ❌

> 🔴 子代理 V2CHAIN 曾报「`binding/api/*` 全 404」——**该说法错误**。
>   主代理实测 `getUserGameRolesByCookie` **HTTP=200 / rc=0**。

### B. ★ 遗留 #2：`_v2` 系凭证可用性矩阵（主代理独立复算通过）

**核心发现：V1 用「uid 名」配对，V2 用「mid 名」配对**

| 路径 | token 名 | **必须伴生名** | 值示例 | 实测 |
|---|---|---|---|---|
| V1 ltoken | `ltoken` | `ltuid` | 361655932 | rc=0 ✅ |
| V1 cookie_token | `cookie_token` | `account_id` | 361655932 | rc=0 ✅ |
| V2 ltoken | `ltoken_v2` | **`ltmid_v2`** | 06vekffpqc_mhy | rc=0 ✅ |
| V2 cookie_token | `cookie_token_v2` | **`account_mid_v2`** | 06vekffpqc_mhy | rc=0 ✅ |

⇒ 🔴 **两套体系各两套配对，且 V2 走 mid 而非 uid** —— 这解释了为何
   `ltoken_v2 + account_id_v2`、`cookie_token_v2 + ltuid_v2` 全被拒（名字不在同一套里）。
   参考库只写了「`ltoken_v2` 必须与 `ltmid_v2` 一起」，**我们补上了 `cookie_token_v2` 那半条**。

**样本 A（qr_cookies.txt）全矩阵**（`userPost` / `roles` rc）：

| id | 组合 | userPost | roles |
|---|---|---|---|
| A01 | 无凭证（阴性） | 1001 | -100 |
| A02 | `ltoken_v2` 单独 | 1001 | -100 |
| A03 | `ltoken_v2` + `ltmid_v2` | **0** | **0** |
| A04 | `ltoken_v2` + `account_id_v2` | 1001 | -100 |
| A05 | `cookie_token_v2` 单独 | 1001 | -100 |
| A06 | `cookie_token_v2` + `account_id_v2` | 1001 | -100 |
| A07 | `cookie_token_v2` + `ltmid_v2` | 1001 | -100 |
| A08 | 四件套 | **0** | **0** |
| X1 | `cookie_token_v2` + `account_mid_v2` | **0** | **0** |
| X2 | `ltoken_v2` + `ltuid_v2` | 1001 | -100 |
| X3 | `ltoken_v2` + `ltmid_v2` + `ltuid_v2` | **0** | **0** |
| X4 | `cookie_token_v2` + `account_id_v2` + `account_mid_v2` | **0** | **0** |
| X5 | `ltoken_v2` + `ltmid_v2` + `account_id_v2` | **0** | **0** |
| X6 | `ltoken_v2` + `ltuid_v2` + `ltmid_v2` | **0** | **0** |
| V1a | V1: `ltoken` + `ltuid` | **0** | **0** |
| V1b | V1: `cookie_token` + `account_id` | **0** | **0** |
| V1c | V1 名错配: `ltoken` + `account_mid_v2` | 1001 | -100 |
| V1d | V1 名错配: `cookie_token` + `ltmid_v2` | 1001 | -100 |

**★ 主代理补测（子代理矩阵缺失的致命对照）**：

| id | 组合 | rc | 意义 |
|---|---|---|---|
| N1 | **仅 `ltmid_v2`**（无 `ltoken_v2`） | 1001 | ✅ 被拒 ⇒ `ltoken_v2` **真必需** |
| N2 | **仅 `account_mid_v2`**（无 `cookie_token_v2`） | 1001 | ✅ 被拒 ⇒ `cookie_token_v2` **真必需** |
| N3 | 仅 `account_id_v2` | 1001 | 无 token 一律拒 |
| N4 | 仅 `ltuid_v2` | 1001 | 同上 |
| N5 | 仅 `ltuid`（V1 名） | 1001 | 同上 |
| N6 | 仅 `account_id`（V1 名） | 1001 | 同上 |
| F1 | ★伪造 `ltoken_v2` + 真 `ltmid_v2` | 1001 | token **值**被校验 |
| F2 | ★真 `ltoken_v2` + 伪造 `ltmid_v2` | 1001 | mid **值**被校验 |
| F3 | ★真 `cookie_token_v2` + 伪造 `account_mid_v2` | 1001 | 双向校验 |
| F4 | ★伪造 `cookie_token_v2` + 真 `account_mid_v2` | 1001 | 双向校验 |

⇒ 这 10 项构成"**真凭证生效**"的充要对照：单给伴生名 / 单给 token / 任一伪造，**全部被拒**。

### C. ★★ 值格式与 cookie 名不完全绑定（主代理第二轮补测）

| id | 组合 | rc | 含义 |
|---|---|---|---|
| Y1 | `ltoken=<样本A 的 ltoken_v2 值>` + `ltuid` | **0** | V1 名**接受 V2 格式值** |
| Y2 | `ltoken=<伪造值>` + `ltuid` | 1001 | 但 V1 路径**确实校验值**（非只看非空） |
| Y3 | `ltoken_v2` + `account_mid_v2` | 1001 | 严格**按名**取伴生标识 |
| Y4 | `cookie_token=<样本A 的 cookie_token_v2 值>` + `account_id` | **0** | 反向同理 |

⇒ 模型（推测）：服务端按 **cookie 名**决定走哪条分支、取哪个伴生标识；
   token **值**只需能被该分支校验器解出合法身份。
   ⚠️ 但 §8.37 E 实测「V1 值塞 `ltoken_v2` 名 → 拒」⇒ **方向不对称**：
   `ltoken_v2` 名对格式更严、`ltoken` 名更宽。
   ⇒ **长期自动化应"名与值成套"使用，不要跨用。**

### D. ★ `ds` 头：**不必需**（主代理第三轮复算）

| 组合 | 不带 ds | K2 | LK2 | S4X |
|---|---|---|---|---|
| A03 `ltoken_v2` + `ltmid_v2` | 0 / 0 | 0 | 0 | 0 |
| X1 `cookie_token_v2` + `account_mid_v2` | 0 / 0 | 0 | 0 | 0 |
| A06 `cookie_token_v2` + `account_id_v2`（错配） | 1001 / -100 | 1001 | 1001 | 1001 |

⇒ `ds` 头**既不必需、也无害**，且**救不了配对错误**。

### E. ★★ 附带发现：`userPost` 的 `uid` 参数语义

| 用例 | rc |
|---|---|
| 真凭证 + `uid=自己`（361655932） | 0 |
| 真凭证 + **不给 uid** | 0 |
| 真凭证 + **他人 uid**（10000001） | **1001** |

⇒ `uid` **可选**（不给则服务端按凭证推断自己）；**给了就必须是自己**，填别人一律 1001。
   ⚠️ 未排除"该 uid 不存在"这一可能，标记为**待解**。

### F. V1 vs V2 选型（产品结论）

| 维度 | V1（`ltoken` / `cookie_token`） | V2（`ltoken_v2` / `cookie_token_v2`） |
|---|---|---|
| 可用性 | ✅ rc=0 | ✅ rc=0 |
| **能否纯服务端派生** | ✅ stoken → E1/E2（§8.37 A） | `ltoken_v2` ✅ 可换（本节 A）；`cookie_token_v2` ❌ 无对应 `dst` |
| `ds` 头 | 无关 | 无关 |
| 值来源 | 服务端派生（闭环） | 主要来自浏览器 QR 登录 |

⇒ 🔴 **长期自动化走 V1**（可纯服务端派生，全链闭环）；
   V2 作为"已有网页 cookie 直用"的兼容路径，且 `ltoken_v2` 现已可由 stoken 换出。
   `cookie_token_v2` **无法由 stoken 换出**（dst 枚举里没有）—— 属已知缺口。

### G. 🔴 复算纪律（本项目第 6 次方法论修正）

1. 每个凭证组合**新建 `Session()`**，`S.trust_env = False`（§8.37 C 教训）
2. **手动构造 `Cookie` 头**（不用 `cookies=` 参数）⇒ 实际发出名 100% == 计划名
3. 阳性必须配**同端点阴性对照**，且对照**必须能卡住**（`userPost`→1001 / `roles`→-100）
4. 必须补"**仅伴生名**"对照 —— 否则无法区分"token 生效"还是"mid 单打独斗"
5. 必须补"**双向伪造**"对照 —— 否则无法证明 token 值与 mid 值**都在**被校验

---

## 8.39 ★★★★★★ 全量端点普查 + 评论域解包 + 更新链路（v3.8，2026-09-30）

> 主线：把 **6 个抓包文件（136 MB）** 跑成**全量端点普查**，并彻底解包游戏端评论域。
> 关键方法：**不用正则** —— `*.flows` 是 mitmproxy **tnetstring 二进制**，且 **body 内嵌大量 URL**
> （封面图 / 视频直链 `https://ugc-upload...`）⇒ **正则必然产生假阳性端点**。
> 正解：`FlowReader` **流式**解析，**内存只与"端点数"成正比、与文件大小无关**，
> 分级：L1 只收 `host+method+path`（不读 body）→ L2 按 host 归类 → L3 与既有文档对撞 → L4 只对 API 端点读 body。

### A. 口径修正：45 端点 → 855 端点

| 口径 | 数值 |
|---|---|
| ~~原（只统计单文件）~~ | ~~45 端点 / 502 次~~ |
| **v3.8 全量** | **6 个 flows / 3191 flow / 94 host / 855 端点**，其中 **121 个 API 端点 / 7 个 API host**（⚠️ 旧写「163 个 / 8 host」含 42 条 `upload-bbs` 图片直链，非 API，已修正） |

**各文件**：`gcg.flows` 1062 · `p0a.flows` 955 · `pc_20260928_165742.flows` 453 · `ugc_capture.flows` 576 · `chrome.flows` 109 · `mys.flows` 36。

**host Top**：`ugc-api.mihoyo.com` 603 次 / 62 端点 · `ys-log-upload` 541 · `ugc-upload` 458 / 318（资源域）·
`h5log-api-dualstack` 297 · `cngf01-picture-download` 252 / 232（图片 CDN）· `ugc-api-static` 211 / 2 ·
`cnuspider` 183 · `hk4e-ann-api` 110 / 4 · `api-micreator` 62 / 42 · `upload-bbs.miyoushe` 42 / 42（**资源域·图片直链，不计入 API**）。

> 🔴 **口径澄清（2026-09-30 复核）**：`s13_dict.py` 的 `API_HOSTS` 含 `upload-bbs.miyoushe.com`，
> 导致 `api_dict.json` 出现 **163** 条（= 121 真 API + 42 图片直链）；`s11_coverage.py` 的 `API_HOSTS`
> 不含它，故 `coverage_audit.json` = **121**。**真 API 端点 = 121（7 host）**，凡出现「163 / 8 host」处均为旧口径。

**原始产物**：`.agent_work/ranking/census_all.tsv` / `census_all.json`；脚本 `s10_census_all.py`。

### B. ★★★ 游戏端评论域全端点（补齐产品第一功能入口）

| 端点 | 语义 | 关键字段 |
|---|---|---|
| `POST comment/hots` | **游戏端关卡热评列表**（此前 GIMW 全文 `grep hots` = **0**） | REQ `f1=level_id` `f3={f1:游标,f2:20,f4:sort}`；RESP `f4.f1[]`（≤20） |
| `POST comment/user` | **我在该关卡发过的评论** | REQ `f1=level_id` `f4='OpenCommentPage_<id>'` \| `'Settle_<id>'`（**锚点**） |
| `POST comment/floor` | **某条评论下的楼中楼回复列表** | REQ `f1=level_id` `f3={f1:'0',f2:20,f4:4}`(分页) **`f4=comment_id`** `f6=tag` |
| `POST comment/reply` | 回复评论【写】 | REQ `f1=level_id` `f4=被回复评论id` `f5=父评论id` |
| `POST comment` | 发评论【写】 | REQ `f1=level_id` `f3=正文` `f4=评价极性` `f5=来源id` `f7=tag` `f8=0802` |
| `POST comment/edit` | **改自己评论（正文 + 好评/差评）**【写】 | REQ `f1=level_id` `f3=comment_id` `f4=新正文` **`f5=评价极性`** `f6=来源id` `f8=tag` `f9=0802` |
| `POST comment/like` / `dislike` | 赞 / 踩【写】 | REQ `f1=level_id` `f2=comment_id`（**两者字段完全同构**） |

**★★★ 评论对象字段（`f4.f1[]` 元素）**：

```
f1  = comment_id
f2  = 正文
f3  = ★ floor（楼层号）  🔴 2026-10-02 修正：**原写「点赞数」是错的**
      ⚠️ 分层：顶层评论 = 全关楼层号（值域 2~24626）；楼中楼回复 = **楼内序号**（值域 1~27）
      证据：① JSON 侧 `floor` 精确相等（3 条命中：2/7/10）② 顶层评论内随时间单调递增，
      排序一致率 **1.000**（4 关卡 n=5/80/40/102）③ 所属端点值域分层明显
      ⚠️ 注意：f3 与 f18 曾被搞反 —— **f3 才是楼层号，f18 不是**（见下方 f18）
f7  = ⚠️ 疑似 reply_num（回复数），待最终证实
f8  = ⚠️ 疑似 like_num（点赞数），待最终证实
      （hots 内 11,5,3,2,1 递减 ↔ 对应楼层 2,7,10,27,32 递增 ⇒ 老评论赞多，符合热度降序）
f4  = { f1=uid, f2=昵称, f3={头像} }
f5  = ★★ 评价极性：1 = 好评（推荐）/ 2 = 差评（不推荐）
      ⚠️ 例外：comment/floor 的楼中楼回复**恒为 2**（回复不参与极性计数，是占位值）
      ⇒ 用 f5 判好评/差评**只能用于顶层评论**
f8  = 分层标记（1/2/4/7…，语义未定）
f9  = 创建时间字符串 'YYYY-MM-DD HH:MM:SS'   ← 直接可读，不用换算
f11 = ★★ 1 ⇒ 评论者即该关卡作者（作者标识）
f13 = 1
f18 = ❌ 语义未定（🔴 2026-09-30 修正：**原写"楼层号"，已证伪** —— 与楼层顺序无关，
      排序一致率仅 0.000–0.500；值域 75–541805、197 个唯一值；与点赞/回复数/正文长度均无相关性。
      证据：.agent_work/strategy/VERIFY-独立验收记录.md §D2 复算 3）
f19 = 被回复者 { uid, 昵称 }（空 = 未被回复）
```

**`f11=1` 零反例验证**：全量 **466 条**评论对象中，`f11=1` 去重后共 **9 个 (关卡, 评论者) 组合**，
**全部是该关卡作者** —— `24356922817 ← 261958214`（用户自己）、`45694132064 ← 124330981 高山流水`（全篇作者答疑）、
`7027512957 ← 112417538`（正文自述"大家好这是作者披荆斩棘的张总~"）。

**`f5` 评价极性三重印证**：

| 印证 | 内容 |
|---|---|
| ① 编辑操作 | `comment/edit` 把某评论 `f5: 2 → 1` 同时改正文（用户自述"修改评论内容 + 修改是否好评"） |
| ② 用户自己的评论 | 「剧情太棒了，无可挑剔」=1 ·「这里是作者…」=1 ·「你们大佬就玩吧…」=2 |
| ③ 关卡维度交叉 | `28498621183` 好评 `f5=1` 占比 **100%**（160/160，已知**好评率 99.6%**）· `7027512957 猛弓` **55%**（66/120，评论区大量吐槽）· `45694132064` 85%（34/40）· `24356922817 琵琶曲` 100%（11/11） |

**字段对齐规律（重要）**：`comment/edit` 相对 `comment`(创建) 在 `f3` 插入 `comment_id`，**其后字段整体 +1**：
`正文 f3→f4`、`评价极性 f4→f5`、`来源id f5→f6`、`tag f7→f8`、`0802 f8→f9`。
**⇒ 同一语义在两套请求里字段号不同时，先找"插入了哪个字段"再整体对齐，别当两个字段。**

### C. ★★ 创作者「更新关卡」三阶段模型（用户确认定稿）

| 阶段 | 动作 | 抓包 | 优先级 |
|---|---|---|---|
| ① **上传** | 编辑器草稿打包上传 → 服务端编译 → 拉回试玩 | ✅ **已抓到** | 已定稿 |
| ② **审核** | 平台侧审核 | ❌ 未抓到 | 🔽 **后置**（用户明确） |
| ③ **正式提交更新** | 审核通过后发布新版本 | ❌ 未抓到 | 🔽 **后置**（用户明确） |

**① 的实证（2026-09-29 18:41:15，`gcg.flows`）**：

```
PUT  https://cngf01-ugc-upload.yuanshen.com/beyond_trial_upload
       ?expire=1790678775            → 2026-09-29 18:46:15（≈ +5 分钟签名有效期）
       &ext=CMbU9Hw%3D               → base64 解出 protobuf { f1: 261958214 } = 用户 uid
       &name=1c905574..._t261958214_59
       &sign=...&uid=261958214
       Content-Type: application/octet-stream
       User-Agent: UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)
       Content-Length: 7,936,278       ← 7.9 MB
GET  https://cngf01-ugc-download.yuanshen.com/beyond_trial_download  → 3,144,765 B
       body magic `4C 5A 34 46` = "LZ4F"（LZ4 帧压缩的编译产物）
```

**上传体 = 关卡工程（不是二进制资源包）**，protobuf 明文可读：节点名 `badapple_end`；
骨骼挂点 `GI_MoveHead / GI_FootR / GI_HandL / GI_Chest / GI_AvatarRoot / GI_FocusAnchor / GI_WeaponR / GI_RootNode`；
**Lua 源码**（`function`×78、`end`×221、`xpcall`、`refreshCanvasLayout`、`startPlayback`、`UI.root`、`logInfo("OnDestroy 保持黑底")`）。

**时间线**：18:28:15 进自己的关卡「琵琶曲」→ 18:29:28 结算 → 18:29:31 回大厅 → 18:35:02 协议 SDK →
**18:41:15 上传 7.9 MB 工程** → 18:41:17 下载 3.1 MB → 18:42:03 遥测 `[BeyondMPAction]…0 59`（**`_59` 对应文件名尾号**）再进关 → 18:42:50 结算动画（抓包结束 18:42:51）。

```
判定纪律：
① 看到 beyond_trial_upload ⇒ 只能断言"用户在改这个关卡"，不能断言"已上线新版本"。
② ②③ 走游戏自研 TCP（KCP）主协议，HTTP 抓不到是常态，**不代表"用户没做"**。
③ 不要在 HTTP flows 里反复找"发布提交"端点 —— 已列为后置课题。
```

### D. ★★ 两条被推翻的既有结论（v3.8 修正）

| 原结论 | 修正后 | 判据 |
|---|---|---|
| `levels/publish_trend/list` = **"全站**更新/首发动态流"，与用户无关 | **= 「我订阅的作者的动态流」**，**无"全站"语义** | 集合包含 `A ⊆ B`（A=流内作者 uid 6 个，B=`subscribe_level/batch` 入参 uid 13 个），`A − B = ∅` **零例外**；分 tab 复核 `All` 6 ⊆ B、`FirstPublish` 3 ⊆ B；`creator/home_info` 查过的 `124330981`、`108689284` **同时在 A 和 B 里** |
| 用户"未发布过关卡"（据 `f5='Mine'` 返回 17 B 空） | ❌ **用户是创作者，发布过 2 个关卡**：`24356922817 琵琶曲`、`28651890113「心之声」` | 四重证据：GUID↔UID 算式差 0 · 创作者中心 `get_stage_list` **`total=2`** · `levels/collection/list` 含这 2 个关卡 · 遥测 `[BeyondMPAction]…2 24356922817` |

**⇒ 两条方法论铁律**：
1. **「不认识 ≠ 无关」** —— 判"这个流是不是该用户的"只能用**可复算的集合包含关系**，禁止凭昵称陌生感下结论。
2. **「端点返回空 ≠ 用户没做」** —— 下否定结论前先确认**该端点的语义真的覆盖那个行为**。

**另：`users/subscribe_level/batch` 是"按 uid 查订阅状态"的查询器**（入参 packed uids，单发 1 个 / 批量 ≤9），
**不是列表源**；**服务端不存在"我订阅的奇匠列表"端点**，订阅名单只能客户端本地去重得出。

**「订阅」与「好友」是两套独立关系**：
```
users/subscribe_level/batch     B  = 13 uid                    ← 订阅
levels/friend_rate              FR = 18 uid   FR ∩ B = ∅       ← 好友（与订阅完全不相交）
levels/trend/user_friend_trend  UF = 19 uid   UF ∩ B = {自己}   ← 好友 + 自己
UF ∩ FR = 15  ⇒ 两个 friend_* 端点指向同一批人
```

### E. ★★ 真伪鉴别：53 个 404 探测噪声（**不得写进能力清单**）

30 个"盲区"中 **29 个是 404**：
`/kolugc_hch/common/v1/*`（26 个）+ `/ugc_login/v1/client/{login,user_info,profile,refresh_authkey,keepalive,authkey/refresh,renew_authkey}` + `/account/ma-cn-passport/web/authkey_ver`。
响应统一 `404 page not found\n`（**19 B**，`text/plain`），**来源是 `probe_micreator.py`（APK/JS 逆向的端点枚举脚本）的探测残留**。

**真实例外**：`GET /kolugc_hch/common/v1/creator/homepage` → **200 / retcode=0 / 4640 B**（POST 同路径 → **405**）；
`GET /ugc_login/v1/client/ugc_token` → 200（未登录 `retcode: -1000431`）。

**★ `api-micreator`（创作者中心）36 个候选端点全部是探测残留** ——
`creator/level`、`stage/list`、`works/list`、`creator/works`、`creator/data_center`、`stage/statistics`、
`creator/overview`、`income/list`、`revenue/list` 等响应**全是 19 B 的 `404 page not found`**。
**真实存在仅 4 个**：`creator/homepage`(GET 4640 B)、`message/unread_count`(57 B)、
`srm/list_message_preview`(57 B)、`creator_level/check_and_update_creator_task`(57 B)。

```
判据：看到"盲区端点"必须先看响应体。19 B 的 `404 page not found` 一律是探测噪声，不是接口能力。
```

### F. ★ 用户 uid 实证 + GUID↔UID 魔数验证

- 请求头 **`X-Rpc-Ugc_login_uid: 261958214`** / `X-Rpc-Ugc_login_region: cn_gf01`
- `creator/homepage` 响应：`{"uid":"261958214","role_nickname":"Oscuro","aid":"361655932","region":"cn_gf01","creator_account_join_state":"CAJS_UID_JOINED"}`
- **GUID↔UID 魔数（§9.2 第 10 项结清）**：`K = 0x9C2BFB7B = 2620128123`；
  `seq = guid >> 32`；`uid = ((guid & 0xFFFFFFFF) - K) & 0xFFFFFFFF`。
  四组硬样本**差全为 0**（琵琶曲 `seq=5`、心之声 `seq=6`，两者 `low32` 均为 `2882086337`）。

### G. ★★ 数据版本陷阱：抓包里的"可编辑内容"是快照，不是现状

**实例（用户当场指正）**：某评论在抓包中读到正文「你们大佬就玩吧，迟早没萌新给你们虐了」，
但用户指出该评论**早已被改成好评「好玩好玩」**。

`comment_id = 2021599861928906752` 的全部观测点：

| 时刻 | 端点 | 内容 | 判定 |
|---|---|---|---|
| 09-28 17:02:11 / 17:03:16 / 17:03:20 | `comment/user` RESP | 旧正文 · `f5=2` | 编辑前 |
| **09-28 17:03:31** | **`comment/edit` REQ** | `f4='好玩好玩'` · `f5=1` | **修改动作本身** |
| 之后 | — | **无任何读取该评论的请求**（pc0928 抓到 17:07:31 结束） | **无修改后快照** |

**`好玩好玩` 在全部 6 个 flows 里只出现 1 次** = 编辑请求体，**从未出现在任何响应中**。

```
硬规则：
① 引用"可编辑内容"（评论正文 / 昵称 / 关卡名 / 简介）必须同时给出**观测时刻**，注明是"该时刻快照"。
② 找"最新状态"要把**所有观测点按时间排开取最后一个**，不能随便取一个。
③ 写操作（comment/edit 等）证明"改过"，但**不告诉你"改完什么样"** —— 别把写请求字段当线上现状。
④ 原始字节搜索（`varint(id) in resp` / `'新正文'.encode() in resp`）比结构化解析更可靠。
```

### H. 对 GIMW 报告口径：真实完全未覆盖 = 23 个端点 / 128 次（25.5%）

> ⚠️ 口径分清：**对 GIMW 报告 = 23 个真缺口**；**对全部 `.agent_work` 文档 ≈ 0**（情报大多在，只是没进产品报告）。
> 完整 23 条清单见 `GIMW-产品设计报告.md` §2.8.2 与 `.agent_work/ranking/AUDIT1.md` §1.1。
> 另有 3 个 `levels/achievement/*` 属"空洞覆盖"（只有一行通配，无字段无产品含义）。

### I. 本节脚本与产物

| 脚本 | 用途 |
|---|---|
| `.agent_work/ranking/s10_census_all.py` | L1/L2 全量端点普查（流式、零 body）→ `census_all.json` / `.tsv` |
| `s11_coverage.py` | L3 覆盖度比对（与 42 份文档对撞）→ `coverage_audit.json` |
| `s12_extract_new.py` | 提取盲区端点原始 req/resp → `blindspot_extract.json` |
| `s13_dict.py` | L4 自动提取 REQ/RESP 顶层字段签名 → `api_dict.json` |
| `s15_subscribe.py` / `s16_verify_sub.py` | `publish_trend` tab 全量 + `A ⊆ B` 严格验证 |
| `s17_social_owner.py` | 社交端点归属复查（friend_rate / user_friend_trend / batch_tiny_info / collection_list） |
| `s18_comment_deep.py` | comment 域全量解码 + 各 flows 时间窗 + 写类端点搜索 |
| `s19_author_flag.py` | `f11` 作者标识全量验证 + 关卡元数据时间戳 |
| `s20_edit_verify.py` | 评论编辑再验证（全部观测点 + 新旧正文原始字节搜索） |
| `AUDIT1.md` | 子代理端点覆盖审计（298 行；⚠️ 其"全站流"结论已被 §D 推翻） |

---

## 8.40 ★★★★★★ 每日轮询已落地 + `ugc_token` 设备绑定 + 留存窗口 W 钉死（v3.10，2026-10-02 02:00 首次运行）

> 主线：把 §8.30 的自签链路做成**可无人值守的每日采集器**，并当场拿到两个此前拿不到的结论。
> 代码：`polling/ugcauth.py`（鉴权）/ `polling/poll_daily.py`（采集）/ `polling/analyze.py`（离线分析，0 请求）
> 库：`.agent_work/polling/ugc_poll.db`（SQLite，append-only）｜ 原始 hex：`.agent_work/polling/raw/gr_<日期>.jsonl`
> 日志：`polling/LOG.md`

### A. 🔴 决定性修正：`ugc_token` 与 `device_id` **强绑定**

§8.30 只说「authkey 与 device_id 解耦」，**没说换出来的 token 绑设备**。实测矩阵（8 组）：

| 换取 token 时 | 网关请求时 | 结果 |
|---|---|---|
| 带 `X-Rpc-device_id: D` | 同 `D` | ✅ **success** |
| 不带 device | 同 `D` | ❌ `-1000433` 登录失效 |
| 带 `D` | 随机 device | ❌ `-1000433` 登录失效 |
| 带 `D` | 同 `D` + app_id/client_type/app_version/game_biz | ✅ success（那 4 个头无所谓） |

⇒ **`X-Rpc-device_id` 必须在「换 token」与「调网关」两处一致**。
这与 §8.31 的「`-1000433` 极具误导性」叠加后极易误判：
**表现是完全相同的 `-1000433`，但根因不是 token 过期、也不是缺头，而是 device 不一致。**
排错顺序应为：① device 是否两处一致 → ② 4 个必需头是否齐全 → ③ 才考虑 token 过期。

### B. 🟢 stoken 寿命：文档写的「TTL 48h」不成立

2026-09-27 落盘的 `stoken_cookies.txt`（5 字段齐全：stoken/mid/stuid/account_mid_v2/account_id）
在 **2026-10-02（第 5 天）仍然 rc=0 自签成功**。⇒ 实际寿命 ≥ 5 天，远超此前登记。
⚠️ 仍未验证真实上限 —— 若某天报 genAuthKey 失败，就是 stoken 到期，需米游社扫码重登一次。

### C. ★★★★★★ 留存窗口 W：从 5.08 天宽 → **4.3 小时宽**

```
W ∈ [30.9181, 31.0987) 天        宽度 0.1806 天 = 4.3 小时
    （REPORT2 §A5 时的口径是 [30.918, 35.995)，宽 5.077 天）
```

**上界是怎么砍下来的**（本次新观测，且**对条数上限免疫**）：

| 关卡 | play_at | 末次可见 age | 首次缺失 age | 那关当时行数 |
|---|---|---|---|---|
| 37264523788 尼可的后花园（观景） | 2026-08-31 23:38:29 | 28.9541 d | **31.0987 d** | **1** |
| 32972684267 夏日度假木屋 观景图 | 2026-08-31 23:34:26 | 28.9569 d | 31.1016 d | **8** |

尼可那关**只有 1 条**记录 —— 任何"每关最多 N 条"的上限都不可能把唯一一条挤掉，
它的消失**只能**由时间窗解释 ⇒ 上界 35.995 → **31.0987**。

**下界是怎么恢复有效的**：REPORT2 §A5 的 30.9181 下界此前被「每关最多 12 条」假设（H2）污染。
本次 `28498621183 心跳通讯录` 实测返回 **13 条**（> 12）⇒ **H2 被直接证伪** ⇒ 下界 30.9181 恢复有效。

⇒ **W 与「整 31 天」完全吻合**（30.918 < 31 < 31.099）。
⇒ REPORT2 §6 遗留清单第 1、2 条（H2 未排除 / W 确切值未知）**已结清**。

### D. 🔴 `levels/play_time` 的两个非标准编码细节（写错会静默返回 0 行）

1. 请求体 `f1` 是 **packed varint**（wire type 2：`st(1, b"".join(vi(i)))`），
   **不是**重复字段（wire type 0）。写错时服务端仍回 `msg=success`，但 **0 行** —— 最阴的一种失败。
2. 响应的关卡行在 **f4**，不是 `trend_page` 的 f6。

修正后本次：81 行返回，**70 关有最后游玩时刻**，Σ 累计时长 = **1,691,292 s = 469.80 h**
（09-29 为 1,690,414 s = 469.6 h，两日新增 878 s）。

### E. 首次运行结果

| 项 | 值 |
|---|---|
| 自签耗时 | 0.45 s（genAuthKey rc=0 / ugc_token rc=0，uid=261958214 / Oscuro / TTL 43200 s） |
| 请求量 | 1 + 81 = 82 次，30.0 s |
| 有流水关卡 / 条数 | 7 关 / 34 条 |
| 🆕 新增（09-29 之后的游玩） | 5 条：10-01 16:27（元素战争：猛弓）、10-01 00:12（心跳通讯录）、09-29 23:33（心之声）、10-01 00:14 / 00:17（夏日木屋） |
| 💀 消失 | 2 条（均上限免疫，见 §C） |
| Σ 游玩时长 | 469.80 h |

### F. 本次纠正/新增的文档事实

| 位置 | 改动 |
|---|---|
| §8.30 | 补充「token 绑 device」（原只说 authkey 不绑 device） |
| §8.31 | 补充 `-1000433` 的**第三个**根因：device 两处不一致 |
| §8.35 遗留清单 | W 与 12 条上限两项**已结清** |
| REPORT2 §6 #1/#2 | 同上 |
