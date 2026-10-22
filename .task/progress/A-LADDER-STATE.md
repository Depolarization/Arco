status: done
owner: A-LADDER-STATE
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudGateway.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudBaseGateway.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderViewModel.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/screens/ladder/LadderScreen.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/peers/PeerRepositoryTest.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/cloud/CloudBaseGatewayTest.kt
evidence:
  - "改前闸门 git diff --quiet（6 文件）exit=0"
  - "commit 00e9ae6 网关侧（T2 + T9 接口） / commit cb5621c UI 侧（T9 兜底 + T10 三分类）"
  - "闸门1：CloudBaseGateway.kt 的 emptyList() 只剩 CloudSnapshot 默认值（:456-458），fetchLadderRanking(:234-263) 内 0 处"
  - "闸门2：RPC_LADDER_SEASON_STATUS 定义 :64 + 使用 :273"
  - "闸门3：fetchLadderSeasonStatus 共 12 处（接口 3 / 实现 1 / VM 2 / 测试 5 / FakeGateway 1）"
  - "闸门4：EmptyReason 在 LadderViewModel.kt:99 定义并被 LadderScreen.kt:621-633 使用"
  - "单测：改写 2 条旧「吞成空榜」用例为断言抛出；新增 6 条（探针解析/anon/失败返回 null + 非数组抛 ProtocolChanged + 合法空榜不抛）"
blockers: []
summary: >
  T2/T9/T10 客户端半边落地：网关失败必抛（Transport(null) / ProtocolChanged），
  新增只读探针 arco_ladder_season_status（失败返回 null，永不抛）；
  VM 在本地无赛季时用 current_season_key 兜底（本地有赛季 ⇒ 零额外请求），
  空榜按 NoSeasonData / SeasonNotSynced / ReallyEmpty 三分类，
  无赛季时清 loading/error（顺带修掉「无赛季 ⇒ 永远转圈」）。
  未编译未跑测（按指令 gradlew 归主代理）。strings.xml 未动，新文案以 TODO(i18n) 注释交主代理。
  注意：接口签名返回 LadderSeasonStatus?（可空），因为任务同时要求「失败一律返回 null」。
updated: 2026-10-22 17:42
