status: done
owner: T-SORTFN-TEST
files:
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/ui/screens/records/RankMatchesTest.kt (新建)
evidence:
  - "grep -c \"@Test\" RankMatchesTest.kt => 14"
  - "grep -n \"RecordsContract\" RankMatchesTest.kt => 无输出"
  - "package 行逐字 = package com.gimw.arco.ui.screens.records"
  - "commit a3d486e (仅该文件；git status 该路径已净)"
blockers: []
summary: |
  为排序视图纯函数写独立单测 14 例(A-N)：
  A KILL DESC 名次1..5 / B KILL ASC 同值并列仍 playAt 新→旧 / C DEATH ASC / D ASSIST DESC /
  E KDA DESC+ASC 含 death=0(5.0 有限非 Infinity，并列 playAt 定序) /
  F tie-break 确定性 playAt 大→小 / G DESC==ASC 顺序不翻转 /
  H 3有值+2缺值(尾部 rank=null, rankedCount=3, missingCount=2, 尾按 playAt 倒序) /
  I 全缺值 / J 空输入 / K 单局 rank=1 / L singleMatchKda 边界(5,0,0=5.0;0,0,0=0.0;delta 1e-9) /
  M rangeBounds 四档(ALL_LOCAL=null;其余端点直调 dayBoundsEpoch 复算) / N hasStats 三非null真/任一null假。
  期望值均按派单规格推导(未照抄实现表达式)；rangeBounds 用 dayBoundsEpoch 现算不手算时区。
  自检①②③通过。本工程约定子代理不跑 gradlew，编译/测试交主代理统一执行。
  闸门：开工前目标文件不存在(??)，属正常新建；未碰 RecordsContract.kt 及任何 jvmSharedMain 源码。
updated: 2026-10-17 16:40
