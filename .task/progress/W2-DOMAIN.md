# W2-DOMAIN — domain 层迁入 :shared jvmShared（Task 2，纯搬迁）

状态：**doing — ①②⑥ 全绿并 commit；③④ 阻塞于 1 处跨模块 smart-cast（修复点在禁改的 ui/**，已停手待主代理裁决）**

## 范围（用户裁决·主代理实测校准）
- 15 主文件 app/src/main/java/com/gimw/arco/domain/** → shared/src/jvmSharedMain/kotlin/com/gimw/arco/domain/**
- 10 测试文件 app/src/test/java/com/gimw/arco/domain/** → shared/src/jvmSharedTest/kotlin/com/gimw/arco/domain/**
- 🔴 例外：GameRecordsAcceptanceTest.kt（15 @Test，import data/gateway 的 GameRecordsDecoder/ProtoCodec）**留 :app**，W3 再搬。
- 🔴 不移植清单不碰：data/heat、data/detail、data/gateway/{LevelHeatClient,CommentClient,StageDetailClient}、ui/screens/detail/**、MyHeatCard、DetailEntryRow。

## 前置（主代理已实测）
- domain 层零 `import android`、无 BuildConfig ⇒ 纯搬迁，无需 expect/actual。
- shared 测试任务名：`:shared:desktopTest`（JVM）+ `:shared:testDebugUnitTest`（android），均执行 jvmSharedTest 用例。
- 基线：`:app:testDebugUnitTest` = 356 用例；W1 已加 `:app` 依赖 `:shared` + jvmSharedTest junit4。

## 待办
- [x] 记录基线（逐测试文件 @Test 计数）
- [x] git mv 15 主文件（分子目录 commit）
- [x] git mv 10 测试文件（GameRecordsAcceptance 除外）
- [x] shared/build.gradle.kts 开 core library desugaring（desugar_jdk_libs 2.1.5）
- [ ] 验收 ①②③④⑤⑥ —— **①② ✅；③④ 阻塞于 1 处跨模块 smart-cast（见下）**

## 验收结果
- **① `:shared:desktopTest`** ✅ BUILD SUCCESSFUL，tests=**100** failures=**0** errors=**0** skipped=0（domain 10 类=99 + HelloScaffold 1）。逐类：rank 4+5+9+7+12=37 / stats(EdgeCases)12 / sync 25+10=35 / time 5 / util 10 = 99，+1=100。
- **② `:shared:testDebugUnitTest`**（android 目标，desugaring 生效）✅ BUILD SUCCESSFUL，tests=**100** failures=**0** errors=**0**（11 类，同 ①）。⇒ 搬迁 99 用例双目标全绿，无丢失。
- **⑥ `grep -rn "import android" shared/src/jvmSharedMain`** ✅ **0 命中**（纯搬迁，无平台泄漏）。
- **③ `:app:assembleDebug`** ❌ 阻塞：`:app:compileDebugKotlin` 报 **唯一** 1 处错误（见下）。
- **④ `:app:testDebugUnitTest`** ⏸ 未跑（app main 编译不过，测试编译无从启动）。预期迁走 99 后 app 应剩 356−99=**257**。

## 🔴 阻塞点上报（需主代理裁决，子代理已停手未擅改）
**现象**：`app/src/main/java/com/gimw/arco/ui/screens/home/HomeScreen.kt:681:17`
```
Smart cast to 'Int' is impossible, because 'currentStreak' is a public API property declared in different module.
```
**根因**：`MatchStatsSummary`（data class，`val currentStreak: Int?`）随 stats 迁入 `:shared` 后成为「不同模块的 public API 属性」。HomeScreen 原在同模块可 smart-cast；跨模块后 Kotlin 拒绝稳定值推断。全量编译**仅此 1 处**命中（其余 :app 源码对 domain 的引用均无 smart-cast 依赖）。
**性质**：domain 文件本身零改动即通过双目标编译——这是**消费端 UI 代码的跨模块兼容副作用**，不属"domain 引未搬类"，也不属可零改动搬迁范畴。
**为何不擅改**：修复点在 `ui/screens/home/**`，命中本任务硬禁止「不许碰 ui/**」；且需主代理确认修复口径。
**建议最小修复（语义零变更，待授权）**：把属性提取为本地 val，供 when 分支 smart-cast：
```kotlin
val currentStreak = summary.currentStreak          // 新增本地量
val currentStreakLabel = when {
    currentStreak == null -> R.string.home_streak_current_none
    currentStreak > 0 -> R.string.home_streak_current_win   // 原 681 行
    else -> R.string.home_streak_current_lose
}
// 693 行 formatSigned(summary.currentStreak) 可同步改 formatSigned(currentStreak)
```
或等价 `summary.currentStreak?.let {}` / `when (val s = summary.currentStreak)`。任选，均不改业务语义。

## 提交（已落库，git mv 纯重命名 0 增删）
0228b68 根+model · b7db134 rank · 28eb27f stats · cc926eb sync · d3ff3fd time+util（以上 main 15 文件）· 18ec382 rank 测试 · d58cc8e stats/sync/time/util 测试（以上 10 测试）· 2dd4994 desugaring 配置。共 8 commit。

## 环境修正（本会话发现）
- shell 默认 java = 1.8.0_503（JAVA_HOME 空）⇒ Gradle 报 "requires at least JVM 11"。
- 定位 JDK 21：`~/.jdks/ms-21.0.12.1`（Microsoft build）。跑 Gradle 前须 `export JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`。
- :app desugaring 模式（照抄）：android.compileOptions 加 `isCoreLibraryDesugaringEnabled = true` + 顶层 dependencies 加 `coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")`。

## 进度日志
- **基线（迁移前，test XML 逐类实测）**：`:app:testDebugUnitTest` tests=**356** failures=0 errors=0；domain 11 类合计 **114**（Rank 4+5+9+7+12=37 / stats 15+12=27 / sync 25+10=35 / time 5 / util 10），GameRecordsAcceptance=**15** 留守 ⇒ 待迁 **99**。静态 grep app 全树 @Test=357（含 1 处非运行态计数，权威值以 test XML 356 为准）。

---

## ✅ 主代理裁决与终验（2026-10-16 16:0x）

**阻塞点裁决**：子代理上报的 `HomeScreen.kt:681` 跨模块 smart-cast 是**真实且必须修的消费端副作用**（`MatchStatsSummary` 迁入 shared 后成为跨模块 public 属性）。子代理**正确地未擅改 `ui/**`** 并上报——符合纪律。
**主代理修复**（最小、语义零变更）：在 `OverviewSection` 内提取 `val currentStreak = summary.currentStreak` 供 `when` 分支 smart-cast（提交见下）。

**主代理独立复跑（不采信自述）**：
| 门禁 | 结果 |
|---|---|
| ① `:shared:desktopTest` | ✅ **100 / 0 / 0** |
| ② `:shared:testDebugUnitTest` | ✅ **100 / 0 / 0** |
| ③ `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ④ `:app:testDebugUnitTest` | ✅ **257 / 0 / 0**（= 356 − 99） |
| ⑤ 无测试丢失 | ✅ app(257) + shared android(100) = **357 = 356 + 1（W1 新增 HelloScaffold）** |
| ⑥ jvmSharedMain 零 android import | ✅ 0 命中 |

**搬迁结果**：`app/src/main/java/com/gimw/arco/domain` 已清空；`shared/src/jvmSharedMain/.../domain` = **15 文件**；10 个测试文件入 jvmSharedTest；`GameRecordsAcceptanceTest`（15 @Test）按计划留 `:app`（跨包依赖 `data/gateway`，待 W3）。

**环境修正（子代理发现，已记入）**：shell 默认 java 为 1.8（JAVA_HOME 空）⇒ 跑 Gradle 必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`。

**W2 状态：done**
