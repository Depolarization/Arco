# T2d 探针

状态：done

## 进度
- [x] Step 1: LevelFieldMapping.kt（§4.3 + 三纯函数）8ac9d56
- [x] Step 2: CloudGateway + NoopCloudGateway c1b8cc7
- [x] Step 3: SyncOutcome 类型 ef75b7e
- [x] Step 4: SyncOrchestrator（S0–S7 + L1/L2/L3 + 节流 + Mutex）5a8b388
- [x] Step 5: assembleDebug 自验 b4a9c12

## 主代理独立复算（逐行读全量代码）
- LevelFieldMapping 与 §4.3 逐字一致：schemaVersion=2、f2 结果、1WIN/2LOSE/3UNFINISHED/nullFINISHED、
  击杀/阵亡/助攻、PER_MATCH；normalizeKey(NFKC+全半角+全角空格)、三级匹配+斜杠取值、mapResult 未命中=null ✓
- S0–S7 顺序正确；S3b try 容错、只对当前账号；只追加+IGNORE；时长哨兵位置正确（旧 stat 对比）✓
- L1：1s/4s+抖动共 3 轮；L2：只一次不计 L1；L3：解析类不重试不覆盖本地；Mutex；12h 节流 ✓

## 主代理修正 4 处（二次构建 BUILD SUCCESSFUL）
1. L2 两终态（重签失败/二次失效）原直接返回未留痕 ⇒ 新增 recordAuthFailure：
   sync_state + sync_log 落有符号 -1000433，保留旧成功时刻与战绩
2. S2b collectionList 原 try/catch 吞网关错误 ⇒ 去 catch，异常上抛按 L1/L2 分级
3. token 失效匹配 contains("UGC_TOKEN_INVALID") ⇒ 改完整信号 UGC_ERROR_UGC_TOKEN_INVALID（防误伤关卡名）
4. S5 原上传全部 entities ⇒ 利用 insertAll IGNORE 的 -1 rowId 精确过滤新增行 newEntities
