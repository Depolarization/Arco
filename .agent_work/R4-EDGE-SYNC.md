# R4-EDGE-SYNC 调查报告（只读棒，2026-10-12）

## 一、记录页列表左右边距现状与建议

### 1.1 外层 padding(horizontal)

| 位置 | 值 | 证据 |
|---|---|---|
| sticky 表头 Row | `ArcoSpacing.lg` = **16dp** | RecordsScreen.kt:377 |
| 数据行 GameCard Row | `ArcoSpacing.lg` = **16dp** | RecordsScreen.kt:444 |
| 令牌定义 | lg=16 | Modifiers.kt:14 |

LazyColumn（RecordsScreen.kt:254-263）无水平 contentPadding；body 只吃 scaffold 的 bodyPadding（:142）。

### 1.2 RecordsColumnMetrics 色条槽（RecordsScreen.kt:332-341）

- `barWidth = 6dp`、`barHeight = 40dp`、`barCorner = 3dp`
- `edgeInnerPad = 10dp`（条与文字之间）
- `edgeOuterPad = 12dp`（条与 16dp 外层 padding 之间）
- `leftInset = edgeOuterPad + barWidth + edgeInnerPad = 12+6+10 = 28dp`
- `rightInset = edgeInnerPad + barWidth + edgeOuterPad = 28dp`（对称）
- 表头用 `Spacer(leftInset)`/`Spacer(rightInset)`（:381,:388）；数据行拆成 outer+bar/透明槽+inner（:447-449、:468-470），缺失侧留 `Spacer(barWidth)` 透明槽保列对齐——两侧口径一致，列宽单一事实源。

### 1.3 内容可用宽度（时间列左缘到 A 列右缘）

每侧总缩进 = 16（外层）+ 28（inset）= **44dp** ⇒ 内容区宽 = 屏宽 − 88：

| 屏宽 | 内容区宽 | 定宽列合计 | 时间列实得 |
|---|---|---|---|
| 320dp | **232dp** | 48+50+28×3 = 182dp（:344-346） | 50dp |
| 360dp | **272dp** | 182dp | 90dp |
| 411dp | **323dp** | 182dp | 141dp |

单测守卫（RecordsColumnMetricsTest.kt:43-51）：固定占位 238 ≤ 320−32−44=244，最窄屏时间列保底 44dp——即 320 档实测余 50dp，与上表吻合。

### 1.4 GIGI 对比

- GIGI 记录卡：Row 四周 `RECORD_CARD_PADDING_DP = 12`（HomeRoute.kt:102,395），中间信息列再 `padding(horizontal = 12)`（HomeRoute.kt:403）⇒ 文字距卡缘 ≈ **24dp**，无额外色条槽。
- GIGI「我的」行：`MyRowHorizontalPadding = 16dp`（MySubpages.kt:39）。

即 GIGI 列表文字左右总缩进 ≈24dp/侧；Arco 现 44dp/侧，多出的 20dp/侧全部来自色条槽（其中 `edgeOuterPad` 12dp 是纯留白）。

### 1.5 建议（🔴 只建议，不改码）

| 项 | 当前值 | 建议值 | 依据 |
|---|---|---|---|
| edgeOuterPad | 12dp | **6dp** | 色条留白减半，每侧省 6dp；条距屏缘 16+6=22dp，视觉仍不顶边（GIGI 卡缘即 12dp 起步） |
| edgeInnerPad | 10dp | **8dp** | 条与数字 8dp 已足够呼吸（对齐 M3 list item 8dp 内档）；再省 2dp |
| ⇒ leftInset/rightInset | 28dp | 20dp | 6+6+8；对称关系不变，表头自动跟随（单一事实源） |
| ⇒ 每侧总缩进 | 44dp | 36dp | 320dp 屏时间列 50→66dp，411dp 屏 141→157dp |

外层 16dp（lg）**保留不动**——它是全 App 统一页面边距令牌，单页改会漂移。改后须重跑 RecordsColumnMetricsTest（其预算式引用 leftInset/rightInset，自动收敛，无需改断言）。

## 二、「后台自动同步」机制与 root 依赖评估

### 2.1 真实机制：WorkManager 每日周期任务（不是开机自启）

- 调度：`PeriodicWorkRequestBuilder<KeepAliveWorker>(1, TimeUnit.DAYS)` + 约束 `NetworkType.CONNECTED` + 指数退避 30min（KeepAliveSchedule.kt:16-32，UNIQUE_NAME=`arco_keepalive_daily`，KEEP 策略）。
- 执行：`KeepAliveWorker.doWork` → `SyncOrchestrator.sync(force=false, onCloudRestore=null)`（KeepAliveWorker.kt:15-26）；force=false 走「已是最新」探测节流（SyncOrchestrator.kt:122-129），云端上行另由 `shouldSyncCloud(cloudIntervalDays,…)` 按用户同步间隔档位裁决（SyncOrchestrator.kt:453，「永不」档挡下）。
- 挂接点：登录态存在时 `AppGate` init 即 `schedule`（AppGate.kt:118）、登录成功 `onLoggedIn` 再 schedule（:218）、登出到无账号才 `cancel`（:200）。
- 开关本体：「我的」页行 `autostart_title`「开机自启」（MyScreen.kt:110-135；strings.xml:88-90）。`toggleAutostart`（AppGate.kt:331-342）= 写 DataStore 布尔（AutostartPreference.kt:16-20）+ 开时 schedule + 尝试跳厂商自启管理页（AutostartRouting.kt:7-46，MIUI/华为/OPPO/vivo 四个 ComponentName 逐一 resolve，全失败 Toast 兜底）。

### 2.2 root / 权限需求：零

AndroidManifest.xml 仅声明 `INTERNET`（:4）和 maxSdk28 的旧存储权限（:7-9）。**无** BOOT_COMPLETED receiver、无 Service/前台服务、无 RECEIVE_BOOT_COMPLETED、无 REQUEST_IGNORE_BATTERY_OPTIMIZATIONS、无 SCHEDULE_EXACT_ALARM。WorkManager 是标准 API，非 root 即可。**不依赖 root。**

### 2.3 无 root 现代设备（Android 12+）能否稳定工作：基本能跑，但「开机自启」名不副实

- WorkManager 周期任务由系统 JobScheduler 持久化，进程被杀/Doze 下**不丢**，只会被推迟到维护窗口且等网络满足——对「每天同步一次」的负载，延迟可接受、不致命。这是它能稳定工作的部分。
- 三个硬伤（都在代码层，不在 OS 层）：
  1. **重启后失约**：manifest 无 BOOT_COMPLETED receiver（AndroidManifest.xml:11-29），系统重启后 JobScheduler 的待办被清，WorkManager 要等用户下次打开 App 才从库恢复调度 ⇒ 「开机后自动运行并同步战绩」（strings.xml:89）在重启场景不成立。
  2. **开关不闭环**：worker 的 schedule 与开关无关（AppGate.kt:118 无条件调度；:335-340 只在 ON 时 schedule，**OFF 分支不 cancel**），且 KeepAliveWorker 不读 `autostartPref`——关掉开关每日同步照跑。
  3. 厂商冻结不影响**已注册**的 JobScheduler 任务，但 MIUI 等关「自启动」后进程无法被广播复活，与伤 1 叠加：重启后 App 永不自行回来。

### 2.4 已知失效场景

- 重启/关机后再开机：不自动恢复（伤 1），直到手动打开 App。
- 用户「强制停止」：部分厂商 ROM 顺带清该 App 的调度任务。
- 深度 Doze / 省电模式：任务推迟到维护窗口，窗口外无网则继续等约束（CONNECTED）——表现为「当天没同步」但非丢失。
- WorkManager 周期任务本身有 ~15-30min 窗口抖动（flex interval 未设，默认尾窗），不保证整点。

### 2.5 替代/改进方案与取舍（🔴 建议）

| 方案 | 收益 | 代价 |
|---|---|---|
| A. 修闭环：OFF 分支 `cancel` + worker 读 pref 双保险；schedule 改为仅开关 ON 时 | 开关语义成真，隐私友好（关=真不跑） | 改动最小；默认态需裁决（现状人人有日同步） |
| B. 加 BOOT_COMPLETED receiver（收广播即 `KeepAliveSchedule.schedule`，不做耗时活）+ RECEIVE_BOOT_COMPLETED 权限 | 重启后自动恢复，兑现「开机自启」文案 | 多一个权限声明；厂商仍可能拦广播，非 100% |
| C. 提频：周期改 12-24h 不变，改设 flex interval 或 `Constraints` 加 charging 条件 | 同步更跟手 | 电池敏感，意义有限 |
| D. 前台服务 / 忽略电池优化 / AlarmManager 精确闹钟 | 强保活 | 过度设计：日频数据同步不值得常驻通知或敏感权限；Android 12+ 精确闹钟还需 SCHEDULE_EXACT_ALARM。**不推荐** |

推荐 = A（必做）+ B（若要兑现文案）；C/D 不取。root 始终不需要。

## 探针

- 文件均只读；唯一写产物 = 本 md + `.task/progress/R4.md`。
