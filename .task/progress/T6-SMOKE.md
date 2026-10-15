# T6-SMOKE 真机冒烟探针

状态: **blocked_by_network**（⏸ 2026-10-15 22:02 用户指令暂停）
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

## 进度（全部未做）
- [ ] ① 安装启动
- [ ] ② 热度卡片（「我的」页）
- [ ] ③ 首页入口
- [ ] ④ 详情页
- [ ] ⑤ 返回
- [ ] ⑥ 暗/亮两档
- [ ] ⑦ logcat 复查

## 记录
- 21:46 adb 设备 unauthorized → kill-server 后重新授权成功（device）。
- 22:02 用户指令暂停（网络 DNS 污染，待恢复）。

## 恢复后的动作（必须重派，不复用半成品结论）
1. 先验网络：`adb shell "ping -c 2 bbs-api.miyoushe.com"` 或等价 curl 探针，**通了才继续**。
2. 重派 T6-SMOKE（派单照旧 + 追加「先验网络」一步）。
3. 走完整清单 ①–⑦。
