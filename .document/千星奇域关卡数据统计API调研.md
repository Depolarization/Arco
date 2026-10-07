# 原神「千星奇域 / Miliastra Wonderland」关卡游玩数据统计 API 调研

> 调研时间：2026-09-27　调研范围：GitHub（仓库/源码）、米游社·HoYoLAB 官方前端与接口、官方综合指南、社区第三方服务
> 关键词覆盖：千星奇域、qxqy、Miliastra Wonderland、Milirastra、Beyond Assets、ugc_community、kolugc、micreator、奇匠

---

## 一句话结论

**官方没有对外公开的「关卡游玩次数 / 胜负（结算）统计」API。**

能拿到的官方数据只有三个维度：**热度 `hot_score`、好评率 `good_rate`、评论数 `reply_count`**；
「游玩次数」只有**当前登录者本人**的（`user_played_time`），**没有胜负、通关率、对局明细**。

要拿「玩了 10 次赢几次」，目前只有三条路：登录态抓创作者中心接口、抓游戏客户端协议、或自己在节点图里把胜负写进外围系统。

---

## 一、已实测可用的官方接口（公开、免鉴权）

### 1. 关卡详情聚合接口 —— 唯一的官方关卡数据出口

```
POST https://bbs-api.mihoyo.com/community/ugc_community/web/api/level/full/info      # 国服
POST https://bbs-api-os.hoyolab.com/community/ugc_community/web/api/level/full/info   # 国际服
```

Headers：`Content-Type: application/json`、`X-Rpc-Language: zh-cn`

Body：
```json
{
  "region": "cn_gf01",
  "level_id": "93155184670",
  "agg_req_list": [
    { "api_name": "level_detail" },
    { "api_name": "developer_info" },
    { "api_name": "reply_card" },
    { "api_name": "config" }
  ]
}
```

**可用 `api_name` 只有 4 个**（实测 30 个候选名，其余全部返回空 `resp_map`）：

| api_name | 返回体 | 内容 |
|---|---|---|
| `level_detail` | `level_detail_response.level_info` | 关卡元数据 + 统计字段 |
| `developer_info` | `developer_news_response` | 作者、版本更新记录 |
| `reply_card` | `reply_card_response` | 评论列表 + `reply_count` |
| `config` | `global_config_response` | 只有 `played_tags` / `not_played_tags`，无用 |

**`level_info` 中与统计相关的字段（实测值）**：

| 字段 | 含义 | 样本 |
|---|---|---|
| `hot_score` | 热度 | `"13"` / `"141"` / `"0"` |
| `good_rate` | 好评率 | `"98.1%"` 或 `"--"`（样本不足） |
| `user_played_time` | **当前登录用户**的游玩次数 | 未登录恒为 `"0"` |
| `has_played` / `has_reply` / `is_fav` | 登录用户状态位 | `false` |
| `reply_count` | 评论数 | 11 / 13 / 52 |
| `limit_play_num_min/max` | 人数限制 | 1 / 1 |
| `play_type` / `play_cate` / `play_tags` | 分类标签 | 动作冒险 / LEVEL_CATE_QUICK_EXPERIENCE |

> ⚠️ **没有** `play_num`、`win_num`、`finish_rate`、`settle_result` 之类的任何胜负字段。
> 同前缀下的其它路由（level/list、level/search、level/rank、level/statistic、level/record、user/play_record…共 30+ 个）实测全部 404。

### 2. 活动/赛事关卡列表（公开）

```
GET https://hk4e-api.mihoyo.com/event/e20260923contribution/contest_level_list
      ?game_biz=hk4e_cn&lang=zh-cn&region=cn_gf01&cursor=&sort=0
```
返回 `guid / level_name / cover_img / creator_uid / creator_nickname / first_online_time`，用 `next_cursor` 翻页。
→ 只有关卡清单，**同样没有游玩/胜负统计**。

### 3. 创作者中心 API（需登录，唯一可能有真数据）

```
GET https://api-micreator.mihoyo.com/kolugc_hch/common/v1/creator/homepage?lang=zh-cn&game_biz=hk4e_cn
```
- 无登录态实测返回：`{"data":null,"message":"未登录","retcode":-100}`
- 盲猜的 `creator/level/data`、`creator/level/stat`、`creator/statistics` 等一律 404
- 前端 JS（`developer.dd9b71c4.js` 等）在 CDN 上取不到（404），**无法静态枚举路由**
- 官方页面：https://act.mihoyo.com/miliastra_wonderland/developer （国际服 act.hoyoverse.com 同路径）
- 官方定位：「收益、权益、**数据**一站掌握」→ 数据面板大概率在此，但**必须带登录 Cookie 抓包**才能拿到真实路径

---

## 二、为什么官方拿不到胜负数据（设计层面的原因）

官方《综合指南》把这类能力划归 **外围系统**（https://act.mihoyo.com/ys/ugc/tutorial/detail/mhjsw9rluwou ）：
**排行榜、竞技段位、成就、关卡结算、奇域礼盒**。

- 「关卡结算」是节点图里的一个节点，作者触发时把结果（胜/负/自定义）写进外围系统；
- 外围系统的数据**留在游戏服务器**，供大厅展示、段位结算用；
- 官方**没有把这些对外暴露成 HTTP API**（Web 侧只放出热度/好评率这类社区运营指标）。

所以「某关卡玩了 10 次赢几次」这个粒度的数据，在设计上就**只在游戏内闭环**。

---

## 三、社区侧的事实标准：Octavia（推荐直接用）

GitHub：`kj415j45/octavia`（Cloudflare Workers + D1，代理上面的官方接口并做缓存/搜索，有完整 `openapi.json`）
在线：https://octavia.kj415j45.space

| 端点 | 说明 | 实测 |
|---|---|---|
| `GET /api/stage?region=cn_gf01&id=93155184670` | 关卡详情（region 可省略，按 GUID 推断） | ✅ |
| `GET /api/search/stage?q=奇域&page=1` | 按名搜索 | ✅ 已验证返回 30+ 条 |
| `GET /api/author?id=m123456` / `h123456` | 作者（m=米游社，h=HoYoLAB） | — |

- region 枚举：`cn_gf01 cn_qd01 os_cht os_asia os_euro os_usa`
- 逆向细节（可直接复用）：**GUID → 游戏 UID** 换算为 `uid = (guid & 0xFFFFFFFF) - 0x9C2BFB7B`（32 位无符号），`seq = guid >> 32`；UID 首位判区服（1/2/3→cn_gf01，5→cn_qd01，6→os_usa，7→os_euro，8→os_asia，9→os_cht）
- 下游项目：`luluxiaoyu/genshin-ugc-stage-tool`（https://ugc.nahida.vip ）批量出图，数据源就是 Octavia

**Octavia 也没有胜负数据** —— 它曾做过排行榜表（migration 0007）但已删除（0010），且当时也只是 `good_rate` 排名，不是胜负。

---

## 四、GitHub 全量扫描结果（64 个「千星奇域」仓库 + miliastra/qxqy/beyond-assets 检索）

**没有任何一个仓库在做/拿到游玩胜负统计。** 生态分布大致是：

| 类别 | 代表仓库 | 与数据统计关系 |
|---|---|---|
| 数据统计（仅此一家） | `kj415j45/octavia` ⭐13 | 热度/好评率/评论，无胜负 |
| 数据展示（下游） | `luluxiaoyu/genshin-ugc-stage-tool` ⭐3 | 消费 Octavia |
| 关卡评论 | `chenshiai/miyoushe-comment-reader` | 评论，非结算 |
| 节点图/编辑器/DSL | `josStorer/genshin-ts` ⭐342、`AyayaXiaowang/Ayaya_Miliastra_Editor` ⭐309、`Wu-Yijun/...Code-Node-Editor-Pack` ⭐121 | 无关 |
| Lua / 类型注解 | `DreamedWorker/miliastra-lua-types`、`haminpants/mililua` | 客户端脚本，无关 |
| 资产/文件格式 | `script-1024/genshin-miliastra-file-format`、`Columbina-Dev/BeyondAssets` | 无关 |
| 挂机脚本 | `FeiLingshu/GI_UGC-AFK-SCRIPT`、`breadgrocery/miliastra-experience-playback` | BetterGI 图像自动化，不走 API |
| 头像替换（抓包改流量） | `saberLLK/Custom-UGC-Avatar`、`VanillaNahida/Custom-UGC-Avatar` | 用代理拦截，**方向可参考** |

---

## 五、给你的三条落地建议

1. **只要「官方」且只要宏观指标** → 直接用上面的 `level/full/info`（免鉴权），拿 `hot_score` + `good_rate` + `reply_count`；`good_rate` 是玩家在结算后的评价比率，是官方给出的、最接近「对局满意度」的指标。
2. **要真实的游玩次数** → 带米游社登录 Cookie 再调同一个接口，`user_played_time` 会返回**该账号**的游玩次数（本人视角，不是关卡全局）。
3. **要关卡全局的胜负** →
   - 首选：登录创作者中心后抓包 `api-micreator.mihoyo.com/kolugc_hch/...`（唯一官方可能给出游玩/通关数据的地方，需自己补 Cookie）；
   - 备选：抓游戏客户端协议（排行榜/段位走这条）；
   - 兜底：在自己的关卡节点图里用「关卡结算 + 外围系统/排行榜/存档」把胜负写进去，再自行导出统计。

---

## 附：可直接复用的 curl

```bash
curl -s -X POST "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info" \
  -H "Content-Type: application/json" -H "X-Rpc-Language: zh-cn" \
  -d '{"region":"cn_gf01","level_id":"93155184670","agg_req_list":[{"api_name":"level_detail"},{"api_name":"developer_info"},{"api_name":"reply_card"},{"api_name":"config"}]}'

# 社区聚合（含搜索，省去自己缓存）
curl -s "https://octavia.kj415j45.space/api/search/stage?q=%E5%A5%87%E5%9F%9F&page=1" \
  -H "User-Agent: your-app/1.0"
```

---

# 【补充】玩家本人视角：能拿到什么 / 做不到什么

> 目标：让玩家清晰了解**自己**游玩某个奇域的历史（玩了几次、赢了几局、每局如何）

## 结论

**从官方 API 拿：做不到。** **如果你是该奇域的作者：官方给了你一条能做到的路 ——「局内存档」。**

## 一、官方 API 给个人视角的全部字段（就这些）

带登录态调 `level/full/info`，`level_detail_response` 里与「本人」相关的字段：

| 字段 | 含义 | 够不够 |
|---|---|---|
| `user_played_time` | **本人**在该关卡的累计游玩次数（单一标量） | 只有总数，无时间线 |
| `has_played` | 是否玩过 | 布尔 |
| `is_fav` | 是否收藏 | 布尔 |
| `has_reply` | 是否评论过 | 布尔 |
| `uid` | 当前登录者 UID（未登录为 `"0"`） | — |

**没有**：每局时间、每局胜负、对局明细、「我玩过的关卡列表」接口。
（已枚举 `user/played`、`user/history`、`user/record`、`play/record`、`settle/list`、`history/list` 等 40+ 个个人维度路由，全部 404）

补充：`user_played_time` 只能**按 level_id 单查**，官方没有"列出我玩过的所有奇域"的接口，要遍历得自己维护关卡清单。

## 二、游戏内：官方至今没做游玩记录（玩家已请愿近一年）

- 米游社 2025-10-25：《千星奇域历史记录在哪里？？》——"想再去，都找不到我玩了啥"
- 贴吧 2025-11 / 2026-09 仍在问：原话结论 ——
  > **"在收藏-关卡管理中可以查看拥有存档功能的已游玩游戏，但未解锁存档功能的游戏没有。"**

即：玩家唯一能找回"我玩过啥"的入口是 **收藏 → 关卡管理**，且**只有作者开启了存档功能的关卡**才会出现。

## 三、作者侧：官方支持的唯一可行路径 = 局内存档

**局内存档**（官方指南 https://act.mihoyo.com/ys/ugc/tutorial/detail/mhzcw29qjjma ）：
> 保存了玩家在特定关卡内产生的数据结构。**这些数据即使玩家离开了关卡，也会持续保存**，且在每次进入关卡时都会一起带入（读档/存档）。

机制要点：
- 定义并启用「局内存档模板」后，模板里每个结构体会在**每个玩家实体**上生成一个同名自定义变量，用普通自定义变量节点读写
- 进入关卡 → 读档写入玩家变量（发生在实体创建前，`实体创建时` 事件里就能读到）；离开关卡 → 存回局内存档并随玩家带离
- 支持类型：整数 / 布尔 / 浮点 / 字符串 / 三维向量 / GUID / 元件ID / 配置ID / 阵营，及其**定长列表**
- ⚠️ 限制：① 有**总数据量上限**，超限无法发布；② 列表**必须定长**，运行时可超长但**存档时截断保留前 N 个**；③ 模板只能**纯增量升级**，删成员/缩长度/改类型会导致**玩家数据重置**
- ✅ 附带好处：开了存档 → 你的关卡会出现在玩家的「收藏-关卡管理」里，玩家不会再"找不到玩过的奇域"

**建议的战绩结构体示例**（整数列表定长 20 表示最近 20 局）：
```
总场次        : 整数
胜场          : 整数
最近结果列表  : 整数列表[20]   # 1=胜 0=负，新结果插到头部
最佳成绩      : 整数
上次游玩时间戳: 整数
```
→ 关卡内做一个「我的战绩」UI（客户端 Lua UI / 文本视窗）读这些变量展示，玩家每次进入都能看到自己的历史。

## 四、排行榜（外围系统）：适合做跨局累计的公开榜

- 排行榜分数**存在服务器**，跨局持久化，其他玩家在**大厅浏览关卡信息时可见**
- 每个榜**只记录前 1000 名**；可选「不重置」或「随赛季重置」；显示格式支持纯数值 / 时间 / 百分比
- 一个关卡可定义多个榜；**与竞技段位二选一**；可禁止房间模式结算上榜
- 适合：累计胜场榜、通关次数榜、最快通关榜
- 不适合：个人历史明细（只有排名+分数，且 1000 名外不记录）

## 五、仍然做不到的部分

**跨奇域的统一游玩历史**（"我在所有奇域各玩了几次"）—— 局内存档是**关卡内**作用域，排行榜也是**单关卡**作用域。
官方没有任何全局的玩家游玩档案，这一块无论 API 还是关卡内都无解。

## 六、行动建议

| 你的身份 | 做法 |
|---|---|
| 玩家，想看自己历史 | 官方无解。只能靠作者开了存档的关卡（收藏→关卡管理）；或自己记录 |
| 作者，想让玩家看到自己的历史 | **局内存档存结构化战绩 + 关卡内 UI 展示**（唯一官方支持的完整方案） |
| 作者，还想做公开对比 | 追加**排行榜**做累计胜场/通关次数榜（注意前 1000 名上限） |
| 想从外部批量拿 | `level/full/info` 带 Cookie 拿 `user_played_time`/`has_played`/`is_fav`，仅此而已 |

---

# 【补充 2】创作者中心 homepage 响应解读（已登录实测，2026-09-27）

端点：`GET https://api-micreator.mihoyo.com/kolugc_hch/common/v1/creator/homepage?lang=zh-cn&game_biz=hk4e_cn`
（命名空间 `/kolugc_hch/common/v1/`，需登录，未登录返回 `retcode:-100 未登录`）

## `ra_stage_info` —— 作者维度的聚合指标（这是官方给创作者的全部数据口径）

| metric_type | 实测值 | 含义 | value_type |
|---|---|---|---|
| `METRIC_USER_TYPE_STAGE_TOTAL` | `1` | 已发布关卡数 | NORMAL / FLOOR |
| `METRIC_USER_TYPE_STAGE_HOT_SCORE_TOTAL` | `1` | 名下关卡**热度总分**（对应公开接口的 `hot_score` 求和） | NORMAL / ROUND |
| `METRIC_USER_TYPE_AVG_STAGE_GOOD_RATE` | `0` | 关卡**平均好评率**，**万分比**（0 = 0‱，即暂无评价，与公开接口 `good_rate: "--"` 吻合） | PER_TEN_THOUSAND |
| `METRIC_USER_TYPE_PLAY_SCALE_CUMULATIVE` | `350` | **累计游玩指数** —— 不是游玩次数，是官方的「游玩规模」加权分（正是「巧思丰裕计划 / 灵感激励计划」的达标口径） | SCORE / ROUND |

字段语义：`cur`=当前值，`delta`=环比增量，`delta_invalid=true` 表示无对比期（新账号/新关卡）。
→ 说明数据接口**支持时间区间对比**，后续找数据中心端点时可留意 `start_time/end_time/period` 类参数。

`data_center_refresh_hours: {"cn_qd01":6,"cn_gf01":6}` → **数据中心每 6 小时刷新一次**，非实时。

## 结论

- ✅ 你现在能拿到的是**作者维度的聚合指标**：关卡数、热度总分、平均好评率、**累计游玩指数**。
  `PLAY_SCALE_CUMULATIVE` 是公开接口完全没有的新指标，价值最大。
- ❌ 仍然**没有逐局胜负 / 通关次数 / 对局明细** —— homepage 是总览页，不含按关卡拆分、不含时间线。
- ➡️ 下一步必须找到 **「按关卡拆分」的数据中心端点**（SPA 路由可从 banner 的 `#/abundance`、`#/incentive/detail/{sn}` 推断存在 `/abundance`、`/incentive` 等页面，数据中心大概率是 `#/dataCenter` 之类）。

## 怎么找：两条路

**A. DevTools 抓包（最可靠，推荐）**
创作者中心前端 JS 在 CDN 上全部 404（已验证：`developer.dd9b71c4.js`、`*.css` 均 404，只有 HTML 壳），静态拿不到路由表。
→ 登录后进「数据中心/数据」页面，F12 → Network → 过滤 `api-micreator` → 直接抄请求 URL 与参数。

**B. 用现成脚本枚举**（已放在同目录 `probe_micreator.py`）
```bash
$env:MICREATOR_COOKIE="从 DevTools 复制的整行 Cookie"
python probe_micreator.py            # 自动试 60+ 个候选路径，只打印存在的
python probe_micreator.py --all      # 连 404 一起打印
```
脚本会先自检 `creator/homepage` 是否通，不通就提示 Cookie 失效，避免白跑。

## 活动口径（顺带确认）

| 活动 | 起止（UTC+8） |
|---|---|
| 灵感激励计划「原神7.1」 | 2026-09-23 00:00 → 2026-11-03 23:59 |
| 千星之约·奇域创作大赛 | 2026-09-23 10:00 → 2026-11-02 11:59 |
| 千星奇域巧思丰裕计划 | 2026-01-14 00:00 → 长期（`4102329599` = 2099 占位） |

→ 「累计游玩指数」达标大概率就是丰裕计划/激励计划的结算依据，值得盯着 `PLAY_SCALE_CUMULATIVE` 的 `delta`。

---

# 【补充 3】带登录态实测结果（2026-09-27，用真实 Cookie 跑）

## 命名规律（重要）

`/kolugc_hch/common/v1/{模块}/{动作}` —— **模块名是顶层一级，不带 `creator/` 前缀**。
动作名以 `homepage` / `index` / `config` / `detail` / `list` 为主。

## 实测命中的端点

| 端点 | 结果 |
|---|---|
| `creator/homepage` | ✅ retcode=0 |
| `agreement/config` | ✅ retcode=0（协议列表） |
| `abundance/detail` | ⚠️ 存在，返回 `10010001 参数错误` |
| `player_group/index` | ⚠️ 存在，返回 `10010001 参数错误` |
| `message/list` | ⚠️ 存在，返回 `10010001 参数错误` |

**未命中**：`data_center`、`datacenter`、`stage`、`level`、`ra_stage`、`metric`、`dashboard`、`analysis`
等 50+ 个模块名 × 6 个动作名的组合全部 404。命名空间变体（`creator/v1`、`web/v1`、`common/v2`）也全 404。

⇒ **「数据中心 / 按关卡统计」的端点不在这套命名里，必须抓包。**

## 前端 JS 仍然拿不到（已排除 Cookie 因素）

`developer.dd9b71c4.js` 等全部资源**带 Cookie 也是 404** ⇒ 不是鉴权问题，是**我抓到的 HTML 是旧版本**，
里面的 `contenthash` 与现网不一致。**现网 JS 地址只能从你的浏览器取。**

## 玩家本人字段 `user_played_time` 的验证：未成功（Cookie 域不匹配）

用 mihoyo.com 的 Cookie 打 `bbs-api.miyoushe.com`，返回 `uid=0`、`has_played=false`、`user_played_time=0`。
⇒ 这是**域名不匹配导致的未登录**（`mihoyo.com` 的 Cookie 不会发给 `miyoushe.com`），**不能据此判定字段无效**。
要验证需单独登录 www.miyoushe.com 并取该域的 Cookie。

## 需要你提供的东西（二选一，都很简单）

**方案 A（推荐，一步到位）** —— 在创作者中心页面按 F12 → Console，粘贴：

```js
copy(performance.getEntriesByType('resource').map(e=>e.name).join('\n'))
```

然后把剪贴板内容发我。里面会有**现网 JS 地址**，我下载后能一次性提取出全部 API 路径。

**方案 B（更直接）** —— F12 → Network → 清空 → 点进「数据中心/数据」页面 → Console 粘贴：

```js
copy(performance.getEntriesByType('resource').map(e=>e.name).filter(n=>n.includes('api-micreator')).join('\n'))
```

发我，就是数据中心实际调用的接口。

## ⚠️ 安全提醒

你贴出的 `cookie_token_v2` / `ltoken_v2` / `e_hk4e_token` 是**长期会话令牌**（`Max-Age=31536000`，一年）。
它们现在已经出现在对话记录里，**建议在米哈游账号安全里「退出全部登录设备」，或至少清除浏览器 Cookie 让这批令牌失效**。后续如需再抓包，重新登录取新的即可。

---

# 【补充 4】★ 突破口：现网前端 JS +「数据中心」端点全表（2026-09-27，决定性进展）

## 0. 结论先行 —— 你要的东西官方真的有，叫「完局率」

> **官方指标 `METRIC_STAGE_TYPE_COMPLETION_RATE` = 完局率**
> 官方定义：**「当日该奇域的总游玩次数中，完成结算的游玩次数占比」**

这就是你最初问的「某关卡玩 10 次，这 10 次有多少次打完/结算」的**官方口径**。
但它只存在于 **千星奇域创作者中心 → 数据中心**（i18n 键 `side-nav-title-data` / `detail-title` / `detail-center` = 数据中心），
**面向作者，不面向玩家**。玩家侧至今没有任何等价接口。

---

## 1. 之前 JS 全 404 的真正根因（已解决）

正确基址是 **`https://act.mihoyo.com/miliastra_wonderland/`**，我先前拼成了
`.../miliastra_wonderland/developer/...`（多了一层），所以 16 个包全部 404。

现网全部 JS 已下载成功（HTTP 200）：

| 文件 | 大小 |
|---|---|
| `developer.dd9b71c4.js`（主包，含全部 API 路径 + 枚举） | 246,892 B |
| `2257.78893186.js` | 434,617 B |
| `2162.79f41372.js` | 428,611 B |
| `9340.2e3fc0b7.js` | 366,994 B |
| `50.b94e532f.js` | 348,015 B |
| 其余 11 个 chunk | 0.2–125 KB |

---

## 2. 数据中心三大端点（已用真实 Cookie 实测，`retcode=0`）

基址：`https://api-micreator.mihoyo.com/kolugc_hch/common/v1/`

| 端点 | 作用 | 实测 |
|---|---|---|
| `data/get_user_info` | 作者维度总览指标 | ✅ retcode=0 |
| `data/get_stage_list` | 名下奇域列表 + 每个奇域的 `today_stats` | ✅ retcode=0 |
| `data/get_stage_detail` | **单个奇域的完整数据（含 30 日趋势 + 图表数据）** | ✅ retcode=0 |

真实调用样例（参数来自你的浏览器）：

```
GET .../data/get_stage_list?lang=zh-cn&game_biz=hk4e_cn&stage_name=
    &sort_type=STAGE_LIST_SORT_BY_POST_TIME_DESC&page_index=1&page_size=8
GET .../data/get_stage_detail?lang=zh-cn&game_biz=hk4e_cn&stage_id=24356922817
```

`get_stage_detail` 顶层字段：
`today_str` / `stage_info` / `today_stats` / `trend_data` / `comment_module_info` / `metric_groups`

---

## 3. 完整 API 路径表（40 个，从主包精确提取）

前缀统一为 `/kolugc_hch/common/v1/`：

| 模块 | 动作 |
|---|---|
| **data** | `get_user_info`、`get_stage_list`、`get_stage_detail` ⭐ |
| **creator** | `homepage`、`basic_info`、`join/submit`、`aid/join/submit`、`uid/join/submit`、`role_account/list`、`role_account/switch` |
| **creator_level** | `get_level_detail`、`check_and_update_creator_task`、`claim_reward`、`finish_level_up_show`、`task/question/info`、`task/question/complete`、`ra/lvfive/apply/info`、`ra/lvfive/apply/submit` |
| **incentive** | `get_incentive_act_list`、`get_incentive_act_detail`、`get_award_anncounce` |
| **srm**（机构绑定） | `get_binding_list`、`get_binding_detail`、`get_invitation_list`、`operate_binding`、`list_message_preview` |
| **message** | `list`、`page_info`、`unread_count`、`batch_read` |
| **abundance** | `detail`（巧思丰裕计划） |
| **agreement** | `config`、`agree` |
| **exam** | `question/info`、`answer/submit` |
| **其它** | `ra/stage/list`、`config_stage_play_type_list`、`qijiang_act/list`、`clear_red_dot`、`get_all_regions` |

⇒ 补充 3 里 50+ 次猜测全 404 的原因找到了：**模块名 `data` 是顶层一级**，不是 `data_center` / `datacenter` / `statistics`。

---

## 4. 指标枚举全表（22 个 + 4 个分组）+ 官方中文名

从前端枚举 + 官方 i18n 字典（`fastcdn.mihoyo.com/mi18n/hk4e_cn/m20250516hy4cig5o1s/m20250516hy4cig5o1s-zh-cn.json`，892 键）双向核对。

### 4.1 奇域（单关卡）维度 —— `METRIC_STAGE_TYPE_*`

| 枚举 | 官方名 | 官方说明（tip） |
|---|---|---|
| **`COMPLETION_RATE`** | **完局率** ⭐ | **当日该奇域的总游玩次数中，完成结算的游玩次数占比** |
| `EXIT_60S_RATE` | 前60秒退出率 | 当日该奇域的总游玩次数中，前60秒内退出的游玩次数占比 |
| `EXIT_120S_RATE` | 前120秒退出率 | 当日该奇域的总游玩次数中，前120秒内退出的游玩次数占比 |
| `DAY_PLAY_USERS` | 每日游玩人数趋势 | （图表）该奇域每日游玩人数的变化趋势 |
| `DAY_AVG_PLAY_TIMES` | 人均游玩次数 | 该奇域当日的人均游玩次数 |
| `AVG_TIME` | 平均游玩时长 | —（`value_type = SECOND`） |
| `COLLECTS` | 收藏数 | 截至当日，收藏该奇域的累计总人数（不含已取消收藏的人数） |
| `COVER_CLICK_RATE` | 封面点击率 | 所有用户可见奇域封面的综合有效点击率 |
| `GOOD_RATE` | 推荐率 | （`PER_TEN_THOUSAND` 万分比） |
| `REVIEW_TOTAL` | 评论数 | — |
| `STAGE_HOT_SCORE` | 奇域热度 | — |
| `ACTIVE_SCORE` | 周活跃指数 | 奇域从当前版本更新起至今的综合游玩指标评分（与游玩人数、游玩时长等多维度相关），**版更后每 7 天更新一次** |
| `LAST_VERSION_ACTIVE_SCORE` | 版本活跃指数 | 奇域在过去一个版本的综合游玩指标评分；T-1 版本的版本活跃指数会在 T 版本开启后次日更新 |

### 4.2 奇匠（作者）维度 —— `METRIC_USER_TYPE_*`

| 枚举 | 官方名 | 官方说明 |
|---|---|---|
| `STAGE_TOTAL` | 奇域总数 | — |
| `STAGE_HOT_SCORE_TOTAL` | 奇域总热度 | 你所有已发布奇域的**近 30 日**总热度 |
| `AVG_STAGE_GOOD_RATE` | 平均推荐率 | 综合你所有已发布奇域获得的全部评价计算出的平均推荐率 |
| `PLAY_SCALE_CUMULATIVE` | 游玩指数 | 你所有已发布奇域的综合游玩指标评分（**前端按 `值/100` 显示，2 位小数** ⇒ 接口值 350 → 页面 3.50） |
| `STAGE_PLAY_USERS` | 总游玩人数趋势 | 你所有奇域的每日游玩总人数的变化趋势 |
| `STAGE_PLAY_DURATION` | 总游玩时长 | 所有你已发布奇域（**含已下架**）的总游玩时长 |
| `SUBSCRIBER_NUM` | 订阅人数趋势 | 订阅人数的每日变化趋势 |
| `SUBSCRIBE_SCORE` | 订阅综评 | 基于奇匠的订阅人数和订阅粉丝游玩情况等综合评估得出 |
| `STAGE_TOTAL_HOT_RANK` | 热度排名 | 你的奇域总热度在当前所有奇匠中的百分比排名，如 30% 代表排在前 30％ |

### 4.3 指标分组（`STAGE_METRIC_GROUP_TYPE_*`）

| 枚举 | 官方名 | 当前你关卡里的成员 |
|---|---|---|
| `_PLAY` | **游玩数据** | `STAGE_HOT_SCORE`、`AVG_TIME` |
| `_ACTIVE` | **活跃指数** | `ACTIVE_SCORE`、`LAST_VERSION_ACTIVE_SCORE` |
| `_INTERACTION` | **互动数据** | `GOOD_RATE`、`REVIEW_TOTAL` |
| `_UNSPECIFIED` | — | — |

### 4.4 图表（分布类，i18n 键 `detail-chart-*`）

| 键 | 官方名 | 说明 |
|---|---|---|
| `detail-chart-play-count-ratio` | **游玩次数分布** | 当日该奇域的总游玩人数中，玩家游玩次数的分布情况 |
| `detail-chart-play-duration-distribution` | **单局游玩时长分布** | 当日该奇域的总游玩次数中，完成单局游戏所用时长的分布情况（可「切换时长区间」：常规区间 / 长区间 / 超长区间） |

---

## 5. 你自己的关卡实测结果

`get_stage_detail?stage_id=24356922817`（「琵琶曲」）：

- `today_str = "2026-09-26"`，`total_comment_num = "3"`
- `today_stats`：`STAGE_HOT_SCORE = 1`、`GOOD_RATE = 0`（`cur_invalid`，即暂无评价）、`AVG_TIME = 27`（秒）
- `metric_groups`：游玩=2 项、活跃=2 项、互动=2 项（见 4.3）
- `trend_data`：近 30 日，按 `daily_stats` 逐日

⚠️ **注意**：`COMPLETION_RATE`（完局率）、`EXIT_60S/120S_RATE`、`DAY_PLAY_USERS`、`DAY_AVG_PLAY_TIMES`、`COLLECTS`、`COVER_CLICK_RATE`
**在前端枚举和 i18n 里都存在，但你的 Lv1 账号这个奇域没有返回** ——
说明这些是**服务端按奇匠等级 / 奇域活跃度分级放行**的，不是接口不支持。升到 Lv2（灵感激励计划资格）后大概率会陆续出现。

---

## 6. 硬性限制

1. **6 小时刷新**：`data_center_refresh_hours = {cn_gf01: 6, cn_qd01: 6}`，非实时。
2. **只有「当日 + 近 30 日趋势」** 两个粒度，没有更长时间跨度，也没有逐局明细。
3. **完局率 ≠ 胜率**。官方口径是「完成结算的次数占比」，**不含胜负**。
   胜负/对局结果属「外围系统」，数据只留在游戏内，官方明确不外放 HTTP 接口
   （激励规则里提到会「综合玩家通关情况」计算活跃指数，但那个结果对作者是黑盒）。
4. **仅作者可见**，且只能看自己名下的奇域。

---

## 7. 奇匠等级 ↔ 权益（官方 `level-rule-content`，与你的目标强相关）

| 等级 | 关键权益 |
|---|---|
| Lv1 | 云存档 ×10 |
| Lv2 | 云存档 ×15、**灵感激励计划参与资格**、自定义外显文本 |
| Lv3 | 云存档 ×15、同上 |
| **Lv4** | 云存档 ×20、华丽演绎礼盒 ×5、**成就 ×5**、**局内存档功能** ⭐ |
| **Lv5** | 云存档 ×50、礼盒 ×5、成就 ×15、局内存档、**排行榜功能**、**段位功能** |

> 段位官方定义：**「在关卡结算时，根据不同的结算状态，玩家会获得不同的段位积分」** ——
> 说明「结算状态（胜负）」官方确实有，但**只以段位积分形式留在游戏内**，不出现在任何 HTTP 接口。

⚠️ 另外：巧思丰裕计划要求 **奇匠等级 ≥ 5 级**，且 **5 级目前为官方邀约制，暂无主动申请入口**。

---

## 8. 最终回答：按你的两个诉求分层

| 诉求 | 结论 |
|---|---|
| **「某关卡玩 10 次，多少次打完/结算」** | ✅ **能做到（作者视角）**：`data/get_stage_detail` 的 `METRIC_STAGE_TYPE_COMPLETION_RATE` 完局率 + 前60/120秒退出率 + 人均游玩次数 + 单局时长分布。需登录创作者中心、需奇匠等级解锁。 |
| **「这 10 次里多少次胜利」** | ❌ **官方无解**。胜负是外围系统的结算状态，只以段位积分/成就形式留在游戏内，无任何 HTTP 接口。 |
| **「玩家本人看到自己在这个奇域的历史」** | ❌ **官方无解**（游戏内无游玩历史 UI，2025-10 起就有玩家反馈）。唯一可行解 = 你作为作者用 **Lv4 局内存档** 自己存战绩 + 关卡内 UI 展示。 |

---

## 9. 可复现的取数步骤

1. 浏览器打开创作者中心 → 左侧「数据中心」→ 进入你的奇域详情页
2. F12 → Network → 过滤 `api-micreator` → 复制 `data/get_stage_detail` 的请求 URL 与 Cookie
3. 用 `curl` / 任意 HTTP 客户端重放，即可拿到 JSON（`retcode=0`）
4. 想看趋势就翻 `trend_data[].daily_stats`，想看分布就翻图表数据字段

（同目录 `probe_micreator.py` 已可跑 `creator/homepage` 自检；把 `data/get_stage_list`、`data/get_stage_detail`
加进它的 `KNOWN` 列表即可直接复用。）

---

# 【补充 5】令牌持久性分析 + `user_played_time` 终于验证（2026-09-27）

## 1. 令牌结构实测：有效期**不在**令牌里

把 `cookie_token_v2` / `ltoken_v2` 拆开看：

```
v2_ <148 字符 base64> .CAE=
     └─ base64url 解码 → 110 字节高熵密文（hex 头 6751e59c3912… / d773f5e56a66…）
        ⇒ 加密载荷，无明文、无时间戳、无可读结构
.CAE= → base64 解码 = 08 01（protobuf 风格 field1/varint=1，仅是版本标记位）
```

⇒ **过期时间完全在服务端 session 表**，客户端无法自证过期。
浏览器里看到的 `Max-Age=31536000`（1 年）只是「这个 cookie 先别删」，**不等于「令牌保证有效一年」**，
也不等于「一年后就作废」——两者是不同的东西。

## 2. 为什么这么持久

| 原因 | 说明 |
|---|---|
| 设计模型 | 米哈游用的是**长期 bearer 凭据**，不是 OAuth2 的 access(短)+refresh(长) 分离。签发一次，靠服务端不主动吊销来维持。`ltoken` 名字里的 **l 就是 long-lived** |
| 无轮换 | 没有 refresh 轮换机制，令牌值长期不变 |
| 商业动机 | 米游社签到 / 米游币 / 每日任务生态，官方事实上容忍长期脚本化凭据（MihoyoBBSTools 等）。频繁掉登录会毁掉签到连续性 |
| 官方不公布 | UIGF（社区权威文档）里**唯一明确写了有效期的只有 `login_ticket` = 30 分钟**（中间票据，用于换 stoken/ltoken）。`ltoken`/`ltoken_v2`/`stoken` 只写了「**修改米游社账号密码后会变化**」；`cookie_token_v2` 连有效期都没提 |

## 3. 扫码登录的令牌，持久性如何 —— 先分清两种「扫码」

**A. 米游社 App 扫码登录网页 / 第三方工具**（多数情况指这个）
- 签发的是**同一套 v2 凭据**：`stoken_v2`+`mid`+`stuid`、`ltoken_v2`、`cookie_token_v2`
- 社区工具 README 原话：「无需短信验证、无需 Geetest 滑块，**最稳定的登录方式**」
- **持久性与密码登录完全相同** —— 扫码只是「让已登录的手机 App 给新设备签发票据」，**不改变令牌等级和寿命**
- ⇒ **扫码 ≠ 更短命，也 ≠ 更安全。它只规避了短信/滑块。**

**B. 原神 PC 客户端扫码登录游戏**
- 走游戏侧流程，签发 `game_token` → 区服票据（`e_hk4e_token` 那类）
- 属**游戏会话票据**，跟随客户端「记住登录状态」，换设备/清客户端缓存即失效，**比 web cookie 短**
- 不会给你 web 的 `cookie_token_v2`

## 4. 真正会让它失效的条件（按可靠度排序）

1. **修改米游社密码** → 全量变化（UIGF 明确，最可靠）
2. 账号安全页 **「退出全部登录设备」** → 服务端吊销
3. 主动「退出登录」
4. 改绑手机 / 邮箱
5. 风控触发（异地 IP、高频、异常 `DEVICEFP`）
6. 服务端不定期轮换（无公开周期）

❌ **不会**让它失效：关浏览器、重启、清缓存。
⚠️ **修正上一节的措辞**：「清除浏览器 Cookie 让令牌失效」严格说只让**这台机器**没了本地 cookie，
**服务端 session 还在，令牌值在别的设备上照样能用**。
⇒ 令牌值已泄露时，**必须走改密码或「退出全部登录设备」**，那才是服务端吊销。

## 5. `user_played_time` —— 之前未验证的部分，现已补上

之前用 mihoyo.com 的 Cookie 打 `bbs-api.miyoushe.com`，因**跨域 Cookie 不发送**导致 `uid=0`，不能算结论。
这次拿到正确域（`miyoushe.com`）的 Cookie，实测：

- 令牌存活验证：`GET bbs-api.miyoushe.com/user/wapi/getUserFullInfo?gids=2` → `retcode=0`，uid `361655932`
- `POST .../level/full/info`（`level_id=24356922817`「琵琶曲」，真实登录态）：

| 字段 | 值 |
|---|---|
| `user_played_time` | **0** |
| `is_fav` | `false` |
| `hot_score` | 7 |
| `good_rate` | `--` |
| `play_type` | 动作冒险 |
| `limit_play_num_min/max` | 1 / 1 |

⇒ 域名不匹配的干扰因素已排除，**0 是真登录态下的真实值**。
单点数据不足以判定该字段已废弃，但足以确认：**即使登录了，玩家侧也只能拿到一个计数标量，拿不到任何游玩历史明细**。

## 6. Cookie 各字段角色

| 字段 | 角色 |
|---|---|
| `cookie_token_v2` / `ltoken_v2` | 核心凭据（长期） |
| `ltmid_v2` / `account_mid_v2` | 米哈游 ID（mid），搭配 ltoken_v2 用 |
| `ltuid_v2` / `account_id_v2` / `account_id` / `ltuid` | 米游社 UID `361655932`（≠ 原神 UID `261958214`，同通行证下不同游戏） |
| `_MHYUUID` / `x-rpc-device_id` | 设备 ID |
| `DEVICEFP` / `DEVICEFP_SEED_*` | 设备指纹（长期不变，风控关联项） |
| `MIHOYO_LOGIN_PLATFORM_LIFECYCLE_ID` | 登录生命周期标记 |
| `ds` 头 | **每请求现算**（时间戳+随机数+MD5），是反爬签名，与令牌寿命无关 |

⚠️ mihoyo.com 与 miyoushe.com 是**两个注册域**，cookie jar 分开；
但通行证签发的**令牌值本身是同一份**，只是分别写入两个域 —— 这解释了 `e_hk4e_token` 只出现在 mihoyo.com。
