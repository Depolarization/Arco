---
task: UI-B
status: done
updated: 2026-10-12 17:16
---
## 改动点
- AppGate.kt:352-356 UpToDate 分支删 Toast，改 `if (manual) UpToDate else Idle`；markUpToDate 保留；Toast import 保留（:338 autostart 仍在用）
- AppGate.kt:371-374 新增 `consumeUpToDate()`（dismissUpdateDialog 旁）
- AppGate.kt:424-427 UpdateUiActions 构造追加 `consumeUpToDate = vm::consumeUpToDate`；`LocalUpdateState provides updateState` 原本已存在（:423）
- UpdateContract.kt:17-20 UpdateUiActions 为 data class（非任务书所述接口），按既有函数属性风格加 `val consumeUpToDate: () -> Unit`；`LocalUpdateState`（非空、默认 Idle）原本已存在（:22），未新增可空版
- AboutScreen.kt:43-56 `val upToDate = stringResource(R.string.update_up_to_date)` 取文案；`updateState = LocalUpdateState.current`；`LaunchedEffect(updateState)` 先 consumeUpToDate 再 showSnackbar；补 import LaunchedEffect/LocalUpdateState/UpdateUiState
- strings.xml:203-204 about_rank_note_title→「段位说明」；about_rank_note_body 按用户批准文本逐字替换（\n 转义照既有写法）

## UpdateActions 实现处
- UpdateUiActions 是 data class，全仓构造点仅 1 处（AppGate.kt:424）；无 `: UpdateActions` 接口实现类；测试源无构造引用
