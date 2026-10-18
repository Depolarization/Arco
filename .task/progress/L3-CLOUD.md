# L3-CLOUD 探针 · 端外天梯客户端（CloudGateway / CloudBaseGateway / SyncOrchestrator / SettingsPreferences / ladder.sql / 单测）

- 状态：**done**
- 开工时间：2026-10-18
- 派单：`.task/dispatch/L3-CLOUD.txt`（若不存在则本单来自对话派发）
- 设计权威：`ARCO-跨窗口同步与端外天梯-设计方案-2026-10-18.md` §2.1（云侧）/ §2.2（客户端上报挂点）/ §2.5（上榜开关）
- 云侧已上线（`.agent_work/ladder.sql` §1-§3）：表 `arco_ladder_scores` + 3 个 SECURITY DEFINER RPC

## 改前闸门
- `git diff --quiet -- <六个文件>` = **GATE_CLEAN**（六文件均无他人未提交改动）

## 独占文件
1. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudGateway.kt`
2. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/cloud/CloudBaseGateway.kt`
3. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/sync/SyncOrchestrator.kt`
4. `shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/settings/SettingsPreferences.kt`
5. `shared/src/jvmSharedTest/kotlin/com/gimw/arco/data/cloud/CloudBaseGatewayTest.kt`
6. `.agent_work/ladder.sql`

## 关键事实核对（已读源码确认）
- `CloudBaseGateway.call(gameUid) { token -> }` 401 换票重放一次；`CloudToken` 有 `jwt` / `uid`
- apikey 头来源 = `ArcoConstants.SUPABASE_ANON_KEY`；URL = `SUPABASE_URL + ArcoConstants.SUPABASE_REST_PREFIX`
- `CloudBaseHttp` 接口只有 `pgInsert` / `pgSelect`，**不含 RPC**，且该文件不在独占清单 ⇒
  RPC 必须在 `CloudBaseGateway` 内自建 OkHttp 调用（新增构造参数 `baseUrl` / `client`，均带默认值，向后兼容）
- `jvmSharedTest` 已引入 `mockwebserver:4.12.0` + `coroutines-test:1.8.1` ⇒ 单测照 MockWebServer 范式
- `LocalRepository.observeTierScores(gameUid): Flow<List<TierScoreEntity>>` 存在（LocalRepository.kt:103）
- `TierScoreEntity(seasonKey / startScore / delta / endScore / computedAtMs)`

## 作业记录
- [x] 读探针 / 六文件 / 设计文档 §2.1 §2.2 §2.5
- [x] A+B CloudGateway 接口 + CloudBaseGateway 实现
- [x] C+D SettingsPreferences.ladderVisible + SyncOrchestrator 上报挂点
- [x] E ladder.sql `p_include_uid`（+ §3 授权签名同步、§4.7b 自测、§5b 回滚签名、头部变更记录）
- [x] 自检 + 两条 commit + 收工

## 交付摘要
| commit | 内容 |
|---|---|
| `523b21b` | 云侧 SQL：`arco_ladder_ranking` 加 `p_include_uid`（+ §3 授权签名、§4.7b 自测、§5b 回滚签名、头部变更记录） |
| `add05f1` | 客户端 4 个源文件 + 单测 |

## 关键实现决策
1. **RPC 不走 `CloudBaseHttp`**：该接口只有 `pgInsert`/`pgSelect` 两条表路、没有 RPC 路，且该文件不在独占清单
   ⇒ 在 `CloudBaseGateway` 内自建 OkHttp 调用，构造参数新增**带默认值**的 `baseUrl` / `client`：
   既有调用点（位置参数都在前两位）零改动，单测注入 MockWebServer。
2. **写路双判据**：`if (response.code != 200 && response.code != 204) throw` ⇒ 200 与 204 都算成功。
3. **读榜不带票**：`anonOnly=true` 分支不写 `Authorization` 头，只带 `apikey`（公开榜，未登录可看）。
4. **上报挂点纪律**：只在 `cloudResult.ok` 分支内；失败只 `ArcoLog.w`；**不写 CloudResultStore**；
   逐行报全部有分赛季。`CancellationException` 显式重抛（比派单给的 `runCatching` 更严，避免吞取消）。
5. **SQL CTE 改名**：`page` → `rank_page`（PAGE 在 PG 里非保留字，但改名零成本、去歧义）。
6. **授权签名必须同步**：`CREATE OR REPLACE` 换签名会留下**同名无授权的新函数**（旧 4 参签名仍在），
   §3 的 REVOKE/GRANT 与 §5b 回滚签名一并改，否则读榜直接被拒。

## 自检输出（验收门槛）
```
1) grep "arco_submit_ladder_score|arco_set_ladder_visibility|arco_ladder_ranking" -r shared/src | wc -l
   = 10   （≥ 6 ✅）
2) CloudBaseGateway.kt:289
   if (response.code != 200 && response.code != 204) throw classifyRpcStatus(response.code)   ✅ 双判据
3) git diff --stat  →  六个独占文件全在，无越界
   .agent_work/ladder.sql                             |  97 +++++++++--
   .../data/cloud/CloudBaseGateway.kt                  | 179 ++++++++++++++++++++
   .../data/cloud/CloudGateway.kt                      |  61 +++++++
   .../data/settings/SettingsPreferences.kt            |  25 +++
   .../data/sync/SyncOrchestrator.kt                   |  30 ++++
   .../data/cloud/CloudBaseGatewayTest.kt              | 181 +++++++++++++++++++++
   （另有 .agent_work/kv_capture/stoken_watch.md 为**开工前既有**改动，非本单产生，未纳入 commit）
```

## ⚠️ 留给主代理
- **本单未跑 gradle**（派单明令），编译与 `:shared` 单测需主代理统一跑。
- **ladder.sql §1-§3 未经任何线上执行**：`p_include_uid` 的 DDL 由主代理审后应用（注意授权签名那几行）。


## ✅ 主代理验收（2026-10-18 17:45）
- 终态事件：`session.idle`（09:40:15Z）正常收工；两个提交 523b21b（云侧 SQL）+ add05f1（客户端）。
- 复核：网关 `postRpcVoid` **200|204 双判据** ✓、401/403→Unauthorized 走换票重放 ✓、读榜 anon 不带票 ✓、
  编排器挂点三纪律（仅 ok 分支/失败只日志/全部赛季逐行）✓、SQL 用 CTE+UNION ALL 且四处签名同步改 ✓。
- 主代理修正/收尾 3 处：
  1. 🔴 `ladder.sql` 加 `DROP FUNCTION IF EXISTS arco_ladder_ranking(text,int,bigint,text)`——
     CREATE OR REPLACE 不替换旧签名，5 参重载会与旧 4 参并存 ⇒ PostgREST 可能报「无法选定候选函数」。已在同一事务内 DROP。
  2. `PeerRepositoryTest.FakeGateway` 补 3 个新接口方法（代理独占面外）。
  3. `shared/build.gradle.kts` 加 `testOptions.unitTests.isReturnDefaultValues = true`
     （android 单测 `android.util.Log` 未 mock ⇒ 走到 ArcoLog 的失败分支用例全崩；桌面变体走 stdout 不暴露）。
- **SQL 已上线**（单事务 BEGIN/COMMIT）：`arco_ladder_ranking` 线上仅剩 5 参一个重载；三 RPC 均 anon/auth 可执行
  （注：Supabase 默认特权使 anon 也拿到写 RPC 的 EXECUTE，但函数内 claims 守卫把 anon 挡在 insufficient_privilege）。
  试跑含 5 条断言（追加页外/页内不重复/不可见不追加/省略参数退化）全过。
- **回归**：834 用例 0 失败（desktop 403 / shared-android 380 / app 51），`desktop:compileKotlin` 绿。
