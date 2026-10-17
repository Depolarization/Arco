# 逐局记录同玩资料「不显示」排查与修复(2026-10-17)

status: done
结论: **不是数据缺失,是 UI 订阅依赖缺失**(详见最终报告附录 D)

## 证据

1. DB ground truth: `matches LEFT JOIN profiles`(排除本机 uid)⇒ **缺失 0 / 221**。
   用户截图那局 = 2026-10-15 23:48:48,peer uid `213279646`(= 爱一个困一个),资料在库。
2. 代码: `RecordsViewModel.uiState` 的 `combine` 5 路输入中**无 profiles**;
   `profiles` 是块内 `localRepo.listProfiles()`(suspend 一次性读取)快照。
   而 `PeerRepository.fetchAndStore` 异步补源(先 saveMatches、后 saveProfiles(home_info))。
3. 反事实实测(备份 DB 后删除 161220382 / 213279646 的 profiles 行,新包启动进记录页):
   ```
   2026-10-17 15:11:44.882 I/RecordsVM: 同玩资料:选中天=2026-10-16 同玩=28 缺资料=14
   2026-10-17 15:11:45.762 I/RecordsVM: 同玩资料:选中天=2026-10-16 同玩=28 缺资料=0
   ```
   0.88s 间隔、期间零用户操作;DB `161220382.fetchedAt = 2026-10-17 15:11:45`
   ⇒ profiles 落库触发 combine 重算(旧代码不会)。DB 事后已复原(11 行,缺失 0)。

## 改动

- `shared/src/jvmSharedMain/.../data/local/dao/ProfileDao.kt` +`observeAll(): Flow<List<ProfileEntity>>`
- `shared/src/jvmSharedMain/.../data/local/LocalRepository.kt` +`observeAllProfiles()`
- `shared/src/jvmSharedMain/.../ui/screens/records/RecordsViewModel.kt`
  profiles 升为 combine 第 3 路 Flow 源(rowsAndMeta);删块内快照;+去重诊断日志

## 回归

686 测试 / 0 失败(app 51 · 桌面 329 · android 306)
