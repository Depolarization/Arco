# T2d 探针

状态：done

## 进度
- [x] Step 1: LevelFieldMapping.kt（§4.3 + 三纯函数）
- [x] Step 2: CloudGateway + NoopCloudGateway
- [x] Step 3: SyncOutcome 类型
- [x] Step 4: SyncOrchestrator（S0–S7 + L1/L2/L3 + 节流 + Mutex）
- [x] Step 5: assembleDebug 自验

## 文件清单
- app/src/main/java/com/gimw/arco/domain/model/LevelFieldMapping.kt（新建）
- app/src/main/java/com/gimw/arco/data/cloud/CloudGateway.kt（新建）
- app/src/main/java/com/gimw/arco/data/cloud/NoopCloudGateway.kt（新建）
- app/src/main/java/com/gimw/arco/data/sync/SyncOutcome.kt（新建）
- app/src/main/java/com/gimw/arco/data/sync/SyncOrchestrator.kt（新建）

## 提交
- 8ac9d56 M1: T2d LevelFieldMapping 字段语义层（§4.3 逐字 + 三纯函数）
- c1b8cc7 M1: T2d CloudGateway 接口 + NoopCloudGateway 云桩（M5 替换）
- ef75b7e M1: T2d SyncOutcome 密封类型（Throttled/Success/L1/L2/L3）
- 5a8b388 M1: T2d SyncOrchestrator（S0–S7 严格序 + L1/L2/L3 分级 + 节流 + Mutex）

## 自验
- assembleDebug: BUILD SUCCESSFUL
- fallbackToDestructiveMigration: 无
- 硬编码 UI 中文: 无（仅 Log TAG 与异常消息）
