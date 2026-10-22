status: done
owner: D-SYNC-VISIBLE
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/UploadMerger.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/SyncOrchestrator.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/my/MyScreen.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudResultStore.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/sync/UploadMergerTest.kt
evidence:
  - "改前闸门 git diff --quiet 5 文件 exit=0"
  - "commit 839d83e UploadMerger 无参 flushNow() + 单测7/8"
  - "commit 900f8d5 SyncOrchestrator.syncNow()（生产 flushNow 调用 @ SyncOrchestrator.kt:141）+ 失败分类日志"
  - "commit 74ad47f CloudResultStore failedAtMs/failReason/classifyFailure/formatFailedAgo"
  - "commit ae71d96 MyScreen 警告行+Snackbar 追加「· 相对时间」"
  - "验收：flushNow 生产调用 1 处；MERGE_UPLOAD_WINDOW_MS 保留；failedAt 命中 6 处；Disabled 分支不 record；strings.xml/AppGate 未动（工作区里它们的改动是并行子代理的）"
blockers: []
summary: T14+T11-a+T5-UI 完成。**需主代理接线**：AppGate vm.syncNow()（launchSync(force=true) 路径）改调 orchestrator.syncNow(onCloudRestore)，手动刷新即立即上行；新 i18n 键见 TODO 注释。
updated: 2026-10-22 18:40
