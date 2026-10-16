# W5d-LOGIN — login+nav 迁入 shared jvmSharedMain（QrImageSaver / Autostart expect 化）

状态：done（2026-10-16）

## 结论
login 四件 + ArcoNavHost 已在 `shared/src/jvmSharedMain/.../ui/{login,navigation}`（包名不变），
Android-only 的 QrImageSaver / AutostartRouting 落 `shared/src/androidMain/.../ui/login/`；
`:shared:compileKotlinDesktop` 与 `:app:assembleDebug` 同过，**357 守恒**、P1 修复零回退。

## 验收门槛实测（JAVA_HOME=ms-21.0.12.1）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL |
| ② `:app:assembleDebug` | BUILD SUCCESSFUL（`:desktop:compileKotlin` 亦过，另加） |
| ③ 三套测试（`--rerun-tasks` 复跑） | 0 failures / 0 errors；app **60** + shared(android) **297** = **357 守恒**；desktop 298（+1 桌面独有，与 W5a/W5b/W5c 同口径） |
| ④ `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑤ `grep -rnE "AndroidViewModel\|LocalContext\|QrImageSaver\|AutostartRouting" shared/src/jvmSharedMain` | **0** |
| ⑥ `:app` 下 `ui/login/`、`ui/navigation/` | 已消失（`ui/` 仅剩 `screens/{detail,my}`；`app/src/test/.../ui/` 仅剩 `screens`） |
| ⑦ P1 不回退 | 见下取证 |

### 🔴 门槛⑦ 取证
`git show cc74dce -M` 的净 diff 与迁移前 LoginViewModel 逐行比对：**54 行差异全部落在平台位**
（imports / 类声明 / Uri→Any? / Log→ArcoLog / QrImageSaver→expect 函数对 / factory 签名），
`grep -iE "autoRestart|MAX_AUTO|qr_expired|isActive|continue|retry|generation|QrState"` 在差异行里 **0 命中** ⇒
「上限 10 轮 + begin() 清零 + retry()=begin() + 复用 `login_qr_expired`/`login_failed_generic`」及那段 P1 注释**逐字未动**。
AppGate 同口径复核：净 diff 仅工厂调用与 BuildConfig/Toast/KeepAlive/openAutostart 四处平台位，同步/账号/更新逻辑零改动。

## QrImageSaver / Autostart 的 expect 契约形态（本单核心）
**共享侧只见 `ImageBitmap` 与 `Any?` 句柄，一个 `android.*` 类型都不外泄。**

```kotlin
// jvmSharedMain/ui/login/QrAlbum.kt —— 纯逻辑留共享侧（qrSaveBaseName/qrDateText 双端各测一次）
internal expect fun qrAlbumPath(): String                                   // Android: Environment.DIRECTORY_PICTURES 拼法逐字
internal expect fun encodeQrImage(payload: String, size: Int): ImageBitmap  // Android: ZXing→Bitmap→asImageBitmap
internal expect suspend fun saveQrImageToAlbum(image: ImageBitmap, baseName: String): Any?  // Android: MediaStore uri；<Q 恒 null
internal expect fun deleteSavedQrImage(handle: Any?): Boolean               // Android: handle is Uri → contentResolver.delete
```
- 🔴 用**函数对而不是 `expect class QrImageSaver`**：派单门槛⑤ 要 `jvmSharedMain` 里搜不到 `QrImageSaver` 这个词，
  expect class 必然在共享侧留下标识符；改成 expect 函数后，`QrImageSaver` 这个类**原名原逻辑**留在 androidMain
  （MediaStore/IS_PENDING 回滚/MediaScanner/权限校验一行未改），共享侧只调四个函数。桌面 actual = `qrAlbumPath` 给字面量、
  `save/delete` 返回 null/false、`encodeQrImage` 抛 `NotImplementedError("W7: …")`（照 `SyncOrchestrator.desktop` 先例，只求可编译、不假装能跑）。

```kotlin
// jvmSharedMain/ui/login/Autostart.kt
internal expect fun openAutostartSettings(): Boolean
```
android actual = 原四家厂商 ComponentName 表与回落顺序**逐字**，Context 改 `appContextOf(null)`；
desktop actual = **`false`**（与 Android「找不到入口」同义 ⇒ AppGate 那条可读提示照常给，不会假装已跳）。

```kotlin
// jvmSharedMain/ui/login/SystemBack.kt
@Composable internal expect fun OnSystemBack(enabled: Boolean, onBack: () -> Unit)
// jvmSharedMain/data/keepalive/KeepAlive.kt
internal expect fun scheduleKeepAlive(); internal expect fun cancelKeepAlive()
```
android actual = `BackHandler(…)` / `KeepAliveSchedule.schedule|cancel(appContextOf(null))`（原 object 一行未改）；
desktop actual = 空实现（桌面没有系统返回键，也没有 WorkManager 式后台保活）。

## 实测踩坑 / 与派单假设的差异（主代理追认点）
1. 🔴 **`androidx.activity:activity-compose` 没有 JVM/desktop 变体**（实测 `:shared:compileKotlinDesktop`
   解析不到；JetBrains republish `org.jetbrains.androidx.activity:activity-compose:1.10.1` 亦 **Could not find**）
   ⇒ 派单说 LoginScreen「纯，直接迁」不成立：它的 `BackHandler` 必须契约化（见上 `OnSystemBack`）。
   没有为此引入任何新版本轴：androidMain 用 `activity-compose:1.8.2`，与 :app 逐字同版本。
2. **好消息**：`androidx.navigation:navigation-compose:2.9.8` **有 JVM 变体**（实测桌面解析+编译通过）⇒
   ArcoNavHost 真能双端共享，两端同一份 artifact、同 :app 版本，不需要 JetBrains 的 navigation fork。
3. 🔴 **ArcoNavHost 的唯一硬耦合派单没列**：它 `import com.gimw.arco.ui.screens.my.MyScreen`，
   而 `ui/screens/my/**` 按用户裁决**不许迁**（归 W5e）⇒ 源集方向 androidMain→jvmSharedMain 不允许反向引用 :app。
   解法：开屏槽 `LocalMyScreen`（`@Composable (onAbout: () -> Unit) -> Unit`，默认空实现 = 该平台壳没有这一页），
   MainActivity 注入 :app 的 MyScreen ⇒ Android 行为逐字不变，共享层不认识 MyScreen。W5e 迁完后删槽即可。
4. 🔴 **AppGate 迁入会让 :app 彻底失去 Context 传入点**：W5b 的「holder 兜底」前提是壳先用真 Context 构造过任一依赖，
   而 AppGate 正是那个锚。故 `ArcoApp.onCreate` 显式 `ArcoRuntime.install(AndroidPlatformEnv(this))`（PlatformEnv KDoc 早已这么要求，
   本轮把它落成代码）。顺带删掉因此再无调用者的 `AutostartPreference(context)` 工厂（共享侧直接走 internal 无参构造），
   并更正 PlatformEnv.kt 里那条已过时的装配点注释。
5. **DeviceIdProvider / CloudResultStore 的同名工厂必须提升为 `Any?` expect**（照 W5b `CredentialStore` 先例）：
   AppGate 要构造 AuthManager 与云结果存储，而 androidMain 工厂对共享源集不可见。:app / SyncOrchestrator 既有
   `Xxx(app)` 调用点零改动；desktop actual = `NotImplementedError`。
6. **QrSaveTest 随纯函数迁 jvmSharedTest**（W5a/W5b 坑 2「internal 跨模块不可见」四度再现）：
   `qrSaveBaseName`/`qrDateText` 是 internal ⇒ 留在 :app 测试就看不见 ⇒ app 60 / shared(android) 297，总量 357 不变。

## 小步进度
- [x] A. git mv 6 文件 + QrSaveTest 随迁 + 清 :app 空目录
- [x] B. expect 契约四组（QrAlbum / Autostart / SystemBack / KeepAlive）+ 两份 Any? 工厂 + ArcoApp 装配 + 依赖
- [x] C. login 四件去平台化（GateViewModel→ViewModel、BuildConfig→platform.version、Toast→platform.toast、Uri→Any?）
- [x] D. ArcoNavHost 迁入 + MyScreen 槽位（MainActivity 注入）
- [x] E. 门槛①–⑦ 全过（见上表）

## 提交（3 个 feat(移植W5d) + 本探针）
- `08c58e0` 平台契约落地（expect/actual + 依赖 + ArcoApp 装配点 + 删死工厂）
- `cc74dce` login 四件迁入 jvmSharedMain
- `d0ad00f` ArcoNavHost 迁入 + MyScreen 槽位

---

## ✅ 主代理独立终验（2026-10-16 21:0x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest` + **`:app:minifyReleaseWithR8`**

| 门槛 | 主代理实测 |
|---|---|
| ①② | ✅ BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **60/0/0**、shared desktop **298/0/0**、shared android **297/0/0**；**守恒 60+297 = 357** |
| ④ `import android.` in jvmSharedMain | ✅ **0** |
| ⑤ `AndroidViewModel`/`LocalContext`/`QrImageSaver`/`AutostartRouting` | ✅ **0** |
| ⑥ app `ui/` | ✅ 仅剩 `screens`（其中 detail/my 属不移植清单，my 归 W5e） |
| ⑦ **P1 修复未回退** | ✅ `MAX_AUTO_RESTARTS` 在 `LoginViewModel` 命中 **2 处** |
| 附加 **R8** | ✅ `:app:minifyReleaseWithR8` **BUILD SUCCESSFUL** |

**主代理追认的 3 处派单外发现**（均为正确工程判断）：
1. ✅ `activity-compose` **无 JVM 变体**（JetBrains fork 亦无可用版本）⇒ `BackHandler` 契约化为 `OnSystemBack`。**必须**这么做，否则 `:shared` 编译不过。
2. ✅ `ArcoNavHost` 硬耦合 `MyScreen`（属 :app 不许迁）⇒ 开 `LocalMyScreen` 槽位由 MainActivity 注入。**这是临时桥**（W5e 迁完 MyScreen 后删除），Android 行为不变。
3. ✅ `AppGate` 迁入后 **:app 再无 Context 注入点** ⇒ `ArcoApp.onCreate` 显式 `ArcoRuntime.install(AndroidPlatformEnv(this))`。**这是必需装配锚**（W5b 的 holder 兜底前提就是「壳先构造过任一 Context 依赖」），并顺带删掉因此失去调用者的 `AutostartPreference(context)` 工厂。

**W5d 状态：done（主代理已终验）**

**🔴 顺带更正一处历史误报**：W3b 探针声称「已定义 `BackupFileIo` 契约」——**实测不存在**（`find shared/src -name "BackupFileIo*"` 与 commonMain grep 均为空）。⇒ 已写入 W5e 派单要求新建。**这是子代理自述与实测不符的又一处，已按「不采信自述」纪律拦下。**
