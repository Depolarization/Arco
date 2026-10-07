# T5b 探针 · CloudBase 云封装（代码层，运行验证 blocked）

- 状态：✅ done（2026-10-08，代码层；🔴 现场 4 验证 blocked，等 `ARCO_CLOUD_SALT`）
- 派单：`.task/dispatch/T5b.txt`
- 独占：app/build.gradle.kts(buildConfigField)、data/cloud/**(新)、test(cloud)
- 🔴 云现场 4 验证 blocked：缺 SALT + signup 不可静默注册

## 步骤
- [x] Step1 build.gradle BuildConfig SALT + CloudCredentials(派生/Base32/SaltProvider) — commit 71a6c94
- [x] Step2 CloudWhiteList + CloudCommands 纯函数 — commit c1b55d8（longField=EJSON 单一切换点 + readLong 容错）
- [x] Step3 CloudBaseHttp（signin/database，可fake）— commit b07278a
      · 响应字段名未现场确认 ⇒ 候选路径集中成常量 TOKEN_PATHS / UID_PATHS / CODE_PATHS（现场只改常量）
      · 异常族 sealed（Disabled/InvalidCredentials/Unimplemented/Unauthorized/ProtocolChanged/Transport），消息脱敏
- [x] Step4 CloudBaseGateway（uploadNew/downloadCloudData/disabled）— commit cd31bb8
      · ensureSession 先判盐 ⇒ disabled 路径零请求；写库唯一出口 write() 过白名单；认不出 uid ⇒ 拒写
- [x] Step5 纯函数单测全绿 — commit f7ca785（新增 33 测；修 `docsOf` 空容器误判）
      ⚠️ 过程中被并行任务的半成品挡住主工程编译（见「踩坑（待合并进 PITFALLS）」），
      改在临时 worktree（HEAD + 我的文件）里跑通 `assembleDebug` / `testDebugUnitTest`，
      并行任务落定后**已在主工程复跑一次**：74 测 0 失败。
- [x] done（代码层；🔴 现场 4 验证仍 blocked，等 ARCO_CLOUD_SALT）

## 验证（全离线，不碰外网/真实账号）
| 命令 | 结果 |
|---|---|
| `:app:assembleDebug` | BUILD SUCCESSFUL（主工程复跑；APK 在 `app/build/outputs/apk/debug/`） |
| `:app:testDebugUnitTest` | **74 tests / 0 failed**：新增 33（CloudCredentials 10、CloudCommands 8、CloudBaseGateway 11、CloudWhiteList 4）+ 既有 37 + T5a 的 4，无回归 |
| BuildConfig 盐转义（临时 worktree 验证后已删） | 未设 env ⇒ `ARCO_CLOUD_SALT = ""`；设 `q"u\o"te\slash` ⇒ 生成 `"q\"u\\o\"te\\slash"`，**转义正确且构建不抛**（盐缺省不影响 debug/test 构建） |

新增单测覆盖：RFC4648 六条向量 + 字母表/无 padding + 32B→52 字符；密码同输入两次相等 / 长度 32 / 仅 A–Z2–7 /
uid·salt 变则变 / 空盐·空 uid 拒 / 失败消息是固定短语（不泄盐）；白名单 14 个变体命中 + 普通字段放行 +
Map/JsonObject/整批三个入口；find·insert·upsert($set/replace)·body·EJSON 往返 + 读侧三种形态；
网关：空盐上传/下载**零请求**、注入 cloudUid、250 条切成 200+50、二次调用复用会话、登录失败不写、
认不出 uid 拒写、白名单拦下时零命令、下行按 playAt 升序分页 + 容器识别。

## 踩坑（待合并进 PITFALLS）
| 现象 | 根因 | 出处 | 本可如何避免 |
|---|---|---|---|
| 下行拿到 `{"data":[]}` 却解析出「一条全 null 的记录」，两个测试红 | `docsOf` 用「嵌套结果为空」当「这不是容器键」的判据 ⇒ 空数组容器掉进兜底分支，把外壳对象当文档返回 | f7ca785（CloudBaseGateway.docsOf） | 🔴 **容器命中与容器为空是两件事**：判据要看「键是否存在且是数组」，不能看「结果是否非空」；空集合是下行分页的正常终点，必须有测试覆盖它 |

## 线下项 / 保留项（不动手，等主代理裁决）
1. 🔴 **未声称云已联通**：§12.5.3 的 4 件事（静默登录、白名单被拒、`doc.cloudUid == auth.uid` 生效、错误码/异常类型）
   全部等 `ARCO_CLOUD_SALT` + 账号预置；本轮只交付代码 + 离线单测。
2. 响应字段名靠候选常量兜（`TOKEN_PATHS`/`UID_PATHS`/`CODE_PATHS`/`DOC_KEYS`）⇒ 现场确认后可删多余候选。
3. EJSON `$numberLong` 是否被接受未知 ⇒ 只 `CloudCommands.longField` 一处，被拒就一行改普通数字。
4. 集合名按 §12.8 应进 `ArcoConstants`，本任务禁改 `domain/**` ⇒ 暂留 `CloudBaseGateway.companion`。
5. `arco_accounts` 的 `region`/`createdAt`/`updatedAt` 无处可取（`ProfileEntity` 无列，表结构不在权限内）⇒ 宁缺不编造。
6. `NoopCloudGateway` 仍在用（`SyncOrchestrator` 默认装它），`CloudBaseGateway` 尚未接线 ⇒ 接线属 T5c。
7. token 缓存无过期/refresh 逻辑：现场确认 token TTL 后再补，现在写等于写跑不通的代码。
8. 并行代理半成品曾挡住主工程编译（非本任务问题）：跨任务共用一个工作区时，验证需等对方落定或临时用 worktree 跑。
9. 🔴 给 T5c 的提醒：`SigninSession` 是 data class ⇒ `toString()` 会带出 access_token；上层**别把它打进日志或埋点**
   （本层自己的异常消息一律不含 token/密码/盐，但 data class 的 toString 拦不住别人）。

## 设计决策（过程细节，报告装不下）
1. **Base32 自实现**（约 20 行，`buffer` 每次输出后掩码保留余数）：RFC 4648 全 6 条向量 + 32 字节→52 字符长度断言。
2. **int64 上云走 EJSON** `{"$numberLong":"…"}`，且**所有** Long 字段只经过 `CloudCommands.longField` 一处
   ⇒ 现场若被拒，改一行成普通 JSON 数字；读侧 `readLong` 两种形态都能解，切换不需要改解析。
3. **collection 名常量暂时留在 CloudBaseGateway.companion**：规格 §12.8 要求收进 ArcoConstants，
   但派单禁止改 domain/** ⇒ 已登记线下项，等主代理合并。
4. **`region` / `createdAt` / `updatedAt` 不写进 `arco_accounts`**：ProfileEntity 没有这些列，
   本地表结构不在本任务权限内 ⇒ 宁缺不编造（§4.3「不得猜值」的同一口径）。
5. **`downloadCloudData` 返回 `Map<String, Any?>` 文档**而不是 `MatchEntity`：合并语义（只追加不覆盖）
   是 T5c 的决策，本层若先塞成实体就等于替它做了决定。
6. `write()` 标 `internal`：只为让单测能直接驱动白名单出口（断言「拦下时零命令发出」）。
- [ ] done

## 收工摘要
`data/cloud/` 五件新文件 + `app/build.gradle.kts` 一处（BuildConfig 盐，只从 env 读、缺省空串、引号反斜杠转义已验）。
凭据派生纯函数（自实现 Base32，零三方）；白名单在云封装层唯一出口；HTTP 层 interface/实现分离，异常族 sealed 且脱敏；
网关 disabled 零请求、注入 cloudUid、分批 ≤200、下行只取数据不合并。新增 33 离线单测，74 测全绿，assembleDebug 通过。
5 个 commit：71a6c94 / c1b55d8 / b07278a / cd31bb8 / f7ca785。未接线（属 T5c），未声称云可用。
