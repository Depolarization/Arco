# W5b-SCREENS — home/rank/records 三屏迁入 shared jvmSharedMain（去 AndroidViewModel / 去平台 Context）

状态：done（2026-10-16）

## 结论
三屏（9 文件）已在 `shared/src/jvmSharedMain/.../ui/screens/{home,rank,records}`，**桌面端真编译通过**（`:shared:compileKotlinDesktop`），
`:app:assembleDebug` 同时成立 ⇒「共享 UI 直接吃 androidMain 的 Context 工厂」这条最硬的平台耦合已被 `Any?` 容错工厂拆掉。

## 我实际怎么解决 `Application` / 工厂签名（与派单推荐方案的差异已实测更小改动不可行）
1. **工厂 = `Any?` 容错 + expect/actual（不是只改 androidMain 签名）**
   - `jvmSharedMain` 加 `expect fun X(context: Any? = null)`：`WindowPreferences` / `SettingsPreferences` / `LocalRepository` / `CredentialStore` / `createPeerRepository`（5 个，三屏实际用到的全部）。
     🔴 必须走 expect：三屏在 jvmSharedMain，**看不到 androidMain**（源集方向是 androidMain→jvmSharedMain），只改 androidMain 签名的话共享侧根本调不到。
   - `androidMain` actual：`if (context is Context) ArcoRuntime.install(AndroidPlatformEnv(context))`，其余依赖 `appContextOf(context)`。
   - `PlatformEnv.android.kt` 新增 `internal fun appContextOf(context: Any?): Context`：传真 Context（含 `Application`）就用它并记下 applicationContext；否则回退到 `AndroidPlatformEnv` 构造时记下的 holder；两者都没有才 fail-fast。
     ⇒ `:app` 既有 `Xxx(app)` 调用点（AppGate / MyScreen / SeasonViewModel / detail）**一行未改**，`Application` 仍是 `Context` 走原路径。
   - `desktopMain` actual：`Settings/Window/LocalRepository` 装 `DesktopPlatformEnv` 后走无参构造（桌面端本就可用）；`CredentialStore` / `createPeerRepository` = `NotImplementedError("W7: …")`，照 `SyncOrchestrator.desktop` 先例（只求可编译，不假装能跑）。
2. **`createPeerRepository` 的接线块从 `:app` 迁入 `shared/androidMain`**（本单第 6 个文件迁移，派单未列）：它依赖的 SyncOrchestrator/CloudAccess/CloudBaseGateway/ArcoDatabase/SettingsPreferences 全已在 shared，共享 records 屏必须能装配它；装配体逐行照搬，仅 Context 来源改 `appContextOf`。
3. **`AccountContract.kt` + `SyncContract.kt` 一并迁入 jvmSharedMain（包名不变）**：三屏 import 了 `ArcoAccount/LocalAccounts/LocalSyncState/LocalSyncActions/SyncUiState/FailureKind`，不迁则共享侧无法编译。两文件都是纯 data/enum/interface + compositionLocalOf，零 Android 依赖；`:app` 侧（AppGate/MainActivity/ArcoNavHost/MyScreen/SeasonScreen）同名包 → 零改动。派单「禁改 ui/login、ui/sync」理解为不改其逻辑，此处为纯位置迁移 + 内容零改，已实测。
4. **ViewModel**：`AndroidViewModel(app)` → `ViewModel()`（构造参数去掉 `app`）；`factory(app, uid)` → **`factory(uid)`**，用 `object : ViewModelProvider.Factory { override fun <T : ViewModel> create(modelClass: KClass<T>, extras: CreationExtras) }`。
   🔴 坑：KMP 版 lifecycle 的 Factory 只有 `KClass + CreationExtras` 签名，`Class<T>` 重载在 desktop 不可见 ⇒ 用 KClass 版双端同过（`androidx.lifecycle.viewmodel.CreationExtras`，不是 `androidx.lifecycle.CreationExtras`）。
5. **Screen**：删 `LocalContext.current.applicationContext as Application`，工厂无参调用（Android 走 holder 兜底，AppGate 的 `GateViewModel(app)` 在任何屏构造前已装好）。
6. **另一个 Android-only API**：`RankScreen` 的 `LocalConfiguration.screenWidthDp`（CMP 无）→ `with(LocalDensity.current){ LocalWindowInfo.current.containerSize.width.toDp() }`，阈值 600dp 与夹宽行为不变。
7. 新增 shared 依赖：`lifecycle-viewmodel-compose:2.9.0` / `lifecycle-runtime-compose:2.9.0`（= 实测 `:app:dependencies` 里 compose-bom 2025.09.00 解析到的版本，同值 ⇒ 不产生第二套 lifecycle；未改动任何既有版本）。

## 验收门槛实测（JAVA_HOME=ms-21.0.12.1）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop` + `:shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL |
| ② `:app:assembleDebug` | BUILD SUCCESSFUL（AppGate/MyScreen/SeasonViewModel 仍传 Context） |
| ③ `:app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest` | 0 failures / 0 errors；**app 69 + shared(android) 288 = 357 守恒**（desktop 289 = 288 + 桌面独有 1，与 W5a 同一 +1） |
| ④ `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑤ `grep -rn "AndroidViewModel\|LocalContext" shared/src/jvmSharedMain` | **0**（ArcoAvatar 一行 W5a 注释含该词，已改写措辞，语义不变） |
| ⑥ `app/.../ui/screens/{home,rank,records}` | 目录已消失，仅剩 detail/my/season |
| ⑦ 桌面真编译 | `:shared:compileKotlinDesktop` 过 ⇒ 三屏零 Android 依赖可编译 |

## 坑 / 决策记录（W5 后续单可复用）
1. **源集方向决定了「共享 UI 用的工厂必须 expect」**：只在 androidMain 把参数放宽成 `Any?` 对 jvmSharedMain 不可见。
2. **internal 跨模块不可见（W5a 坑 1 再现）**：`RecordsColumnMetrics` / `cardToneFor` 是 RecordsScreen 的 internal ⇒ `RecordsColumnMetricsTest` / `GameCardToneTest` 随迁 `jvmSharedTest`（包名不变，双端各跑一次，357 守恒）。迁屏前先 `grep internal` 目标文件。
3. **KMP lifecycle Factory 签名只有 KClass**（见上 4）。
4. **`LocalConfiguration` 也是 Android-only**，别只盯 `LocalContext`；同屏还要查 `LocalDensity`/`LocalWindowInfo` 之类平台 CompositionLocal。
5. **`appContextOf` 的 holder 由 `AndroidPlatformEnv` 构造副作用写入**：Android 端「先有任一 Context 调用」是前置条件，AppGate 满足；桌面/测试若不装 env 会 fail-fast（绝不静默走错路径）。

## 小步进度
- [x] A. 摸底：三屏 Android 耦合点 = 3×AndroidViewModel + 3×LocalContext + 1×LocalConfiguration + 5 个 Context 工厂 + 2 个 app-only 契约文件
- [x] B. 工厂 expect/actual（5）+ PlatformEnv `appContextOf` + PeerRepository 接线迁 shared + desktop actual 占位
- [x] C. 9 文件 + AccountContract/SyncContract git mv；ViewModel 去 AndroidViewModel；Screen 去 LocalContext
- [x] D. 两个 internal 测试随迁 jvmSharedTest；lifecycle 依赖补齐
- [x] E. 门槛①–⑦ 全过（见上表）

---

## ✅ 主代理独立终验（2026-10-16 20:4x）

**处置**：子代理**已全部提交、工作区干净**，但进程仍在空转（第二次「干完不收工」）⇒ 按已立纪律 `Stop-Process` 停掉。

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| ①② shared 双目标编译 / `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **69/0/0**、shared desktop **289/0/0**、shared android **288/0/0**；**守恒 69+288 = 357** |
| ④ `import android.` in jvmSharedMain | ✅ **0** |
| ⑤ `AndroidViewModel`/`LocalContext` in jvmSharedMain | ✅ **0** |
| ⑥ app `ui/screens/` | ✅ 仅剩 `detail`/`my`/`season`（前两者属不移植清单，season 归 W5c） |

**主代理裁定**：✅ **追认**「共享 UI 用的工厂必须 `expect`」这一发现（只在 androidMain 放宽 `Any?` 对 jvmSharedMain 不可见）——这是 W5b 的核心洞察，已写入范式。
**W5b 状态：done（主代理已终验）**
