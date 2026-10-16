# W3d1-GATEWAY — gateway 移植（缩小范围重派）

状态：doing

## 派单范围（仅 2 文件）
1. `LevelFullInfoClient.kt` → `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/gateway/`
2. `OwnRecordsClient.kt` → 同上
- org.json 保留（主代理已实证零重类），不改 JSON/请求/解析逻辑。
- 依赖版本不动。

## 开工前摸底
- 两文件 `Log.` 调用**全部为 2 参** `Log.w(TAG, msg)` ⇒ ArcoLog 契约无需扩重载（不改 ArcoLog）。
- `UgcCallCredential` 已在 `shared/src/jvmSharedMain/.../data/auth/AuthManager.kt` ⇒ OwnRecordsClient 构造函数依赖可满足。
- GatewayClient / ProtoCodec / GatewayModels / GameRecordsDecoder 已在 jvmSharedMain gateway 目录。
- app 侧调用方仅 `SyncOrchestrator.kt`（不许改），shared namespace = `com.gimw.arco.shared`，源码 package 沿用 `com.gimw.arco.*` 既有约定。
- 探针文件此前不存在（前一子代理零改动），本单新建。

## 进展
- [ ] git mv + Log→ArcoLog + Base64 替换
- [ ] 门槛①②③④⑤⑥
