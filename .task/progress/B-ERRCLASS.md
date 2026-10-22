status: blocked
owner: B-ERRCLASS
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/ArcoAuthClient.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/cloud/ArcoAuthClientTest.kt
evidence:
  - "改前闸门：8/8 文件 `git diff --quiet` 通过（全 CLEAN），工作树仅 .task/progress 未跟踪"
  - "T3-a 已落地并 commit 7b854ab：分类改为短码优先——UPSTREAM_FAULT_CODES(mihoyo_upstream_timeout / _unavailable / _bad_payload) 即便 4xx 也判 Transport；5xx / server_config_missing / internal_error 维持 Transport；game_uid_not_owned 与其余 4xx（含 mihoyo_credentials_rejected）维持 InvalidCredentials；老短码 mihoyo_verify_failed 无新分支（测试 fetchJwt_401VerifyFailed 锁住）"
  - "验收 1：grep -n mihoyo_upstream_timeout ArcoAuthClient.kt → 命中 :201（集合定义，另有注释）"
  - "新增 5 个用例（4xx 上游码 / 503 上游码 / 401 rejected / 4xx 无 error 字段 / 老码兼容注释），未跑 gradlew（R3，主代理统一编译）"
blockers:
  - "T3-b 落点错文件：`UpdateResult`（含 NoSource）定义在 data/update/UpdateChecker.kt:7-11，**不是**独占清单里的 UpdateApi.kt；异常→NoSource 的收敛也在 UpdateChecker.kt:26-27/41-43/51。AppGate 只能收到一个无参数的 NoSource，无法区分 Network / Signature / NoSource ⇒ 不新增 UpdateChecker.kt 就做不到「说真话」，只能把三种都写成同一句话（半成品 + 网络故障被说成「无法获取更新信息」，仍是假话）。"
  - "AppGate 授权行号已失效：当前 378-412 落在 launchSync 内部（catch/finally），而派单同时写明 launchSync 一行都不许碰；更新检查段实际在 447-470（requestUpdateCheck / runUpdateCheck，NoSource 映射在 :468）。按 378-412 改会直接违反禁令。"
  - "T13 需要的能力在禁改文件里：cookie_token 是 AuthManager.creatorCenterCookie(record) **现场从 stoken 派生**（AuthManager.kt:897 / deriveCookieToken:974），而该方法与 currentRecord():1198 都是 private 且只服务活跃账号；公开的 loadCredential(k):630 返回的 StoredCredential **没有 cookie_token 字段**（AuthModels.kt:186-241，只有 stoken/stokenCookie/cookieString/accountId/gameUid）。照派单字面实现（遍历 savedAccountKeys + loadCredential + fromCreatorCookie(cred.cookieString)）会恒返回 null ⇒ CloudException.Disabled ⇒ 连活跃账号的云同步一起坏掉。"
  - "兜底通路已排除：credentialSource 签名是 suspend (gameUid) -> ScanCredential?（CloudAccess.kt:46、ArcoAuthClient.kt:95），拿不到 accountKey，也无法从入参绕过派生。"
summary: T3-a 完成（commit 7b854ab）；T3-b 需授权 UpdateChecker.kt + 把 AppGate 范围改到 447-470；T13 需 AuthManager 暴露按 key 取创作者凭据。两项均已定位到确切缺口，等主代理裁决。
updated: 2026-10-22 18:20

## 给主代理的两条最小授权请求

1. **T3-b**：把 `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/update/UpdateChecker.kt` 纳入独占清单，
   并把 AppGate 的许可区间从 378-412 改成 **447-470**。改动面：`UpdateResult.NoSource` 拆成
   `NetworkFailure(IOException) / SignatureFailure / NoSource`（UpdateChecker 已能区分：
   `mirrorResult.exceptionOrNull() is ManifestSignatureException` vs IOException），
   `UpdateUiState.Failed(reason)` 与 `UpdateFailReason{Network,Signature,NoSource}` 我这边三个文件（Contract / Dialogs / AppGate）接。
   ⚠️ 注意 `UpdateUiState.Failed` 改成 data class 后，消费点 `AboutScreen.kt:74`（`is UpdateUiState.Failed`）仍编译通过，无需扩权。
2. **T13**：需要 AuthManager 增加一个**按 key 定向**的公开读取口，例如
   `suspend fun creatorCallCredentialFor(accountKey: String): CreatorCallCredential?`
   （内部复用 private `creatorCenterCookie(record)`，不切活跃账号、不动 recordCache）。
   该文件在禁改清单里，我不碰；它一加，ArcoAuthClient 侧的定向遍历就是十几行。
