# WD-REVIEW · 静态审查探针（W1–W9 全部 diff）

状态：**done**（2026-10-17）
性质：🔴 只读静态审查，**未改任何产品代码/构建脚本**；本报告结论均来自本机对 git 对象与磁盘产物的实测，不采信任何子代理自述。

## 0. 审查范围与基线
- 基线 commit：**`8430f95`**（`refactor(移植范围): … ROUTE_DETAIL 路由注释停用`，移植前最后一个 Android 基线提交）
- 移植首笔：docs `653041c` → 计划 `80543a9`/`046e0e4` → 代码首笔 `11d45a2`（W1 脚手架）
- HEAD：`6bb13b0` ｜ 区间 commit 数：**135**（`git rev-list --count 8430f95..HEAD`）

---

## 1. 审查结论表（项 × 结论 × 证据）

| # | 审查项 | 结论 | 证据（实测命令/数据） |
|---|---|---|---|
| 1.1 | 三模块职责边界 | ✅ | `:app` main 仅 17 个 .kt（壳 2 + 不移植清单 15，`git ls-tree -r --name-only HEAD -- app/src/main`）；`:desktop` 仅 2 文件 / 369 行；业务/UI 主体 122 文件在 `shared/jvmSharedMain` |
| 1.2 | `:desktop` 零业务/UI 复制 | ✅ | grep `ViewModel\|Repository\|Dao\|Parser\|Codec` 仅命中 import 与注释；Main.kt 只做 `ArcoRuntime.install` + Window + Snackbar + SyncTicker；`arco.desktop` 包名不出现在 shared 任何源集 |
| 1.3 | `:app` 收敛为壳 + 不移植清单 | ✅ | 17 = 壳 2（`ArcoApp`/`MainActivity`）+ `data/detail` 5 + `data/gateway` 3 + `data/heat` 3 + `ui/screens/detail` 3 + `MyHeatCard` 1；`app/src/main/res` 只剩 launcher 资源（strings.xml 已整体迁出） |
| 1.4 | 平台契约数量最小 | 🟡 | `expect` 声明 26 条 / 20 文件；desktopMain actual 21、androidMain 22。可再收敛（见 P2-2/P2-5），但不算冗余失控 |
| 2.1 | `import android.` → jvmSharedMain/commonMain | ✅ **0** | `grep -rn "import android\." shared/src/jvmSharedMain shared/src/commonMain \| wc -l` = 0 |
| 2.2 | `import android.` → desktopMain/desktopTest | ✅ **0** | 同命令对 desktop 源集 = 0 |
| 2.3 | jvmSharedMain 反向依赖坏味道 | ✅ | 9 处 `desktopMain` 命中全在注释（KDoc 说明 actual 归属）；`DesktopPlatformEnv`/`java.awt` 零命中 |
| 3.1 | 守恒 357 | ✅ | XML 实测：`app/testDebugUnitTest` **51**（7 类）+ `shared/testDebugUnitTest` **306** = **357**，fail/err/skipped 全 0（产物时间戳 10-17 01:54） |
| 3.2 | 用例未丢/未 @Ignore | ✅ | 基线 40 个测试类名 vs HEAD 47 个：**缺失 0**；`@Ignore/@Disabled/assume` 全库 **0**；新增仅 6 桌面适配器测试 + `HelloScaffoldTest` |
| 3.3 | 无弱化断言 | ✅ | 逐类 @Test+断言计数：基线 (357, 1223) → HEAD (381, 1320)，**无任何类断言数下降** |
| 3.4 | 桌面套件总量 | 🟡 | `shared/desktopTest` XML = **329**（= 306 共享 + 23 桌面专属）< 356；缺口是 `:app` 仍留的 4 个**纯逻辑**测试类（见 **P1-1**） |
| 4.1 | 云盐/口令派生残留 | ✅ | `ARCO_CLOUD_SALT\|cloudSalt\|Argon2\|deriveKey\|PBKDF2` 全库命中仅 3 行，全在 `BackupCodec.kt:111/117/119`（FR-10 允许的本地备份 KDF），且与基线 `8430f95:app/…/BackupCodec.kt` **逐字相同** |
| 4.2 | Android 凭据 | ✅ | `androidMain/CredentialStore.android.kt`：Keystore AES-256-GCM，密钥不可导出、别名/键为 SHA-256 派生、全类不写日志 |
| 4.3 | 桌面凭据 | ✅ | `desktopMain/CredentialStore.desktop.kt`：`Crypt32Util.cryptProtectData(..., CRYPTPROTECT_UI_FORBIDDEN)` 整表密文落 `credential.bin`；解密失败 fail-fast（不外发明文、不假报未登录） |
| 4.4 | `%APPDATA%\Arco` 明文 | 🟡 | 实测目录只有 `arco.db*` + `device_id`(32B) + `avatar_http_cache`，**无 token 明文文件**；但 `device_id` 本身是明文 ⇒ NFR-3 字面冲突（见 **P1-2**） |
| 4.5 | R8 在役 | ✅ | `app/build.gradle.kts`：`isMinifyEnabled=true` + `isShrinkResources=true` + `proguard-rules.pro`；产物 `app-release.apk` 4,515,086 B（10-17 01:45） |
| 4.6 | mapping.txt 归档惯例 | ✅ | `app/build/outputs/mapping/release/mapping.txt` 已产出；归档在 `.agent_work/mapping/`（最新 `mapping-1.0.0.txt`）；`.gitignore:44-46` 排除该目录，`git ls-files` **无 mapping.txt** |
| 4.7 | keystore/session/device_id 未入库 | ✅ | `git ls-tree -r HEAD` 匹配 `keystore\|\.jks\|session.json\|device_id.txt\|mapping.txt` = **0**（命中的只是同名 .kt 与探针 md）；`git check-ignore` 证实 `arco_release.keystore` 被 `*.keystore` 排除；`T1-keystore.md` 只记「48 hex」长度与指纹，**未记口令** |
| 4.8 | 移植窗口新增秘密 | ✅ | `git diff 8430f95..HEAD -- "*.kt"` 新增行 grep `eyJ0\|sb_\|apikey\|secret\|password\|token=` ⇒ 唯一命中为 `DesktopCredentialStoreTest` 的假值哨兵 `STOKEN_SUPER_SECRET`（测试用途） |
| 5.1 | 不移植清单未被清理 | ✅ | `data/heat` 3 / `data/detail` 5 / gateway 3 / `ui/screens/detail` 3 / `MyHeatCard` / `ROUTE_DETAIL` 注释（`androidMain/ArcoNavHost.kt:83` + `:251` 两处）全部仍在；`MyScreen.kt:198`、`HomeScreen.kt:175`、`ArcoNavHost.kt:248` 三处「死代码纪律」警示注释在位 |
| 5.2 | 无「顺手删未使用符号」提交 | ✅ | 逐 commit 净删除扫描（add<20 且 del>add+40）仅命中 `b7686af`，实为 `GameRecordsAcceptanceTest` + fixture `P1_game_records_menggong.bin` 的**整体搬迁**（目标路径存在、15 @Test 齐全）；`git diff --diff-filter=D` 全区间无消失的 .kt |
| 5.3 | 资源迁移保真 | ✅ | 基线 `strings.xml` 209 键 → CMP `composeResources/values/strings.xml`：删除键 **0**，新增仅 `my_open_folder`/`my_open_folder_failed`（W7b 桌面动作） |
| 6 | 规格符合度 | 见 §2 | AC-1~AC-9 三态表 |
| 7.1 | 探针留痕完整 | 🟡 | 19 个 W 系列探针全部存在且有终验/追认段；但 `W2-DOMAIN.md:3` 仍写「doing」而 `:82` 写「W2 状态：done」（状态行自相矛盾，见 **P2-6**） |
| 7.2 | PITFALLS 留档 | ✅ | B48–B51 四条 W9 坑均已入库；`windows-port-plan.md` + `autopilot-state.md` 记录「子代理自述与实测不符拦下 3 处」「派单假设被推翻 2 处」 |
| 7.3 | AC-9 letter 冲突留痕 | ✅ | `a4946bd` 已把三处 spec 字面冲突写成「Intent 成立 / letter 不可能」裁定 —— 但裁定只落在 commit/autopilot-state，**spec.md 的 AC-9 正文未同步**（见 **P1-3**） |

---

## 2. AC-1 ~ AC-9 三态结论表

| AC | 内容 | 结论 | 举证 / 缺口 |
|---|---|---|---|
| AC-1 | Android 零回归（356 全绿 / lint 0 error / release 签名产出 4–6MB） | ✅ 已裁决 | 测试 **357**（基线口径已+1，属改善）；release APK 4.31–4.51MB 在 4–6MB 区间且已签名产出（磁盘产物实测）；lint 0 error 未在本单复跑（记录在 `autopilot-state.md` W6 实测段）⇒ **测试/APK 为已核，lint 为引用记录** |
| AC-2 | 桌面测试套件全绿，用例总数 ≥356 | 🟡 默认生效（有偏差待裁决） | 全绿已核（329/0/0/0）；「≥356」字面只在 Android 变体（357）成立，纯 desktop 套件为 329 ⇒ 见 **P1-1**（4 个纯逻辑类可迁，迁后 desktop=357） |
| AC-3 | 桌面全量功能走查通过 | 🔴 待用户输入 | W8 探针为代码级 + 离屏截图（5 张）；18 项人工复测清单已在 `cf7afde` 派单，需真人操作确认 |
| AC-4 | DPAPI 凭据保护（密文 + 跨用户失败 + 重启自动登录） | 🔴 待用户输入 | 第 1、3 项部分可证（写入走 `cryptProtectData`、`DesktopCredentialStoreTest` 断言密文不含明文）；**跨 Windows 用户解密失败**与**重启自动登录**必须双账户真人验证 |
| AC-5 | 桌面上云 + 恢复 E2E（PostgREST 独立核对行数） | 🔴 待用户输入 | W8 只做了代码级举证（上云/恢复链路共用 `SyncOrchestrator` 原件）；真实账号 + 云端行数核对未做 |
| AC-6 | 绿色 ZIP ≤80MB 且无 JRE 干净机可启动 | 🟡 默认生效 | **≤80MB 已核**：ZIP 71,932,006 B（68.6 子项见磁盘产物）；「干净环境双击可用」仅在本机（装有 JDK）证明 `runtime/bin` 无 `java.exe` + 剥 JAVA_HOME ⇒ 真·零 JRE 客户机待人工 |
| AC-7 | 桌面 UI 适配 rubric ≥4 | 🔴 待用户输入 | 截图素材已备（rail/bar、亮暗、420×900/宽窗）；打分需人目视 |
| AC-8 | 多平台架构健康度 rubric ≥4 | ✅ 已裁决（本单即代码评审） | 共享层零 `android.*`、平台边界收敛于 26 条 expect / 3 个 common 契约、`:desktop` 与 `:app` 均无业务复制、Android 原件 `androidMain/ArcoNavHost.kt` 与基线逐字同（`9d614ca` 举证）⇒ 按 Anchors 打 **5** 档成立 |
| AC-9 | 隐藏功能不含于 Windows 版 | 🟡 默认生效（letter 不可能） | ②`:app` 17 文件✅、③入口不可达✅（桌面 `HomeScreen(onOpenDetail = {})` no-op，Android 入口注释）、④workflow 3 个仍在✅；①grep 逐符号实测：`data.heat`/`data.detail`/`ui.screens.detail`/`MyHeatCard`/`ROUTE_DETAIL`/`StageDetailScreen`/`LevelHeatClient` 在 `:shared`+`:desktop` **代码命中 0**（仅注释命中，注释为死代码纪律要求保留）⇒ 唯一 letter 破口是 `DetailEntryRow`：`HomeScreen.kt:495` 有 **1 处 private 定义体** + 14 处注释命中；因该 composable 是 HomeScreen 私有成员、整文件迁移是 W5b 既定做法且死代码纪律禁止删除 ⇒ 主代理已在 `a4946bd` 裁断「Intent 成立 / letter 不可能」，本单建议把该例外回写 spec（**P1-3**） |

### 2b. NFR-1 ~ NFR-6 状态（同三态口径）

| NFR | 结论 | 举证 / 缺口 |
|---|---|---|
| NFR-1 不回归 | ✅ 已裁决（部分引用记录） | 357/0/0/0（XML 实测）；release APK 4.31–4.51MB 在 4–6MB 量级；lint 与真机见 §4-1/§4-7「未查」 |
| NFR-2 桌面测试 ≥356 | 🟡 默认生效 | 全绿已核；纯 desktop 329 ⇒ **P1-1** |
| NFR-3 凭据/device_id 不明文、DPAPI 绑用户、口令不入库不进日志 | 🟡 默认生效 | 凭据侧已核（DPAPI 容器、测试断言密文、全类无日志）；口令未入库未进日志已核（`git ls-tree` + grep）；**device_id 明文 ⇒ P1-2** |
| NFR-4 性能（冷启动 ≤5s / 不阻塞 UI） | 🔴 未查（见 §4-3） | 静态只能佐证「不阻塞 UI」的一半：桌面 actual 的读写均包在 `withContext(Dispatchers.IO)`（如 `CredentialStore.desktop.kt`、`DeviceIdProvider.desktop.kt`），同步在协程里跑；**冷启动 ≤5s 无任何计时证据** |
| NFR-5 Win10 x64 + 捆绑运行时 | 🟡 默认生效 | 捆绑已核（ZIP 内 156 条 runtime 条目、`runtime/lib/modules` 53.3MB、`runtime/bin` 无 `java.exe`）；Win10 x64 实机未跑 |
| NFR-6 绿色 ZIP ≤80MB | ✅ 已裁决 | `desktop/build/greenZip/Arco-1.0.0-windows-x64.zip` = **71,932,006 B（68.6 MiB）** ≤ 80MB |

---

## 3. 问题清单

### P0（必修，阻断发布）
**无。** 本单未发现会阻断发版或破坏安全红线的问题。

### P1（应修 / 需主代理或用户裁决）

| # | 位置 | 为什么是问题 | 建议修法 |
|---|---|---|---|
| **P1-1** | `app/src/test/java/com/gimw/arco/ui/screens/home/HomeProfileCardTest.kt`(8)、`…/home/TrendBucketsTest.kt`(4)、`…/rank/RankContractTest.kt`(4)、`…/records/RecordsContractTest.kt`(17)、`…/records/VisibilityFilterTest.kt`(5) | 这 5 个类（**38 @Test**）的项目内 import 只有已迁入 `:shared` 的 `domain.{ArcoConstants,model,stats,time,rank}` 与 `data.local.entity.{Match,Profile,LevelStat}Entity`，零 `android.*`、零 Robolectric、**零 composable 引用**（纯逻辑契约测试），却仍留在 `:app` ⇒ 纯 `desktopTest` 只有 **329**，**AC-2「桌面套件 ≥356」字面不成立**，桌面二进制上这 38 个用例从未跑过。同类先例已给正解：`b7686af` 把 `GameRecordsAcceptanceTest` 整体迁走 | 把这 5 个类整体 `git mv` 到 `shared/src/jvmSharedTest/kotlin/…`（断言逐字不动），复跑三套 ⇒ app 51−38=13、shared android 344、守恒仍 357、desktopTest 329+38=**367** ≥356 ⇒ AC-2 letter 成立。若主代理认为「:app 留测试」是有意的 Android 变体覆盖，请在探针/autopilot-state 写明理由并同步 AC-2 口径 |
| **P1-2** | `shared/src/desktopMain/.../DeviceIdProvider.desktop.kt`（`<filesDir>/device_id` 明文 32 hex）× spec `NFR-3`「凭据**与 device_id** 在磁盘上不得以明文存在」 | 桌面 device_id 是明文文本文件（实测 `%APPDATA%\Arco\device_id` 32 B），**直接违反 NFR-3 字面**。Android 基线同样是 SharedPreferences 明文（`8430f95:DeviceIdProvider.kt`）⇒ 属「与基线一致但 spec 写得更严」的字面冲突，spec 未裁断 | 二选一，需主代理/用户裁决：①把 device_id 并入已有的 DPAPI 容器（与 credential.bin 同一次 `cryptProtectData`），两端语义仍对齐；②认定 device_id 是公开客户端标识（非秘密），把 NFR-3 改写为「凭据不得明文；device_id 允许明文，与 Android 基线同构」并留痕 |
| **P1-3** | `.trae/specs/windows-port/spec.md` AC-9 ① 与「死代码纪律」（`:145-147`）自相矛盾；裁断只落在 commit `a4946bd` / `autopilot-state.md` | AC-9 要求 `:shared` grep `DetailEntryRow` 为 0，而该符号是 `HomeScreen.kt` 的 private composable，整文件迁移是 W5b 的既定做法、死代码纪律又禁止删除 ⇒ **同一条 spec 无法同时被 AC-9 与 §死代码纪律满足**。后续任何人按 AC-9 做静态审查都会误判为回归 | 在 spec AC-9 ① 补一行例外说明：「`DetailEntryRow` 作为 `HomeScreen.kt` 私有成员随文件迁移，判据改为『桌面/Android 均无可达入口 + 定义体零调用』」；或按不移植清单原文（`:145`「`HomeScreen.kt` 内的 `DetailEntryRow()`」）把该 composable 从共享 `HomeScreen.kt` 拆出、回迁 `:app`（代价：`HomeScreen.kt` 需拆分，风险高于改 spec） |

### P2（可留，建议排期）

| # | 位置 | 问题 | 建议 |
|---|---|---|---|
| P2-1 | `app/build.gradle.kts:44-45`、`PlatformEnv.desktop.kt:11-12`、`desktop/build.gradle.kts:30` | 版本号/码在 **3 处**手写常量，注释已自认「第三处派生值」，改版本极易漂移（桌面显示版本、强制更新判定、ZIP 目录名三件事会分叉） | 提取到 `gradle.properties`（如 `arcoVersionName` / `arcoVersionCode`），两处 gradle 读取；`PlatformEnv.desktop.kt` 由构建期 `buildConfigField`/资源生成注入，或加一条「三处一致性」单测 |
| P2-2 | `CredentialStore.kt:77`、`CloudResultStore.kt:52`、`DeviceIdStore.kt:25`、`ArcoDatabase.kt:37`、`LocalRepository.kt:177`、`PeerRepository.kt:131`、`SyncOrchestrator.kt:727`、`SettingsPreferences.kt:84`、`WindowPreferences.kt:149`、`BackupRepository.kt:274` 等 **11 个 `context: Any? = null` 工厂** | 用 `Any?` 透传平台句柄（Android 传 `Context`、桌面传 `File`/忽略）⇒ 传错类型静默走「回退已装 application Context」分支，类型检查全失，是 expect 面最大的隐性债 | 换成一个窄接口（如 `interface PlatformHandle`）或直接 `expect fun xxxFactory(handle: PlatformHandle? = null)`；一次改 11 个调用点，建议单独立小单、附零行为变更举证 |
| P2-3 | `shared/src/androidMain/.../ArcoNavHost.kt:237` | 详情页路由已停用，但 `ROUTE_HOME` 的 lambda 仍保留字面量 `navController.navigate("detail/${ArcoConstants.LEVEL_ID}")`；`ROUTE_DETAIL` 常量已注释 ⇒ 串与路由定义无单一来源。将来按「补回路径」只取消注释、忘对齐字面量就会崩 | 把该 lambda 体一并注释/改为指向常量的 helper，恢复功能时一处改完 |
| P2-4 | `jvmSharedMain/ui/login/Autostart.kt:8` + `desktopMain/Autostart.desktop.kt`（恒 false）+ `AutostartContract.kt` | 全库 grep 确认 `LocalAutostartEnabled` / `LocalAutostartActions` **零消费**（基线 `8430f95` 即零消费，属忠实照搬，非移植引入），`openAutostartSettings()` 唯一实际效果是弹一句 toast | 保留（死代码纪律 + 零回归优先），但在 `AutostartContract.kt` 顶部标注「当前无 UI 消费方」，避免后续误认为功能在用 |
| P2-5 | `desktopMain/QrAlbum.desktop.kt:17` | `qrAlbumPath()` 桌面 actual 返回 `"Pictures/Arco/…"`，但 `LoginViewModel.kt:170` 把它作为保存成功路径展示；桌面「存相册」已按裁决隐藏（W7c）⇒ 该字符串是装饰值，不反映真实落盘位置 | 桌面 actual 改为与真实动作一致（AWT FileDialog 目录），或确认该文案在桌面不可达后写进探针 |
| P2-6 | `.task/progress/W2-DOMAIN.md:3` vs `:82` | 探针状态行仍写「doing — ①②⑥ 全绿…③④ 阻塞」，同文件 82 行写「W2 状态：done」；本工程靠探针状态行做自保持判据，首行过期会让「干完没收工」的判据误触发 | 首行状态改为 done + 保留阻塞史为二级小节 |
| P2-7 | `desktop/build.gradle.kts:96-140`（`subsetMaterialIconsJar`） | 按 `androidx/compose/material/icons/...` 前缀正则扫字节码，可能顺带命中 `…/icons/filled/…` 这类「名字像但来自 base 库」的类 ⇒ 子集略大于必需（无害方向）；空子集已有断言兜底 | 保持现状即可；若日后想再抠体积，把匹配改为「类存在于 extended jar 且被引用」的交集（当前已隐含，可加日志打印两者差集） |
| P2-8 | `UpdateChecker.kt:71-72` | `evaluateReleaseResult` 硬编码同时给出 `android` + `windows` 两条更新链接，URL 都是同一个 GitHub release 页 ⇒ 桌面「检查更新」会指向**只放了 APK 的发布页**（当前 release 无 ZIP 资产） | 属发布流程问题：发版时把绿色 ZIP 也挂到同一 release assets；或在链接项按 `PlatformEnv.platformName` 过滤 |

---

## 4. 🔴 本单未查的项（不写成「已通过」）

1. **未复跑任何 Gradle 构建/测试/lint**（纯静态）：`testDebugUnitTest` 357、`desktopTest` 329 均读自 **10-17 01:45–01:54 产物 XML**；`lintDebug` 0 error、`assembleRelease` 签名有效性只引用 `autopilot-state.md` 记录 + APK 产物大小，**本单未复算**。
2. **AC-4 第 2/3 项未做**：DPAPI 跨 Windows 用户解密失败、重启后自动登录。
3. **NFR-4 性能未查**：冷启动 ≤5s、同步/DB 不阻塞 UI 线程（无计时证据）。
4. **NFR-5 兼容性未做**：Windows 10 x86-64 实机/干净客户机、真·零 JRE 环境启动（AC-6 后半）。
5. **AC-3 / AC-7 人工走查与 rubric 打分未做**：仅看离屏 PNG 文件存在性，未判定视觉质量。
6. **AC-5 云端 E2E 未做**：未与 PostgREST 独立核对行数（W8 探针也自述「云端代码级举证」）。
7. **真机 Android 回归未跑**（AC-1 的「真机功能不回归」部分）。
8. **`.document/**` 敏感扫描超出范围**：命中 53 位 `X-Rpc-device_id` 样例串等，均来自基线 commit `1d0f480`，**移植窗口内零改动** ⇒ 本单不判其合规性，仅登记为范围外待办。
9. **`.agent_work/**` 与 `mapping/` 离线备份的实物完整性未核验**（只验证「未入库」）。
10. **`:app` 的 `androidTest`（instrumented，release 变体）未审**：`DebugCredentialInjector` 只做了文件级存在性确认。
11. **R8 keep 规则（`app/proguard-rules.pro`）内容未逐条复核**（只确认在役 + mapping 已产出）。

---

## 5. 工作区与提交纪律自证

- 本单**只新增/修改探针自身**：`.task/progress/WD-REVIEW.md`。
- 开工即存在的两处**非本单**工作区改动，本单**未触碰、未提交**（保持原样交主代理处置）：
  - `M .agent_work/kv_capture/stoken_watch.md`（基线期即 untracked/ignored 内容，超范围）
  - `M .task/progress/W5e-MY.md`（主代理 W5e 终验段补写后**未 commit** ⇒ 留痕断链，见 §7.3 与 P2-6 同类问题）
- 未 `git add -A`；未改产品代码、构建脚本、spec。
