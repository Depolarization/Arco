status: done
owner: P0-LADDER-DIAG
files: [.agent_work/P0-ladder-report.md]
evidence:
  - .agent_work/P0-ladder-report.md (509行, A~F六节, 83处文件:行号, 全部回读校验)
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/SyncOrchestrator.kt (466/467/481/500 四重嵌套)
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/UploadMerger.kt:31 (进程级SupervisorJob, 无生产flushNow)
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/sync/ProbeDecision.kt:52-54 (FORCED_12H保底地板)
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/rank/RankSimulation.kt:72,88 (外层循环是seasons, 每赛季无条件add)
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/settings/SettingsPreferences.kt:21,113-115,134 (默认true无迁移链)
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudBaseGateway.kt:119-121,184-193,243-260
  - .agent_work/ladder.sql §3.1 (RPC入参合法, 排除服务端拒绝)
  - git log add05f1=2026-10-18 17:39:35 / ebf1510=17:59:51 (天梯代码今天才落地)
blockers: []
summary: 根因=天梯上报代码今天17:39才落地，而库内5190局战绩是旧包积累的；新代码需 runOnce→cloudBackupEnabled→10min debounce窗口进程存活到期→uploadNew成功 四条同时成立才写一行，而flushNow仅测试调用、进程死即静默丢弃且无重试。主代理5环裁决：确认3(上行成功/唯一调用点/ladderVisible默认true)，推翻2(UpToDate不能永久阻断，FORCED_12H是12h保底地板；tier_scores非空，simulate外层循环是seasons且每赛季无条件add)。推荐修复=方案1(把reportLadderScores从UploadMerger窗口移到recomputeRanks之后，1行移动) + 方案3(独立一次性回填挂点解决存量玩家)；不推荐方案4服务端pg_cron(需把simulate含800新手保护逻辑在plpgsql重写，双实现必然漂移)。待用户裁决点=方案1会推翻现有纪律①「备份失败就不报」。未改任何产品代码，未连库，未提交。
updated: 2026-10-18T19:41:00