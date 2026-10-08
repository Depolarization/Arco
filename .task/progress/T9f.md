# T9f 报告 · P5 逐局记录页

commit：c0584ac（代码+测试一并）。未运行任何 gradlew，未改 ArcoNavHost.kt 与派单外文件。

新建：
- ui/screens/records/RecordsContract.kt（DayEntry/PeerPlayer/GameGroup + dayEntries/groupGames/weekdayLabel/formatClock/prettyRaw，全纯函数）
- ui/screens/records/RecordsViewModel.kt（combine 天列表+分组、listProfiles 预取、fetchAndStore best-effort、prevDay/nextDay、factory）
- ui/screens/records/RecordsScreen.kt（BottomSheetScaffold peek96/surface/0.6 展开高，代码不改 sheetState；DockTitleBar+Palette+卡片+BasicAlertDialog 详情）
- app/src/test/.../records/RecordsContractTest.kt：+10 用例

改动：strings.xml 只增不删，共 11 键（建议 9 键 + 翻日按钮无障碍 2 键）。

事实声明：本机禁构建，编译与用例结果待主代理串行验证；报告不含任何"已通过"结论。
