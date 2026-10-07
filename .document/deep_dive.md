# PC-CAP4 收尾深挖报告（千星奇域 UGC · 离线复分析）

> 数据源：`pc_20260928_165742.flows`（453 flow，全部 HTTPFlow）＋ `capture/ugc_capture.flows` 交叉验证。
> 方式：**纯离线**读文件 + protobuf wire 解码。未发起任何网络请求，未改动任何系统设置。
> 生成时间：2026-09-28。脚本：`deep_scan.py / deep_a.py / deep_a2.py / deep_b*.py / deep_c*.py / deep_b9.py`

---

## 一、结论先行

1. **size 上限：未观测到 >20 的值。** 两份抓包共 14 次带 cursor 的评论分页请求（hots 9 + floor 5），`cursor.f2` **恒为 20**，客户端硬编码；游戏内没有暴露"每页 N 条"的操作，因此单靠现有流量无法证明服务端是否接受 50/100。
2. **★ `levels/detail` 一个请求就返回"关卡基本信息 + 前 10 条评论"。** 响应 `f4/f8/f1` 是 repeated 评论数组，实测 10 条（猛弓）、3 条（Bad Apple）、3 条（琵琶曲）——即 `min(10, 评论总数)`；且这 10 条与 `comment/hots`(sort=1, offset=0) 返回的**前 10 条完全同一集合**（10/10 命中，仅顺序被重排）。→ "一屏展示关卡 + 最新评论"**成立，且只需 1 个请求**；只有要 11 条以后才需要 `comment/hots` 翻页。
3. **`levels/detail` 同时给出评论总数**（`f4/f8/f2` = 229 / 3 / 3），产品侧列表页可以直接显示"N 条评论"而不用额外请求。
4. **`level_rec/hot_list` 是批量关卡信息源，价值高于 detail 遍历**：一次返回 Long 榜 20 条 / Short 榜 47 条（共 67 条），每条含 level_id、关卡名、封面 URL、简介、标签码数组、模式码、游玩人数（`f2`，降序即榜单序）、万分制评分（`f3`）。→ 奇域聚合类产品的"首页/热度榜"可以 **2 个请求装满 67 个卡片**。
5. **任务 C 证伪："长连接"不是长连接。** 全量 453 个 flow 类型统计 `{'HTTPFlow': 453}`，**0 个 WebSocket / TCP / UDP flow**。`cngfdispatch` / `dispatchcnglobal` 是普通 HTTP/1.1 GET 一次性请求（米哈游 dispatch 服务器寻址接口），响应是 base64；`query_region_list` 可解出明文 protobuf（`cn_gf01 / 天空岛 / DEV_PUBLIC / https://cngfdispatch.yuanshen.com/query_cur_region`），`query_cur_region` 为 `{"content","sign"}` 包裹的 6400 字节高熵密文（熵 7.97 bit/byte），**协议未解、且与 UGC 数据无关，没有关卡热度推送可用**。

---

## 二、任务 A：size 上限观测结果

### 2.1 观测到的全部 cursor（PC 抓包，11 次）

| path | 次数 | `cursor.f1` offset 观测值 | `cursor.f2` size | `cursor.f3` sort |
|---|---|---|---|---|
| `comment/hots` | 6 | 0, 20, 40, 60, 80（sort=1）+ 0（sort=3） | **全部 20** | 1 ×5、3 ×1 |
| `comment/floor` | 5 | 0 | **全部 20** | 4 ×5 |
| `comment/user` | 3 | — 无 cursor | — | — |
| `comment/like` | 5 | — 无 cursor | — | — |
| `comment/dislike` | 1 | — | — | — |
| `comment/edit` | 1 | — | — | — |

### 2.2 跨文件交叉验证（`deep_a2.py`，扫全部 4 个 .flows）

| 文件 | 带 cursor 的评论请求 | size 取值分布 | 观测到的最大 size |
|---|---|---|---|
| `capture/ugc_capture.flows` | hots 3 | `{"20": 3}` | **20** |
| `pccap/pc_20260928_165742.flows` | hots 6 + floor 5 | `{"20": 11}` | **20** |
| `capture/chrome.flows` | 0 | — | — |
| `capture/mys.flows` | 0 | — | — |
| **合计** | **hots 9 + floor 5 = 14 次分页请求** | **`{"20": 14}`** | **20** |

`cursor.f1`(offset) 观测值 = {0, 20, 40, 60, 80}，步进严格 = size = 20，说明客户端用 `offset += size` 自增翻页，`comment/hots` 每次返回的 `f4/f2/f1` 就是"下一页 offset"（实测 20→40→60→80→100）。

### 2.3 结论与诚实声明

- **未观测到任何 size ≠ 20 的请求，因此上限未知。** 不能据此断言上限就是 20，也不能断言它可调大。
- 请求体只有 40/50 字节、cursor 为 `map<string,...>` 风格（offset 与 sort 是 **字符串**，size 是 **varint**），没有任何"最大页长"回显字段，响应侧也无 `page_size` 校验痕迹 —— 服务端是否会静默截断到 20，从现有流量看不出来。
- **需要用户在游戏内操作才能测出**（本代理无 token、且红线禁止代发请求）：
  1. 打开一个**评论数 ≥ 200** 的关卡评论页（例如 `7027512957`，229 条），把评论列表**一次性滑到底**再截图 —— 若 UI 存在"加载更多每次 >20 条"或"每页条数"选项，可覆盖 size；
  2. 或在游戏内**切换排序 tab（最热/最新）后连续快速翻页 ≥ 6 页**，观察 offset 是否出现非 20 步进（比如 50）；
  3. 真正的定论需要一次**带抓包的对照实验**：改包（mitmproxy `request` 钩子里把 `cursor.f2` 改成 50/100）后看返回条数是否随之变化 —— 属于主动探测，本阶段未做（token 已失效、红线禁止发请求）。

---

## 三、任务 B：`levels/detail` 字段结构 + 与评论的关联

### 3.1 请求体

```
f1 = level_id        (varint)     例 7027512957
f2 = 221             (varint)     ★本代理新发现：恒为 221（与 comment/edit 的 f6=221 同值，疑为客户端/协议版本号）
f3 = "zh-cn"         (str)
f5 = "<ms>_<seq>"    (str)        nonce
```
实测 3 个不同关卡：`7027512957`（元素战争：猛弓）、`24384250074`（Bad Apple 完整版）、`24356922817`（琵琶曲，用户自己做的关卡）。
响应大小 8911–8918 B（评论多的关卡）/ 2145 B / 1482 B（评论 3 条的关卡）。

### 3.2 响应骨架（envelope：`f2="success"`、`f3=nonce`、`f4=payload`）

```
f4                                    关卡详情载荷
├─ f1  varint   level_id                                 7027512957
├─ f2            ★统计块（见 3.3）
├─ f4            ★关卡元信息块（见 3.4）
├─ f5            {f1=level_id, f3=1}  自身引用/状态位
├─ f8            ★评论容器（见 3.5）
│   ├─ f1  msg ×N   ← repeated，评论对象（最多 10 条）
│   ├─ f2  varint   评论总数（229 / 3 / 3）
│   └─ f3|f4 varint 只出现在有互动历史的关卡（值=1，语义未证实）
└─ f9            ★作者块 {f1=uid, f3=昵称, f4=头像{f1,f4,f5,f6}}
```

### 3.3 `f4/f2` 统计块（8 个 varint，含义为**推断**）

| 字段 | 猛弓 7027512957 | Bad Apple 24384250074 | 琵琶曲 24356922817 | 推断依据 |
|---|---|---|---|---|
| `f1` | 7027512957 | 24384250074 | 24356922817 | = level_id（确证） |
| `f2` | 679 | 260 | 73 | 互动计数类，未证实 |
| `f3` | 6797 | **10000** | **10000** | 小样本关卡撞到 **10000 上限** → 万分制评分/好评率 |
| `f4` | 419 | 125 | 74 | 与 f2 同量级、略大，互动计数类 |
| `f5` | 1 | 1 | 1 | 状态位 |
| `f6` | **212663** | 260 | 73 | 与 `level_rec/hot_list` 榜首的 `f2`(209394) 同量级 → **游玩人数**（最可信的一条） |
| `f7` | 1 | 1 | **缺失** | 可选状态位 |
| `f8` | 6667 | **10000** | **10000** | 同 f3，另一路万分制分（疑热度分/评分） |

⚠️ **诚实声明**：除 `f1`、`f6` 外均为"量级 + 上限截断"推断，**没有字段名可对照**（在日志上报 JSON 里反查 `212663/6797/6667` 只命中 msgId 里的时间戳碎片，无业务字段名）。要定名必须拿游戏 UI 上显示的"点赞数/收藏数/游玩人数/评分"和这 8 个数一一对一遍照，属用户操作。

### 3.4 `f4/f4` 关卡元信息（这就是聚合产品要的字段）

真实样本（`level_id=7027512957`）：

| 字段 | 类型 | 真实值（截断） | 判读 |
|---|---|---|---|
| `f1` | varint | `7027512957` | 关卡 ID |
| `f2` | str | `元素战争：猛弓` | **关卡名** |
| `f3` | msg | `{f1="58f2314c1902407eb6eeecdf10a91b49", f2="https://ugc-upload.mihoyo.com/ugcprodgf/image/cn_gf01/54030801005094/20260108/fc49cd21-… "}` | **封面（hash + CDN 直链，可直接 `<img>`）** |
| `f5` | str | `战斗操作：\n①射击：长按普攻…②手雷/技能…③刺刀…④换弹…⑤商店…\n职业区分：①凝霜：冰狙击手…` | **玩法说明/长简介（带换行）** |
| `f6` | str ×3 | `30002`, `30005`, `30010` | **标签码数组**（repeated） |
| `f7` | str | `20007` | 模式/玩法码（单值；hot_list 里出现 20001/20004/20005/20006/20016/20019/20026） |
| `f8` | varint | `2` | 状态位 |
| `f9` | msg ×4 | `{f1=hash, f2=https://ugc-upload.mihoyo.com/…}` ×4 | **截图/展示图集（repeated，4 张）** |
| `f10` | msg | `{f1="c07f4dbcd74b71f094246632b68f0302", f2="https://ugc-upload.mihoyo.com/vod-4ec0e6/…/00785a4cf21a…-19b", f3={f1="525f1f07…", f2="…/snapshots/normal/548FACFD-…"}}` | **宣传视频（vod 直链 + 视频封面快照）** |
| `f15`/`f16` | str | `zh-cn` ×2 | 语言 |
| `f17` | str | `《猛弓》为第三人称死斗占点玩法。第一准备阶段…率先获得40积分或者时间结束时击积分最多的一方获胜！` | **关卡简介（另一段，比 f5 短）** |
| `f18` | str ×3 | `80001`, `80002`, `80003` | 分类/端码数组 |
| `f19` | varint | `2` | 状态位 |
| `f22` | varint | `1761120737` | **发布时间（unix 秒 → 2025-10-22）** |
| `f23` | varint | `2` | 状态位 |

三关卡字段可用性对照（证明哪些是 optional）：

| 字段 | 猛弓 | Bad Apple | 琵琶曲 | 结论 |
|---|---|---|---|---|
| `f3` 封面 | ✅ | ✅ | ✅ | 必有 |
| `f5` 玩法说明 | ✅ | ✅ | ✅(`逐像素复刻`) | 必有 |
| `f6` 标签码 | ✅ ×3 | ✅ ×3 | **缺失** | 可选 |
| `f9` 图集 | ✅ ×4 | ✅ ×2 | **缺失** | 可选，数量不定 |
| `f10` 视频 | ✅ | **缺失** | **缺失** | 可选（仅 1/3 关卡有） |
| `f17` 简介 | ✅ | ✅ | **缺失** | 可选 |
| `f22` 发布时间 | ✅ `1761120737` | ✅ `1790309063` | ✅ `1790417421` | 必有 |

### 3.5 评论容器 `f4/f8` —— ★ 本次最大增量

`f4/f8` 的 wire 顺序（原样）：

```
level 7027512957  : f1(msg) ×10, f2=229,      f3=1
level 24384250074 : f1(msg) ×3,  f2=3
level 24356922817 : f1(msg) ×3,  f2=3,        f4=1
```
→ **`f8/f1` = repeated 评论数组（上限 10），`f8/f2` = 评论总数**。

内嵌 10 条与 `comment/hots` 的位置对照（`deep_b4.py` 实测）：

| detail 内嵌序 | comment_id | 点赞 | 出现在 hots 的位置 |
|---|---|---|---|
| 0 | 1985009515208601600 | 1575 | sort1 @off0 **[0]** |
| 1 | 1987075746400706560 | 1680 | sort1 @off0 **[3]** |
| 2 | 1981354363406606336 | 531 | sort1 @off0 **[5]** |
| 3 | 1982829831527772160 | 1101 | sort1 @off0 **[1]** |
| 4 | 1983804860419678208 | 1238 | sort1 @off0 **[2]** |
| 5 | 1981540811737284608 | 659 | sort1 @off0 **[4]** |
| 6 | 1983901161472380928 | 1272 | sort1 @off0 **[6]** |
| 7 | 1983144440730841088 | 1136 | sort1 @off0 **[7]** |
| 8 | 1983851772393402368 | 1249 | sort1 @off0 **[8]** |
| 9 | 1984242009598660608 | 1338 | sort1 @off0 **[9]** |

**10/10 全部命中 hots 第 1 页的前 10 个下标（集合相同、顺序重排，前 6 条被洗牌、后 4 条保持）**。评论对象字段与 `comment/hots` 完全同构（`f1`=cid, `f2`=正文, `f3`=点赞数, `f4`=作者{f1=uid,f2=昵称,f3=头像}, `f5`, `f7`, `f8`, `f9`=时间"YYYY-MM-DD HH:MM:SS", `f13`, `f21`）。

真实样本（detail 内嵌第 1 条，可直接给前端用）：

```json
{"comment_id": 1985009515208601600,
 "content": "有bug,击杀后出现一个白色的页面上面写着：原神，__。建议删掉攀爬，打着打着突然爬上墙了很难受，希望换弹时能移动不然很难受，不知道能不能做出来右键瞄准",
 "like_cnt": 1575, "author_uid": 239382384, "author_nick": "没名字",
 "time": "2025-11-02 23:42:03", "f5": 1, "f7": 35, "f8": 1, "f13": 1, "f21": 1}
```

### 3.6 顺带：`level_rec/hot_list`（批量关卡信息，`deep_b9.py` 全量 67 条）

```
REQ: f1=1, f2="zh-cn", f3=<device_id 53hex>, f4=4, f5=页码(1/2), f7="Long"|"Short"
RESP: f2="success" f3="Long"|"Short" f4={f1 ×N 条目, f3=1}
      条目 = {f1=关卡元信息(与 detail 的 f4/f4 同构), f2=游玩人数, f3=万分制评分, f5=1, f6=str[] }
```

| 榜 | 条目数 | 前 3 名（level_id / 名称 / f2 / f3） |
|---|---|---|
| Long | 20 | 24339714898 `千星木桩·总伤秒伤dps` 209394 / 9397；33027477031 `模拟城市生活2-可存档` 110473 / 8923；19902407509 `原神moba降临者峡谷` 74660 / 5604 |
| Short | 47 | 45694132064 `轰鸣木桩:DPS伤害测试` 1513945 / 9621；41615708198 `全都可以消完2` 232505 / 9404；15641819447 `2048经典版` 127899 / 9747 |

`f2` 严格降序 = 榜单序 → **佐证 `f2` 就是热度/游玩量口径**。注意 `Long`/`Short` 是**关卡时长两榜**，请求里 `f5` 分别是 1/2（本样本各只取了第 1 页）。

### 3.7 顺带：`levels/game_records`（对"游玩记录工具"直接有用）

```
REQ : f1=level_id, f2=1, f3="zh-cn", f5="1/<level_id>"
RESP: 未玩过 → f4 空 bytes（猛弓/Bad Apple，25-26 B）
      玩过   → f4/f1 = {f1=1790502926, f2=3}（琵琶曲，54 B）★游玩记录 repeated
```
即 **`game_records` 返回"我在该关卡的每一局记录（时间戳 + 某种计数）"**，与 detail 的 `f4/f5` 配套；无评论/无数据关卡返回空，可用于"我玩过的关卡"判定。

### 3.8 对产品设计的判定

| 问题 | 答案 |
|---|---|
| 能否一屏展示"关卡卡片 + 前 N 条评论"？ | **能，1 个 `levels/detail` 请求**：关卡名/封面/简介/标签/图集/视频/发布时间/作者 + 统计数 + 评论总数 + 前 10 条评论（含作者昵称头像、点赞数、时间）。 |
| 要 20 条以上评论？ | 需要 `comment/hots` 翻页（offset 步进 20）。 |
| 首页/榜单要几十个关卡卡片？ | 用 `level_rec/hot_list`，2 个请求 = 67 个卡片，但**不含评论**，评论仍要逐关 `levels/detail`。 |
| 排序语义可信吗？ | **不可全信**：`comment/hots` sort=1 的 5 页里只有 off=40/60 两页"点赞严格降序"，其余页时间与点赞都不单调；sort=3 单页严格降序且 `next_cursor.f1="2088"` 是**上一页末位点赞数**（不是 offset+20），说明 sort=3 是"分数游标"实现。见 §3.9。 |
| 翻页会重复/漏吗？ | 本次 5 页 100 条 **0 重复 0 缺失**（offset 连续、100 条唯一）。 |

### 3.9 ★ 与主代理既有结论的偏差（不修改 UGC_CAPABILITY.md，仅在此登记）

- 主代理结论：`sort=1 时间正序（旧→新）`、`sort=3 时间倒序`。**本次实测偏差**：
  - sort=1 各页 **时间都不单调**（例如 off=0 页时间跨度 2025-10-23 → 2026-02-10、off=20 页跨到 2026-07-09），仅 off=40/60 两页"点赞降序"成立；
  - sort=3 页内**点赞严格降序**（2245→2089），且其游标 `f1="2088"` 是分数而非 offset。
  - 合理解释是 sort=1 走"热度算法（含加权/随机）"，但**样本只有 1 个关卡 × 5 页，不足以定论**。建议产品层不要依赖服务端顺序，改为拉全量后客户端排序。

---

## 四、任务 C：dispatch 长连接协议观测

### 4.1 事实：根本不存在长连接

```
全量 flow 类型统计（deep_c2.py）: {'HTTPFlow': 453}   ← WebSocketFlow / TCPFlow / UDPFlow 均为 0
```

| # | host | 请求 | HTTP 版本 | 状态 | 请求体 | 响应体 |
|---|---|---|---|---|---|---|
| 396 | `dispatchcnglobal.yuanshen.com` | `GET /query_region_list?version=CNRELWin7.1.0&lang=2&platform=3&binary=1&time=949&channel_id=1&sub_channel_id=1` | HTTP/1.1 | 200 | 0 B | 2980 B |
| 409 | `cngfdispatch.yuanshen.com` | `GET /query_cur_region?...&account_type=1&dispatchSeed=dfa443553f36a383&key_id=4&aid=361655932` | HTTP/1.1 | 200 | 0 B | 8905 B |
| 432 | `cngfdispatch.yuanshen.com` | 同上（`aid=379733842`, `time=153`） | HTTP/1.1 | 200 | 0 B | 8905 B |

请求头（★头名与长度保留，值非凭据故原样列出）：`Host` / `User-Agent: UnityPlayer/2017.4.3…`(65B) / `Accept: */*` / `Accept-Encoding: identity` / `Content-Type: application/x-www-form-urlencoded` / `X-Unity-Version: 2017.4.30f1`。
响应头：`Date` / `Content-Type: text/html; charset=UTF-8` / `Content-Length` / **`Connection: keep-alive`** / `Vary` /（`query_cur_region` 另有 `Set-Cookie: aliyungf_tc=8745e18d…`，94B，阿里云 GF 反爬 cookie，已截断）。
**`Connection: keep-alive` 是它被误判为"长连接"的原因**——只是复用了 TCP，请求本身是一次性 GET，无任何服务端推送帧。

### 4.2 `query_region_list`：可解（明文 protobuf，base64 包裹）

```
base64 → 2234 B，protobuf:
f2 = msg ×N（RegionInfo）:
   f1 = "cn_gf01"                                        ← 区服代号（千星奇域/原神 CN GF01）
   f2 = "天空岛"                                          ← 区服显示名
   f3 = "DEV_PUBLIC"                                      ← 环境标签
   f4 = "https://cngfdispatch.yuanshen.com/query_cur_region"  ← 下一跳地址
f5 = msg(len 2076) 内为高熵内容（f8=i32 274870883 等），未能一致解成结构
```
明文片段：`cn_gf01`、`DEV_PUBLIC`、`https://cngfdispatch.yuanshen.com/query_cur_region`。
→ 这是**区服寻址表**，不是数据推送。

### 4.3 `query_cur_region`：**加密，协议未解**

```
{"content": "<8536 字符 base64>", "sign": "..."}
base64 解出 6400 字节
  · 熵 = 7.97 bit/byte，唯一字节值 256，NUL 极少   → 密文/压缩，非明文 protobuf
  · 长度恰为 6400 = 64×100                          → 疑似分组密码（RSA 混合加密 + AES）
  · protobuf 解码立刻 bad_wt / 伪字段号(1193, 216537) → 不是 protobuf
  · 两次响应同长度、头部完全不同
  · URL 参数含 key_id=4、dispatchSeed、aid（米哈游 dispatch 已知的密钥序号/种子）
```

### 4.4 判定与可用性

- **是不是 protobuf**：`query_region_list` 是（明文）；`query_cur_region` **不是**，是 `{"content","sign"}` 包裹的高熵密文，**离线无法解码，协议未解**。
- **有没有可利用的推送（如关卡热度实时更新）**：**没有**。两者都是游戏启动阶段的服务器调度/寻址接口，一次性 GET、无双向通道、无 payload 与 UGC 业务数据相关。关卡热度实时数据只能走 `level_rec/hot_list`（业务网关）轮询，不是推送。
- 本报告不对密文做密钥破解或重放尝试（红线：不发网络请求）。

---

## 五、遗留与诚实声明

1. **size 上限仍是未知数**（任务 A）。14 次分页请求 size 恒为 20，是**客户端硬编码**的结果，不是服务端上限的证明。要拿这个数，必须在游戏内做对照实验或主动改包探测；本代理无 token、被禁止发请求，**未编造任何上限值**。
2. **`levels/detail` 统计块 8 个字段只有 2 个可判读**（`f1`=level_id 确证；`f6`=游玩人数为强推断）。其余（`f2/f3/f4/f8`）为"万分制评分/互动计数"推断，依据是三关卡横向对照里 `f3/f8` 撞 10000 上限 + `hot_list.f2` 降序佐证，**没有字段名证据**（已尝试从日志上报 JSON 反查字段名，未命中业务字段）。
3. **样本量偏小**：`levels/detail` 仅 3 个关卡、`comment/hots` 仅 1 个关卡（7027512957）的 5 页、`hot_list` 仅第 1 页各一次、`comment/floor` 仅 5 次。所有"排序语义/字段可选性"结论的置信度受此限制；§3.9 的偏差登记是提醒下游不要把 sort=1 当"时间正序"用。
4. **`comment/floor` 的 `cursor.f3=4` 与 detail 的 `f4/f8/f3|f4` 语义未证实**，保留为 unknown。
5. **任务 C 未解部分**：`query_cur_region` 密文（6400 B，熵 7.97）与 `query_region_list` 的 `f5` 子块（2076 B）结构未解，如实记录为"协议未解"。
6. 全程 **0 次网络请求、0 次系统设置改动、0 次 git 操作**；未触碰游戏进程 PID 21092，未启动 mitmdump。唯一"凭据形态"外部数据是 `Set-Cookie: aliyungf_tc=…`（94B，已截断打码）与 `dispatchSeed`，均为一次性会话参数，无复用价值。
7. 本次输出文件：`deep_scan.py / deep_a.py / deep_a2.py / deep_b.py / deep_b2.py / deep_b3.py / deep_b4.py / deep_b5.py / deep_b6.py / deep_b7.py / deep_b8.py / deep_b9.py / deep_c.py / deep_c2.py / deep_c3.py` 与同名 `.json/.txt` 产物、`deep_dive.md`、`deep_result.json`、`.task/progress/PC-CAP4.md`。**未修改** `UGC_CAPABILITY.md` / `PC_CLIENT_API.md` / `pc_cap_result.json` / `pccap2_result.json` / 既有 `.py` / flows / `comment.json`。
