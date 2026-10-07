# T2a 探针

状态: done

## 步骤
- [x] 1) Gradle 接线 (kapt + Room 依赖) → commit 12f5d64
- [x] 2) 6 个 Entity (规格 §4.1 逐字落盘) → commit b76693f
- [x] 3) 6 个 DAO → commit 2c9878c
- [x] 4) ArcoDatabase + LocalRepository → commit 84a9a6d
- [x] 5) 构建验证 → assembleDebug BUILD SUCCESSFUL in 57s
- [x] 6) schema 1.json 入库（6 表：matches/level_stats/seasons/profiles/sync_state/sync_log）→ commit a18b843

## 验证
- assembleDebug BUILD SUCCESSFUL in 57s
- app/schemas/com.gimw.arco.data.local.ArcoDatabase/1.json 存在，含 6 entities
- 无 fallbackToDestructiveMigration

## 最新提交
a18b843
