status: done
owner: T-MULTIACCT
files: [AccountContract.kt, AppGate.kt, MyScreen.kt]
evidence:
  - "改前闸门 git diff --quiet -- <三文件> EXIT=0"
  - "自检① lastSyncedAt: AccountContract.kt:14 声明 / AppGate.kt:157 赋值 / MyScreen.kt:594 使用"
  - "自检② AccountContract 仅 import compositionLocalOf；syncAge/SyncAge 无 Compose/资源/平台依赖"
  - "自检③ MyScreen 6 键逐字：account_last_sync / _never / _just_now / _minutes / _hours / _days"
  - "自检④ grep -rn 'ArcoAccount(' 仅 AppGate.kt:150 一处构造，已补 lastSyncedAt"
  - "commit b19cfc6 (AccountContract) + bd737e9 (AppGate+MyScreen)"
blockers: []
summary: 非活跃账号显示上次同步时刻；分档纯函数 syncAge 可单测；未碰 strings.xml/同步逻辑/网络。
updated: 2026-10-17 16:22
