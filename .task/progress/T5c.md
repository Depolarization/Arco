# T5c 探针 · 云接入同步主流程 + 跨设备下行恢复（R1–R7）

- 状态：✅ done（2026-10-08）
- 派单：`.task/dispatch/T5c.txt`
- 独占：见派单 §一（CloudGateway/Noop/CloudDataMapper 新/SyncOrchestrator/MatchDao 仅加1查询/LocalRepository 仅加转发/SyncContract/AppGate/MyScreen 仅 SyncSection/strings 只加键）
- 🔴 前提事实：`ARCO_CLOUD_SALT` 未配置 ⇒ 云 disabled。完成标准=构建过 + 单测绿 + disabled 真机不崩；**不得声称云已联通**。

## 步骤（每步单独 commit，前缀 M5:）
- [x] Step0 探针 doing
- [x] Step1 CloudGateway 接口加 downloadCloudData；Noop 返回 DISABLED；assembleDebug
- [x] Step2 CloudDataMapper 纯函数（matches/levelStats/seasons + Number 转换 + missingPlayats）+ 18 单测全绿
- [x] Step3 SyncOrchestrator：create 按盐选云；sync 加进度回调；提取 restoreFromCloud（IGNORE 只补 + R6 markCloudSynced + seasons REPLACE）；MatchDao/LocalRepository 加方法
- [x] Step4 restoreFromCloudManually + CloudRestoreOutcome；UI：SyncContract(CloudRestore/Running 升级/CloudStatus)、AppGate 接线、MyScreen SyncSection 云状态行+W16+[从云端恢复]；strings 只加键
- [x] Step5 自检 assembleDebug + testDebugUnitTest（74+20=94，0 失败）；探针 done

## 新坑（随时登记，收工交主代理并入 PITFALLS）
| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|

## 保留项 / 未实现
- 云现场 4 验证仍 blocked（SALT + 静默注册）；跨设备端到端真机恢复待 SALT。
- [绑定云账号] 入口：SALT 构建期注入，运行时无目标，未做（派单 §四）。
