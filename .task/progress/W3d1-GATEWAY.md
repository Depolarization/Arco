# W3d1-GATEWAY — gateway 移植（缩小范围重派）

状态：done

## 派单范围（仅 2 文件）
1. `LevelFullInfoClient.kt` → `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/gateway/`
2. `OwnRecordsClient.kt` → 同上
- org.json 保留（主代理已实证零重类），不改 JSON/请求/解析逻辑；依赖版本不动。

## 开工前摸底
- 两文件 `Log.` 调用**全部为 2 参** `Log.w(TAG, msg)`（7 + 5 处）⇒ **ArcoLog 契约无需扩 3 参重载**，commonMain/androidMain/desktopMain 三处 ArcoLog 文件零改动。
- `UgcCallCredential` 已在 `shared/src/jvmSharedMain/.../data/auth/AuthManager.kt` ⇒ OwnRecordsClient 构造依赖可满足。
- GatewayClient / ProtoCodec / GatewayModels / GameRecordsDecoder 已在 jvmSharedMain gateway 目录。
- app 侧唯一调用方 `SyncOrchestrator.kt`（未改）；测试目录无任何引用。

## 实际改动（逐条）
- `git mv` 两文件（rename 保留历史）。
- `import android.util.Log` → `import com.gimw.arco.platform.ArcoLog`；正文 `Log.w(TAG,` → `ArcoLog.w(TAG,`（7 + 5 处）。
- OwnRecordsClient `fieldsToJson` 二进制兜底：`android.util.Base64.encodeToString(f.bytesValue, NO_WRAP)` → `java.util.Base64.getEncoder().encodeToString(f.bytesValue)`。
- JSON / URL / 请求头 / 解析路径 / proto 字段号 / best-effort 语义：**一字未改**（diff 仅上述三类）。
- 遗留说明：两文件 KDoc 内仍有「调用方记 Log.w」「本层只保留 Android Log 信号」字样（属注释文本，非代码，门槛 ④⑤ 不受影响）；按「其余一字不改」未动，如需订正请主代理裁决。

## 验收门槛（全部实测）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL in 43s（1 条既有 warning：LevelFullInfoClient.kt:130 optString 传 null） |
| ② `:app:assembleDebug` | BUILD SUCCESSFUL in 34s |
| ③ `:app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest` | BUILD SUCCESSFUL in 23s；**0 failures / 0 errors / 0 skipped**；app 88 + shared(android) 269 = **357 守恒**；desktopTest 270（与基线 88-270-269 一致） |
| ④ `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑤ `grep -rn "android\.util\.Base64\|android\.util\.Log" shared/src/jvmSharedMain` | **0** |
| ⑥ app gateway 目录 | 仅剩 CommentClient / LevelHeatClient / StageDetailClient（三个不移植件） |

## commit
- `4e93a07` feat(移植W3d1): LevelFullInfoClient 迁入 jvmSharedMain
- `e5805cd` feat(移植W3d1): OwnRecordsClient 迁入 jvmSharedMain（含 Base64 替换）
- 本探针（见 `git log`）
