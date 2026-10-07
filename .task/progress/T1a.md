# T1a 探针 · M0 工程骨架

- 状态：✅ done
- 派单：.task/dispatch/T1a.txt
- 派发时间：2025-07-01
- 子代理：CLI（Qwen3.8-Flash）

## 完成标准
[assembleDebug BUILD SUCCESSFUL] + 独占文件齐备 + 分步 commit（前缀 M0:）。

## 进度记录
- doing：派单已落盘，待后台派发。
- doing（本轮开工）：已读 HANDBOOK/PITFALLS/派单 + GIGI 蓝本（settings/build/gradle.properties/wrapper、app build.gradle.kts、Manifest、MainActivity、theme 三件套、themes.xml、AppGate 参考）+ 规格 §12.6.4/§12.8。环境核对：JDK21 ✓、android-36 ✓、build-tools 36.0.0 ✓、三张头像证据 PNG ✓。
- ✓ Gradle 骨架（settings/build/gradle.properties + wrapper 原样复制，jar MD5=170c925… 与 GIGI 一致 + proguard 一行）。commit 8a988f8。
- ✓ app/build.gradle.kts + AndroidManifest.xml + Kotlin 源码（ArcoApp/MainActivity/ArcoConstants/theme×3/AccountContract/AppGate 桩）。commit baeb9cb。
  - 注：AppGate 桩内两个 `(String)->Unit` 动作按派单字面 `AccountActions({},{},{})` 不编译，改为 `{ _ -> }`（独占文件内必要修正，符合"改到能构建"）。
  - 注：本机无 local.properties（非独占，不新建），构建改由环境变量 ANDROID_HOME=D:/AndroidSDK 喂 SDK。
- ✓ res 资源：strings(派单指定键)/themes(Theme.Arco)/backup·data_extraction 最小版/adaptive icon(复用前景作 monochrome)/矢量对角渐变背景 + 纯几何弓形前景/PowerShell 生成 xxhdpi 144² 方·圆位图(目检弓形+三圆点正常)/头像占位×3(从 .document 复制, 尺寸一致)。commit 69d9404。
- ✅ 构建：`JAVA_HOME=ms-21.0.12.1 ANDROID_HOME=D:/AndroidSDK ./gradlew :app:assembleDebug` ⇒ **BUILD SUCCESSFUL in 52s**（37 任务全 executed）。产物 app/build/outputs/apk/debug/app-debug.apk（23MB，build/ 已 gitignore，未入库）。
- 派单外一行：仓库存在**非我独占**的未提交改动 `ARCO-执行提示词.md`（主代理所有），按纪律未碰；故收工 `git status --short` 仍余此一行，非我产物。

## 产出
- commits（前缀 M0:）：8a988f8（Gradle 骨架+wrapper+proguard）→ baeb9cb（app 脚本+Manifest+Kotlin）→ 69d9404（res 资源）→ 本次探针 done。
