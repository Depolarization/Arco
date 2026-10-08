# T9e 派单：P4 云端公开对局拉取 + 落库

状态：✅ 主代理闸门通过（17 XML / 154 用例全绿，首次编译即过）。云端视图 DDL 由主代理另行在控制台执行。

## Commit

| hash | 内容 |
|---|---|
| 1f289bb | 云层：ALLOWED_TABLES + `fetchPublicGames` + DTO + `mapPublicGameRow` + Noop + 7 用例 |
| 36b3443 | 落库层：两个 DAO + LocalRepository 三转发 + `data/peers/PeerRepository.kt` + 6 用例 |

## 文件

新建 2：`data/peers/PeerRepository.kt`、`test/.../data/peers/PeerRepositoryTest.kt`
改动 8：CloudBaseHttp / CloudGateway / CloudBaseGateway / NoopCloudGateway / MatchDao / ProfileDao / LocalRepository / CloudBaseGatewayTest
未碰 strings.xml 与派单清单之外文件。

## 用例

新增 13 个（目标 9-12，超 1 个：mapPublicGameRow 的数字/小数/null 断言合进一条，另含 signin 失败与 pgSelect 失败两条独立分支）。基线 141 ⇒ 期望 154。全部 fake，不碰网络与 Room。

## 要点

- 查询串照派单逐字拼；未配盐在 `ensureSession` 前短路，`signinCalls=0`。
- peer 落库一律 IGNORE：`ProfileDao.insertIgnore`，不动现有 REPLACE `upsert`。
- `createPeerRepository` 照 SyncOrchestrator 的按盐接线模式；store 为文件内 private RoomPeerStore。
- P5 依赖：`observeAllForLevel(levelId)` 返回本关卡所有人的局（含 peer）。
