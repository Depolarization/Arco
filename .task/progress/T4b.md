# T4b 探针 · M4 赛季管理页 + 窗口条赛季预设

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T4b.txt`
- 前置：T4a 数据层已完成并独立复算（37 单测，epoch 逐字命中基准）
- 独占：ui/screens/season/**(新)、ArcoNavHost、MyScreen、WindowPreferences、Home*、strings.xml

## 步骤
- [ ] Step1 WindowPreferences 赛季预设 + explicitSelection + resolveWindow 赛季分支（保旧签名）
- [ ] Step2 HomeViewModel combine seasons + HomeScreen ModalBottomSheet 赛季区
- [ ] Step3 ArcoNavHost 二级路由 + 顶栏返回 + 二级页隐藏底栏
- [ ] Step4 MyScreen 分区③赛季行
- [ ] Step5 SeasonScreen + ViewModel（列表/重新抓取/空态）+ strings
- [ ] done（构建 + 37 测试仍全绿）

## 收工摘要
（待填）
