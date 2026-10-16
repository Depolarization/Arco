# W4-RES — 文案 + drawable 迁入 CMP Resources（shared composeResources）

状态：done（2026-10-16， commits `f8fd7db` + `a670a99`）

## 权威依据
`.trae/specs/windows-port/tasks.md` Task 4；spec.md 同目录。

## 摸底清单（开工实测，`ls -R app/src/main/res`）

| 目录 | 文件 | 处置 |
|---|---|---|
| `drawable/` (6) | avatar_placeholder_{default,female,male}.png · ic_launcher_background.xml · ic_launcher_foreground.xml · ic_launcher_monochrome.xml | 3 张 png 迁入；**3 个 launcher xml 留 :app** |
| `drawable-nodpi/` (14) | rank_badge_{nova,backbone,elite,grandmaster,master,legend,rookie}.png · rank_card_同名 7 张.png | 全部 14 迁入（CMP 无 nodpi 概念） |
| `values/` | strings.xml(209 `<string>`) · ic_launcher_colors.xml · themes.xml | strings 迁入；colors/themes 留 :app |
| `values-night/` `values-v31/` `values-night-v31/` | themes.xml ×3 | 留 :app |
| `mipmap-*` (12) | ic_launcher{,_round} 密度图 | 留 :app |
| `xml/` (3) | backup_rules / data_extraction_rules / file_paths | 留 :app |

**🔴 门槛③「drawable=20」偏差已核实，按任务书第 5 步例外条款修正为 17：**
- `values-v31/themes.xml:11` 与 `values-night-v31/themes.xml:6` 有 `android:windowSplashScreenAnimatedIcon="@drawable/ic_launcher_foreground"` ⇒ 该资源**必须留 :app**（XML 主题引用 `:app` 自己的 R，看不到 CMP drawable）。
- `ic_launcher_{background,monochrome}.xml` 被 `mipmap-anydpi-v26/ic_launcher{,_round}.xml`（留 :app）内部 `@drawable/` 引用 ⇒ 一并留。
- `AndroidManifest.xml` 只引用 `@mipmap/*`，无 `@drawable/` 与 `@string/`；`res/xml/*` 无 `@string` 引用 ⇒ strings 可整文件迁。

⇒ 迁入 `composeResources/drawable/` = 3 avatar + 14 rank = **17**（= Kotlin 侧引用的 17 个唯一名，逐字一致）。

## 调用点形态盘点（16 文件，259 处 R.string + 20 处 R.drawable）
- 标准 `stringResource(R.string.x)` / `painterResource(R.drawable.x)` → 直改 `Res.*`。
- 🔴 签名变化：`ArcoNavHost.kt` `ArcoDestination(labelRes: Int)` + `when` 返回资源 id；`LoginViewModel.kt:30` `Failed(val messageRes: Int)` → 形参/属性改 `StringResource`。
- 🔴 非组合上下文（需换 API，不能靠 `Res.*` + `stringResource`）：
  - `LoginViewModel.kt:196` `getApplication<Application>().getString(R.string.toast_save_failed)`
  - `QrImageSaver.kt` 5 处 `context.getString(R.string.toast_save_failed)`
  - `AppGate.kt:359` `Toast.makeText(ctx, R.string.autostart_on_toast, …)`
- `:app` 现 import `androidx.compose.ui.res.stringResource`（AndroidX）⇒ 改 `org.jetbrains.compose.resources.stringResource`，同名双 import 必须逐处清理。

## 小步进度
- [x] A. 资源迁入 + CMP 配置（commit `f8fd7db`）
- [x] B. 逐包改调用点（commit `a670a99`，16 文件一次编译通过）
- [x] C. 删 :app 已迁资源 + 8 门槛验收

## 验收门槛实测（2026-10-16，JAVA_HOME=ms-21.0.12.1 / ANDROID_HOME=D:/AndroidSDK）

| 门槛 | 结果 | 说明 |
|---|---|---|
| ① `:shared:compileKotlinDesktop` + `:shared:compileDebugKotlinAndroid` | **BUILD SUCCESSFUL** | |
| ② 键数 = 209 | **209**；且 `diff <(git show HEAD~1:app/.../strings.xml) shared/.../strings.xml` ⇒ **逐字节一致**（git mv，零改字） | |
| ③ drawable 全迁 | **17**（≠ 任务书写面的 20，见上「门槛③偏差」） | `ls composeResources/drawable \| wc -l` = 17 |
| ④ `:app:assembleDebug` | **BUILD SUCCESSFUL**；APK 内 `assets/composeResources/com.gimw.arco.shared.generated/` = **18 条**（17 png + values/strings.toml）⇒ 运行时可见 | |
| ⑤ `:app:testDebugUnitTest` | **88 / 0 / 0**（14 suite） | |
| ⑥ `:shared:desktopTest` + `:shared:testDebugUnitTest` | **270 / 0 / 0** 与 **269 / 0 / 0**（`--rerun-tasks`  fresh 复跑一致） | |
| ⑦ `grep -rn "R\.string\.\|R\.drawable\." app/src/main/java/` | **0**（连注释里的 `R.string` 字面量也清了） | |
| ⑧ 204 唯一键零丢失 | **204/204 全存在**；迁移前后「被引用键集合」`comm` 双向差 = **空**（既不丢也不新增） | |

## 实际改动清单
- `shared/build.gradle.kts`：`api(compose.components.resources)`（🔴 必须 api：`:app` 要直接 import `stringResource`/`painterResource`/`imageResource`）+ `compose.resources { publicResClass = true; packageOfResClass = "com.gimw.arco.shared.generated" }`。
- `shared/src/commonMain/composeResources/`：`values/strings.xml`(209) + `drawable/`(17)。
- `:app` 16 个 UI 文件原地改引用（**未移动任何文件**）。`:app` 仍留 `values/{themes,ic_launcher_colors}.xml`、`drawable/ic_launcher_*.xml`(3)、`mipmap-*`、`xml/`、`values-night*/`、`values-v31/` ⇒ app 自己的 `R` 类照旧。

## 坑记录（W5 直接复用）
1. 🔴 **`Res.string.x` 是「扩展属性」，必须 import 才可见**；且 Kotlin **禁止 `import ...Res.string.*`**（报 `Cannot import on demand from object 'string'`）。正解：`import com.gimw.arco.shared.generated.*`（accessors 与该包同目录，星号导包即可）+ `import com.gimw.arco.shared.generated.Res`。
2. 🔴 **CMP 1.8.2 没有 `stringResourceCompat`**（那是 1.9/androidx 线的 API）。非组合上下文只能用 suspend 的 `org.jetbrains.compose.resources.getString(res, vararg args)`，它依赖 `LocalResourceEnvironment/Reader` ⇒ **必须在 CompositionLocal 仍活的协程里调**（`viewModelScope`/`rememberCoroutineScope` 由组合发起 ⇒ 可用；`withContext(Dispatchers.IO)` 之前先取好文本再下传）。
3. `androidx.compose.resources.imageResource` 版没有 `filterQuality` 实参位 ⇒ RankBadge 的显式 `FilterQuality.High` 删除（`Image()` 形参默认值本就是 High，渲染等价）。
4. `painterResource(id = …)` 的具名实参在 CMP 版叫 `resource` ⇒ 改位置实参。
5. 🔴 同一份资源**不能既留 `:app` 又进 CMP**：`@drawable/…` 出现在 XML（v31 主题的 splashIcon、mipmap-anydpi-v26 的 adaptive-icon）里的必须留 `:app`，这也是门槛③ 20→17 的唯一原因。
6. `:shared:desktopTest :shared:testDebugUnitTest` **首次合并调用失败过一次**（44s，未留日志），随后单独跑、合并跑、`--rerun-tasks` 全新跑均全绿 270/269 ⇒ 判为增量态假失败，主代理若复现需看 `--info`。
7. `:desktop` 模块经 `project(":shared")` + `api` 传递自动拿到 resources 库，`:desktop:compileKotlin` 绿（未破坏现网）。

## 判定
- W4 资源层（文案 + drawable）**单点收敛到 `:shared`**：`:app` 与未来迁入的 `:shared` UI 共用同一份，无双份文案。
- UI 文件仍未搬迁 ⇒ W5 直接搬文件即可，资源引用已就位。

