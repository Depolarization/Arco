# R1 调查棒 — Toast 全量普查（🔴 只读，仅初判，最终取舍由用户定）

- 普查命令：`grep -rn "Toast" --include=*.kt app/src/main`（另用大小写不敏感 `toast` 复查一次，捕获 `R.string.toast_*` 变体）
- grep 命中：`AppGate.kt:4`（import）、`AppGate.kt:338`、`AppGate.kt:355`（两处调用）、`QrImageSaver.kt:38`（注释提及，非调用）
- **实际 Toast 调用点共 2 处**，均在 `GateViewModel`（AppGate.kt），无任何 Composable 内直接调 Toast。

| # | file:line | 所在函数 | 触发场景 | 文案(key=值) | 同屏 Snackbar 先例 | 初判 | 理由 |
|---|-----------|----------|----------|--------------|-------------------|------|------|
| T1 | AppGate.kt:338 | `GateViewModel.toggleAutostart()` | 用户在「我的」页 (MyScreen.kt:119 开关行) 打开自启开关 → 本地写入 + `KeepAliveSchedule.schedule()` 成功后，若 `openAutostartSettings()` 返回 false（拉不起厂商自启设置页）才弹 | `R.string.autostart_on_toast` = 「已开启开机自启」(strings.xml:90) | 无（MyScreen 无 SnackbarHost） | **B 可省略** | 开关状态本身由 `autostart` StateFlow 驱动、用户点完即见（MyScreen.kt:116-122），提示与屏上结果重复；且文案说「已开启」而触发条件其实是「跳转设置失败」，语义错位，保留亦宜改文案而非原样留 Toast |
| T2 | AppGate.kt:355 | `GateViewModel.runUpdateCheck(manual=true)` | 用户在「关于」页点「检查更新」(AboutScreen.kt:80 → `requestUpdateCheck`)，结果 `UpToDate` 分支 | `R.string.update_up_to_date` = 「当前已是最新版本」(strings.xml:92) | 有：AboutScreen.kt:42/58/118（noBrowser 反馈走 Snackbar）；UpdateDialogs.kt:31-36 注释明示同口径改造先例 | **A 必要**（建议换 Snackbar 载体） | `UpdateUiState.UpToDate` 全工程无 UI 消费点（仅 AppGate.kt:354 写入），toast 是手动检查后唯一回执；去掉后按钮点了没反应。按 AboutScreen 既有 SnackbarHost 改造即可，非删除 |

## 已改造 / 注释残留记录（非调用点）

| 位置 | 说明 |
|------|------|
| QrImageSaver.kt:38 | 注释仍写「保存成功 Toast 三处必须同源」，实际该路径早已改造为 Snackbar：成功文案 `R.string.toast_saved_to_album_path` 经 `LoginViewModel.kt:173/194` 回执 → `LoginScreen.kt:194 snackbarHostState.showSnackbar()`；`toast_save_failed` 也只作 IOException message 走同一 Snackbar。注释措辞可顺手更新（本次未改） |

## 统计

共 **2** 处 Toast 调用：**A 1 / B 1 / C 0**。

---
红线遵守：本次只读，未修改任何工程文件；唯一产物为本 md + 探针 `.task/progress/R1.md`。
