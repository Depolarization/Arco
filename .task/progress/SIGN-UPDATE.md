# SIGN-UPDATE · 更新清单签名校验（ECDSA P-256 / SHA-256）

状态：doing

## 派单范围（4 源文件 + 新测试）
- `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/update/UpdateApi.kt`
- `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/update/UpdateModels.kt`
- `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/update/UpdateChecker.kt`
- `shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/ArcoConstants.kt`
- `shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/update/`

## 改前闸门
`git diff --quiet -- <上面 4 个 kt>` ⇒ **exit 0**（2026-10-19 19:12）⇒ 四文件均无未提交改动，放行。
（工作区另有他人未提交改动 `LadderScreen.kt`，非本任务范围，不碰。）

## 开工前取证
- `UpdateApi.fetchUpdateInfo()` 现状：`UpdateMirror.candidates(UPDATE_JSON_PATH)` 四镜像，逐个
  `fetchText(url)` → `decode<RemoteUpdateInfo>`，**首个成功即 return**（原 :59-74），无签名校验。
- `java.util.Base64` 在 minSdk=24 是否可用：**已验证可用**，非盲赌。
  证据①`app/build.gradle.kts:87 isCoreLibraryDesugaringEnabled = true`、
  :104 `coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")`；
  证据② 解包 `desugar_jdk_libs-2.1.5.jar` 内含 `java/util/Base64.class` / `Base64$Decoder.class`
  ⇒ desugar 已在 API 26 以下提供该类。工程内既有先例：`OwnRecordsClient.kt:334`
  已在 jvmSharedMain 用 `java.util.Base64.getEncoder()`。
- `Signature "SHA256withECDSA"` / `KeyFactory "EC"` 均为 Android API 9+ 平台 JCA 能力，minSdk 24 无风险。

## 进度
- [x] 改前闸门 / 取证
- [ ] A 常量
- [ ] B 模型
- [ ] C 取清单并验签
- [ ] D 上层降级判定
- [ ] 单测
- [ ] 验收 + 提交