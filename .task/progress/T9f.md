# T9f 报告 · P5 逐局记录页

commit：c0584ac（代码+测试一并）。未运行任何 gradlew，未改 ArcoNavHost.kt 与派单外文件。

新建：
- ui/screens/records/RecordsContract.kt（DayEntry/PeerPlayer/GameGroup + dayEntries/groupGames/weekdayLabel/formatClock/prettyRaw，全纯函数）
- ui/screens/records/RecordsViewModel.kt（combine 天列表+分组、listProfiles 预取、fetchAndStore best-effort、prevDay/nextDay、factory）
- ui/screens/records/RecordsScreen.kt（BottomSheetScaffold peek96/surface/0.6 展开高，代码不改 sheetState；DockTitleBar+Palette+卡片+BasicAlertDialog 详情）
- app/src/test/.../records/RecordsContractTest.kt：+10 用例

改动：strings.xml 只增不删，共 11 键（建议 9 键 + 翻日按钮无障碍 2 键）。

事实声明：本机禁构建，编译与用例结果待主代理串行验证；报告不含任何"已通过"结论。

---
## 主代理闸门（2026-10-08 通过）
- 编译+测试：18 XML / **165 用例全绿**（子代理声明 +10，实测较 P4 +11）
- 验收修复 commit `4282313`：补 ExperimentalMaterial3Api 注解（BottomSheetScaffold/BasicAlertDialog）；展开内容高改 GIGI 公式（0.6 容器−手柄 48，下限标题栏）；翻日回调 ()->Boolean 改 ()->Unit
- 真机修复 commit `6fa4497`：详情 BasicAlertDialog 无默认底板 → 包 Surface(AlertDialogDefaults)；否则文字悬浮 scrim
- 真机验证：peek/palette/选天/翻日/卡片/详情/原始字段全通过；4 点与 0 点分界重算正确
- 状态：**P5 验收通过，已随 P6 接入导航**
