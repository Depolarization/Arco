# 端外天梯 v4 · 只读调研报告（供审批）

> 日期 2026-10-19 · 用户指令摘要：不再上报昵称/头像（改为按 UID 现拉）、版本号停在内测 1.0.2、
> 天梯前端按 GIGI 参考重设计、修两个真机 bug、解释账号切换与限流。
> **本轮为只读调研 + 出报告，未实施前端改动。**

---

## 一、一句话结论

两条裁决**已执行完并提交**（`2189db1`：撤回昵称/头像上报 + 版本回退 1.0.2/5，测试全绿）。
天梯懒加载和「我的」页失败横幅两个 bug 的**根因都已定位到具体代码**，改动方案见 §5，等你批准再动。

---

## 二、本轮已执行的两条裁决

| 裁决 | 已做 |
|---|---|
| 任何时候都不上报昵称/头像，改为用 UID 拉 | 删除 `CloudGateway.submitProfile` / `CloudBaseGateway` 实现+RPC 常量 / `SyncOrchestrator` 上报块。客户端**只**按 UID 查 `creator/home_info`，结果只落本地 `profiles` 缓存 |
| 你说正式发布前不提升版本号 | 版本回退 **1.0.4/7 → 1.0.2/5**（`app` / `desktop` / `PlatformEnv.desktop` / 桌面断言，四处同步） |

⚠️ 云侧撤回 SQL 本轮**未执行**（Supabase MCP 工具本轮不可用），清单见 §6。执行前客户端已有空值兜底，功能不受影响。

---

## 三、调研发现

### 3.1 GIGI 端外天梯 UI 参考（外部标杆，仅作参考）

文件：`/d/EmulatorShared/GIGI/web/src/pages/RankPage.tsx`、`web/src/styles/app.css:346-356`

| 维度 | GIGI 做法 |
|---|---|
| 前三名特殊色 | **只作用在名次数字上**：`rank === 1 ? 'rank-gold' : 2 ? 'rank-silver' : 3 ? 'rank-bronze'`，卡片本身不换色 |
| 行结构 | `名次` · `头像(44px)` · `[昵称, 分数 + UID]`，整行可点（看玩家详情） |
| 列表懒加载 | `PAGE_CHUNK` 分段 + 哨兵元素（`visibleCount`渐进增加），不是一次性全渲染 |
| 加载态 | `SkeletonBlock height=60 count=6`（骨架屏），有数据后静默刷新不抖动 |

🔴 **对你「按 WACG 对比度 + 应用主题色规划」的提醒**：GIGI 的金/银/铜是 web 变量，直接照搬到
Compose 浅/深两套主题下**对比度很可能不达标**。建议：① 前三名沿用 `materialTheme.colorScheme.primary`
主色 + 加粗/徽标区分一三名；或 ② 若要金属色，需按 WACG 对比度阈值分别给浅色/深色主题各一套值，
并做一次对比度实测。**这一点需要你定。**

### 3.2 Bug：「我的」页每次进入都显示云端同步失败 —— 根因已定位

**现象解释**：那条消息**很可能不是新失败，而是旧失败记录被反复重放。**

代码事实：
- `AppGate` 的 `lastUpload` 来自 `CloudResultStore.snapshot(uid)`，读的是
  **SharedPreferences 里持久化的「该账号最后一次上行结果」**（`arco_cloud_result.xml`）。
- `MyScreen` 用 `LaunchedEffect(cloudStatus.lastUpload?.atMs)` 弹 Snackbar ——
  **只要持久记录仍是失败态，每次进入本页都会再弹一次**，与本次同步是否成功无关。

也就是说：真正失败发生在设备 DNS 故障那段时间（文案 `云请求失败（HTTP xxx）` 来自
`CloudBaseHttp.Transport`），之后只要没有一次**成功上行**覆盖那条记录，它就会一直重放。

**修复方向（待你批准）**：只有"新的失败到达"时才弹（比较 `atMs` 是否变化，或改用内存态记录本次会话的失败）；
失败态改为**卡片内常驻一行状态文本**（而不是一次性 snackbar），成功即消失。

**文案建议（替换现在这句「云端同步失败：云请求失败」）**：
- 网络类：`云端备份暂未完成（网络不通），数据已留在本机，稍后自动重试`
- 凭据类：`云端备份需要重新登录`
- 服务端类：`云端服务暂时不可用，稍后自动重试`
- 顶部不再重复「云端同步失败」和底层消息两层同样的话。

### 3.3 Bug：天梯懒加载 —— 人数超上限的永不补，昵称是"涓流"

两处根因，都在我上一版写的补资料逻辑里：

1. **上限截断**：`resolveMissingProfiles` 里 `.take(MAX_LADDER_PROFILE_FETCHES = 20)`。
   榜单 26 人 ⇒ **后 6 人永远不会被解析**，头像一直是占位图、昵称一直是 UID，且**每次进页都一样**。
   （滑到底看到"一部分人永不加载"就是这个。）
2. **串行拉取，无并发**：逐个 `await homeInfo(uid)`，一次约 1s，20 人约 20s ⇒
   昵称是**一个接一个慢慢进来**的。快速往下滑只看到已到的那部分，就像"要反复滑才刷新"。

**修复方向（待你批准）**：去掉硬上限，改为**分批 + 有限并发**（并发 4~8）；
每批落盘一次本地缓存；滑到底部若仍缺资料，自动再起一轮。

### 3.4 解释：切换账号的云同步触发链路 / 限流会不会阻碍多账号

**触发链路**（`AppGate.switchAccount`）：
```
switchAccount(uid)
 ├─ authManager.switchAccount(key)   切活跃账号
 ├─ refreshAccounts()                刷新账号列表
 ├─ probeCloudChannel()              按新账号重算「通道可用」
 └─ launchSync(force = false)    🔴 直接触发一次同步，不经 EventSyncTrigger
```

**三个限流机制各自的作用**：

| 机制 | 粒度 | 会不会挡住切号同步 |
|---|---|---|
| `EventSyncTrigger` 10 分钟事件冷却（`last_event_sync_at`） | 🔴 **全局单键，不分账号** | **不会**——切号走 `launchSync` 直连，绕过它。但它会让"靠切前台触发"的同步互相吞（账号 B 的 resume 可能被账号 A 的冷却挡掉） |
| 云端下行 12 小时节流（`last_cloud_restore_at$uid`） | 按账号 | 不会影响上传；只是切号后 12h 内不再下行恢复 |
| `UploadMerger` 10 分钟合并上行 | 🔴 **全局单例，debounce 而非 throttle** | **会互相取消**：见下 |

**多账号风险（结论）：不会"传不上去"，但在频繁来回切换时会明显延迟。**

`UploadMerger` 是全局单例 debounce——每次 `schedule` 会**取消上一次还没 flush 的任务**，而闭包里捕获的是**当时活跃账号**的 `gameUid`。所以：
- 正常使用（切过去停留一会儿）⇒ 两个账号各自都能上传成功。
- 若在 A/B 之间**每次间隔都 < 10 分钟**地来回切 ⇒ 两边 flush 互相取消，谁都没上传完。
- 但**不丢数据**：`cloudSynced = 0` 一直挂着，那个账号再次活跃且 flush 跑完就补上。

**建议（待你批准，可选）**：把 `UploadMerger` 改成**按 `gameUid` 分队列**，或把 debounce 语义从
"取消上一次"改为"合并待上传账号集合、一次 flush 全传"。属于并发正确性改造，需要单测覆盖。

---

## 四、前端重设计（等你批准后实施）

| # | 改什么 | 用户会看到什么变化 | 是否符合你的设计 | 风险 |
|---|---|---|---|---|
| D1 | 前三名**只**把名次数字做主色强调（照 GIGI，但色值要过 WACG 对比度） | 前三名名次是主色/金属色，其余次级色 | 你要求「前三名排名有特殊颜色」 | 需浅/深两套色值 + 一次对比度实测 |
| D2 | 行布局改为：序号 · 头像 · 纵向 ID/UID · 段位图标 · 段位名称；**不显示分数与最后同步时间**；**自己是自己不再显示「我」**；整行底色 + 水波纹**扩展到屏幕同宽**（突破现有左右 16dp padding） | 每行更干净、无冗余信息；选中整行都高亮 | 你逐字指定的版式 | 水波纹全宽需 `Modifier.horizontalFade`/`clip` 处理超宽裁剪 |
| D3 | 赛季对话框：**不标「（已结束）」**；赛季**按时间倒序**（越早越靠下） | 弹层里最新赛季在最上，没有多余后缀 | 你明确要求 | 需给 `LadderViewModel` 里既有 `ended` 字段留一份（卡片标题是否保留「已结束」请你确认） |
| D4 | 移除「我的」页云端同步卡片标题下方那条分割线（`MyScreen.kt:269`） | 卡片里不出现多余横线 | 你明确要求 | 无 |

---

## 五、待审批清单汇总

**建议一起做（低风险）**：D1 / D3 / D4
**需要你先定色值**：D2（含 WACG 对比度方案）、D1（是否金属色）
**bug 修复**：B1 我的页横幅重放、B2 天梯懒加载上限与并发
**可选加固**：S1 `UploadMerger` 按账号分队列

---

## 六、待执行 SQL（Supabase 工具本轮不可用，恢复后请先跑这段）

```sql
-- 撤回「天梯资料化 v3」
drop function if exists public.arco_submit_profile(text, text, int, text);
drop table if exists public.arco_profiles;
drop function if exists public.arco_ladder_ranking(text, int, bigint, text, text);
create function public.arco_ladder_ranking(
  p_season text, p_limit int default 100, p_before_score bigint default null,
  p_before_uid text default null, p_include_uid text default null
) returns table (game_uid text, score bigint, updated_at timestamptz)
language sql stable security definer
set search_path = public, pg_temp
as $$
  with rank_page as (
    select s.game_uid, s.score, s.updated_at
      from public.arco_ladder_scores s
     where s.season_key = p_season and s.visible = 1
       and (p_before_score is null
            or (s.score, s.game_uid) < (p_before_score, coalesce(p_before_uid, '')))
     order by s.score desc, s.game_uid asc
     limit least(greatest(coalesce(p_limit, 100), 1), 100)
  ),
  page as (
    select p.game_uid, p.score, p.updated_at from rank_page p
    union all
    select e.game_uid, e.score, e.updated_at
      from public.arco_ladder_scores e
     where e.season_key = p_season and e.visible = 1
       and e.game_uid = p_include_uid
       and not exists (select 1 from rank_page q where q.game_uid = e.game_uid)
  )
  select pg.game_uid, pg.score, pg.updated_at from page pg;
$$;
revoke execute on function public.arco_ladder_ranking(text, int, bigint, text, text) from public;
grant execute on function public.arco_ladder_ranking(text, int, bigint, text, text)
  to anon, authenticated, service_role;
```

> 说明：在 SQL 执行前，当前在线函数仍是 6 列版；客户端 `mapLadderRow` 对缺失列已做空值兜底，
> 等 SQL 跑完即回到 3 列，行为一致。

---

## 七、技术细节索引

- GIGI 参考：`/d/EmulatorShared/GIGI/web/src/pages/RankPage.tsx` · `web/src/styles/app.css:346-356`
- 我的页横幅：`AppGate.kt:443-448`（持久化来源）· `MyScreen.kt:99-111`（重放点）· `SyncContract.kt:58`（判据纯函数）
- 天梯补资料：`LadderViewModel.resolveMissingProfiles`（`take(20)` + 串行）
- 账号切换：`AppGate.switchAccount` · `UploadMerger.schedule`（debounce）· `SettingsPreferences.LAST_EVENT_SYNC_AT`（全局键）
- 本轮提交：`2189db1`（撤回 + 版本回退）
