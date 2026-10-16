# W1-SCAFFOLD — 多模块 Gradle 脚手架（Task 1，不搬业务代码）

状态：**done**（子代理中途终止于 `doing`，主代理接管修复并完成全部验收）

## 交付物
- `settings.gradle.kts`：include(":shared")、include(":desktop")
- `build.gradle.kts`：新增 `com.android.library` / `org.jetbrains.kotlin.multiplatform` / `org.jetbrains.kotlin.jvm` / `org.jetbrains.compose`(1.8.2) 的 `apply false`
- `shared/`：KMP（androidTarget + jvm("desktop")）+ jvmSharedMain/jvmSharedTest 中间源集；`HelloScaffold`（commonMain）+ `HelloScaffoldTest`（jvmSharedTest）
- `desktop/`：kotlin.jvm + org.jetbrains.compose + kotlin.plugin.compose；最小窗口 `Main.kt`
- `app/build.gradle.kts`：加 `implementation(project(":shared"))`（源码零改动）
- `gradle.properties`：加 `kotlin.mpp.applyDefaultHierarchyTemplate=false`

## 🔴 主代理接管修复（子代理版本编译失败，逐项定位并修）
1. **`:shared:compileKotlinDesktop` 内部编译器错误** — 原因：shared 只应用了 Compose **编译器**插件却无 Compose **runtime** 在 classpath（`IncompatibleComposeRuntimeVersionException`）。修：补 `org.jetbrains.compose` 插件 + `commonMain` 声明 `implementation(compose.runtime)`。
2. **源集层级警告（真缺陷）** — `jvmSharedMain`/`jvmSharedTest` 未 `dependsOn(commonMain/commonTest)`，会看不到 common 声明。修：在 `sourceSets {}` 内显式 `by creating { dependsOn(...) }`，并在 `gradle.properties` 显式停用默认层级模板（消除模板冲突警告）。
3. **`:desktop:compileKotlin` 失败** — `WindowState(size = IntSize(420,900))` 非 CMP 1.8.2 API（我派单笔误）。修：改 `DpSize(420.dp, 900.dp)`。

## 验收 ①–⑦（主代理独立复跑，非采信自述）
| # | 项 | 结果 |
|---|---|---|
| ① | `:shared:compileDebugKotlinAndroid` | ✅ BUILD SUCCESSFUL |
| ② | `:desktop:compileKotlin` | ✅ |
| ③ | `:desktop:run` 真启动窗口 | ✅ 进程 PID 35088（带 `-Dcompose.application.configure.swing.globals=true` = Compose Desktop run 标志）无异常；主代理 kill 后 run 报 `exit -1`（预期） |
| ④ | `:app:assembleDebug` | ✅ |
| ⑤ | `:app:testDebugUnitTest` | ✅ **356 / 0 / 0** |
| ⑥ | jvmSharedTest 双目标实跑 | ✅ desktopTest + testDebugUnitTest 各 `tests=1 failures=0`（同一用例被两目标编译执行） |
| ⑦ | commonMain 零 android import | ✅ 0 命中 |

## 约束自检
Kotlin 2.1.20 / AGP 8.9.1 / Gradle 8.14.5 / CMP 1.8.2 均未升级；未引入 Room/KSP；未碰 data/heat、data/detail、ui/screens/detail、MyHeatCard、DetailEntryRow、ROUTE_DETAIL、strings.xml。
未 add `.agent_work/kv_capture/stoken_watch.md`（非本次范围）。
