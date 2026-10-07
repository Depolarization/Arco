# Octavia 开源项目技术调研 · 与 GIMW 能力矩阵对照

> 调研对象：`D:\Agent\github\octavia-main`（kj415j45/octavia，MIT 风格开源，Cloudflare Workers + D1）
> 调研时间：2026-09-29｜调研方式：**逐文件精读全部 14 个 TS 源文件 + schema.sql + 13 个 migration + openapi.json + wrangler.jsonc**
> 结论先行：**接口层面没有超出我们的能力矩阵；原理层面有 5 项我们尚未掌握的工程做法，值得本地化吸收。**

---

## 一、项目概况

| 项 | 值 |
|---|---|
| 形态 | Cloudflare Workers（边缘函数）+ D1（SQLite）+ KV + Analytics Engine |
| 代码量 | 14 个 `.ts`，核心约 **1,500 行**（不含 `worker-configuration.d.ts` 类型声明） |
| 对外 API | **3 个公开**：`/api/stage`、`/api/search/stage`、`/api/author`；另有 `/api/activity`、`/api/status`、`/api/bonus`、`/api/maintain` |
| 定时任务 | `* * * * *`（每分钟滚动刷新 5 条缓存）、`*/35 * * * *`（每 35 分钟同步活动关卡列表） |
| 前端 | 8 个静态 HTML（index / author / award / database / maintain / settings / status / tools） |
| 定位 | **奇域元数据索引 + 搜索服务**（比 GIMW 窄得多） |

---

## 二、数据源清单（穷举，只有 2 个）

### 2.1 `level/full/info`（唯一业务数据源）

```ts
// src/octavia.ts:25-51
protected getEndpoint(region: Regions) {
  case Regions.CN_GF: case Regions.CN_BILI:
    return 'https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info';
  case Regions.CN_CHT: case Regions.GLB_NA: case Regions.GLB_EU: case Regions.GLB_AS:
    return 'https://bbs-api-os.hoyolab.com/community/ugc_community/web/api/level/full/info';
}

const payload = {
  region, level_id: stageId,
  agg_req_list: [{api_name:'level_detail'},{api_name:'developer_info'},
                 {api_name:'reply_card'},{api_name:'config'}],
};
```

**请求头**（`src/octavia.ts:206-215`）：
```
User-Agent: Octavia/1.0.0 (kj415j45/octavia)
Content-Type: application/json
X-Rpc-Language: zh-cn
超时: AbortSignal.timeout(3000)
```

🔴 **关键事实：无 Cookie、无登录、无任何签名** —— 与我们实测一致（匿名 `retcode=0`）。
⇒ **我们完全可以用自己的代码复现，不需要请求任何第三方服务器。**

### 2.2 `contest_level_list`（活动关卡列表，用于批量拿 guid）

```ts
// src/schedule/activity_stage_list.ts:46-51
GET https://hk4e-api.mihoyo.com/event/{ACTIVITY_EVENT_ID}/contest_level_list
    ?game_biz=hk4e_cn&lang=zh-cn&region=cn_gf01&cursor={cursor}&sort=0
// 当前活动：ACTIVITY_EVENT_ID = 'e20260923contribution'（写死在代码里，活动变更需手工改）
// 响应：data.items[] = { guid, first_online_time }、data.is_end、data.next_cursor
// 按 first_online_time 降序翻页，直到追上上次已知时间戳或 is_end
```

⇒ 与我们 09-27 记录的接口**完全一致**，无新信息。

### 2.3 数据源总表

| 数据源 | Octavia 是否用 | GIMW 是否已知 |
|---|---|---|
| `level/full/info` | ✅ 唯一业务源 | ✅ 已实测 |
| `contest_level_list` | ✅ 活动种子 | ✅ 已记录 |
| `reply/list`（评论内容） | ❌ **只用 `reply_card.reply_count` 计数** | ✅ 已实测（核心） |
| 创作者中心 `kolugc_hch/*` | ❌ | ✅ 22 读端点 |
| 游戏端 `ugc_gateway/*` | ❌ | ✅ 31 端点 |
| 观测枢 `ys_obc/*` | ❌ | ✅ 728 词条 |
| Octavia 自己的 `/api/search/stage` | 是（**自建 DB LIKE 搜索**，非官方接口） | — |

> 🔴 **结论：Octavia 的接口集合是我们能力矩阵的真子集。**

---

## 三、结论：是否有超出能力矩阵的功能？

### 3.1 接口层面 —— **没有**

它只用了 `level/full/info` + `contest_level_list`，两个我们都已经实测过。

### 3.2 原理层面 —— **有 5 项我们没有**

| # | 项 | 价值 |
|---|---|---|
| A | **GUID ↔ UID ↔ 区服 双向映射**（纯离线） | ★★★★ 拿 stage_id 直接推作者 uid + 区服，零请求 |
| B | **`developer_info` 的版本历史（changelog）** | ★★★★ 官方"关卡更新了什么"数据源，我们从未展开 |
| C | **`mergeVersionInfo`：用轮询时刻反推版本起止时间** | ★★★★ 证明"官方不给时间戳 ⇒ 靠自己轮询补"可行 |
| D | **懒加载 + `rotate_at` 滚动轮询 + 指数退避 + `deleted` 标记** | ★★★★ 后台爬取骨架，可直接照抄 |
| E | **`contest_level_list` 当"批量 guid 种子源"** | ★★★★ 我们记了接口但从未当种子用 |

### 3.3 Octavia 没做的（我们的优势）

- ❌ 不抓评论内容 ⇒ **它的用户看不到任何一条评论**
- ❌ 不做排序自由 ⇒ **没有"按时间看最新评论"**（用户的原始痛点）
- ❌ 不做创作者数据看板
- ❌ 不做游玩记录 / 收藏 / 结算
- ❌ 不做百科图鉴
- ❌ 不做写操作

⇒ **GIMW 与 Octavia 不是竞品关系**：Octavia 是"奇域索引"，GIMW 是"评论与数据的完整视图"。**Octavia 可降级为 GIMW 的"可选种子源/加速层"，且我们自建同构能力后连它都不需要。**

---

## 四、5 项值得吸收的原理（含代码证据）

### A. GUID ↔ UID ↔ 区服 双向映射

```ts
// src/octavia.ts:120-132
public guidToUid(guid: string | BigInt) {
  const GUID_MAGIC_NUMBER = 0x9C2BFB7Bn;
  const value = BigInt(guid.toString());
  const low32 = value & 0xFFFFFFFFn;
  const uid = BigInt.asUintN(32, low32 - GUID_MAGIC_NUMBER);  // ← uint32 回绕
  const seq = value >> 32n;                                    // ← 高 32 位是序号
  return { uid: Number(uid), seq: Number(seq) };
}

// src/octavia.ts:134-163  区服判定（按 uid 位数 + 首位）
uid 长度 10 且以 "18" 开头 → os_asia
uid 长度 9，首位：
  1|2|3 → cn_gf01（官服）  4 → 暂不可用（注释掉）  5 → cn_qd01（B服）
  6 → os_usa   7 → os_euro   8 → os_asia   9 → os_cht
```

**产品价值**：
1. 拿一个 `stage_id` 就能算出**作者的游戏 uid 与区服**，无需请求 ⇒ 作者维度聚合、区服分流、跨服去重
2. `seq`（guid 高 32 位）是**同作者的关卡序号** ⇒ 可按 `seq` 排序展示"该作者的第 N 作"
3. Octavia 的 `/api/author?id=x<游戏uid>` 就是靠 `ingame_uid` 反查实现的

✅ **已独立验证通过（2026-09-30，主代理复算）**：验证脚本 `.agent_work/strategy/verify_guid_uid.py`。
用 **5 组 (guid, uid) 跨 4 个不同作者**的样本对正向验证 + 反向自洽，**零反例**：

| guid | → uid | seq | 依据 |
|---|---|---|---|
| `24356922817` | **261958214** | 5 | 用户自己的关卡「琵琶曲」 |
| `28651890113` | **261958214** | 6 | 用户自己的关卡「心之声」 |
| `45694132064` | **124330981** | 10 | 「轰鸣木桩」作者答疑 |
| `7027512957` | **112417538** | 1 | 「猛弓」作者披荆斩棘的张总 |
| `67308557378` | **263919815** | 15 | 「轻音跑酷」 |

🔴 **本文件早前的手算结论（"魔数或公式需实测校准"）是错的，已作废**。原文如下（**保留作留痕**）：

> ~~验算：`24356922817 & 0xFFFFFFFF = 24356922817`（< 2³²=4294967296？否 —— 24356922817 > 4294967296）
> ⇒ `24356922817 mod 2³² = … = 2882086337`
> `2882086337 - 0x9C2BFB7B(2619608955) = 262477382` ⇒ 得 262477382，**不是** 261958214。
> ⇒ ⚠️ **我的手算与预期不符，说明魔数或公式需实测校准**~~

**错因**：把 `0x9C2BFB7B` 误写成十进制 `2619608955`。
正确换算：`0x9C2BFB7B = `**`2620128123`**（而 `2619608955 = 0x9C240F7B`）。
用正确魔数：`2882086337 − 2620128123 = `**`261958214`** ✅ —— **公式本来就是对的，是换算错了。**

⇒ **结论：魔数与公式可直接采用**（`uid = uint32((guid & 0xFFFFFFFF) − 0x9C2BFB7B)`，`seq = guid >> 32`）。

### B. `developer_info` 的版本历史（changelog）

```ts
// src/octavia.ts:59-91
const developerInfo = resp_map.developer_info.data.developer_news_response;
version: {
  latest: developerInfo.latest_update.version,
  updateInfo: developerInfo.latest_update.content,
  changelog: developerInfo.update_list,        // ← ★ 完整更新日志数组
}
const mysInfo = developerInfo.developer.mys_user_info;   // {aid, nickname, avatar_url}
const hylInfo = developerInfo.developer.hyl_user_info;   // {uid, nickname, avatar_url, pendant}
developerInfo.developer.game_avatar / game_nickname       // 游戏内头像与昵称
```

**产品价值**：这是"**这个奇域更新了什么**"的官方数据源 ⇒ 直接支撑"它更新了吗 / 更新内容是什么"场景，且**匿名可取**。
⇒ 我们 `UGC_CAPABILITY.md` 只记了 `level/full/info` 有 4 个 `api_name`，**没有展开 `developer_info` 的版本历史价值** —— 这是能力矩阵的一个空白点。

### C. `mergeVersionInfo`：用轮询时刻反推版本起止时间

```ts
// src/apis/stage_info.ts:51-133（逻辑摘要）
1. 把「缓存的旧 changelog」与「本次新抓的 changelog」按版本号（去非数字前缀后）合并成 Map
2. 按版本号降序排序
3. 若最新版本条目没有 start_at ⇒ 把「本次轮询时刻 now」记为 start_at，删掉 end_at
4. 并把 changelog 里下一个版本记为 end_at = now
5. 输出归一化后的完整时间轴
```

**产品价值**：官方 changelog **不含时间戳**。Octavia 的做法是**持续轮询 + 用轮询时刻补齐时间轴** ⇒ 与 GIMW 的「趋势时间线」是同一思路，且**证明了可行**。
⇒ GIMW 可直接采用，并做得更好（我们有每日采样，时间粒度更细）。

### D. 懒加载 + `rotate_at` 滚动轮询缓存架构

```ts
// src/global.ts
CACHE_TTL       = 3600      // 1 小时：请求命中缓存的有效期
ROTATE_INTERVAL = 28800     // 8 小时：滚动刷新间隔（8× TTL）
// src/schedule/rotate_stage_cache.ts
ROTATE_BATCH_SIZE = 5       // 每分钟只刷 5 条
MAX_BACKOFF       = 7*24*3600  // 失败最大退避 7 天

// 选取：rotate_at <= now ORDER BY rotate_at ASC LIMIT 5
// 成功：expires_at = now + 3600 ; rotate_at = now + 28800
// 失败：multiplier = 1 + random()*2
//       currentInterval = (rotate_at - oldExpiresAt) * multiplier
//       backoff = clamp(currentInterval, 28800, 604800)
//       若 error 是 StageNotFoundError(-2000431) ⇒ deleted = 1
```

**架构特征**：
- **只有被请求过的 stage 才进缓存并进入轮询队列** ⇒ 不主动枚举全站，成本极低
- 每分钟 5 条 ⇒ 稳态吞吐 = 5 × 60 × 24 = **7,200 次/天**
- **失败随机退避**（防雪崩）+ **下架标记**（`-2000431`）

**产品价值**：这套骨架**可直接照抄到 GIMW 的后台爬取**。区别：Octavia 是"懒加载"，GIMW 需要"**主动播种**"（用户要求主动爬奇域），所以要在其之上加一个**种子发现层**（见 §6）。

### E. `contest_level_list` 当"批量 guid 种子源"

```ts
// src/schedule/activity_stage_list.ts
每 35 分钟：从 cursor='' 开始翻页，直到 (a) is_end / 无 next_cursor，或 (b) first_online_time <= 上次已知最大值
压缩存储：items = [[guid, first_online_time], ...]，按时间降序
```

**产品价值**：这是**官方唯一"一次拿到一批奇域 guid"的入口**（无需登录）。
⇒ GIMW 主动爬取的**第一层种子源**。09-27 我们记录过该接口，但从未把它当种子用 —— 这是遗漏。

### 附：其他小项

| 项 | 内容 |
|---|---|
| `play_cate` 枚举 | `LEVEL_CATE_LONG_TERM`=长线游玩 / `LEVEL_CATE_QUICK_EXPERIENCE`=轻量趣味（我们的 `config_stage_play_type_list` 是 26 种玩法类型，**这是 category 分类，我们没有**） |
| 默认头像黑名单 | 3 个官方默认头像 URL，命中则返回 `null`，避免把默认头像当作者头像展示 |
| `normalizeStageId` | 去掉前导 0 |
| 国际服端点 | `bbs-api-os.hoyolab.com`（我们只测过国服） |
| `status.upstream` 三态 | `true`=上游可用 / `false`=失败 / `null`=超时未知 ⇒ **诚实表达"未知"**，值得学习 |
| 缓存失败不阻断 | 缓存读写失败只记日志，不影响返回结果 |

---

## 五、GIMW 本地化方案（自建，不请求任何第三方服务器）

> 用户指令："Octavia 是完全开源的……我们不要去打别人的服务器，把原理用自己的代码写出来放到本地代码里即可"

### 5.1 不做什么

- ❌ 不调用 `octavia.kj415j45.space` 的任何接口
- ❌ 不依赖任何第三方服务的可用性
- ✅ 只从**米哈游官方域名**取数（与 GIMW 其它数据源同一策略）

### 5.2 本地化清单

| # | 本地化项 | 落点 |
|---|---|---|
| 1 | `level/full/info` 封装（4 个 api_name，含 `developer_info` 版本历史） | `UgcCommunityApi.getFullInfo()` |
| 2 | GUID ↔ UID ↔ 区服 映射 | `StageGuid.kt`（纯函数，**需先实测校准魔数**） |
| 3 | `mergeVersionInfo` 版本时间轴补全 | `VersionTimelineUseCase` |
| 4 | `rotate_at` 滚动轮询 + 指数退避 + `deleted` 标记 | `StageCacheRepository` + WorkManager |
| 5 | `contest_level_list` 种子发现 | `ActivitySeedSource` |
| 6 | 自建搜索（本地 DB 按 name/intro/description LIKE） | `StageSearchRepository` |
| 7 | 国际服端点支持 | `ServerId` 扩展 |

### 5.3 与 Octavia 的差异（GIMW 必须做得更多）

| 维度 | Octavia | GIMW |
|---|---|---|
| 缓存策略 | 懒加载（被请求才抓） | **主动播种 + 滚动刷新** |
| 评论 | 只计数 | ★ **全量抓取 + 任意排序** |
| 数据源 | 1 个 | 4 个（+ 百科） |
| 时间序列 | 仅版本 changelog | ★ 指标 + 评论 + 版本 三线 |
| 写操作 | 无 | v1 无（后续按用户反馈） |
| 部署 | Cloudflare 中心化服务 | **本地 App，无服务端** |

---

## 六、对 GIMW「后台爬奇域」的直接输入

**种子源三层**：

```
L1 活动种子：contest_level_list（官方批量 guid，免登录）      ← 来自 Octavia
L2 推荐扩散：level/recommend（从已知关卡扩散相关推荐）        ← 我们已实测
L3 作者扩散：guid→uid 映射 + level/full/info 作者维度         ← 来自 Octavia（待校准）
```

**每关抓取内容**：

```
level/full/info   → 元数据 + 版本 changelog + 作者 + 热度 + 好评率 + 评论数
reply/list        → 全量评论（含 created_at / like_count / floor_id）★ 高开低走判据
```

**落盘纪律**：JSONL 增量追加；串行间隔 ≥0.35 s；每 N 个增量落盘一次。

**高开低走公式的前置条件**（用户已定："拿到足以支撑判断的奇域作样品再做公式"）：
- 需要**同一关卡的多时间点评论快照** ⇒ 至少两轮采样（间隔 ≥1 天）
- 需要**足够的样本量** ⇒ 候选门槛 `total ≥ 30`（待样本到位后校准）

---

## 七、来源

- 本地只读源码：`D:\Agent\github\octavia-main`（14 个 TS + schema.sql + 13 migrations + openapi.json + wrangler.jsonc）
- 远端：https://github.com/kj415j45/octavia ｜ 线上：https://octavia.kj415j45.space
- 对照基线：`.agent_work/UGC_CAPABILITY.md` v3.6++
