# T1-HEAT-DATA — 热度/推荐率 数据层

状态：**done**

## 交付（3 commits）
- `73e8619` HeatSample + HeatParser（纯函数）+ HeatParserTest
- `9a70b5a` LevelHeatEntity + LevelHeatDao + ArcoDatabase（v5→v6，MIGRATION_5_6）
- `d4fc0b3` LevelHeatClient（免登录）+ HeatRepository（云 RPC + 本地 Flow + createHeatRepository 工厂）

## 验收
- ① `./gradlew :app:compileDebugKotlin` ⇒ BUILD SUCCESSFUL
- ② `./gradlew :app:testDebugUnitTest --tests "...HeatParserTest"` ⇒ BUILD SUCCESSFUL；
  证据：`app/build/test-results/testDebugUnitTest/TEST-com.gimw.arco.data.heat.HeatParserTest.xml`
  tests=8 failures=0 errors=0
- ③ HeatParser.kt 内 `hot_score`×4 / `good_rate`×3
- ④ `grep -c "class LevelHeatEntity"` == 1
- ⑤ MIGRATION_5_6 随 ① 编译通过；DDL 与 kapt 生成的 `app/schemas/com.gimw.arco.data.local.ArcoDatabase/6.json`
  的 createSql 逐字一致：`levelId TEXT NOT NULL, sampledDay TEXT NOT NULL, hotScore INTEGER, goodRatePct REAL,
  updatedAt INTEGER NOT NULL, PRIMARY KEY(levelId, sampledDay)`（exportSchema 未关，6.json 已生成）

## 关键发现（影响后续任务）
🔴 **org.json 在 JVM 单测里是 android.jar 的 not-mocked 桩**：`JSONObject(json)` 直接抛，被 runCatching 吞成 null
⇒ 首版 rawHot/rawGood 三条测试全红（`expected:<2860> but was:<null>`）。
工程未配 `testImplementation("org.json:json")`，且 build.gradle.kts 不在本任务独占清单 ⇒ 不能加依赖。
处理：HeatParser 信封解析改用 **kotlinx.serialization**（build.gradle.kts:115 已依赖，派单明文允许"确认已依赖"），
路径改由单测真实覆盖。`LevelHeatClient` 请求体仍按 LevelFullInfoClient 用 org.json（只在 Android 运行时跑，无碍）。

## 留给总控的两件事（本任务无权动）
1. `app/schemas/com.gimw.arco.data.local.ArcoDatabase/6.json` 已生成但**未提交**（不在独占清单）⇒ 需有人 add，否则 v6 schema 基线缺失。
2. `HeatRepository.fetchOfficial()` 目前只读不落库（派单 F 未要求）；若详情页要"当前值也入序列"，需 UI 任务明确后再加。

## 未碰
ui/、strings.xml、domain/rank/、data/sync/、data/cloud/ 既有文件（只读参照）。
工作区剩余 `.agent_work/kv_capture/*`、`.task/progress/T1-HEAT-DATA.md` 非本任务提交范围。
