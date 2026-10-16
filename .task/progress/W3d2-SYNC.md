# W3d2-SYNC — SyncOrchestrator 移植（Context 穿线）+ KeepAlive 入 androidMain

状态：done

## 派单范围
1. `app/.../data/sync/SyncOrchestrator.kt`(748) → `shared/src/jvmSharedMain/.../data/sync/`
   - 伴生 `get(context: Context)` → `get(context: Any? = null) = createSyncOrchestrator(context)`（:app 调用点零改动）
   - `expect fun createSyncOrchestrator(context: Any?): SyncOrchestrator`
     - androidMain actual = 原 `create(app)` 体逐行照搬 + 双检锁单例（照 ArcoDatabase 范式）
     - desktopMain actual = 最小可编译（TODO/throw，W7 实装）
   - `android.util.Log` → `com.gimw.arco.platform.ArcoLog`
2. `app/.../data/keepalive/KeepAliveSchedule.kt` + `KeepAliveWorker.kt` → `shared/src/androidMain/.../data/keepalive/`
3. `ArcoLog` 补 3 参 `w(tag,msg,throwable)` 重载（既有 2 参不动）

## 摸底（实测）
- SyncOrchestrator 三参 `Log.w(TAG,msg,e)` 实测 **8 处**（非派单说的 3 处）；2 参 Log 若干。⇒ ArcoLog 必须补 3 参 w。
- 类体全部依赖类型已在 jvmSharedMain 可见：AuthManager/OwnRecordsClient/LevelFullInfoClient/LocalRepository/SettingsPreferences/CloudResultStore(接口)/CloudAccess/CloudBaseGateway/CloudBaseHttpImpl/CloudDataMapper/SeasonCapture/OkHttpAnnouncementHttp/ManualSeasonSeed/ReplicaMatchRepairPolicy/SyncOutcome/CloudRestoreOutcome。
- `create(app)` 依赖的 **Context 工厂**（DeviceIdProvider/CredentialStore/LocalRepository(app)/SettingsPreferences(app)/CloudResultStore(app)/AuthHttp）均在 androidMain ⇒ create 体只能在 androidMain actual。
- 调用点：AppGate(ui,禁改)/PeerRepository.android(禁改)/KeepAliveWorker 均 `SyncOrchestrator.get(context: Context)` ⇒ `Any?` 参数向后兼容，零改动。
- BackupIsolationTest 仅以字符串引用 "SyncOrchestrator" 类名，非编译依赖。
- WorkManager 只在 :app（2.10.2）；shared androidMain 无 ⇒ KeepAlive 迁入需在 androidMain 加同版本依赖（不新增版本轴）。
- KeepAliveRunner 已在 jvmSharedMain，androidMain 可见。

## 实际改动
1. ArcoLog 补 3 参 `w(tag,msg,throwable?)`：commonMain expect + androidMain actual(转发 `android.util.Log.w`) + desktopMain actual(stdout 打印 msg+throwable)。**2 参签名零改动**。
2. SyncOrchestrator `git mv` → jvmSharedMain/data/sync/：
   - import 去 `android.content.Context`/`android.util.Log`，加 `platform.ArcoLog`；create-only 依赖(DeviceIdProvider/CredentialStore/AuthHttp/CloudBaseHttpImpl/credentialSourceFromAuth)移出。
   - 伴生 `get(context: Any? = null) = createSyncOrchestrator(context)`；删 `@Volatile instance`+`create`。
   - 正文 `Log.`→`ArcoLog.`（20 处，含 8 处三参 w）；同步判定/落库/云上行/错误分级/重试**一字未动**。
   - 构造器 `private`→`internal`（**Context 穿线机械必需**：跨文件 actual 无法调 private ctor；模块内可见，:app 仍只经 `get()`，非公开构造）。
   - 新建 androidMain actual：逐行照搬原 create 体 + applicationContext + 双检锁单例（照 ArcoDatabase）；desktopMain actual = `throw NotImplementedError("W7")`。
3. KeepAliveSchedule/KeepAliveWorker `git mv` → androidMain/data/keepalive/；Worker `Log.w`→`ArcoLog.w`(2 参)。shared/build.gradle.kts androidMain 加 `androidx.work:work-runtime-ktx:2.10.2`（与 :app 同版，不新增版本轴）。

## 验收门槛（全部实测）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL（1 条 W3d1 既有 warning：LevelFullInfoClient:130） |
| ② `:app:assembleDebug` | BUILD SUCCESSFUL（AppGate/PeerRepository/KeepAliveWorker `get(context)` 零改动） |
| ③ 三测 | BUILD SUCCESSFUL；**0 failures / 0 errors / 0 skipped**；app 88 + shared(android) 269 = **357 守恒**；desktopTest 270 |
| ④ `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑤ `grep -rn "android\.util\.Log\|android\.util\.Base64" shared/src/jvmSharedMain` | **0** |
| ⑥ app sync/ 与 keepalive/ | 目标文件全部迁走，空目录已 rmdir |

## commit
- 见本系列 `feat(移植W3d2):` 4 个提交（ArcoLog / SyncOrchestrator / KeepAlive+依赖 / 本探针）。

