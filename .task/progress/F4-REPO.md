# F4-REPO 导出导入仓库层
status: doing
- [x] 开工：闸门通过（git diff --quiet LevelStatDao ⇒ GATE_OK；BackupRepository/BackupIsolationTest 均不存在）
- [x] 必读完成：R4 §6.3/6.5、BackupCodec/BackupModels、ArcoDatabase、三 DAO
- [ ] 关键决策记录：LevelStatDao 无全表读方法且独占改动只允许 insertAll ⇒ export 的 level_stats 全表读取走 db.openHelper.readableDatabase 只读游标（不改禁区文件）；matches 全量用既有 MatchDao.observeAll().first()；room-ktx 2.7.1 ⇒ androidx.room.withTransaction 可用
- [x] LevelStatDao 仅追加 insertAll(IGNORE)（Edit 单点插入，既有方法零改动）
- [x] BackupRepository.kt 新建（153 行）：ExportSummary/BackupSummary/MergeSummary + export/inspect/merge；孤儿行占位 profile 边界决策已写入注释；level_stats 全表读走 openHelper 游标（决策注释在案）
- [x] BackupIsolationTest.kt 新建：禁串扫描（违规打印文件名+命中子串）+ 文件数哨兵；修复 fail():Unit→AssertionError 类型问题
- [x] 构建两轮修错（可空流 checkNotNull / test 返回类型）后验收：testDebugUnitTest assembleRelease ⇒ BUILD SUCCESSFUL；BackupIsolationTest tests=2 failures=0；38 个测试类结果文件全绿（无与本次无关红项）
status: done
files: BackupRepository.kt(新) / LevelStatDao.kt(+insertAll) / BackupIsolationTest.kt(新)
evidence: app/build/test-results/testDebugUnitTest/TEST-com.gimw.arco.data.transfer.BackupIsolationTest.xml
summary: Uri⇄库桥完成——导出三表全量打包加密写流、inspect 只读校验摘要、merge 单事务主键 IGNORE；签名按派单写死供下棒 UI 调用
commit: 46a13ce（3 files, +212，独占文件校验通过）
