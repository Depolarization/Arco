# FIX-B 施工棒探针：F7-② 折线右缘截断残留 + 三图读屏标签 + SheetRow 语义 + StaleSyncCard 令牌

status: done
updated: 2026-10-12 10:37:27
owner: FIX-B
改动面（🔴 只这两文件，未跑 gradle、未做 git 操作）：
- `app/src/main/java/com/gimw/arco/ui/components/ArcoCharts.kt`
- `app/src/main/java/com/gimw/arco/ui/screens/home/HomeScreen.kt`

## 改动点行号清单（收工实测）

### ArcoCharts.kt
1. **F7-② 折线右缘截断** — `drawFrame` :126-127
   `val left = (cx - m.size.width / 2f).coerceIn(0f, size.width - m.size.width)` + `drawText(..., Offset(left, ...))`，
   与 ActivityHoursChart :366-367 同款夹取（BarChart / LineChart 共用骨架，一处修两图）。
2. **BarChart** — :140 形参 `contentDescription: String? = null`；:144-148 `mod`（照抄 ResultFlow :385-389 写法，`this.contentDescription`）；:149 `Box(modifier = mod.…)`。
3. **LineChart** — :214 形参；:219-223 `mod`；:224 `Box(modifier = mod.…)`。
4. **ActivityHoursChart** — :340 形参；:347-351 `mod`；:352 `Box(modifier = mod.…)`。
   import `semantics` / `contentDescription` 本文件 :26-27 已有，未重复添加。

### HomeScreen.kt
5. **import** — :64-67 `Role` / `role` / `selected` / `semantics`（与 ArcoNavHost.kt:48-51 同一组）。
6. **SheetRow 无障碍语义** — :467-470 `.semantics { this.selected = selected; role = Role.RadioButton }`
   接在 `.clickable` 之后、`.padding` 之前；写法同构 ArcoNavHost.kt:174-177。
7. **四调用点**（只喂既有 key，零新增文案）—
   BarChart :635 / LineChart(胜率) :651 / LineChart(KDA) :669 传 `home_section_trend`；
   ActivityHoursChart :699 传 `home_active_hours`。
8. **StaleSyncCard 令牌** — :497 `RoundedCornerShape(ArcoShapes.card)`、:498 `padding(ArcoSpacing.lg)`
   （card=12dp、lg=16dp，零视觉变化；`ArcoShapes`/`ArcoSpacing` import 原已存在 :86-87）。

## 自检

- 三形参均带默认值 `null` ⇒ 全库调用点只有 HomeScreen 且全具名实参（grep 确认），既有编译不破。
- 未新增任何 string；用到的 `home_section_trend`(strings.xml:117) / `home_active_hours`(:140) 已存在。

## 遗留提示（不擅自改，交主代理裁决）

- `contentDescription` 加在外层 Box，**空态**（`emptyContent` 的「暂无数据」Text）也会被容器标签一并读到；
  Box 未设 `mergeDescendants`，故读屏是「趋势」+「暂无数据」两段而非合并，语义不算错，但若想空态不播报标签需再加条件。
- `SheetRow` 的 `clickable` 未传 `role` 参数，改由后置 `semantics` 提供 `Role.RadioButton`；两者不冲突，
  如后续要更标准的做法可换 `selectable(...)`。
