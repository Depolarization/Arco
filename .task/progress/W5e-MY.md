# W5e-MY — UI 迁移收官：transfer 三件 + MyScreen 迁入 jvmSharedMain，BackupFileIo 契约新建，删「我的」页槽

状态：done（2026-10-16）

## 结论
`:app` 只剩壳（MainActivity/ArcoApp/ArcoTheme 接线）与不移植清单（detail/my-heat/heat/detail/auth/cloud/
gateway/peers/season/settings/update/window 的 Android-only 件）。transfer 三件 + MyScreen 已在
jvmSharedMain（包名不变）；W5d 临时槽位删净，ArcoNavHost 直接引用 MyScreen。357 守恒、双端+桌面编译全过。

## 提交（2 个 feat(移植W5e) + 本探针）
- `e3cf647` transfer 三件+MyScreen 迁入 jvmSharedMain，BackupFileIo 契约新建（更正 W3b 误报）
- `2c6405a` 删 W5d「我的」页临时槽位（PlatformSlots 删除、ArcoNavHost 直接 import、MainActivity 还原）

## 验收门槛实测（JAVA_HOME=ms-21.0.12.1）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL |
| ② `:app:assembleDebug` | BUILD SUCCESSFUL（`:desktop:compileKotlin` 亦过，另加） |
| ③ 三套测试 | app **51**/0/0、shared(android) **306**/0/0、desktop **307**/0/0 ⇒ **51+306=357 守恒**（BackupCodecTest 7 + BackupIsolationTest 2 随迁，desktop +1 桌面独有，同 W5a–W5d 口径） |
| ④ `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑤ `grep -rn "LocalContext\|FileProvider\|ContentResolver" shared/src/jvmSharedMain` | **0**（首轮 6 处全在注释里 ⇒ 措辞去标识符后归零） |
| ⑥ `:app` 下 `ui/screens/my/` | 仅剩 `MyHeatCard.kt`；`data/transfer/` 已消失（含 app 测试目录） |
| ⑦ `grep -rn "LocalMyScreen" shared/src app/src` | **0** |
| ⑧ 导出/导入行为不变 | 见下取证 |

### 🔴 门槛⑧ 取证（`e3cf647^` 原文件 tr -d '\r' 后逐行 diff）
- MyScreen 净 diff 85 行，全部落在 imports / 三处 LocalContext 撤出 / 选择器与分享的契约调用改名 / W5e 注释；
  「空库友好文案」「Snackbar Long 显式时长」「ActionPerformed 才分享」「`cache ?: 原句柄` 回退」序列逐字未动。
- BackupRepository 净 diff 仅 export/inspect 签名（resolver+uri→handle: Any?）与三处 expect 接缝；
  `IOException("本地无数据可导出")`、账号并集/占位行边界决策、merge 差集计数与注释**逐字保留**。
- androidMain actual 三处为原代码搬家：`openOutputStream(uri, "wt")` / `openInputStream().readBytes()` /
  cacheDir+`fileprovider` 复制 / `ACTION_SEND + FLAG_GRANT_READ_URI_PERMISSION` chooser（Activity context 直启，无新增 flag）。
- MyScreen 内 `MyHeatCard()` 注释调用与死代码纪律注释保持原样（仅 item 注释块随文件搬家）。

## BackupFileIo 契约形态（本单核心；🔴 更正 W3b「契约已定义」误报 —— 实为本单新建）
```kotlin
// jvmSharedMain/data/transfer/BackupFileIo.kt —— handle 一律 Any?（Android=文档 Uri），零 android.* 类型
internal const val BACKUP_MIME = "application/octet-stream"
@Composable internal expect fun rememberBackupExportPicker(onPicked: (Any?) -> Unit): (String) -> Unit   // CreateDocument
@Composable internal expect fun rememberBackupImportPicker(onPicked: (Any?) -> Unit): (Array<String>) -> Unit // OpenDocument
internal expect suspend fun readBackupBytes(handle: Any?): ByteArray
internal expect suspend fun writeBackupBytes(handle: Any?, bytes: ByteArray)   // Android 侧 "wt"
internal expect fun copyBackupForShare(handle: Any?, fileName: String): Any?  // 失败=null ⇒ 调用方回退分享原句柄
@Composable internal expect fun rememberBackupShare(): (Any?, String) -> Unit // 闭包捕获 LocalContext（仅 androidMain 出现）
```
- 选择器**也在契约内**：activity-compose 无 desktop 变体（W5d 坑 1）⇒ 派单三件事之外必须把 SAF 选择器一并 expect 化，否则共享侧无法触发。
- android actual = SAF+FileProvider 原逻辑；resolver 改 appContextOf(null)（ContentResolver 对同一 SAF Uri 等价），
  share 仍用 LocalContext.current 的 Activity（行为逐字）。desktop actual = 占位：launch 静默 no-op、
  read/write 抛 `NotImplementedError("W7: …")`（当前不可达，照 SyncOrchestrator.desktop 先例）。

## 实测踩坑 / 与派单假设的差异（主代理追认点）
1. 🔴 **Room 的 jvm/desktop 变体既没有 `RoomDatabase.withTransaction` 扩展、也没有 `openHelper`**
   （实测 javap room-runtime-jvm 2.8.5：RoomDatabase 无 getOpenHelper，withTransaction 只在 room-runtime-android）。
   ⇒ 派单「room.withTransaction KMP 可用 ⇒ 只有 SAF 要抽 expect」不成立：merge 事务与 readAllLevelStats 游标
   两处也得接缝：`internal expect suspend fun <R> ArcoDatabase.inBackupTransaction`（android actual =
   `withTransaction { block() }` 逐字；desktop actual = `useWriterConnection { it.immediateTransaction { } }`，
   对齐 Android 侧 BEGIN IMMEDIATE 语义）+ `internal expect fun ArcoDatabase.readAllLevelStatsRows`
   （android actual = 原游标代码逐字；desktop actual = NotImplementedError，导出在选择器层已 no-op，不可达）。
2. **SectionCard internal→public**：MyHeatCard 按裁决留 :app 却调用 MyScreen 里的 internal SectionCard
   （W5a 坑 1 五度再现）⇒ 放开 public，同包名跨模块可见，MyHeatCard.kt 零改动。
3. **BackupRepository 同名 `Any?` 工厂**（照 W5b CredentialStore / ArcoDatabase.getInstance 先例）：
   android actual 走 `appContextOf(context)` 取库（ArcoApp 已装 holder），desktop 忽略 context。
4. BackupIsolationTest 的源码目录扫描路径改指 `src/jvmSharedMain/.../transfer`（两候选兜 user.dir 差异）；
   隔离禁串扫描范围不变（BackupFileIo.android.kt 里的 fileprovider 字符串不含任何 sync/cloud 禁串）。

## 小步进度
- [x] A. git mv 4+2 文件 + 清 :app 空目录
- [x] B. BackupFileIo 契约（expect + android 逐字 actual + desktop 占位）
- [x] C. BackupRepository 去 SAF + 事务/游标两接缝
- [x] D. MyScreen 去平台化 + SectionCard public
- [x] E. 删槽三处 + 门槛①–⑧ 全过（见上表）

---

## ✅ 主代理独立终验（2026-10-16 21:1x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| ①② | ✅ BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **51/0/0**、shared desktop **307/0/0**、shared android **306/0/0**；**守恒 51+306 = 357** |
| ④ `import android.` in jvmSharedMain | ✅ **0** |
| ⑤ `LocalContext`/`FileProvider`/`ContentResolver` | ✅ **0** |
| ⑥ app `ui/screens/my/` | ✅ 仅剩 `MyHeatCard.kt`；`data/transfer/` 已消失 |
| ⑦ `LocalMyScreen` 残留 | ✅ **0**（槽位删净） |
| ⑧ 导出/导入三行为 | ✅ 净 diff 取证在探针，逐字保留 |

**主代理裁定**：
1. 🔴 **追认「Room jvm 变体无 `withTransaction`/`openHelper`」——并确认我派单写错了**。子代理实测 `javap room-runtime-jvm 2.8.5`：`RoomDatabase` 无 `getOpenHelper`，`withTransaction` 只在 `room-runtime-android`。
   ⇒ 我派单写的「`room.withTransaction` 是 KMP 可用的 ⇒ 只有 SAF 要抽 expect」**不成立**；子代理正确地补了**两处额外 expect 接缝**（`inBackupTransaction` 事务 + `readAllLevelStatsRows` 游标）。
   **这是本轮第 2 次「子代理用实测纠正我的假设」**（第 1 次是 W3b 的 `SystemClock`）。
2. ✅ **追认** `SectionCard` `internal`→`public`（MyHeatCard 留 :app 却调用它，W5a 坑五度再现；同包名跨模块可见，MyHeatCard.kt 零改动）。
3. ✅ **追认** `BackupRepository` 同名 `Any?` 工厂（照 W5b `CredentialStore` / W3a `getInstance` 先例）。
4. ✅ **追认** `BackupFileIo` 契约形态（含把 SAF **选择器**一并 expect 化——因 `activity-compose` 无桌面变体，W5d 坑 1 再现）。

**🎯 W5e 状态：done（主代理已终验）**

---

## 🎯 W5（Task 5 · UI 共享层迁入）收官判定

| 项 | 结果 |
|---|---|
| 迁入 shared 的 UI | `theme`(3) + `components`(8) + `screens/{home,rank,records,season,my}` + `login`(5) + `navigation` + `about` + `sync` + `update` |
| 落 `:shared` androidMain 的 Android-only | `QrImageSaver` / `AutostartRouting` / `keepalive` 等 |
| `:app` 剩余 | **17 文件** = 壳 2 + **不移植清单 15**（detail 8 / heat 3 / gateway 3 / MyHeatCard 1） |
| 单测 | **357 全绿守恒**（自 356 起逐单校验，从未破） |
| `jvmSharedMain` 平台泄漏 | **0** |
| R8 | ✅ 通过（W5d 复测） |

**W5 的 4 个关键实测结论（供 W6/W7 复用）**：
1. **CMP 1.8.2 × androidx bom 2025.09.00 零冲突**（material3 同钉 1.3.2）。
2. **共享 UI 用的平台工厂必须是 `expect`**（只在 androidMain 放宽 `Any?` 对 jvmSharedMain 不可见）。
3. **平台 CompositionLocal 不止 `LocalContext`**：还有 `LocalConfiguration`；`activity-compose` 的 `BackHandler` 无桌面变体。
4. **Room jvm 变体无 `withTransaction`/`openHelper`** ⇒ 事务与游标必须开 expect 接缝。
