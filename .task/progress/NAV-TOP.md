# NAV-TOP

status: done

## files
- shared/src/androidMain/kotlin/com/gimw/arco/ui/navigation/ArcoNavHost.kt
- shared/src/desktopMain/kotlin/com/gimw/arco/ui/navigation/ArcoNavHostRoot.desktop.kt

## evidence
- 改前闸门：两份 `git diff --quiet` 均退出 0（无他人改动）。
- Android `ArcoNavHost.kt`
  - import `LadderRefreshBus`：72 行
  - `actions` 槽 `baseRoute == ROUTE_LADDER` 分支：190–197 行，分支内 191 行 `LadderRefreshBus.fire()`，无 `enabled` 条件
  - `title` 块：149–160 行未改动（diff 无 title 相关行）
- 桌面 `ArcoNavHostRoot.desktop.kt`
  - import `LadderRefreshBus`：68 行
  - `actions` 槽 `activeRoute == ROUTE_LADDER` 分支：200–207 行，分支内 201 行 `LadderRefreshBus.fire()`，无 `enabled` 条件
  - `title` 块：160–171 行未改动（diff 无 title 相关行）
- 未新增字符串资源；复用 `Res.string.home_action_refresh`；未改 `CenterAlignedTopAppBar` 类型、路由表、底栏、Scaffold 其它槽。
- 未运行 gradle（按要求交由主代理统一编译）。

## summary
桌面端与 Android 端的 `CenterAlignedTopAppBar` actions 槽在「游玩」分支后追加天梯路由刷新按钮，调用 `LadderRefreshBus.fire()`，标题保持居中、按钮贴右，复用既有刷新图标与文案。

## updated
2026-10-19 21:58:29 +08:00
