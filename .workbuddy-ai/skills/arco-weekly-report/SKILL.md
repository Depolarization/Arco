---
name: arco-weekly-report
description: 生成 Arco「端外天梯 · 第 N 周战报」图片（1080 宽 PNG）。当需要出周报、更新周报、或自动化每周返图时使用。含数据口径、昵称来源、渲染配方与窗口锚定规则。
---

# Arco 周报生成

> **产物**：`C:/Users/oscur/Desktop/Arco-Windows/周报-<年>W<周>-端外天梯.png`
> **口径已定稿**（2026-10-20 用户三轮改稿后确认），**不要自行改动版式或文案**。

## 0. 前置

- 数据源 = Supabase（用 `mcp__supabase__execute_sql`），**不要**再用 CSV 快照。
- 渲染 = `playwright-core` + **系统 Chrome**（本机 `ms-playwright` 没有 chromium，必须传 `executablePath`）。
- 昵称 = 服务端**没有**昵称表，只能取自测试机本地 `profiles` 表（见 §3）。

## 1. 窗口（关键：不要用"近 7 天"）

窗口 = **上一次出报时间 → 现在**（增量、无重叠、无缺口）。
锚点存在 `state.json` 的 `last_run_ts`（UTC 秒）。首次运行用 `last_run_ts = 1791907200`（2026-10-14 00:00 +08）。

跑完必须把 `last_run_ts` 更新为本次运行的 UTC 秒，并把 `week_index` +1。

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

## 3. 昵称

服务端无昵称表。来源优先级：
1. 测试机本地库：`adb -s <K30> shell su -c 'cp /data/data/com.gimw.arco/databases/arco.db /sdcard/p.db'` → `adb pull` → `SELECT gameUid, nickname FROM profiles`；
2. 上一步拿不到的，回落到 `assets/nick-cache.json`（历史缓存）；
3. 都没有 ⇒ 显示 `UID <game_uid>`，**不要编造名字**。

🔴 拉库前先 `am force-stop com.gimw.arco`（避免拿到半写状态）。
🔴 **只连 Redmi K30 5G（序列号 `2162f16c`）**；Redmi Note 7（`ac9bcc9a`）属于另一个 agent，不得操作。
🔴 设备操作前必须 `input keyevent KEYCODE_WAKEUP`，否则会 dump 到锁屏假象。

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
- [ ] 昵称没有出现 `UID ` 前缀超过 1 个（超过说明昵称源失效，需先修 §3）。
