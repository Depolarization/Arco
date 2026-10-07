# PC-CAP3 · PC 客户端全量端点普查

**数据源**：`.agent_work/pccap/pc_20260928_165742.flows` 14,324,383 B / **453 条 flow（全部 HTTPFlow，无 TCP/WebSocket/DNS）**
**时间窗**：`17:00:33 → 17:07:31`（比任务书写的 17:00–17:05 多约 2 分钟尾部）
**普查工具**：`census_scan2.py`（FlowReader.stream()，mitmproxy 12.2.3）→ `census_raw2.json`；`census_build.py` → `census_endpoints_all.tsv` / `census_hosts.tsv` / `census_tables.json`；`census_hots2.py` → `census_hots_order.json`
**对比基线**：① 任务书给的 `ugc_gateway/v1` 已知路径表（下称 **brief 基线**）② PC-CAP2 实测表 `endpoints_table.md`（50 行 host+path，下称 **CAP2 表**）③ `.agent_work/PC_CLIENT_API.md` 已文档化 host（20 个，下称 **DOC host**）

---

## 1. 全量 host 清单（21 个，按出现次数）

| 次数 | host | DOC 未见 | 用途 |
|---:|---|---|---|
| 103 | `ugc-upload.mihoyo.com` | – | UGC 用户上传图/视频对象存储（103 个不同对象） |
| 88 | `ugc-api.mihoyo.com` | – | **UGC 网关**（protobuf-over-HTTP，鉴权 `X-Rpc-Ugc_hk4e_token`） |
| 81 | `cngf01-picture-download.yuanshen.com` | – | ~~关卡缩略图 CDN~~ → 🔴 **更正（2026-10-07）：这是「图片 CDN」，同时服务关卡封面与**千星奇域用户头像**。见 `.document/evidence/kv_capture/A_avatar_*.txt`：饭团Fine（uid 108689284）头像块 `f5 = 3e20fbf16ce3003684471aff93f49ea33b39acc973e57a0bad2dffe1c16a7d2e_i_25_thn`，与本表 `endpoints_table.md` 中出现过的请求路径**逐字符相同** ⇒ 该 URL 是头像，不是缩略图。**不要按域名推断用途。** |
| 51 | `ys-log-upload.mihoyo.com` | – | 日志/崩溃上报 |
| 38 | `h5log-api-dualstack.mihoyo.com` | – | H5 埋点批量上报 |
| 27 | `ugc-api-static.mihoyo.com` | – | UGC 免鉴权静态镜像 |
| 10 | `sdk-log-upload.mihoyo.com` | – | SDK 日志上报 |
| 9 | `cnuspider.yuanshen.com` | – | 反作弊/埋点 `POST /log` |
| 8 | `hk4e-ann-api.mihoyo.com` | – | 公告/Alert（含 `hk4eugc_cn` 子站） |
| 8 | `sdk-static.mihoyo.com` | **★NEW** | SDK 与盾(shield)配置下发 |
| 6 | `webstatic.mihoyo.com` | – | i18n 文案版本清单 |
| 5 | `hk4e-sdk-s.mihoyo.com` | – | 协议版本比对 / 红点 |
| 4 | `public-data-api.mihoyo.com` | **★NEW** | 设备指纹 `getFp` / `getExtList` |
| 4 | `passport-api.mihoyo.com` | **★NEW** | 账号会话 `verify` / `exchange` |
| 3 | `hk4e-sdk.mihoyo.com` | – | combo granter 登录 / shopwindow |
| 2 | `data-abtest-api.mihoyo.com` | **★NEW** | AB 实验列表 |
| 2 | `cngfdispatch.yuanshen.com` | – | **私有加密协议** `query_cur_region` |
| 1 | `api-takumi.mihoyo.com` | – | 根路径探测（本次 404） |
| 1 | `dispatchcnglobal.yuanshen.com` | **★NEW** | `query_region_list`（明文 query） |
| 1 | `log-upload-v6.mihoyo.com` | **★NEW** | `loginsdk/dataUpload` |
| 1 | `dispatch-hk4e-cn-cn-gf01.mihoyo.com` | – | `getGateAddress` |

**本次首次出现的 host：6 个** —— `sdk-static` / `public-data-api` / `passport-api` / `data-abtest-api` / `dispatchcnglobal` / `log-upload-v6`。
**全部集中在 17:07:01–17:07:31 这一段**（即 mitmdump 停止前的最后一次登录/选区握手），非游戏内业务行为；对 UGC 数据能力无增量。

> 注：`17:07:2x` 之后出现的 `login/v2/login`、`session/app/verify`、`session/app/exchange`、`device-fp/api/getFp`、`getGateAddress`、`ugc_login/v1/client/ugc_token` 构成一条**完整的客户端冷启动鉴权链**（PC-CAP2 只抓到其中 `ugc_token` 一段）。凭据值全部打码，仅留头名与长度（见 §7）。

---

## 2. 全量 `method + host + path`（去 query）清单

折叠规则：3 个 CDN host 的逐对象路径合并为 1 行模式（190 次静态下载）。
**完整 57 行见 `census_endpoints_all.tsv`**；下面给「业务 + SDK」全量（47 行），log/static 单独在 §4。

| 次数 | 方法 | host | path | class | brief基线 | CAP2表 | 首次 | 末次 |
|---:|---|---|---|---|---|---|---|---|
| 26 | GET | ugc-api-static | `ugc_gateway/v1/static/levels/tiny_info` | api_ugc | Y | Y | 17:04:00 | 17:04:05 |
| 16 | POST | ugc-api | `ugc_gateway/v1/levels/trend/user_friend_trend` | api_ugc | Y | Y | 17:03:45 | 17:06:46 |
| 10 | POST | ugc-api | `ugc_gateway/v1/level_rec/search` | api_ugc | Y | Y | 17:02:01 | 17:06:35 |
| 6 | POST | ugc-api | `ugc_gateway/v1/levels/detail` | api_ugc | Y | Y | 17:02:07 | 17:06:41 |
| 6 | POST | ugc-api | `ugc_gateway/v1/levels/game_records` | api_ugc | Y | Y | 17:02:07 | 17:06:42 |
| 6 | POST | ugc-api | `ugc_gateway/v1/levels/friend_rate` | api_ugc | Y | Y | 17:02:07 | 17:06:42 |
| 6 | POST | ugc-api | `ugc_gateway/v1/comment/hots` | api_ugc | Y | Y | 17:02:09 | 17:02:52 |
| **5** | POST | ugc-api | **`ugc_gateway/v1/comment/floor`** | api_ugc | **N** | **N** | 17:02:10 | 17:02:10 |
| 5 | POST | ugc-api | `ugc_gateway/v1/comment/like` | api_ugc | Y | Y | 17:02:19 | 17:03:11 |
| **5** | POST | ugc-api | **`ugc_gateway/v1/users/subscribe_level/batch`** | api_ugc | **N** | Y | 17:04:03 | 17:06:42 |
| 3 | POST | ugc-api | `ugc_gateway/v1/comment/user` | api_ugc | Y | Y | 17:02:11 | 17:03:20 |
| 3 | GET | hk4e-ann-api | `common/hk4e_cn/announcement/api/getAlertPic` | sdk_auth | N | Y | 17:03:58 | 17:07:30 |
| 3 | GET | hk4e-ann-api | `common/hk4e_cn/announcement/api/getAlertAnn` | sdk_auth | N | Y | 17:03:58 | 17:07:30 |
| 3 | POST | hk4e-sdk-s | `hk4e_cn/combo/granter/api/compareProtocolVersion` | sdk_auth | N | N | 17:07:01 | 17:07:19 |
| 2 | POST | ugc-api | `ugc_gateway/v1/level_rec/index` | api_ugc | Y | Y | 17:02:00 | 17:05:51 |
| 2 | POST | ugc-api | `ugc_gateway/v1/levels/collection/tiny_info` | api_ugc | Y | Y | 17:02:00 | 17:05:51 |
| 2 | POST | ugc-api | `ugc_gateway/v1/levels/publish_trend/unread_count` | api_ugc | Y | Y | 17:02:01 | 17:05:52 |
| 2 | POST | hk4e-sdk-s | `hk4e_cn/combo/red_dot/list` | sdk_auth | N | Y | 17:03:58 | 17:07:30 |
| 2 | POST | ugc-api | `ugc_gateway/v1/level_rec/lib_level_list` | api_ugc | Y | Y | 17:03:58 | 17:07:30 |
| 2 | GET | hk4e-ann-api | `common/hk4eugc_cn/announcement/api/getAlertAnn` | sdk_auth | N | Y | 17:03:58 | 17:07:30 |
| **2** | POST | ugc-api | **`ugc_gateway/v1/level_rec/hot_list`** | api_ugc | **N** | **N** | 17:06:13 | 17:06:13 |
| 2 | GET | sdk-static | `hk4e_cn/combo/granter/api/getConfig` | sdk_cfg | N | N | 17:07:02 | 17:07:19 |
| 2 | GET | sdk-static | `combo/box/api/config/sdk/combo` | sdk_cfg | N | N | 17:07:02 | 17:07:19 |
| 2 | GET | sdk-static | `combo/box/api/config/sw/precache` | sdk_cfg | N | N | 17:07:02 | 17:07:19 |
| 2 | GET | sdk-static | `hk4e_cn/mdk/shield/api/loadConfig` | sdk_cfg | N | N | 17:07:02 | 17:07:19 |
| 2 | GET | public-data-api | `device-fp/api/getExtList` | sdk_auth | N | N | 17:07:02 | 17:07:19 |
| 2 | POST | passport-api | `account/ma-cn-session/app/verify` | sdk_auth | N | N | 17:07:02 | 17:07:21 |
| 2 | POST | public-data-api | `device-fp/api/getFp` | sdk_auth | N | N | 17:07:02 | 17:07:19 |
| 2 | POST | data-abtest-api | `data_abtest_api/config/experiment/list` | sdk_auth | N | N | 17:07:03 | 17:07:21 |
| 2 | POST | hk4e-sdk | `hk4e_cn/combo/granter/login/v2/login` | sdk_auth | N | N | 17:07:03 | 17:07:21 |
| 2 | GET | cngfdispatch | `query_cur_region` | sdk_auth | N | N | 17:07:03 | 17:07:22 |
| 2 | POST | passport-api | `account/ma-cn-session/app/exchange` | sdk_auth | N | N | 17:07:03 | 17:07:22 |
| 1 | GET | api-takumi | `/` (404) | sdk_auth | N | N | 17:00:33 | 17:00:33 |
| **1** | POST | ugc-api | **`ugc_gateway/v1/comment/dislike`** | api_ugc | **N** | **N** | 17:02:25 | 17:02:25 |
| 1 | POST | ugc-api | `ugc_gateway/v1/comment/edit` | api_ugc | Y | N | 17:03:31 | 17:03:31 |
| 1 | POST | ugc-api | `ugc_gateway/v1/levels/achievement/level_achievement_unlock_info` | api_ugc | Y | Y | 17:03:48 | 17:03:48 |
| **1** | POST | ugc-api | **`ugc_gateway/v1/levels/achievement/user_level_max_achievement_count`** | api_ugc | **N** | **N** | 17:03:48 | 17:03:48 |
| 1 | GET | ugc-api-static | `ugc_gateway/v1/static/levels/res` | api_ugc | Y | Y | 17:04:04 | 17:04:04 |
| 1 | POST | ugc-api | `ugc_gateway/v1/levels/batch_tiny_info` | api_ugc | Y | Y | 17:04:07 | 17:04:07 |
| 1 | POST | ugc-api | `ugc_gateway/v1/levels/collection/collect` | api_ugc | Y | N | 17:04:21 | 17:04:21 |
| 1 | POST | ugc-api | `ugc_gateway/v1/levels/collection/uncollect` | api_ugc | Y | N | 17:04:36 | 17:04:36 |
| **1** | POST | ugc-api | **`ugc_gateway/v1/levels/get_lang_data`** | api_ugc | **N** | **N** | 17:06:02 | 17:06:02 |
| 1 | GET | dispatchcnglobal | `query_region_list` | sdk_auth | N | N | 17:07:02 | 17:07:02 |
| 1 | GET | dispatch-hk4e-cn-cn-gf01 | `dispatch/dispatch/getGateAddress` | sdk_auth | N | Y | 17:07:28 | 17:07:28 |
| 1 | GET | ugc-api | `ugc_login/v1/client/ugc_token` | api_ugc | N | Y | 17:07:30 | 17:07:30 |
| 1 | POST | ugc-api | `ugc_gateway/v1/level_rec/index_redpoint` | api_ugc | Y | Y | 17:07:31 | 17:07:31 |
| 1 | POST | hk4e-sdk | `hk4e_cn/mdk/shopwindow/shopwindow/getCurrencyAndCountryByIp` | sdk_auth | N | Y | 17:07:31 | 17:07:31 |

**基线内但本次 0 次**：`levels/list`、`levels/play_time`、`levels/friend`、`levels/collection/list`、`levels/settle/rec`、`levels/info/detail`、`level_rec/lib`、`level_rec/sea`、`level_rec/ind`、`level_rec/mget_annual26_heat`、`level_rec/search_config`、`levels/achievement/level_multi_info`、`levels/collection/user_latest_play_trend_info`、`levels/trend/…`（有）、**`comment/delete`（本次未发生删除）**。

---

## 3. ★★ 新端点表（不在 brief 基线；已剔除日志与静态资源）

评级口径：★ 越多 = 对「关卡评论/热度数据可得性」的业务价值越高。

| # | 方法 | 完整 URL | 次数 | 首次时刻 | 业务 API？ | 推测用途 | 价值评级 |
|---|---|---|---:|---|---|---|---|
| 1 | POST | `https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/floor` | 5 | 17:02:10 | **是** | **楼中楼 / 子回复分页**。按父 `comment_id` 拉子回复；请求带 `cursor{offset,size,sort=4}` | **★★★★★** 评论树唯一的结构性缺口被补齐；此前只能拿到父评论+回复计数，拿不到子回复正文 |
| 2 | POST | `https://ugc-api.mihoyo.com/ugc_gateway/v1/comment/dislike` | 1 | 17:02:25 | **是（写）** | **评论点踩**。与 `comment/like` 字段完全同构（`f1=level_id, f2=comment_id, f3=1, f5=nonce`） | **★★★★** 负向情绪信号入口；也让 like/dislike 可成对建模 |
| 3 | POST | `https://ugc-api.mihoyo.com/ugc_gateway/v1/level_rec/hot_list` | 2 | 17:06:13 | **是** | **热门关卡推荐榜单**。请求 `f1=1(榜单类型) f2=zh-cn f3=<53位hex> f4=4(页码?) f5=1 f7="Long"(场景名)`；**`f3` 实测与请求头 `X-Rpc-device_id(53)` 完全同值**（`c9ed4c0e54bb0fd3bed560306cb037a99c335ca41778360265460`）⇒ 是设备 id，不是不透明游标，重放可直接复用；响应 29,894 B 关卡对象数组（关卡 id/名称/封面 hash + `ugc-upload` 封面 URL） | **★★★★** 免搜索的全服热度榜入口，可用作关卡发现/榜单采集 |
| 4 | POST | `https://ugc-api.mihoyo.com/ugc_gateway/v1/levels/get_lang_data` | 1 | 17:06:02 | **是** | **关卡多语言文案包**。请求 `f1=24384250074(关卡/内容 id) f2=7(语言或版本号) f4="24384250074_7"`；响应 225 B | **★★★** 关卡文本离线解析入口（简介/说明/多语言） |
| 5 | POST | `https://ugc-api.mihoyo.com/ugc_gateway/v1/levels/achievement/user_level_max_achievement_count` | 1 | 17:03:48 | **是** | **用户在该关卡的最高成就数**。请求 `f1=7027512957(level_id) f2="zh-cn" f4="7027512957"` | **★★★** 成就维度的新指标（此前只有 `level_multi_info` / `level_achievement_unlock_info`） |
| 6 | POST | `https://ugc-api.mihoyo.com/ugc_gateway/v1/users/subscribe_level/batch` | 5 | 17:04:03 | 是（**读写性质待定**） | **`users/` 命名空间的批量接口**。请求体 = `0a <len> <packed varint>`，varint 值 `112417538 / 289285471 / 261958214` —— **9 位 UID 量级，不是 7027512957 那种 level_id**；`261958214` 恰等于本次 `X-Rpc-Ugc_login_uid(9=261958214)` ⇒ 键是 **UID**。响应仅回显同一 UID（18–19 B） | **★★☆** 若为读=「按 UID 批量查关注关卡集合」，可采作者粉丝/关注关系；若为写=订阅动作。本次证据不足以定性，**未做重放验证（红线禁止）** |
| 7 | GET | `https://ugc-api.mihoyo.com/ugc_login/v1/client/ugc_token` | 1 | 17:07:30 | 是（鉴权链） | UGC token 换取（CAP2 已知，brief 基线未列） | ★★ |
| 8 | GET | `https://cngfdispatch.yuanshen.com/query_cur_region` | 2 | 17:07:03 | 否（SDK/选区） | 私有 dispatch，响应密文（见 §8） | ★ |
| 9–30 | – | `hk4e-ann-api` / `hk4e-sdk(-s)` / `sdk-static` / `passport-api` / `public-data-api` / `data-abtest-api` / `dispatchcnglobal` / `dispatch-hk4e-cn-cn-gf01` / `api-takumi` | 各 1–3 | 17:00:33–17:07:31 | **否**：公告、登录、设备指纹、AB 实验、红点、SDK 配置、区服地址 | 客户端冷启动握手，与 UGC 数据能力无关 | ☆（无业务价值，仅记录） |

**真正值得进能力清单的新增只有 6 条（#1–#6）**，其中 #1/#2 属评论域，#3/#4/#5 属关卡域，#6 待定性。

---

## 4. 排除清单（日志 / 上报 / CDN / 静态，共 299 / 453 = 66.0 % 流量）

| 次数 | 方法 | host | path | 类别 |
|---:|---|---|---|---|
| 103 | GET | `ugc-upload.mihoyo.com` | `ugcprodgf/<image\|video>/<server>/<uid>/<date>/<uuid>.<ext>` | static（UGC 对象存储） |
| 81 | GET | `cngf01-picture-download.yuanshen.com` | `<sha256>_i_<n>[_thn]` | static（🔴 **图片 CDN：关卡封面 + 用户头像**，非仅缩略图，见上表更正） |
| 41 | POST | `ys-log-upload.mihoyo.com` | `/sdk/dataUpload` | log |
| 38 | POST | `h5log-api-dualstack.mihoyo.com` | `/common/h5log/log/batch` | log |
| 10 | POST | `sdk-log-upload.mihoyo.com` | `/sdk/dataUpload` | log |
| 9 | POST | `cnuspider.yuanshen.com` | `/log` | log（反作弊埋点） |
| 9 | POST | `ys-log-upload.mihoyo.com` | `/crash/dataUpload` | log |
| 6 | GET | `webstatic.mihoyo.com` | `admin/mi18n/plat_*/<ver>/<ver>-version.json` | static |
| 1 | POST | `ys-log-upload.mihoyo.com` | `/ys_custom/dataUpload` | log |
| 1 | POST | `log-upload-v6.mihoyo.com` | `/loginsdk/dataUpload` | log |

合计：**static 190 次 / log 109 次**，与业务 API 完全分离。
`*.hoyoverse.com` 本次 **0 次**（CN 端）；`*.log-upload.mihoyo.com` 与 `h5log-api-*` 均已归此节，不污染 §3。

---

## 5. comment/* 专项

### 5.1 6 次 `comment/hots` 的 sort / cursor（请求 protobuf `f3` = cursor，`f3.f1`=offset(str) `f3.f2`=size `f3.f3`=sort）

| flow# | 时刻 | offset | size | **sort** | 返回条数 | 首页时间单调性 | 首页点赞单调性 | 首条时间 → 末条时间 |
|---|---|---|---:|---:|---:|---|---|---|
| 26 | 17:02:09 | `"0"` | 20 | **1** | 20 | 乱序 | 乱序 | 2025-11-02 23:42 → 2025-10-24 16:16 |
| 31 | 17:02:10 | `"20"` | 20 | **1** | 20 | 乱序 | 乱序 | 2025-10-24 01:07 → 2025-11-21 01:32 |
| 70 | 17:02:46 | `"40"` | 20 | **1** | 20 | 降序 | 降序 | 2025-11-17 00:53 → 2025-10-26 19:34 |
| 91 | 17:02:48 | `"60"` | 20 | **1** | 20 | 降序 | 降序 | 2025-10-26 18:29 → 2025-10-23 22:09 |
| 106 | 17:02:50 | `"80"` | 20 | **1** | 20 | 乱序 | 乱序 | 2025-10-23 09:14 → 2026-02-13 11:03 |
| 115 | 17:02:52 | `"0"` | 20 | **3** | 20 | **降序** | **降序** | 2026-07-09 13:13 → 2026-02-12 22:20 |

即 **5 次 sort=1（同 offset 0/20/40/60/80 连续翻页）+ 1 次 sort=3（offset 归 0，切排序）**。全部 `level_id=7027512957`、`lang="zh-cn"`、`f5=<ms>_<seq>` nonce。
时间取自响应内 **`f9` 权威时间串**（形如 `"2025-11-02 23:42:03"`），非雪花 ID 推断。明细见 `census_hots_order.json`。

### ★★ 与 PC-CAP 已证结论的一致性判定

| 已证结论 | 本次实测 | 判定 |
|---|---|---|
| `sort=1` = 时间升序 | 6 页里 **0 页严格升序**；2 页降序、3 页乱序；`sort=1` 五页拼接（100 条）既不时间单调也不点赞单调 | **✗ 不支持**（见下方 A/B 证据） |
| `sort=3` = 翻转 | `sort=3` 首页为严格 **时间降序**，同时也是严格 **点赞降序** | **✓ 与「翻转」不矛盾**（但无法区分排序键是时间还是点赞，因为本关卡里两者同向） |

**A/B 证据（同一 level_id、同一 `offset="0"`、同一 `size=20`，只有 `sort` 变化）**：
- `sort=1`（#26）首条 = `cid 1985009515208601600` / 赞 1575 / **回复数 f7=35** / 2025-11-02
- `sort=3`（#115）首条 = `cid 2075085936894468096` / 赞 2245 / **回复数 f7 缺省** / 2026-07-09

`sort=1` 首页的 `f7`（回复数）序列为 `35,14,13,5,4,4,2,1,1,1,—,1,1,1,1,1,1,1,1,1`（**非增**，仅 1 处缺省），而时间与点赞都乱序 ⇒ **`sort=1` 更像「热度/综合加权」序（回复权重很高），不是时间升序**。
建议：**不要把 `sort=1` 当「最旧在前」来反推时间线**；要时间线请用 `sort=3`（本次实测最新在前）。本轮只在 1 个关卡、1 个会话上验证，属**单样本反证**，若要改判需补 2–3 个关卡复测。

### 5.2 `comment/floor`（**★ 此前完全未知**）—— 本次实测 **5 次**（不是 6 次）

请求 protobuf：`f1=level_id` `f2=lang` `f3=cursor{f1=offset(str), f2=size, f3=sort}` `f4=父 comment_id` `f6=<ms>_<seq> nonce`
（注意：**nonce 在 f6**，而 `comment/like` 在 `f5`、`comment/hots` 在 `f5`）

| flow# | 时刻 | cursor.offset | cursor.size | **cursor.sort** | f4 父 comment_id | 响应 |
|---|---|---|---:|---:|---|---|
| 27 | 17:02:10 | `"0"` | 20 | **4** | `1981354363406606336` | 147 B，1 条子回复 + `f2={f1:"2", f2:4}` |
| 28 | 17:02:10 | `"0"` | 20 | **4** | `1984926413107003392` | 102 B，1 条子回复 + `f2={f1:"2", f2:4}` |
| 29 | 17:02:10 | `"0"` | 20 | **4** | `1985009515208601600` | 331 B，1 条子回复 + `f2={f1:"28", f2:4}` |
| 33 | 17:02:10 | `"0"` | 20 | **4** | `1981367586801434624` | 297 B，1 条子回复 + `f2={f1:"2", f2:4}` |
| 35 | 17:02:10 | `"0"` | 20 | **4** | `1983901161472380928` | 374 B，1 条子回复 + `f2={f1:"3", f2:4}` |

结论：
1. **5 次全部 `offset="0" / size=20 / sort=4`** —— `sort=4` 是**本端点专用**的新排序值（`hots` 只用 1 和 3）。5 次都在同一秒（17:02:10）并发发出，父 id 恰好是 `hots sort=1 offset=0` 首页里出现的 5 条评论 ⇒ 客户端**打开评论区时，对首屏每条评论并行预取子回复**。
2. 响应 `f2` 内层 `{f1:"<数字串>", f2:4}` 中 `f1` 随父评论不同而变（`"2" / "28" / "3"`），且与父评论的 `f7`（回复数）量级一致 ⇒ **`f1` = 该楼层子回复总数（字符串），`f2=4` = 回显 sort**。样例：父 `1985009515208601600` 的 `f7=35`、floor 返回 `f1="28"`（28 < 35，因为 `f7` 可能含更深层/已删除）。
3. 本次每条只回 1 条子回复（每页 size=20 却只有 1 条），说明这些楼层实际只有 1–2 条子回复；**要拿全树需按 `offset` 翻页，本次未触发第 2 页**。

### 5.3 `comment/user`（3 次，全部 `f4="OpenCommentPage_7027512957"`）
`#36 17:02:11 / #131 17:03:16 / #134 17:03:20`，请求 `f1=level_id f2="zh-cn" f4=锚点`，**锚点串是 `OpenCommentPage_<level_id>`，不是 `Settle_…`**（与主代理解码一致）。无 cursor，返回「我自己的评论」单条（含 `f9` 时间串 `2026-02-11 22:59:01`）。

---

## 6. 写操作汇总（本次真实发生，均为**用户本人**在客户端操作；本代理未代发任何请求）

| # | 时刻 | flow# | 端点 | comment_id / 目标 | 关键字段 | 结果 |
|---:|---|---|---|---|---|---|
| 1 | 17:02:19 | #40 | `comment/like` | `1982829831527772160` | f3=1, f5 nonce | 200 success |
| 2 | 17:02:20 | #41 | `comment/like` | `1983804860419678208` | f3=1 | 200 success |
| 3 | 17:02:25 | #46 | **`comment/dislike`** | `1987075746400706560` | f3=1, f5=`1790586146375_20` | 200 success |
| 4 | 17:03:09 | #126 | `comment/like` | `2053484224677412864` | f3=1 | 200 success |
| 5 | 17:03:10 | #127 | `comment/like` | `2053659697394999296` | f3=1 | 200 success |
| 6 | 17:03:11 | #129 | `comment/like` | `2075085936894468096` | f3=1 | 200 success |
| 7 | 17:03:31 | #137 | **`comment/edit`** | `2021599861928906752` | f4=`"好玩好玩"`(12 B/4 字) f5=1 f6=221 f8=`7027512957/1790586201180_30` f9=`{f1:2}` | 200 success |
| 8 | 17:04:21 | #236 | **`levels/collection/collect`** | level `7027512957` | f2=`zh-cn` f4 nonce=`1790586261885_34` f5=5 | 200 |
| 9 | 17:04:36 | #242 | **`levels/collection/uncollect`** | level `7027512957` | f4 nonce=`1790586277313_35` f5=5 | 200 |

- **写请求总数 = 9**：`like ×5`、`dislike ×1`、`edit ×1`、`collect ×1`、`uncollect ×1`。
- 任务书预期的是 `like×5 / dislike×1 / edit×1`（共 7）；**本次额外发现 2 条收藏域写**（`collection/collect` + `collection/uncollect`，17:04:21 / 17:04:36，用户对 7027512957 收藏后又取消）。二者请求体同构（33 B：`f1=level_id, f2=lang, f4=nonce, f5=5`），**`f5=5` 疑为收藏来源/场景枚举**。
- `comment/delete`：**0 次**（用户未删除评论）。
- `users/subscribe_level/batch` 的 5 次（17:04:03 / 17:06:03×3 / 17:06:42）未计入写表：响应只回显请求里的 UID、无副作用标记，且 17:06:03 同一 UID 在 1 秒内重复 3 次更像**读取重试**；性质待定（§3 #6）。
- 编辑目标归属证明与主代理一致：`comment/user` 响应里同一 `comment_id`、昵称 `Oscuro`、原正文「你们大佬就玩吧，迟早没萌新给你们虐了」、原时间 `2026-02-11 22:59:01`。

---

## 7. 鉴权头名（值全部打码，保留头名与长度）

**UGC 网关**（`ugc-api.mihoyo.com`，`Content-Type(22=application/x-protobuf)`）：
`Host(18)` `User-Agent(65)` `Accept(3)` `Accept-Encoding(8)` `X-Rpc-device_id(53)` **`X-Rpc-Ugc_hk4e_token(48, REDACTED)`** `X-Rpc-Ugc_login_region(7=cn_gf01)` **`X-Rpc-Ugc_login_uid(9=261958214)`** `X-Unity-Version(11)` `Content-Length(1–2)`
→ **UGC 域只需 1 个 48 位 token + uid + region，无 cookie / 无 ds 签名**，与 CAP2 结论一致。

**SDK / 账号域**（`passport-api` / `public-data-api` / `data-abtest-api` / `hk4e-sdk(-s)` / `sdk-static`）：
`x-rpc-app_id(12)` `x-rpc-app_version(8)` `x-rpc-channel_id(1)` `x-rpc-channel_version(8|10)` `x-rpc-client_type(1)` **`x-rpc-device_fp(13)`** `x-rpc-device_id(53)` `x-rpc-device_model(45)` `x-rpc-device_name(56)` `x-rpc-game_biz(7)` `x-rpc-goods_third_party(11)` `x-rpc-language(5)` `x-rpc-lifecycle_id(4|36)` `x-rpc-mdk_version(8|10)` `x-rpc-payment_version(6)` `x-rpc-sdk_version(8|10)` `x-rpc-sub_channel_id(1)` `x-rpc-sys_version(12|42)`；`passport-api` 另含 **`x-rpc-token`/`Cookie` 类凭据头（本次未导出值）**。

**CDN / dispatch**（`cngf01-picture-download` / `ugc-upload` / `cngfdispatch` / `dispatchcnglobal`）：
只有 `Accept(3)` `Accept-Encoding(8)` `Host` `User-Agent(65)` `X-Unity-Version(11)` —— **完全免鉴权**。

---

## 8. 附：cngfdispatch 私有协议（余力深挖，未破解）

```
GET https://cngfdispatch.yuanshen.com/query_cur_region
    ?version=CNRELWin7.1.0&lang=2&platform=3&binary=1&time=<3位随机>
    &channel_id=1&sub_channel_id=1&account_type=1
    &dispatchSeed=dfa443553f36a383&key_id=4&aid=<9位>          # 两次 aid 不同
→ 200, 8905 B, body = {"content":"<~8.8 KB base64 密文>"}
```
- 请求 **无任何鉴权头**（仅 UA + X-Unity-Version），密文只在响应里。
- `key_id=4` + 每次不同的 `aid` ⇒ 典型的**服务端多密钥 AES 加密 + 客户端内置 keyring**；`dispatchSeed` 在同一会话内两次相同（`dfa443553f36a383`），疑为会话级种子。
- 对照：`dispatchcnglobal.yuanshen.com/query_region_list` 用**同样明文 query 参数**（无 account_type/dispatchSeed/key_id/aid），响应 2980 B；`dispatch-hk4e-cn-cn-gf01.mihoyo.com/dispatch/dispatch/getGateAddress?game=hk4e_cn&region=cn_gf01` 响应仅 159 B。
- **判定**：与 UGC 评论/关卡数据链路**完全无关**（拿的是游戏服 gate 地址），破解 ROI 低，**不建议继续**。
- 注：`level_rec/hot_list` 请求里的 `f3=<53位hex>` **不是**同类不透明游标 —— 它逐字等于请求头 `X-Rpc-device_id`，因此复现该端点无需先拿上一次返回。

---

## 9. 一句话结论

本次 453 flow / 21 host / 57 端点中，**真正此前未知且有业务价值的只有 6 条 UGC 网关端点**——`comment/floor`（楼中楼，`sort=4`）、`comment/dislike`、`level_rec/hot_list`、`levels/get_lang_data`、`levels/achievement/user_level_max_achievement_count`、`users/subscribe_level/batch`（键是 UID，读写待定）；另**反证了「`comment/hots` 的 `sort=1` 是时间升序」这一旧结论**，实测 `sort=1` 为热度混排、`sort=3` 才是最新在前。
