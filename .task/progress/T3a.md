# T3a 探针 · M3 分析层纯函数 + JUnit 单测

- 状态：🔄 doing（2026-10-08 派发）
- 派单：`.task/dispatch/T3a.txt`
- 独占：`domain/model/TimeWindow.kt`、`domain/stats/**`、`data/gateway/GameRecordsDecoder.kt`、`OwnRecordsClient.kt`(小改)、`app/src/test/**domain/stats**`、`test/resources/P1_game_records_menggong.bin`

## 步骤
- [x] Step1 TimeWindow + Match 模型
- [x] Step2 全部 §6.1 纯函数
- [ ] Step3 GameRecordsDecoder + OwnRecordsClient 委托
- [ ] Step4 真实 bin 端到端验收单测（§8.3 基准表）
- [ ] Step5 边界单测 + assembleDebug
- [ ] done

## 前置取证复算（Step1 之前）
用 `.agent_work/t3a_probe.py`（纯 python 复刻 ProtoCodec 跳层 + §4.3 映射）对
`.document/evidence/kv_capture/P1_game_records_menggong.bin` 原样重算，**§8.3 基准表逐项命中**：
N=76；33/27/15/1/0；胜率 0.55；净胜 +6；n=60；ΣK/D/A=418/386/355；场均 6.9667/6.4333/5.9167；
KDA 2.0026；连胜6/连败4/当前+2；活跃日 5（10-01/04/05/06/07）；maxK=18；最佳KDA局 10.5（K7/A14/D2）；
跨度 2026-10-01 16:27:28 ~ 2026-10-07 02:46:57；24桶 = 11,15,8,0×12,7,8,6,0,0,2,9,10。
⇒ 基准表可信，Kotlin 侧差异即为实现问题（非数据问题）。周内分布 [周一..周日]=[27,31,16,1,0,0,1]（补充口径）。

## Step1 落点
- `domain/model/TimeWindow.kt`：`fromEpochSecond`(00:00:00) / `toEpochSecond`(23:59:59) / 两个 milli / `contains(epochSecond)` / `days`；时区取自 `ArcoConstants.ZONE`（=写死 Asia/Shanghai）。
- `domain/stats/Match.kt`：`Match(playAt, kill?, death?, assist?, result?)` + `MatchResults` 常量（WIN/LOSE/FINISHED/UNFINISHED，null=未知）。
- 未动 `ArcoConstants.kt`（不在派单独占清单内），故结果字符串常量放本文件。

## Step2 落点（`domain/stats/MatchStats.kt`）
`MatchOutcome` + `Match.outcome()/isDecided()` + `MatchStatsSummary`（含 `share(count)` 出四态占比）+ `summarize(matches, window)`。
关键口径决定（都写进 KDoc，UI 侧不要再重复判断）：
- 「有战绩局」= `result ∈ {WIN, LOSE}`（§6.1 明写 n = 胜+负）；完成 / 未完成 / 未知既不 Σ 也不进分母。
- 缺值局：胜负局内某项 K/D/A 为 null ⇒ **计 0 进 Σ、n 不变**（派单④「按有值汇总、分母按有战绩局」）。
- `winRate` / `longestWinStreak` / `longestLoseStreak` 在 `胜+负=0` 时为 null；`avg*` / `kda` / 单局峰值在 `n=0` 时为 null。
- `currentStreak` 正=连胜、负=连败；最新一局非胜负局 ⇒ null（§8.3.1 禁止 0）。
- 并列取最早 ⇒ 除数值外再带 `maxSingleKillPlayAt` / `bestMatchKdaPlayAt`，单测可断言选中了哪一局。
- 单局最佳 KDA 的分母同样 `max(D,1)`，D 缺失按 0→1。
- 字段命名 `gapSeconds`（🔴 不叫 duration/时长）；时区全部走 `ArcoConstants.ZONE`。

## ⚠️ 构建环境现状（Step2 结束时）
`./gradlew :app:compileDebugKotlin` 目前**因 T3b 在改的 `ui/components/ArcoCharts.kt`、`ui/components/ResultTag.kt` 报错而失败**（`grep ^e:` 去重后仅这两个文件，均属 T3b 独占区，我不动）。
⇒ 我的口径验证改用**隔离 harness**：只用 kotlinc 编译 `domain/**` + `data/gateway/ProtoCodec.kt` + `GameRecordsDecoder.kt` + 单测，直接跑 JUnit（见 Step4）。
🔴 收工前仍必须回到派单指定的 gradle 命令跑全绿；若届时仍被 ui/** 阻塞，如实写进报告。

## 收工摘要
（待填）
