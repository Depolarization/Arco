# F4-CODEC · 导出导入容器编解码（R4 §6.2）

status: done
started: 2026-10-13

## 闸门
- [x] R4 §6 / 三实体 / LevelStatDao 已读（字段以代码为准）
- [x] transfer 目录原不存在，git status --porcelain 为空 → 纯新建

## 步骤
- [x] BackupModels.kt
- [x] BackupCodec.kt
- [x] BackupCodecTest.kt（7 @Test）
- [ ] testDebugUnitTest BUILD SUCCESSFUL
- [ ] commit（仅三独占文件）

## 进度日志
- 三文件已写完（BackupModels 36行 / BackupCodec 123行 / BackupCodecTest 7个@Test）
- 修复 B1：PASSPHRASE_PARTS listOf 闭括号笔误 ] → )
- 阻塞：工作区 F3-CHART 在飞（edgeLabelInsets 半改状态 ⇒ :app:compileDebugKotlin 失败，非本棒代码）
  ⇒ 后台轮询 F3 探针，done 后重跑 testDebugUnitTest

## 收工（done）
- 修复 B2（关键）：decode 中 `ByteBuffer.wrap(b).put(magic).put(nonce)` 被 Kotlin 解析到
  **ByteArray.put 扩展**（接收者=dst，语义=把 ByteBuffer 剩余【零】字节拷进 dst，且静默改写源数组）
  ⇒ 纯往返也 BadMagic。scratch 测试复现后改为 copyOfRange 读头。
- 权威验收：`testDebugUnitTest` BUILD SUCCESSFUL；BackupCodecTest tests=7 failures=0 errors=0（JUnit XML）
- commit: 9f92706（3 files, +282；仅独占三文件；敏感文件自检输出为空）
- files: data/transfer/BackupModels.kt · BackupCodec.kt · test/…/BackupCodecTest.kt
- evidence: app/build/test-results/testDebugUnitTest/TEST-com.gimw.arco.data.transfer.BackupCodecTest.xml
- summary: R4 §6.2 容器编解码就绪（MAGIC+nonce+len+AES-256-GCM，PBKDF2 100k/256bit，
  BadMagic/UnsupportedVersion/TamperedOrNotOurs 三级拒绝 + schema 版本闸），合并逻辑留给下一棒。
