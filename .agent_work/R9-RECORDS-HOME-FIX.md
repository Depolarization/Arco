# R9 · 逐局记录列宽/对齐 + BottomSheet 高度 + 冷启动顶部缺失（调研与方案 · 待批准）

> 2026-10-13 ｜ 主代理 ｜ 状态：**待用户批准，未改码**
> 依据：用户两张实测截图（21:42 逐局记录 / 22:13 冷启动游玩页）+ 代码实读（RecordsScreen / HomeScreen / HomeContract / HomeViewModel / RecordsColumnMetricsTest）。

---

## 一、K/D/A 列拥挤 + 对齐（图 1）

### 现状（代码实读）

| 项 | 值 | 出处 |
|---|---|---|
| `kdaWidth` | **22.dp** | `RecordsScreen.kt:363` |
| 余量口径 | 「2×9dp 字宽 + **4dp** 最小余量」 | 同处注释 |
| 对齐 | 表头 + 数据均 `TextAlign.End`（右对齐） | `:402-404`（表头）、数据行同 |
| 分数列 | `scoreWidth = 50.dp`，表头 + 数据均**左对齐**（`TextAlign.Start` 默认） | `:401` |
| 单测 | `kdaColumnFitsHeaderAndWidestNumber`：要求 `kdaWidth ≥ max(10, 18) + 4 = 22` ⇒ **当前恰好压线、零余量** | `RecordsColumnMetricsTest.kt` |

⇒ 你观察的「拥挤」有据：22dp 只够 2 位数字 + 4dp，三列相邻时数字间距仅 4dp。

### 方案

1. **加宽**：`kdaWidth` 22 → **28.dp**（2 位数字 18dp + **10dp** 余量）
   - 总预算复核（单测口径）：固定列 = 48 + 50 + 3×28 = **182dp** ≤ 最窄屏预算 320 − 32(padding) − 44(时间列下限) = **244dp** ✓ 安全
2. **对齐**：K/D/A 的**表头与数据都改左对齐**（`TextAlign.End` → `TextAlign.Start`），与分数列风格一致
   - 🔴 **取舍说明（需你确认）**：右对齐的既有收益是「A 列数值右缘恒落 16dp 页边距 ⇒ 左右边距严格相等、不随位数跳动」；改左对齐后**右边距会随位数变化**（1 位时右侧留白更多）。你明确要求「与分数列类似的与表头左对齐」⇒ 按此执行，放弃右对齐那条特性。
3. **单测**：现有断言仍通过（28 ≥ 22）；建议**顺带把最小余量口径从 4dp 提到 8dp**（`MIN_MARGIN_DP` 仅用于 K/D/A 时另设 8dp，或把该列余量单列常量）⇒ 防回归「又改窄」。

## 二、BottomSheet 展开高度评估（图 1 底部）

### 现状

- `sheetPeekHeight = 80.dp`（手柄 24 + 标题栏 56）—— peek 态，截图即是此态
- **展开态内容高**：`contentHeight = maxHeight × 0.6 − 24`（下限 56dp）⇒ **占屏 60%**
- 出处：`RecordsScreen.kt:107-130`

### 评估

- 1080×2400 设备 ⇒ 展开内容高 ≈ 2400×0.6 − 24 ≈ **1416px ≈ 515dp** ⇒ 表头 + 约 **13–14 行**（行高 60dp）
- M3 规范：BottomSheet 展开态通常到 topBar 下方（即「全屏减 topBar」），并无固定百分比
- 表格场景的诉求是「一屏尽量多看几行」⇒ **60% 偏保守**

### 三个选项（请裁决）

| 选项 | 展开占比 | 可显示行数 | 说明 |
|---|---|---|---|
| A | **0.85** | ≈ 20 行 | 折中：保留顶部少量露出、明确「可收起」暗示 |
| B | **全屏减 topBar** | ≈ 24 行 | 最彻底；但顶部完全无露出，收起手势仅靠下滑/手柄 |
| C | 保持 0.60 | 13–14 行 | 现状 |

**我的建议：A（0.85）**——收益明显（+45% 行数）且保留「这是可拖拽面板」的视觉暗示；若你更看重信息密度可选 B。

## 三、冷启动后游玩页顶部不是个人信息卡（图 2）—— 真 bug

### 根因（代码链完整）

```
HomeContract.kt:220   val profileCard: HomeProfileCard? = null        // 默认 null
HomeViewModel.kt:137  profileCard = buildProfileCard(gameUid, bits.profile, bits.latestStat, tierScore)
HomeScreen.kt:158     state.profileCard?.let { card -> item(key = "profile_card") { ProfileCard(card) } }
```

⇒ **首帧 profileCard 为 null ⇒ `profile_card` 这个 item 根本不渲染** ⇒ LazyColumn 首项变成 `window_bar`（窗口条）⇒ 你看到的「顶部是时间区间选择」**不是滚动位置问题**，而是**首项缺失**。
（原注释写着「首帧未到就整卡不画，免得画一排『—』」——这是有意的，但副作用正是你报告的现象。）

### 方案

| 选项 | 做法 | 评价 |
|---|---|---|
| **A（推荐）** | `profile_card` **恒渲染**；`profileCard == null` 时渲染**骨架占位**（同尺寸：圆头像灰块 + 昵称/UID 两条灰条 + 段位区 + 分隔线 + 底部两 stat 灰条） | 顶部结构恒定、数据到达**零高度跳变**、不出现「—」 |
| B | 首帧整页 loading（等 profileCard 与其它数据同批到达再渲染） | 改动大、有闪烁；且其它数据已到却被 loading 挡住，体验更差 |
| C | 保持现状 | 你已明确不接受 |

**A 的关键约束**：骨架**必须与真实 ProfileCard 等高**（头像 `ProfileAvatarSize`、两行文本行高、divider 16dp×2、stat 两行）——否则数据到达瞬间会跳一下，等于把问题从「首项缺失」换成「高度跳变」。
**另建议（可选）**：查清 `profileCard` 为何晚于其它数据（`bits.profile` / `latestStat` / `tierScore` 来自不同 Flow？）——若能让它**与总览数据同批产出**，则骨架只在一帧内出现，体验最好。

## 四、执行切分与验收

| 棒次 | 独占文件 | 内容 |
|---|---|---|
| R9-a | `RecordsScreen.kt` + `RecordsColumnMetricsTest.kt` | K/D/A 列宽 22→28dp + 左对齐（表头/数据） + 余量断言提级 |
| R9-b | `RecordsScreen.kt`（sheet 高度，与 a 同文件 ⇒ 可并入 a 或串行） | 展开高度 0.6 → 0.85（或按你裁决 B） |
| R9-c | `HomeScreen.kt`（+ 可能 `HomeContract.kt`） | `profile_card` 恒渲染 + 骨架占位（同高） |

**验收**：① 逐局记录截图：K/D/A 三列数字间距明显、与表头左缘对齐；② sheet 展开截图：可显示行数达标、无裁切；③ 冷启动截图：**顶部第一屏即个人信息卡**（骨架→数据无高度跳变，用连续 dump bounds 对比）；④ 单测 + `assembleRelease` 全绿。

## 五、待你批准/裁决

## 五、用户裁决（2026-10-13，已批准）

1. ✅ **K/D/A 改左对齐**（放弃「A 列右缘恒贴页边距」特性）
2. ✅ **列宽 28dp**
3. ✅ **BottomSheet 展开高度 = 0.85**
4. ✅ **冷启动用方案 A（等高骨架占位）** + **顺带排查 profileCard 晚到的数据时序**
5. ➕ **追加**：关于页补「同步说明」「同玩者说明」两条文案（详见 §六）

---

## 六、关于页补文案（用户追加需求）

### 6.1 两个机制的真实原理（代码实读，文案必须与此一致）

**A. 手动同步的一小时节流**（`domain/sync/CloudSyncPolicy.kt`）
```kotlin
internal const val MANUAL_CLOUD_SYNC_THROTTLE_MS = 60L * 60L * 1000L   // = 1 小时
fun shouldAllowManualCloudSync(intervalDays, lastCloudAtMs, nowMs, throttleMs = 1h): Boolean {
    if (intervalDays <= 0) return false          // 档位「永不」⇒ 手动同步也不放行
    if (lastCloudAtMs == null) return true       // 从未同步过 ⇒ 直接放行
    return nowMs - lastCloudAtMs >= throttleMs   // 否则距上次 ≥1h 才放行
}
```
- 自动同步按档位（3/7/20 天/永不）走；**手动「立即同步」另加 1 小时节流**
- 档位选「永不」时，手动同步同样被禁用

**B. 同玩者查询原理**（`data/peers/PeerRepository.kt` + `CloudBaseGateway.fetchPublicGames`）
1. 查云端视图 `arco_public_games`，条件 `play_at >= fromSec AND play_at <= toSec`（**按时间窗**）+ 分页
2. 视图内容已瘦身为 `(play_at, game_uid, result)` —— **不含昵称/头像**
3. 过滤掉自己 ⇒ 视为「同玩者」；落库 matches/profiles
4. 本地**缺资料**的 peer uid 才逐个补拉 `creator/home_info`（每轮 ≤20 家）
5. 闸门：档位「永不」⇒ 同玩查询一并禁用；**best-effort**：失败静默、不重试、不阻塞主流程

🔴 **文案措辞要点**：匹配依据是「对局时间落在同一时间窗内」——**不是**「同一局」，不能写成"同局玩家"。

### 6.2 关于页设计修改（与既有行同构，最小侵入）

现有「关于」页是**行式静态布局**（作者行 / 检查更新行 / 段位说明行；段位说明为 Row→Column→`titleMedium` 标题 + `bodySmall` 长文本，**内联展示、非弹窗**）。

**修改**：在「段位说明」行**之后**追加**两行**，形式与段位说明**逐字同构**（`Row(fillMaxWidth, padding(horizontal=lg, vertical=md))` → `Column` → 标题 `titleMedium` + 4dp Spacer + 正文 `bodySmall/onSurfaceVariant`）：

```
┌ 同步说明 ─────────────────────────────────┐
│ 云端同步按所选频率自动进行；手动同步（立即同步）…    │
└──────────────────────────────────────────┘
┌ 同玩者说明 ───────────────────────────────┐
│ 逐局记录里除你以外的玩家，来自同一时间窗内…        │
└──────────────────────────────────────────┘
```

- **不改**任何既有行的文案与行为（作者行、检查更新行、版本行、段位说明一律不动）
- strings 新增 4 条：`about_sync_note_title` / `about_sync_note_body` / `about_peers_note_title` / `about_peers_note_body`

### 6.3 拟用文案（逐字，待你审定）

**同步说明**
```
云端同步按你选择的频率自动进行。手动「立即同步」为控制请求频率，
每小时最多触发一次。选择「永不」时，云同步与同玩者查询一并关闭，
数据只保存在本机。
```

**同玩者说明**
```
逐局记录里除你自己以外的玩家，来自同一时间窗内其他用户上报的公开对局
——按对局时间落在该窗口内匹配，不要求同一局。公开数据只包含时间、
玩家 ID 与结果，不含昵称与头像；昵称与头像仅在本机缺失时向官方接口补取一次。
```

### 6.4 追加切分

| 棒次 | 独占文件 | 内容 |
|---|---|---|
| R9-d | `AboutScreen.kt` + `strings.xml` | 段位说明之后追加「同步说明」「同玩者说明」两行（同构形式）+ 4 条 strings |

**验收**：关于页滚动到底可见两条新说明；文案与代码行为一致（1 小时节流、永不档全关、时间窗匹配）；既有行零改动（diff 复核）。
