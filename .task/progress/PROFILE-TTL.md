# PROFILE-TTL · peer 资料缓存 TTL + 可覆盖刷新

status: doing
started: 2026-10-19 19:15

## 改前闸门
`git diff --quiet -- <4 个主文件>` → **exit 0，通过**。
（`LadderScreen.kt` 另有他人未提交改动，**不在我独占范围、不碰、不 add**。）

## 关键裁决（先看这条，省得后面看不懂 diff）

**签名改法：选「改名」**（不加参数）。
`publicRowToProfile` / `homeInfoToProfile` 的 `nowSec` 参数在这两个函数体内**只**用于
`fetchedAt`（核对过：`syncedAt` 只在 `publicRowToMatchEntity` 里，而它要**秒**，保持不动）
⇒ 直接改名 `nowMs`，调用点 `fetchAndStore` 另取一份 `System.currentTimeMillis()`。

**TTL 常量落点：`LocalRepository` 的 companion**（`PROFILE_METADATA_TTL_MS = 7L*24*3600*1000`）。
`LadderViewModel` 从 `localRepo` 侧取，不反向依赖 peers 包。

**🔴 范围冲突（已按纪律不越界，记录待主代理派单）**
`ProfileDao.uidsWithData()` 的两个调用点都在**我独占范围之外**：
`shared/src/androidMain/.../PeerRepository.android.kt:34`、
`shared/src/desktopMain/.../PeerRepository.desktop.kt:31`。
照派单把它「改成带参数」会**直接编译失败**（违反验收门槛 1）。
处置：保留无参签名 `uidsWithData()`，把 TTL 判据**下沉进 SQL**（`strftime('%s','now')` 取库内当前时刻）
⇒ 两端 actuals 一行不用改、**运行时行为已带 TTL**；同时另加派单要的带参版 `uidsWithDataBefore(ms)`
供显式调用与单测。

**待补（阻塞项，需另派 2 行改动）**
`PeerStore.saveProfiles` 的 android/desktop 实现直接调 `profileDao().insertIgnore(rows)`，
**不经过 `LocalRepository.insertPeerProfiles`** ⇒ 新的 `upsertPeerProfiles`（会刷新可变字段）
只接上了**天梯页**（`LadderViewModel` 走 `localRepo.insertPeerProfiles` ✅），
**逐局记录页的同玩者资料仍走旧 IGNORE ⇒ 刷到了也写不进去**。
修法：`PeerRepository.android.kt:30` / `PeerRepository.desktop.kt:27` 各改
`insertIgnore(rows)` → `upsertPeerProfiles(rows)`。

## 进度
- [x] A 统一 fetchedAt = 毫秒（PeerRepository）
- [x] B DAO 只更新 peer 可覆盖的四字段（ProfileDao / LocalRepository）
- [x] C TTL（DAO 两条查询 + LocalRepository 透出 + PeerStore 判据语义）
- [ ] D 天梯页 stale-while-revalidate（LadderViewModel）
- [ ] 单测：PeerRepositoryTest 适配 + ProfileDaoTtlTest（desktopTest 真 Room）
- [ ] 验收 5 项
- [ ] 提交

## 时间线
- 19:15 开工，闸门 exit 0
- 19:2x A + B 完成
- 19:2x C 完成
