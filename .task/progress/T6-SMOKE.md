# T6-SMOKE 真机冒烟探针

状态: **done**（✅ 2026-10-15 23:5x 重派轮完成）
开始: 2026-10-15 21:4x（已中止）
设备: Redmi K30 5G (2162f16c) / Android 10
证据目录: .agent_work/smoke/T6/

## 暂停原因
用户报告**测试真机 DNS 被污染**，正派其他 agent 排查。
本轮任务全部依赖联网取数（热度/推荐率/评论 → bbs-api.miyoushe.com），
DNS 污染下跑冒烟只会得到**不可信的失败**（把网络问题误判成 App 问题）。
⇒ 按用户指示暂停，等用户明确说「网络好了」再重派。

## 已完成的准备（不受影响）
- [x] 派单落盘 `.task/dispatch/T6-SMOKE.txt`
- [x] 证据目录 `.agent_work/smoke/T6/` 已建
- [x] APK 已构建 `app/build/outputs/apk/debug/app-debug.apk`（21:08，27.8MB）
- [x] 设备授权已解决：初报 unauthorized → kill-server 后重连成功

## 已观察现象（恢复后参考）
- 21:46 adb unauthorized（已自愈）；随后取数环节即遇 DNS 污染。

## 进度（重派轮 2026-10-15 22:5x–23:5x）
- [x] ⓪ 网络复验：真机 curl bbs-api HTTP=200/0.13s；passport-api HTTP=200/0.31s
- [x] ① 安装启动（adb install 遇 USER_RESTRICTED → su pm install 成功；FATAL=0）
- [x] ② 热度卡片（暗 2859 / 亮 2860、68%、空态正确、脚注全见）
- [x] ③ 首页入口（「奇域详情」行存在、可点；标签未追认仅记录）
- [x] ④ 详情页（头图/简介/更新日志 3.21–3.17/评论 2257 条/排序切换/双脚注；楼中楼与空态两类**当前数据下不可复验**，见报告）
- [x] ⑤ 返回
- [x] ⑥ 暗/亮两档（uimode 切换，验毕已恢复 night yes）
- [x] ⑦ logcat（33308 行，FATAL=0，ArcoHeat 零告警）

## 记录
- 21:46 adb 设备 unauthorized → kill-server 后重新授权成功（device）。
- 22:02 用户指令暂停（网络 DNS 污染，待恢复）。
- 23:0x 重派轮开工；熄屏致 screencap 全白（与桌面对照字节级相同），`su input keyevent 224` 唤醒后恢复。
- 23:1x 起 MIUI 拦 adb input ⇒ 全程 `su -c "input ..."`。
- 23:5x 收工：报告 `.agent_work/smoke/T6/SMOKE-REPORT.md`；**结论=有条件通过**（✅6/7 项+②④各一子项不可复验；P1×1=QR 轮询泄漏嫌疑，P2×2=楼层未显示/更新日志无正文；无 P0）。

## 遗留（交主代理）
1. P1 裁决：ArcoQr 轮询在登录 UI 消失后仍 2 分钟循环 ≥20 周期（logcat.txt）。
2. P2 口径：评论「楼层」清单 vs 实现不一致；更新日志正文疑官方即空。
3. 楼中楼展开 / detail_empty_comments 两子项需造数据（带回复评论 / 无评论关卡）才能真机复验。
