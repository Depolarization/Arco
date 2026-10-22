status: done
owner: C-CRED-GATE
files:
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/auth/CredentialStore.kt
  - shared/src/androidMain/kotlin/com/gimw/arco/data/auth/CredentialStore.android.kt
  - shared/src/desktopMain/kotlin/com/gimw/arco/data/auth/CredentialStore.desktop.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/data/auth/AuthManager.kt
  - shared/src/jvmSharedMain/kotlin/com/gimw/arco/ui/login/AppGate.kt
  - shared/src/desktopTest/kotlin/com/gimw/arco/data/auth/DesktopCredentialStoreTest.kt
evidence:
  - "改前闸门：git diff --quiet 对 8 个独占文件全部干净（exit=0）；未跑任何 gradlew（R3）；未动 strings.xml 与独占清单外文件"
  - "commit 6b55aee fix(auth): 凭据读取三态化，读取失败不再删密文（T1-a）"
  - "commit db50b78 fix(auth): 列表不丢账号（T1-b）+ 同步闸排队（T15）"
  - "T1-a：CredentialState{Ok,Unreadable,Absent} + loadState 落接口/android/desktop；android load() 改为塌成 loadState（单一逻辑）；android 读取路径 deleteEntries 调用 0 次（grep -E '^[^*]*deleteEntries\\(' 在 loadStateLocked 体内 exit=1=无），全类唯一删除入口 = clear()"
  - "T1-a 明文索引：PREF_UID_PREFIX 定义:61 / 写:217（与 iv+ct 同一条 Editor、同一次 commit 原子落盘）/ 读:233 / 删:313（deleteEntries 内）；🔴 只存 gameUid，token/cookie/stoken/accountId 一律不落明文"
  - "T1-b：refreshAccounts 遍历 savedAccountKeys() 全集，Unreadable 保留条目且 loggedIn=false（UID 取消引）；索引为 null 的老数据跳过=安全降级；switchAccount 对不可读账号仍走 reactivateUid 引导重扫，不删不抹；未新增 ArcoAccount 字段"
  - "T15：两处 Running 闸合并成 pendingSyncRequested/pendingSyncForce/pendingRestoreRequested + finally drainPendingSync()；先清标志再补跑⇒最多补跑一次；闸移进协程体（判 Running→置 Running 同帧原子），顺带修掉同一帧连点各起一轮的竞态；restoreFromCloud 并入同一队列；未加任何 UI 文案"
  - "desktop：loadState 不抛不删文件；load() 保留 W7a DPAPI fail-fast（Unreadable 一律抛 IllegalStateException，corrupt 测试断言不变）；容器读取收敛为 readState() 单一事实源"
blockers: []
notes:
  - "偏差①：原计划分 3 次 commit，实际 `git commit -- <path>` 会取工作区整份文件，T15 被并入 db50b78（与 T1-b 同一 commit）。内容完整、可独立回滚粒度变粗。"
  - "偏差②：T1-b 顺带修正了 CredentialStore.android.kt 里两处已失效的注释（声称 save/load 失败会 deleteEntries），因为 T1-a 删掉了被 [loadLocked] 引用的符号，留着就是坏链。无代码逻辑变化。"
  - "已知未覆盖（本轮范围外，建议主代理评审）：AppGate init 只要 activeAccountKey()!=null 就进 Main，活跃账号解密失败时用户会进到一个无凭据的主界面。修法需要新增呈现口径（strings.xml 禁改）。"
  - "desktop 端 savedAccountKeys/activeAccountKey 在容器整体不可读时仍返回空（UID 在密文内、无明文索引），多账号列表在桌面跨用户场景仍会退化；需 desktop 侧另立明文索引才根治。"
t6_check: "T6 回归核对（未改码）：CloudAccess.kt  negativesByUid:69 / probedUid:76 / publishAvailability:180 均在用（13 处引用）；全仓 grep 'private var negative' 无全局单字段残留；CloudAccessTest 已有 tokens_arePartitionedPerGameUid / failureCooldown_isPartitionedPerGameUid_otherAccountsStayUsable / availability_isNotClobberedByAnotherAccountsFailure 三条覆盖 ⇒ T6 判定保持入库状态"
summary: T1 三态+明文索引已落地（读取路径零删除、账号不再消失）；T15 同步闸改为排队补跑（不丢请求、最多补一次）；T6 核对通过无需改码。commits 6b55aee + db50b78。
updated: 2026-10-22 18:05
