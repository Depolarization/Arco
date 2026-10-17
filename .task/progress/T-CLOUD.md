status: done
owner: T-CLOUD
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudGateway.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudBaseGateway.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudResultStore.kt
  - shared/src/androidMain/kotlin/com/gimw/arco/data/cloud/CloudResultStore.android.kt
  - shared/src/desktopMain/kotlin/com/gimw/arco/data/cloud/CloudResultStore.desktop.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/local/dao/MatchDao.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/local/LocalRepository.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/SyncOrchestrator.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/sync/SyncContract.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/login/AppGate.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/my/MyScreen.kt
evidence:
  - "闸门: 开工前 git diff --quiet <11 文件> 全 clean"
  - "① sincePlayAtSec 三文件都有(CloudGateway/CloudBaseGateway/SyncOrchestrator)"
  - "② play_at=gte: CloudBaseGateway:108 新增,位于 downloadCloudData 的 pagedSelect query 尾部;:134 是既有 fetchPublicGames(未动,派单外)"
  - "③ code Long? 计数=4 (>=3): CloudUploadResult/LastUpload/record/CloudLastUpload"
  - "④ KEY_CODE 两实现都有(android put/getString + desktop setProperty/getProperty)"
  - "⑤ cloud_sync_failed + cloud_sync_failed_with_code 两键都在 MyScreen"
  - "⑥ LocalCloudStatus MyScreen 消费(import + current)"
  - "⑦ MSG_SKIPPED_NEVER / MSG_SKIPPED_NOT_DUE 两常量都判"
  - commit 64c2803 第1步 / 88c37ee 第2步 / 0910168 第3步
blockers: []
summary: |
  三步完成:
  [第1步 下行增量] 改前: downloadCloudData 每次全量分页拉 N 行(limit=200 逐页,频率↑线性放大 egress)。
    改后: 传 sincePlayAtSec,查询尾追 &play_at=gte.<水位>,只拉水位之后的行。
    水位=本机 MAX(playAt) − 1天重叠(CLOUD_RESTORE_OVERLAP_SEC=86400),本机空(换机/新账号)⇒ null 走全量。
  [第2步 错误码] InvalidCredentials.code → CloudUploadResult.code → LastUpload.code → 落盘 #code(android/desktop)
    → SyncContract.CloudLastUpload.code → AppGate 映射 → SyncOrchestrator 失败 record。全程独立字段,不进 message 串。
  [第3步 UI] MyScreen 根组合 LaunchedEffect(key=lastUpload.atMs) 消费 LocalCloudStatus,失败弹 Snackbar 带错误码;
    跳过 MSG_SKIPPED_* 两种正常态。这是 LocalCloudStatus 在 AppGate:464 provide 后 UI 层的首个消费者。

  偏差登记(派单外,一行): 派单第3步原写「单方法加默认参 sincePlayAtSec=null」。因越权不可改的
    shared/src/jvmSharedTest/.../PeerRepositoryTest.kt:37 有 1 参 override downloadCloudData,单方法加参会令其失配编译失败;
    故改为「保留抽象 1 参 + 新增带默认体的 2 参重载(downloadCloudData 委托全量)」,CloudBaseGateway 覆写 2 参做增量。
    行为等价,既有调用点/两个测试不破。请主代理知悉。

  闸门②/④字面 grep 与既有代码风格不符处: ② play_at=gte 现 2 处(第 2 处是既有 fetchPublicGames);
    ④ 源码无字面 "#code"——两实现按既有 #ok/#msg 风格经 key(gameUid, KEY_CODE) 组出运行时 "$gameUid#code"
    (#ok/#msg 字面同样不在源码)。语义达标,非实现缺陷。
  未跑 gradlew(工程约定);未触碰 strings.xml/PlatformEnv/ArcoLog/pendingCloudMatches/RLS。
updated: 2026-10-17 21:25
