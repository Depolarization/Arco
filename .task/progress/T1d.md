# T1d · 登录墙（DemoLoginGateway / LoginViewModel / LoginScreen / AppGate 覆写）

状态：**done**

## 计划
1. data/login/DemoLoginGateway.kt（新建）
2. ui/login/LoginViewModel.kt（新建，含扫码状态机 + ZXing 位图 + 工厂）
3. ui/login/LoginScreen.kt（新建，规格 §8.2 M0 版）
4. ui/login/AppGate.kt（覆写 T1a 桩：GateViewModel + 分支门控 + CompositionLocal 提供）
5. `./gradlew :app:assembleDebug` ⇒ BUILD SUCCESSFUL（依赖 T1c 的 ArcoNavHost）
6. git add 独占 4 文件 + commit（前缀 M0:）

## 前置核对（已读）
- SUBAGENT_HANDBOOK / PITFALLS / 派单 T1d 全文
- AccountContract.kt（ArcoAccount / AccountActions / LocalAccounts / LocalAccountActions，逐字不改）
- GIGI 参照：ui/login/AppGate.kt、LoginScreen.kt、LoginViewModel.kt（分支机制、V7E 残留终态坑、encodeQrBitmap 560px）
- 规格 §8.2（登录墙）、§8.4.0（切换/登出/添加语义）
- strings.xml：派单列出的 16 个键全部存在，未新增键
- app/build.gradle.kts：zxing core 3.5.3 / material-icons-extended / lifecycle-viewmodel-compose / lifecycle-runtime-compose 均在位

## 进度
- [x] 4 个文件落地（未碰 T1c 的 4 个文件 / res / AccountContract.kt / theme）
- [x] 编译：`JAVA_HOME=ms-21.0.12.1 ANDROID_HOME=D:/AndroidSDK ./gradlew :app:assembleDebug` ⇒ **BUILD SUCCESSFUL**（37 任务），产物 `app/build/outputs/apk/debug/app-debug.apk`（23MB）
- [x] `:app:compileDebugKotlin --rerun-tasks` 全量重编：0 error / 0 warning（login 相关）
- [x] commit（独占 4 文件 + 本探针）

## 编译期事实（本可提前避免的坑，已按格式追加 PITFALLS 候选）
- `GateState` 按派单写在 `GateViewModel` **内部**（nested sealed interface）⇒ 同文件顶层的
  `AppGate()` 里 `when (gateState)` 分支必须写全限定 `GateViewModel.GateState.Login` /
  `is GateViewModel.GateState.Main`，直接写 `GateState.Login` 是 **Unresolved reference**（首编即失败）。
- 构建需要 `ANDROID_HOME`（本机 `local.properties` 不存在且已 gitignore）；只设 `JAVA_HOME` ⇒
  "SDK location not found"，与派单第 2 条给的命令不符，按 T1a/T1c 探针的既有口径补环境变量。

## 逐项自读确认（对照派单 §四）
- **DemoLoginGateway**：`DemoIdentity`/`DemoStage`/`nextIdentity()`（9 位 UID、演示账号N、900001-3 轮转）、
  `begin()` = flow + delay 0.6s/2.5s/2s/1s，Qr/Scanned/Finalizing 三阶段携带同一 UUID ticket url，
  文件头 M0 演示声明 ✅。
- **LoginViewModel**：`sealed interface LoginUiState`（Checking/Qr(qrPayload,scanned)/Finalizing/Failed/LoggedIn）
  逐字对齐；`uiState` 初值 Checking、`init{begin()}`、`begin()` 取消旧 Job 后 collect（异常→Failed(e.message?:"unknown")，
  正常结束→LoggedIn(identity)）、`retry()=begin()`、`encodeQrBitmap(): Bitmap` 560px（照 GIGI ZXing，MARGIN=1）、
  `companion factory(app, identity)` ✅。
- **LoginScreen**：签名 4 参（viewModel/addAccount/expired/onCancel）；Scaffold+CenterAlignedTopAppBar
  （标题 account_add / login_qr_title，addAccount 才给 ArrowBack navigationIcon→onCancel）；
  Column verticalScroll + padding(24) + spacedBy(24)；卡 shape 16dp / aspectRatio 1f / 内边距 16dp；
  scanned 蒙层 surface α0.92 + CheckCircle 56dp primary + badge(titleMedium) + confirm(bodyMedium, onSurfaceVariant)；
  OutlinedButton(retry) 仅 `Qr && !scanned` 可用 + Icons.Outlined.Refresh + 8dp + action_regenerate；
  状态行 bodySmall 居中、Failed→error 且不追加范围说明，其余「。」+login_servers_supported；
  `BackHandler(addAccount)` ✅（文案全部 stringResource，未新增键）。
- **AppGate**：`GateViewModel`（gateway / accounts 初值 emptyList / GateState 初值 Login /
  reactivateTarget / pendingIdentity / consumeIdentity / cancelAddAccount / onLoginSuccess upsert /
  switchAccount / addAccount / logout）语义按 §8.4.0；`AppGate()` **保持无参**（MainActivity 调用点未改）；
  LocalAccounts / LocalAccountActions 提供；Login 分支首登墙、Main 分支 `ArcoNavHost()` + 不透明 surface 叠加层；
  身份只在进入分支/叠加层时经 `remember{}` 取一次 ✅。

## 未做（范围外，交主代理裁决）
- 真机装机 + 截图验收（派单判据只要 assembleDebug；截图落 `.agent_work/` 未被 gitignore，会把
  `git status --short` 弄脏、与判据 3 冲突）
  ⇒ 登录墙的运行时表现（扫码时序 5.1s、叠加层返回、登出最后一个账号回墙）尚未在 Redmi K30 上实证。

## 决策记录（实现细节自证）
- `String.format(Locale.US, ...)` 生成 gameUid：默认 locale 在阿语系设备会把 `%03d` 输出成东阿拉伯数字，破坏「9 位纯数字 UID」这一 §7/落库主键口径（PITFALLS B5 同类：隐式本地上下文）。语义与派单示例一致。
- LoginViewModel 加 `cancel()`（丢弃 Job + 复位 Checking）：叠加层 VM 挂在 Activity 级 ViewModelStore，跨组合进出持久；不复位则第二次「添加账号」一进来就读到残留 LoggedIn，被 LaunchedEffect 立即消费 ⇒ 叠加层闪退（GIGI V7E 同一个坑，AppGate.kt:344 注释）。AppGate 侧用 `LaunchedEffect(vm){ begin() }` + `DisposableEffect(vm){ onDispose{ cancel() } }` 成对处理。
- `encodeQrBitmap` 返回 `android.graphics.Bitmap`（UI 侧 `asImageBitmap` 包装），UI 用 `remember(payload)` 缓存位图，避免每次 recompose 重编码 560×560。

## 已知遗留（不在本任务范围，仅登记）
- 登出最后一个账号后回到首登墙：`key="first_login"` 的 VM 仍持有同一 DemoIdentity ⇒ 重新扫码会 upsert 回同一个 UID（M0 演示语义可接受，M1 真实网关按凭据落身份）。
