# UI-C — MyScreen / HomeScreen 三组改动（首页徽章等高 + 立即同步限流 disabled + 移除开机自启开关）

status: done
updated: 2026-10-12 17:15 → 17:22

## 范围（只改两个文件，未 git / 未跑 gradle）
- app/src/main/java/com/gimw/arco/ui/screens/home/HomeScreen.kt
- app/src/main/java/com/gimw/arco/ui/screens/my/MyScreen.kt

## 改动点行号

### HomeScreen.kt — 改动1 徽章 28 → 36dp
- :231 新增一行 KDoc「与右侧两行文本等高（titleSmall 20dp + bodySmall 16dp）= 36dp」
- :232 `ProfileBadgeSize = 28.dp` → `36.dp`
- 布局未动：`:239 Row(verticalAlignment = Alignment.CenterVertically)` 原样；消费点 `:259 RankBadge(size = ProfileBadgeSize)` 无需改

### MyScreen.kt — 改动2「立即同步」限流后 disabled
- :53 新增 import `com.gimw.arco.domain.sync.shouldAllowManualCloudSync`
- :286 `isSyncing`（原样）
- :287-288 注释：判据取自 DataStore 持久化 `lastCloudSyncAtMs` ⇒ 重启后仍 disabled，满节流窗口/同步成功写回时刻后恢复
- :289-293 `val canManualSync = shouldAllowManualCloudSync(intervalDays, lastCloudAtMs, System.currentTimeMillis())`
  （intervalDays 源 :215、lastCloudAtMs 源 :220-221，均为 DataStore collectAsStateWithLifecycle）
- :294 `val enabled = !isSyncing && canManualSync`
- :297 `.clickable(enabled = !isSyncing)` → `.clickable(enabled = enabled)`
- :304-305 文字色 → `if (enabled) primary else onSurface.copy(alpha = 0.38f)`（M3 disabled 规范）
- 「永不」档分支 :268-281 未动（该档下按钮本就不渲染）；spinner :308-313 未动

### MyScreen.kt — 改动3 移除开机自启开关（仅 UI 层）
- 删除原 :110 `val autostartActions`、原 :116 `val autostartEnabled`、原 :117-136 开关 `Row`（含 clickable/semantics/Switch）、原 :137 紧随的 `HorizontalDivider`
- :108-114 `item(key = "general")` 现直接以「日分界」Column 开头（:114 SectionCard → :115 Column），日分界区块 :115-141 原样
- 「忽略完成对局」区块（:142 起）原样，其 `Row`/`Switch`/`semantics`/`Role`/`ToggleableState` 仍在使用 ⇒ 对应 import 全部保留
- 删除 import：`ui.login.LocalAutostartActions`、`ui.login.LocalAutostartEnabled`
- 未动：`AppGate.kt` 的 `LocalAutostartActions`/`LocalAutostartEnabled` provider、`AutostartPreference`、`KeepAliveSchedule`；`res/values/strings.xml` 的 `autostart_title`/`autostart_subtitle` 按「相关代码暂不删除」保留

## 自检
- 无未使用 import / 未使用局部变量（逐条核对：clickable、Row、Alignment、Switch、Role、role、semantics、toggleableState、ToggleableState、HorizontalDivider、LocalContext 均有活跃引用）
- 零新增用户可见文案；仅一处代码注释/KDoc 措辞
- 疑义：`autostart_title`/`autostart_subtitle` 两条 string 资源现无 UI 引用（lint 可能报 unused，非本次范围）
