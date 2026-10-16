# W4-RES — 文案 + drawable 迁入 CMP Resources（shared composeResources）

状态：doing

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
- [ ] A. 资源迁入 + CMP 配置（commit ①）
- [ ] B. 逐包改调用点（commit ②…）
- [ ] C. 删 :app 已迁资源 + 8 门槛验收

## 坑记录
