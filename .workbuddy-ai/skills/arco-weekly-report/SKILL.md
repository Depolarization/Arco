---
name: arco-weekly-report
description: 生成 Arco「端外天梯 · 第 N 周战报」图片（1080 宽 PNG）。当需要出周报、更新周报、或自动化每周返图时使用。含数据口径、昵称来源、渲染配方与窗口锚定规则。
---

# Arco 周报生成

> **产物**：`C:/Users/oscur/Desktop/Arco-Windows/周报/周报-<年>W<周>-端外天梯.png`
> （2026-10-29 起周报单独成目录，不再和交付包混在 `Arco-Windows` 根下）
> **口径已定稿**（2026-10-20 用户三轮改稿后确认），**不要自行改动版式或文案**。

## 0. 前置

- **战绩数据** = Supabase（用 `mcp__supabase__execute_sql`），**不要**再用 CSV 快照。
- **昵称数据** = Windows 桌面版本地库（`%APPDATA%\Arco\arco.db`，见 §3）。**不要再 adb 拉安卓真机库**。
- **渲染** = `playwright-core` + **系统 Chrome**（本机 `ms-playwright` 没有 chromium，必须传 `executablePath`）。

> 🔴 **为什么不再连真机**（用户 2026-10-20 裁决）：周报是**无人值守定时任务**，真机未必在线、
> 而且同一台 USB 上常挂着属于别人的设备（Redmi Note 7 由另一个 agent 使用）。
> 桌面版与安卓版共用同一套 Room schema，`profiles` 表里有昵称 + 千星头像，且用户会保持桌面版打开
> ⇒ 本地库持续更新。实测：周报需要的 28 个去重玩家，桌面库覆盖 **26 个（93%）**，天梯前 3 的名字全在。

## 1. 窗口（自然周；2026-10-25 用户裁决，取代「上一次出报时间 → 现在」）

窗口 = **自然周：周一 00:00 +08 → 周日出报时刻**（每周日 22:00 定时出报，对齐自然周）。
锚点存在 `state.json` 的 `last_run_ts`（UTC 秒），语义 = **下一个自然周起点**；
跑完更新为「下周一 00:00 +08」的 UTC 秒，`week_index` +1。期号连续计数（周二试发第 1 周后，本周末=第 2 周）。

⚠️ 历史包袱：首期（2026-10-25）按旧规则用 1791907200 起跑，与周二试发报告有重叠，用户已接受；
2026-10-25 起一律按自然周，窗口起点 = 周一 00:00 +08。

顶部时间由 `build.py` 按 **+08 北京时间**渲染（2026-10-25 修：UTC 渲染会让自然周起点少显示一天）。

## 2. 取数（四条榜单 + 一个总数）

```sql
-- 变量：:ws = 窗口起点, :we = 现在
WITH w AS (
  SELECT * FROM public.arco_matches WHERE play_at >= :ws AND play_at < :we
)
SELECT ...
```

四条榜单的**确定口径**：

| 卡片 | 口径 | 排序 |
|---|---|---|
| 单局击杀 | 窗口内**单场**击杀最高；**每位玩家只取最好的一场**（否则同一人占两行，看起来像榜单坏了） | 击杀降序，同分按死亡升序 |
| 对局数量 | 按 `game_uid` 计窗口内上报行数 | 降序 |
| KD | `sum(kill)/sum(death)`，**不是 KDA**；**窗口内至少 5 局**方可入选 | 降序 |
| 段位天梯 | `arco_ladder_scores` 当前赛季 `visible=1` 的前 3（**服务端口径，非本地推算**） | score 降序 |

**总对局数**（KPI 第一格）= 窗口内 **distinct `play_at`** 的个数 —— 同一场对局被多个同玩者各上报一行，
按行数算会重复，**必须去重**。

⚠️ `kill/death/assist` 存在 `null`（约占 20~30%），击杀榜与 KD 榜只基于有明细的行；
若占比超过 30%，在交付说明里提醒用户。

段位换算用应用同一套表（**不要自创**）：
`TIER_NAME = 初程/新星/中坚/菁英/宗师/巨匠/传奇`，`TIER_BASE = 0/400/800/1300/1800/2400/3000`，
`TIER_MAX = 3/3/4/4/5/5/999`，`star = min((score - base) / 100, max)`。

## 3. 昵称（三级兜底，默认只走第 1 级）

### A · Windows 桌面版本地库（唯一主数据源，默认）

```bash
python assets/profiles_from_desktop.py /d/Agent/tmp/profiles.json
```

- 读 `%APPDATA%\Arco\arco.db`（可用 `ARCO_DESKTOP_DB` 覆盖）的
  `SELECT gameUid, nickname, avatarType, avatarFullKey, avatarThumbKey FROM profiles WHERE nickname 非空`。
- 脚本**只读**（先复制快照再开库，避免桌面版正在写 / WAL 锁），**缺库或读失败一律输出空表并返回 0**，
  由调用方降级，绝不让出图任务炸在这里。
- 🔴 日志纪律：只打印条数，**不打印昵称**（用户数据不进日志）。

### B · 让桌面版自己补（兜底，零凭据、零外部请求）

不另存任何凭据，也不在周报侧复刻 `home_info` 调用 —— **缺口交给桌面版自己填**。
桌面版的登录态由 `AuthManager.ensureFreshToken` 自动续签，始终 usable，且它本来就有两个补拉入口：

| 用户操作 | 代码入口 | 补到谁 |
|---|---|---|
| 打开**天梯榜**页面（等头像加载完） | `LadderViewModel.resolveMissingProfiles` / `ensureProfiles` | 榜上缺资料/资料超 7 天 TTL 的人（批量 25、并发 8） |
| 在**逐局记录**翻到某一天 | `PeerRepository.fetchAndStore(day窗口)` | 那天有公开对局的同玩（每轮上限 20） |

**闭环用法**：
1. 出图前先跑一次覆盖率（下面 C 节脚本带 `--need`），拿到 `gaps=<uid,...>`；
2. 若有缺口，在交付说明里给用户一句：「打开桌面版 → 天梯榜等头像加载完 → 逐局记录翻一遍本期有对局的天」；
3. 用户翻完再跑一次周报即成 100%。**不翻也不阻塞**：缺口按 C 节退回 UID。

> 🔴 实测依据（2026-10-20）：首测桌面库 26/28 命中，缺口 `179432985`、`183957227`；
> 桌面版保持运行一段时间后同口径复测 **28/28、gap=0** —— 两个名字是 app 自己补上的，
> 周报侧一个凭据都没碰。⇒ **不要**再引入 "周报自己存一份 stoken 走 home_info" 的方案
> （可用性差：会过期；安全性差：多一份登录凭据）。

### C · 覆盖率统计与兜底

```bash
# :need = 本期周报需要的 uid 全集（周榜玩家 ∪ 天梯榜玩家，先从 Supabase 查出来写成数组）
python assets/profiles_from_desktop.py /d/Agent/tmp/profiles.json --need /d/Agent/tmp/need.json
#   输出日志：[profiles] need=28 hit=26 gap=2 gaps=179432985,183957227
```

1. 有缺口 ⇒ 按上面 B 节让用户翻两页，翻完重跑；
2. 仍拿不到的，回落 `assets/nick-cache.json`（历史缓存）；
3. 都没有 ⇒ 显示 `UID <game_uid>`，**不要编造名字**。

> 服务端为什么没有昵称：`arco_accounts` 只有 `cloud_uid/game_uid/fetched_at`，`arco_ladder_ranking`
> 只返回 `game_uid/score/updated_at` —— 这是用户 2026-10-19「云端只存 UID」的裁决，不是缺漏。

## 4. 渲染

1. 先写 `week.json`（字段见 `assets/build.py` 顶部）：`week_start / now / week_index / season_name / season_key / matches / top_kill[] / top_count[] / top_kd[] / ladder[]`；
2. `python assets/build.py week.json report.html`（封面图自动 base64 内嵌）；
3. `node assets/shot.js report.html <输出.png>`（viewport 1080、fullPage）。

**版式（已定稿，勿改）**：
- 标题「第 N 周战报」；小字 `YYYY.MM.DD - YYYY.MM.DD · <赛季名> · <赛季版本号>`（**不写应用版本号**）；
- 右上角**无**徽章；
- 三个 KPI：本周对局总数 / 最多对局数 / 最高 KD；
- 四张卡：**单局击杀 / 对局数量 / KD / 段位天梯**，**卡片内不写小字**；
- 单局击杀格式 `K 19 / D4 / A2`；KD 只显示两位小数（`1.89`）；
- 底部**无任何脚注**。

## 5. 自检（不过不许交付）

- [ ] 图片宽 1080，四张卡都有 3 行数据，无 `null`/`NaN`；
- [ ] 总对局数是 distinct `play_at`（不是行数）；
- [ ] KD 全是两位小数；
- [ ] 段位天梯的星数与分数用同一套换算（`score` 反推 `tier/star` 必须与显示一致）；
- [ ] 昵称没有出现 `UID ` 前缀超过 1 个（超过说明 A 源失效，先查桌面版是否在跑 / `ARCO_DESKTOP_DB` 是否指错）；
- [ ] 在交付说明里写一行覆盖率：`桌面库命中 N/M（与上一期持平则说明无需补）`；
- [ ] 临时文件落在 `D:/Agent/tmp`，日志里没有出现任何昵称。
