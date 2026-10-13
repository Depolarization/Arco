---
id: R1
task: Toast 全量普查（只读）
status: done
updated: 2026-10-12 11:28
---
- 实际调用点 2 处（AppGate.kt:338 / :355，均在 GateViewModel）
- 分类：A 1（update_up_to_date，建议换 Snackbar 载体）/ B 1（autostart_on_toast）/ C 0
- QrImageSaver.kt:38 为注释残留，QR 保存早已走 LoginScreen Snackbar
- 报告：D:\AndroidStudioProjects\Arco\.agent_work\R1-TOAST.md
