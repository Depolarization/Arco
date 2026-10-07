# T2c 探针

状态：done

## 进度
- [x] Step 1: ProtoCodec.kt 照抄（3bce443）
- [x] Step 2: GatewayClient.kt 改两处（30a0ae3）
- [x] Step 3: GatewayModels.kt Arco 裁剪版（0216e5a）
- [x] Step 4: OwnRecordsClient.kt 精简移植（052779b）
- [x] Step 5: assembleDebug + grep 验证

## 主代理独立复算
- 逐文件核对请求形状（capture.py 实证）：playTime packedVarints+f2+f4✓；
  gameRecords varint(1)+varint(2,2)+string(3)+string(5,"1/id")✓；
  两 collection 空 body✓；E6 creator/home_info varint(1)+string(2)✓
- 响应层次：顶层 f4 容器一跳齐全（collection/list f3+f8）✓
- 白名单 ugc-api.mihoyo.com 唯一；UA=Arco/0.1；TAG=ArcoGateway
- grep gimw 仅包名/import；失败不吞（throw GatewayException）✓
- 主代理亲跑 assembleDebug：BUILD SUCCESSFUL（含修正后二次构建）
- 修正 1 处：fieldsToJson 非可打印未知字段原仅存长度 ⇒ 改 b64:Base64，满足"永不丢字段"
