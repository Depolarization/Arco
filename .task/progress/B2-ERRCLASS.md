status: done
owner: B2-ERRCLASS
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/update/UpdateChecker.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/update/UpdateContract.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/update/UpdateDialogs.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/login/AppGate.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/update/UpdateCheckerTest.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/auth/AuthManager.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/ArcoAuthClient.kt
  - shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/cloud/ArcoAuthClientTest.kt
evidence:
  - "改前闸门：8/8 独占文件 `git diff --quiet` 通过（exit=0）；密钥自检（PEM/AKIA/长 base64）只命中 diff 头部长路径行，凭据材料为空"
  - "T3-b commit e2ea9ba：UpdateResult 保留 NoSource + 新增 NetworkFailure(cause) / SignatureFailure；classifyFailure 先判 ManifestSignatureException（它本身就是 IOException 子类，顺序反了会把攻击报成断网），IO/Timeout ⇒ NetworkFailure，其余 ⇒ NoSource；降级契约未动（验签失败仍禁止回落 releases）"
  - "T3-b UI：UpdateUiState.Failed(reason) + enum UpdateFailReason{Network,Signature,NoSource}；UpdateDialogs 按 reason 三分派（正文暂复用 update_result_failed）；AppGate 447-470 内完成映射，launchSync/refreshAccounts/switchAccount 一行未碰"
  - "T3-b 用例：验签用例改判 SignatureFailure、双 404 改判 NetworkFailure(cause 非空)、新增「草稿发布 ⇒ NoSource」区分「请求成功但无可用条目」与「通道不通」"
  - "T13 commit b8f662b：AuthManager 新增 creatorCallCredentialFor(accountKey)（numstat 20/0，纯新增；不读/不切活跃账号、不碰 recordCache，组装逐字照抄 creatorCallCredential）；credentialSourceFromAuth 改为遍历 savedAccountKeys() 按盘上 gameUid 定向命中，文件内 `creatorCallCredential()` 命中数 = 0"
  - "T13 用例：FakeCredentialStore 记 loadedKeys / activeKeyReads ⇒ 断言只碰命中那条、全程不问活跃账号（旧实现必须先读活跃键）；记录刻意不放 stoken ⇒ cookie_token 派生走 Absent 分支，零网络；取不到仍返回 null ⇒ CloudException.Disabled 语义不变"
  - "验收：grep UpdateFailReason shared/src = 9（≥3）；UpdateChecker.kt 三态命中 = 8（≥3）；creatorCallCredentialFor = 5（≥2）；ArcoAuthClient 内 creatorCallCredential() = 0；AppGate hunk @@ -464,8（改动落在 467-468，窗口内）；AuthManager diff 0 删除行"
  - "未跑 gradlew（R3，主代理统一编译）；未 push（R1）"
blockers: []
summary: T3-b 与 T13 完成，两个 commit（e2ea9ba 三态 / b8f662b 定向取凭据）；T3-a 未重做。待主代理编译并跑 shared 桌面单测。
updated: 2026-10-22 18:45

## 遗留（不阻塞）

1. **文案三个键**尚未落地（禁改 strings.xml）：`update_failed_network_body` / `update_failed_signature_body` /
   `update_failed_nosource_body`，代码里已各留一行 `TODO(i18n)`；补齐后把 UpdateDialogs 的三分派换成三键即可。
2. **AppGate 用了全限定名** `com.gimw.arco.ui.update.UpdateFailReason`（授权区间不含 import 区）⇒
   下轮若放开该文件，建议提成 import 并加 `UpdateResult → UpdateFailReason` 的 when 映射测试。
3. **标题**沿用 `update_result_title`=「检查更新」（派单要求「检查更新失败」）——改它需要动 strings.xml。
4. **T13 正向路径无单测**：cookie_token 只能现场从 stoken 派生（AuthHttp 官方主机白名单不可注入 MockWebServer）⇒
   「命中 key 后真拿到凭据」只能靠真机或桌面手工验证；本轮用例证的是**读取方向**（定向 vs 活跃账号）与 null 语义。
