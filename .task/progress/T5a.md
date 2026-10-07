# T5a 探针 · 导出/导入备份（纯本地）

- 状态：✅ done（2026-10-08，纯本地闭环；assembleDebug + testDebugUnitTest 全绿）
- 派单：`.task/dispatch/T5a.txt`
- 独占：`data/backup/**`(新)、4 实体(仅加 @Serializable)、`ui/screens/my/MyScreen.kt`、`res/values/strings.xml`、新 `ui/screens/my/backup/BackupViewModel.kt`
- 🔴 禁改：build.gradle.kts / SyncOrchestrator / domain/** / data/cloud/** / DAO / LocalRepository（后两者非独占，只读复用）

## 开工核对（只读）
- `org.jetbrains.kotlin.plugin.serialization` + `kotlinx-serialization-json:1.7.3` 已在 build.gradle 就绪 ⇒ 实体加 @Serializable 无需碰 gradle。
- 序列化惯例：`private val json = Json { ... }` + `json.decodeFromString(Serializer, text)`（见 AnnouncementHttp.kt）。
- AndroidViewModel factory 惯例：`factory(app, gameUid)`（见 SeasonViewModel.kt:110）。MyScreen 用 `LocalAccounts.current.firstOrNull{isCurrent}` 取 gameUid，无当前账号不渲染（Gate 保证登录）。
- 规格：§8.5.2 行1287 导入唯一「以文件为准」+ 必二次确认；§5.6 铁律2 印证「文件覆盖同主键、不删本地、不重置」是硬要求；W-15 给「未开启云同步可用导出/导入迁移」一句话。

## 🔴 关键偏差（派单前提 vs 现状）
派单 §三 说「逐条调既有 upsert（matches=upsertMatch REPLACE 复合主键…）」并「从 VM 取全量 4 表快照」。实际核查：
- `MatchDao` 只有 `insertAll(IGNORE)`、`getByLevel/observeWindow/observeEarliest`——**无 upsertMatch、无 REPLACE、无按 uid 全表查询**。
- `LevelStatDao` 只有 `insert(IGNORE)` + `latest()`——**无 REPLACE、无全表查询**（LocalRepository.upsertLevelStat 其实名不副实，底层是 IGNORE）。
- 仅 `SeasonDao.upsertSeason` / `ProfileDao.upsert` 是 REPLACE；DAO 与 LocalRepository 均禁改。

**决策**：快照与导入统一走 Room 的 `ArcoDatabase.openHelper` → `SupportSQLiteDatabase`：读 `SELECT * FROM <表> WHERE gameUid=?`（seasons 无 uid ⇒ 全表），写 `insert(table, SQLiteDatabase.CONFLICT_REPLACE, ContentValues)` 逐条。既满足「同主键覆盖 / 不删本地 / 不重置」，又不碰 DAO/LocalRepository。全部落在我新建的 BackupViewModel.kt（Android 层）。纯编解码 BackupCodec 仍零 Android 依赖、可单测。

## 步骤（每步单独 commit，前缀 M5:）
- [x] Step0 探针 doing + 偏差登记
- [x] Step1 4 实体仅加 @Serializable（不改字段/表结构）+ assembleDebug ✅（BUILD SUCCESSFUL；首跑 Kotlin 守护进程抖动复跑即绿）
- [x] Step2 BackupModels(BackupFile) + BackupCodec(encode/decode 纯函数) + encode→decode 往返单测 ✅（41 测 = 37 既有 + 4 新，0 失败）
- [x] Step3 BackupRepository：SAF write(uri,text)/read(uri):String，openOutputStream/openInputStream + use{} ✅（编译通过；导出用 mode="wt" 截断防脏字节）
- [x] Step4 BackupViewModel：全量 4 表快照 + importIntoLocal(CONFLICT_REPLACE) + uiState 状态机 ✅
      - seasons/profiles 复用既有 REPLACE 仓储（observeSeasons/listProfiles/upsertSeason/upsertProfile）；matches/level_stats 走 SupportSQLiteDatabase：读 `SELECT WHERE gameUid=?`、写 `insert(CONFLICT_REPLACE)` 逐条（不删本地、不重置）。
      - 🔴 坑：Room 2.7.1 是 KMP，`import androidx.sqlite.db.Cursor/SimpleQuery` 源码级不可解析（同包 SupportSQLiteDatabase 却可）⇒ 改「推断类型内联游标 + try/finally close」，不命名 Cursor。
      - ⚠️ 本仓库并发共享：T5b 正在改 `data/cloud/CloudBaseGateway.kt`（一度语法坏阻断全模块编译）；只暂存我自己的文件提交，禁改区一律不碰。
- [x] Step5 MyScreen「备份与迁移」分区 + 两个 SAF launcher + 二次确认 AlertDialog + strings.xml 新键 ✅（compileDebugKotlin 绿）
      - 分区在赛季分区之后、仅 current!=null 渲染；CreateDocument("application/json") 默认名 `arco-backup-u<gameUid>-yyyyMMdd`（Asia/Shanghai）；OpenDocument(arrayOf("application/json"))。
      - busy 时两按钮置灰；message→固定中文文案（reason/异常不进 UI）；pendingImport→AlertDialog 显示各表条数，确认才 confirmImport。
      - strings.xml 只加新键（含 W-15 backup_hint）；B11 规避：未把禁词原样写入。
- [x] Step6 自检 assembleDebug + testDebugUnitTest（既有 37 绿 + 往返测）+ 探针 done ✅
      - `:app:assembleDebug` BUILD SUCCESSFUL；`:app:testDebugUnitTest` 0 失败。
      - 我产物：BackupCodecTest 4（往返 / format 落地 / 两类异常）；既有 37 全绿。仓库并发另有 T5b 的 cloud 测试（亦绿，非我产物）。

## 新坑（待主代理合并进 PITFALLS.md，当前该文件被 T5b 占用不并行写）
| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|
| `import androidx.sqlite.db.Cursor/SimpleQuery` 报 Unresolved，同包 `SupportSQLiteDatabase` 却可解析 | Room 2.7.1 为 KMP，Cursor/SimpleQuery 源码级名不可直接 import（成员可用推断类型访问） | BackupViewModel.kt Step4 | 裸 SQL 读表时用 `db.openHelper.readableDatabase.query(sql, arrayOf<Any?>(uid))` + 推断游标 + try/finally `close()`，不要命名 `Cursor`/`SimpleQuery`；写侧 `insert(table, SQLiteDatabase.CONFLICT_REPLACE, ContentValues)` 不受影响 |
| 派单假设 `upsertMatch REPLACE` 存在 | 现状 MatchDao/LevelStatDao 只有 IGNORE 且无按 uid 全表查询，DAO 禁改 | 派单 §三 vs 代码 | 派发前用 grep 核对「既有 upsert」是否真存在、策略对不对；REPLACE 语义缺失时走 SupportSQLiteDatabase 或改用已有 REPLACE 仓储 |
| 全模块编译被 T5b 未提交的 cloud 语法错阻断 | master 并发共享工作树，两代理同分支 | Step4 首次 compileDebugKotlin | 只 `git add` 自己的文件；出错先按文件来源归属判定是否本任务所致，非本任务只登记不动手 |

## 保留项 / 未实现
- 无未实现项（导出/导入/二次确认/错误态/进行中置灰均落地，纯本地）。
- 未做（超派单范围，留给主代理/后续）：schemaVersion>1 的向前兼容迁移（当前仅认 v1）；导入前的跨账号（file.gameUid≠当前）提示；真机导出→改机→导入端到端验收（属主代理真机环节）。

## 收工摘要
T5a done。新增 `data/backup/{BackupModels,BackupCodec,BackupRepository}.kt`、`ui/screens/my/backup/BackupViewModel.kt`、`test/.../BackupCodecTest.kt`；改 4 实体(仅 @Serializable)、MyScreen(加「备份与迁移」分区)、strings.xml(只加键)。导入以文件为准、逐条 INSERT OR REPLACE、不删本地不重置、二次确认显示各表条数；错误态固定中文文案、进行中置灰。`:app:assembleDebug` 绿、`testDebugUnitTest` 0 失败（37 既有 + 我 4）。备份 JSON 顶层 `{format, schemaVersion, exportedAt, gameUid, matches[], levelStats[], seasons[], profiles[]}`。DAO 无 upsertMatch 的偏差已按此实现并在探针登记。
