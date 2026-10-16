# W5c-UI-REST — season/sync/update/about 迁入 shared jvmSharedMain

状态：done（2026-10-16）

## 结论
实迁 6 文件（**SyncContract.kt W5b 已迁**，app 侧 ui/sync 目录已空，本单核对后零操作）⇒
season×2 / update×2 / about×1 + `UpdateForceFlagTest` 随迁 jvmSharedTest，全部落在
`shared/src/jvmSharedMain/.../ui/{screens/season,update,about}`（包名不变），
`:shared:compileKotlinDesktop` 与 `:app:assembleDebug` 同过，AppGate/ArcoNavHost 靠同包名**零改动**消费。

## 契约变更（本单唯一平台契约改动，主代理追认点）
- `PlatformEnv.openUrl(url): Unit → Boolean`：android actual = `runCatching{startActivity}.isSuccess`；
  desktop actual 恒 false（W7 实装 Desktop.browse）。
  **动因**：原 actual 吞异常返回 Unit ⇒ 「打不开给可读提示（about_no_browser Snackbar）」的既有行为无法保住（派单硬要求）。
  改动前全工程调用者 = 0（W3b 定义后未消费），零波及。
- `ArcoDataStores` 增 `season` 表（第 4 张）：`PreferenceDataStoreFactory.create { File(dataStorePath("arco_season.preferences_pb")) }`，
  复刻原委托「同 name 全进程单实例」语义（同文件双实例会抛异常）。

## 🔴 门槛⑦ 赛季 DataStore 路径保真举证（逐字核对）
- 迁移前：`preferencesDataStore(name="arco_season.preferences_pb")` 委托 ⇒ 落点 = `Context.preferencesDataStoreFile(name)` = **`<filesDir>/datastore/arco_season.preferences_pb`**。
- 迁移后：`AndroidPlatformEnv.dataStorePath(name)`（W3b，PlatformEnv.android.kt:53）= `app.preferencesDataStoreFile(name).absolutePath`
  = **同一个 AndroidX API、同一个 applicationContext、同一个文件名** ⇒ `<filesDir>/datastore/arco_season.preferences_pb` **逐字一致，老用户赛季数据不丢**。
- key 同样保真：`longPreferencesKey("last_season_capture_success_at")` 一字未改。

## 实测耦合处置（照 W5a/W5b 范式）
- SeasonViewModel：`AndroidViewModel(app)`→`ViewModel()`；`LocalRepository(app)`→`LocalRepository()`（W5b expect 工厂 Any? 兜底）；
  `Log`→`ArcoLog`；factory 用 **KClass+CreationExtras**（W5b 坑 3）。
- SeasonScreen：删 `LocalContext`+`Application`；**`LocalConfiguration.screenWidthDp` → LocalWindowInfo+LocalDensity**（W5b 坑 4 再现，600dp 阈值与夹宽行为不变，逐字照抄 RankScreen）。
- UpdateDialogs/AboutScreen：`Intent/ACTION_VIEW/Uri/ActivityNotFoundException/openBrowser` → `ArcoRuntime.platform.openUrl`；
  🔴 **`com.gimw.arco.BuildConfig`（app-only，shared 不可见）→ `ArcoRuntime.platform.versionName`**（android = PackageInfo.versionName，与 BuildConfig.VERSION_NAME 同源——ArcoAuthClientTest 注释已实锤）。
  `internal downloadUrlFor` 被 app 测试引用 ⇒ 测试随迁（W5a/W5b 坑 2 三度再现）。

## 验收门槛实测（JAVA_HOME=ms-21.0.12.1）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL |
| ② `:app:assembleDebug` | BUILD SUCCESSFUL |
| ③ 三套测试 | 0 failures/0 errors；app **63** + shared(android) **294** = **357 守恒**；desktop 295（+1 桌面独有，与 W5a/W5b 同） |
| ④ `import android.` in jvmSharedMain | **0** |
| ⑤ `AndroidViewModel\|LocalContext\|LocalConfiguration` in jvmSharedMain | **0** |
| ⑥ app 侧 season/sync/update/about 目录 | 已消失（ui/ 仅剩 login/navigation/screens{detail,my}） |
| ⑦ 赛季路径保真 | 见上举证，逐字一致 |

## 小步进度
- [x] A. git mv 6+1 文件
- [x] B. openUrl→Boolean（契约+2 actual）+ ArcoDataStores.season
- [x] C. Season VM/Screen、UpdateDialogs、AboutScreen 去平台化
- [x] D. 门槛①–⑦ 全过（见上表）

## 提交
- 3 个 feat(移植W5c) commit + 探针：①平台契约/DataStore ②update+about+测试随迁 ③season。

---

## ✅ 主代理独立终验（2026-10-16 20:5x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| ①② | ✅ BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **63/0/0**、shared desktop **295/0/0**、shared android **294/0/0**；**守恒 63+294 = 357** |
| ④ `import android.` in jvmSharedMain | ✅ **0** |
| ⑤ `AndroidViewModel`/`LocalContext`/`LocalConfiguration` | ✅ **0** |
| ⑥ app `ui/` | ✅ 仅剩 `login`/`navigation`/`screens`（login+nav 归 W5d，screens 仅 detail/my） |
| ⑦ `openUrl` 契约 | ✅ 已改 `fun openUrl(url: String): Boolean`（保住「打不开给可读提示」的既有行为） |

**主代理裁定**：✅ **追认 `PlatformEnv.openUrl` 改返回 `Boolean`**——原调用者 0 个，零波及，且不改就必然丢掉「无浏览器时可读提示」的行为；这是**为保行为而扩契约**的正确取舍。
**W5c 状态：done（主代理已终验）**
