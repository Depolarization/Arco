# R4 · 趋势图几何重构方案（数学对齐模型）

> 2026-10-13 ｜ 主代理 ｜ 状态：**待用户审批**（未改任何代码）
> 取证素材：用户 16:42 六张实测截图（K30，近 7 天 × 三指标 / 昨天 / 近 30 天）+ `ArcoCharts.kt` 现状静态分析 + 图像素测量。
> 前序调查：`.agent_work/R3-CHART-ALIGN.md`（F2.2 之前的几何分析，结论仍有效，已并入本方案）。

---

## 1. 用户报告的四个症状与代码根因（逐条坐实）

| # | 用户症状 | 代码根因（`ArcoCharts.kt`） | 数学解释 |
|---|---|---|---|
| S1 | **纵轴最高值发生偏移**（所有图） | `drawFrame` 非底端刻度骑线居中后 `coerceAtLeast(0f)`（L152）：plotT=2dp < 半个标签高 ⇒ 最高刻度标签被**整体下推半个字**，与顶端网格线错位 ~6px | 锚定规则不自洽：同一列标签三种规则（顶 clamp / 中骑线 / 底上贴） |
| S2 | **纵轴最低值（0 / 0%）也不在轴线上** | 底端刻度 `labelTop = y − 2dp − 字高`（L149-150）：标签整体悬在轴线上方 | 「横纵轴零点没有对齐方案」的直接来源：零点三元素（Y「0」、轴线交点、X 首标签）位置关系无定义 |
| S3 | **表格左右边距明显异常**（左远大于右） | `edgeLabelInsets`（L56-84）为「X 首末标签锚点居中」给绘图区两端各让出**半个 X 标签宽 ≈ 47px**；而右端 `plotR = 画布宽 − 6dp` 且末标签 clamp 在画布内 ⇒ 左缩进 ≈ Y标签列+16px+47px，右缩进仅 6dp ⇒ **左/右 ≈ 2.5:1**，切换指标时 Y 标签宽变化使左缘跳变 | 边缘防出界用了「平移绘图区」而非「允许标签溢出」，属方法论错误 |
| S4 | **没有一个图表正常**（含回退后的场次） | S1+S2 让每张图的 Y 轴都有可见错位；胜率/KDA 的公共左沟 floor 版把 Y 标签列推宽，S3 的左侧空白带进一步放大 | 多重补丁叠加，没有统一定义 |

补充事实：近 7 天胜率两端的「0%」与「100%」标签列本身无重叠（12 日粘连已修），本轮症状集中在 **Y 轴锚定**与**绘图区边距**，不在抽样。

## 2. 数学/统计图表规范下的统一定义（方案核心）

采用 matplotlib / ggplot 等专业统计图的通行契约，全图共享一套几何常量：

```
令：h   = Y/X 标签字高（labelSmall，≈12sp）
    GAP = 6dp                      # Y 标签列与绘图区之间的固定间隙
    plotT = ⌈h/2⌉ + 4dp ≈ 10dp     # 绘图区顶：容纳最高标签的半字高 ⇒ 最高值既不裁切也不偏移
    labelReserve = h + 2×5dp ≈ 32dp # X 标签带高度：保证 Y「0」与 X 首标签垂直净距 ≥10dp
    gutterW(图) = max(Y 标签实测宽)  # 自测：数字宽窄的必然差（场次「40」窄 / 胜率「100%」宽）
```

### 2.1 五个规则

| 规则 | 定义 | 治什么 |
|---|---|---|
| R1 轴标签统一锚定 | **所有** Y 刻度标签骑刻度线垂直居中（含最高、最低） | S1/S2：最高值、零点回归刻度线 |
| R2 顶/底预留 | plotT=10dp 保证最高标签半字身在画布内；labelReserve=32dp 保证「0」与 X 首标签垂直净距 ≥10dp | S2 + 12 日的原点重叠复发 |
| R3 零 inset 均匀 X | **删除 edgeLabelInsets**：X 标签锚点 = 桶中心 `x_i = plotL + plotW·(i+0.5)/n`，标签以锚点居中，允许半宽溢出绘图区两端（左溢入 gutter 与 Y 标签垂直错行，永不相交；右溢被页面 padding 吸收）。间距数学全等，无 clamp 平移 | S3：左侧 47px 空白带消失，间距均匀 |
| R4 柱/线同构 | BarChart（现状）与 LineChart 统一为**桶中心锚点**（LineChart 现状是端点式 `i/(n-1)`，与柱不同构 ⇒ 换指标首元素位置跳 ~半槽） | 「以场次为范本」：三指标严格同构 |
| R5 gutter 自测 + GAP | `plotL = 内容左缘 + gutterW + GAP`；plotR = 内容右缘 − GAP | S3 + 切换跳变归因于 Y 轴数字宽度（标准统计图行为） |

### 2.2 各图几何的数学结果（K30, 1080px, density 2.75）

| 图 | gutterW(实测) | plotL | 绘图区宽度高 | 变化 |
|---|---|---|---|---|
| 场次（Y≤2 位） | ≈25px | ≈96+25+16=**137** | 118dp | 与当前范本几乎一致（inset 47px 消失由半字高下移吸收） |
| 胜率（最宽「100%」≈41px） | ≈113px | ≈96+113+16=**225** | 118dp | 比窄 gutter 图左缘远 88px——**这是 Y 轴数字宽度的必然，标准行为** |

⇒ 若要求三图 plotL **绝对相等**，唯一数学出路是固定 gutter 常量（备选 B，见 §4）。方案默认 A（遵从上一轮「场次回退」指令）。

> 🔴 **2026-10-13 用户裁决（作废本行上方结论）**：趋势三图拆为三张独立卡片后**各图自测 gutter**（KDA 应像场次，不再被胜率 "100%" 拖宽），因此上面「三图 plotL 绝对相等 ⇒ 固定 gutter 常量」的取舍**作废**，§4-B 备选一并作废。`LineChart` 的 `yGutterFloorPx` 参数已删除（R5-b）。**R1/R2/R3/R4 四条几何规则（刻度骑线 / labelReserveDp=32dp / 零 inset / xBucketCenter 桶心锚点）不受影响，继续有效。**

### 2.3 为什么不是「换第三方库」

用户提示考虑引入专业绘图库（MPAndroidChart / Vico 等）。结论：**不引入**，三个理由——

1. **本问题的本质是「多图共享同一套几何常量」**，自绘方案里 plotT/labelReserve/gutter/锚点模型全部是同一段 `ChartFrame` 代码、同一次调用路径 ⇒ 一致性是结构保证；库的 Bar/Line 各自独立布局，要跨图表一致反而要分别对齐 axisOffset/minOffset/label size 三套参数，一致性靠人工配置维持。
2. 引入库 = dex +0.3~1.5MB（R8 后仍数百 KB）、需评估 ProGuard 规则、与 M3 主题/深色模式/tabularNumbers 字体风格重新适配；交付物是 200 人内测小程序，体积纪律（4.12MB）优先。
3. 现有自绘离规范只差 4 处参数/锚定（§3），属**可完全数学化**的问题；库解决不了「零点对齐定义」这种需求本身，只是换实现。

若方案 A 实施后像素验收仍有未达标项，再重估库（备选写入 §4-C）。

## 3. 改动点（审批后执行）

### 3.1 `ArcoCharts.kt`

| 位置 | 改动 |
|---|---|
| `drawFrame` L141-155 | 删除 isBottom/clamp 两处特例 ⇒ **所有刻度统一骑线居中** `labelTop = y − m.size.height/2f`；注释改写为 R1/R2 规则说明 |
| `edgeLabelInsets` L56-84 | **整函数删除**；调用点（BarChart L214/LineChart L306）删除 inset 引用，`plotL = plotLpx`（不再 +insetL） |
| `labelReserve` L172 | 20dp → **32dp**；新增 `plotTopReserve = 10.dp`（两处 plotT 2dp→10dp） |
| `sampleLabelIndices` | 保留（等分取整已验证均匀）；`maxLabels` 预算分母由 40dp 改为 **40dp + 字高**（X 标签带变高后防误判可放数）不动即可，实测复算 |
| `LineChart` x 锚点 | `xLabelAt = { slotW, i -> plotL + plotW·(i+0.5)/n }`（R4 桶心模型）；`require(xLabels.size == data.size)` 不变 |
| `BarChart` | 保留自测 gutter（不回退公共 floor）；`barW` 自适应保留 |
| 新纯函数 | 抽出 `xBucketCenter(plotL, plotW, i, n)`、`labelReserveMin(h)`，供单测 |

### 3.2 `HomeScreen.kt`

- `LineChart(...)` 调用点：删除 `xLabelAt` 传参（改由 LineChart 内部统一桶心）；`yGutterFloorPx` 传参**保留**（仅胜率/KDA 用，若用户选 §4-B 则改为常量）；其余不动。

### 3.3 单测（新增 `ui/components/ChartGeometryTest.kt`）

| 用例 | 断言 |
|---|---|
| `xBucketCenter` 等距 | 连续 i 的 x 差 = plotW/n（浮点 1e-4） |
| `xBucketCenter` 首末 | x_0−plotL = plotW/(2n)（= 槽半宽）；x_{n−1}+plotW/(2n) = plotR |
| `sampleLabelIndices` 7/30 桶 | 7 桶全显；30 桶等分取整后相邻差 ∈ {1,2} 且首末=0/n−1 |
| `labelReserveMin` | ≥ h + 10dp（防「0」与 X 首标签净距回退） |
| `plotTopReserve` | ≥ ⌈h/2⌉+4dp |

### 3.4 验收（装机后像素级，6 张截图同本次取证法）

1. 每图最高刻度标签中心 y == 顶端网格线 y（|差|≤2px；当前 clamp 版 ~6px）
2. 每图「0/0%」中心 y == 底轴 y（|差|≤2px）
3. Y 标签右缘 → plotL = 16px；绘图区右缘 → 内容右缘 = 16px（左右对称的**尺度差**仅由 gutterW 贡献）
4. X 相邻标签中心距全等（≤1px），首末允许溢出但不超画布、与 Y「0」垂直净距 ≥8px
5. 三指标 × 4 窗口组合逐一截图；换指标首元素位置同构（首柱中心 == 首折线点中心）

## 4. 待用户终裁的一个取舍

- **A（默认，推荐）**：gutter 自测。场次绘图区宽、胜率/KDA 稍窄，plotL 随 Y 轴数字宽度差 ~88px；每张图自身几何全部标准；符合上一轮「场次回退」指令。
- **B（备选）**：固定 gutter = 常量（如 52dp，容纳「100%」），**三图 plotL 绝对相等**，代价是场次 Y 标签列右侧出现 ~27px 空白（Y 标签左对齐绘制），即场次图略微「让宽」。

  > 🔴 **2026-10-13 用户裁决：本备选 B 作废**（留档防后人复活）。三图独立成卡后各图自测 gutter，`yGutterFloorPx` 已从 `LineChart` 删除；终局形态 = A（自测）且三图不再共容器，plotL 不等是**目标**而非缺陷。R1/R2/R3/R4 四条几何规则不受影响，继续有效。

- **C**：先 A 实施 + 验收；若装机后仍肉眼可辨不一致，再评估 B 或第三方库。

## 5. 工作量

改码 0.5h + 单测 0.5h + 构建装机 0.5h + 6 组截图验收 0.5h ≈ **2h**。无新增依赖、无 schema 变更、不影响云同步代码。

---

# 6. 导出导入功能设计（并入本方案一并审批）

> 需求（用户 2026-10-13）：我的页新增导出导入；容器加密、人类不可读、机器不可分析、中等程度安全（防篡改后同步污染数据库）；导入自动合并本地数据，不重复不遗漏；**不影响任何云端同步代码**。

## 6.1 数据盘点（代码核实，2026-10-13）

| 表 | 实体/主键 | 行数规模 | 导出？ |
|---|---|---|---|
| `profiles` | `ProfileEntity(gameUid)` 6 字段 | ≈账号数（≤10） | ✅ |
| `matches` | `MatchEntity(gameUid, playAt)` 11 字段 | ≈800 局/账号·年 | ✅ |
| `level_stats` | `LevelStatEntity(gameUid, capturedAt)` 9 字段 | ≤180 行/账号（004 保留策略） | ✅ |
| `seasons` | `SeasonEntity(seasonKey)` **全局公共表** | 1 行 | ❌ 非玩家数据，云同步自行刷新 |

依赖现状：实体全部 `@Serializable`（kotlinx.serialization 插件 + json 1.7.3 已装）、activity-compose 1.8.2 已装 ⇒ **零新依赖**。DB version=5，本功能只读写既有表，**不动 schema、不加 migration**。

## 6.2 文件容器格式（`.arco`，二进制密文）

```
偏移   长度  内容
0      8     magic "ARCOBK01"（后两位=容器版本）
8      12    AES-GCM nonce（SecureRandom 每次随机）
20     4     payload 长度 N（big-endian，防截断/防膨胀）
24     N     ciphertext = AES-256-GCM(payloadJson)（JCE 输出尾部含 16B tag）
```

- **payload 明文**（导出前 JSON）：
```json
{ "schema": 1, "app_version": "0.1.0", "exported_at": 1728800000000,
  "accounts": [ { "profile": {…ProfileEntity},
                  "matches": [ …MatchEntity ],
                  "level_stats": [ …LevelStatEntity ] } ] }
```
- **密钥派生**：`PBKDF2(HmacSHA256, 内置口令, 固定 app salt, 100k iter) → 256-bit → AES/GCM/NoPadding`。内置口令拆片存放（编码层 obfuscation，仅提高取钥成本）。
- **安全档位自评（写入代码注释，防后人误读）**：✅人类不可读（密文）✅机器不可分析（无结构 PlainText，标签改不动 ⇒ GCM tag 校验即失败）✅防篡改后污染（tag 失败 ⇒ 导入拒绝）。❌不防持有逆向能力者的定向构造——与「CloudBase 盐」同等档位，匹配 200 人小圈子威胁模型与「中等程度安全」的要求。
- **导入校验链**：magic → 长度自洽 → GCM tag（失败 ⇒「文件损坏或非本应用导出」）→ schema 版本（不支持 ⇒ 拒绝并提示升级）→ Room 强类型兜底。

## 6.3 合并语义（不重复不遗漏）

- 三表主键天然即「行身份」：`(gameUid)` / `(gameUid, playAt)` / `(gameUid, capturedAt)` ⇒ **IGNORE 合并 = 缺的补上、已有的不动**，数学上无遗漏无重复。
- 落点：`ProfileDao.insertIgnore`（已有）/ `MatchDao.insertAll`（已有，IGNORE）/ `LevelStatDao.insertAll`（**新增一行方法**，IGNORE）。
- 三表合并包在**一个事务**里（`withTransaction`），要么全成要么全败，杜绝半合并态。
- **导入前确认对话框**：展示 账号数 / 局数 / level_stats 行数 / 时间范围（最早~最晚），用户确认才合并——密码学之外的工程防线，防选错文件。
- 导入合并不改 `cloudSynced` 标志：文件来的行该标志带原值（本地构造 false）⇒ 下次正常云同步自然补推，走既有 ignore-duplicates 去重 ⇒ **同步链路零改动**。
- 🔴 **隔离纪律**：新代码全在 `data/transfer/` 包，import 白名单仅 `ArcoDatabase` + DAO + kotlinx.serialization + JCA；**禁止 import sync/ / cloud/ 下任何符号**（编译期用 test 源集 import 断言守护，见 §6.5）。

## 6.4 UI/交互（MyScreen · 数据管理区）

新增 SectionCard「数据管理」（置于「云同步」区之后），两个 OutlinedButton 竖排：

**导出**：点击 → `CreateDocument("application/octet-stream")`，建议文件名 `arco-backup-yyyyMMdd-HHmmss.arco` → 用户选路径 → 写容器 → Snackbar「已导出 N 个账号 · M 局」`action = 分享` → 点分享：文件复制到 `cacheDir/backups/`（失败回退直接分享用户所选 Uri）+ `FileProvider.getUriForFile` + `ACTION_SEND`（`FLAG_GRANT_READ_URI_PERMISSION`）→ 系统分享面板。
**导入**：点击 → `OpenDocument(application/octet-stream)` → 读容器 → 校验 → **确认对话框（§6.3 摘要）** → 合并 → Snackbar「已导入：新增 X 局（Z 个账号）」→ **数据自动刷新**（首页/段位/逐局记录全走 Room `Flow`，Room 写后自动发射，零手工刷新代码）。
**失败态**：文件损坏 / 版本不支持 / 无数据可导 / 读写失败 —— 全部 Snackbar 文案化（strings.xml ~10 条）。

新增/改动文件：

| 文件 | 说明 |
|---|---|
| `data/transfer/BackupModels.kt` | 容器 + payload `@Serializable` 数据类 |
| `data/transfer/BackupCodec.kt` | magic/nonce/长度/GCM 编解码 + KDF（纯 JCA + kotlinx.serialization） |
| `data/transfer/BackupRepository.kt` | `export(db) → Uri` / `import(Uri) → 摘要` / `merge(摘要)`（事务），只依赖 DAO |
| `data/local/dao/LevelStatDao.kt` | +`insertAll(IGNORE)`（一行） |
| `ui/screens/my/MyScreen.kt` | +数据管理卡、两个 launcher、Snackbar（根 Box + SnackbarHost，AboutScreen 同款模式） |
| `AndroidManifest.xml` + `res/xml/file_paths.xml` | FileProvider（authorities `${applicationId}.fileprovider`，cache-path backups） |
| `res/values/strings.xml` | ~10 条文案 |
| `app/src/test/.../BackupCodecTest.kt` + `BackupIsolationTest.kt` | 往返相等 / 篡改 1 字节必拒 / magic 版本拒绝；**transfer 包不 import sync/cloud 的静态断言** |

## 6.5 验收口径

1. **单测（JVM）**：容器往返（导→解→JSON 相等）；篡改任一字节 ⇒ 拒绝；低版本 magic ⇒ 拒绝；隔离断言通过。
2. **真机走查**：导出（Snackbar + 分享面板出现）→ 清数据/换账号 → 导入 → 确认框数据与导出一致 → 合并后首页/逐局记录数据在、`count` 对账无重复。
3. **云同步回归**：导入数据后手动同步一次 ⇒ 上行成功、无重复行（验 §6.3 的 cloudSynced 语义）。
4. **恶意样本**：hex 编辑器改 1 字节导入 ⇒「文件损坏」。

工作量 ≈1.5 人天（含 UI 细节、单测、真机走查）。数据库 schema、云同步代码、既有 UI 布局均零改动。
