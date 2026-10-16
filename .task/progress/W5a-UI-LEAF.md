# W5a-UI-LEAF — theme(3) + components(8) 迁入 shared jvmSharedMain（Compose 版本对齐探针）

状态：done（2026-10-16，commit `6a965bb` + 本探针提交）

## 结论
**「CMP 1.8.2 的 shared UI 叶子 + androidx bom 2025.09.00 的 :app 消费」成立，零 resolutionStrategy、零 :app 改动**。
CMP 的 compose.* 访问器解析出的就是 androidx.compose.* 坐标（Android 侧 thin wrapper），与 :app 同 artifact 组 ⇒ Gradle 取高版本自然收敛，不存在两套冲突实现。

## 验收门槛实测（JAVA_HOME=ms-21.0.12.1）
| 门槛 | 结果 |
|---|---|
| ① `:shared:compileKotlinDesktop`+`:shared:compileDebugKotlinAndroid` | BUILD SUCCESSFUL |
| ② `:app:assembleDebug`（核心） | **BUILD SUCCESSFUL**——androidx-Compose 的 :app 直接消费 shared 里 CMP 组件成立 |
| ③ 三套测试 | 0 failures/0 errors；**app 81 + shared(android) 276 = 357 守恒**（ChartGeometryTest 7 例随迁）；desktopTest 277（270+7，同步守恒） |
| ④ `grep -rn "import android\." shared/src/jvmSharedMain` | **0** |
| ⑤ app 下 ui/{theme,components} | 已清空（目录已删） |
| ⑥ Compose 版本解析实况 | 见下 |

## 🔴 ⑥ Compose 版本解析实况（:app debugRuntimeClasspath 最终解析）
- `androidx.compose.runtime:runtime(-android)`：**1.9.1**（bom 约束；CMP 1.8.2 带的 1.8.2 被抬升）
- `androidx.compose.foundation:foundation(-android)`：**1.9.1**（`1.8.2 -> 1.9.1`）
- `androidx.compose.ui:ui-android`：**1.9.1**
- `androidx.compose.material3:material3(-android)`：**1.3.2**（bom 2025.09.00 与 CMP 1.8.2 同值，无抬升）
- ⇒ **shared 按 1.8.2 编译、runtime 跑 1.9.1**（androidx 前向兼容，探针成立）；W5 后续单若用 1.9+ 新 API 则 shared 编译不过（要 API 就得对齐版本，届时再议）。material3 两边同钉 1.3.2 是最大利好——UI 组件层 API 完全一致。

## 坑 / 决策记录
1. **internal 跨模块不可见**：`ChartGeometryTest` 打 ArcoCharts internal ⇒ 必须随文件迁 `jvmSharedTest`（包名不变、双端各跑一次、不崩）。W5 后续迁 screens 时同类问题预查 `grep internal`。
2. **Coil2 留平台壳**：`RemoteAvatarImage` expect/actual；androidMain 需自带 `coil-compose:2.7.0`（AGP 库不继承 :app 依赖），与 :app 逐字同版本、不新增版本轴。desktop actual 先画默认占位图（可编译、运行时不 crash，真加载 W7）。
3. compose.foundation/material3/materialIconsExtended 用 **implementation** 即可：:app 已自声明同组 androidx 依赖，无需 shared api 透传（与 W4 资源库必须 api 的情形不同——那是 :app 要 import CMP 专属包）。

## 开工摸底（实测）
- 11 文件清单确认存在；`grep import android.` ⇒ 仅 `ArcoAvatar.kt` 有平台耦合（`LocalContext` + Coil2 `ImageRequest`），其余 10 个只有 `androidx.compose.*` / `java.util.Locale` / `Math`（JVM 族 OK）。
- `:app` Coil = `io.coil-kt:coil-compose:2.7.0`（Android-only）。
- internal 符号跨模块引用只有 1 处：`app/src/test/.../ChartGeometryTest.kt` 打 ArcoCharts 的 internal（sampleLabelIndices/ChartFrame/yOf/xBucketCenter/labelReserveDp/plotTopReserveDp）⇒ 文件迁入 shared 后 app 测试不可见 ⇒ 测试随之 `git mv` 到 `shared/src/jvmSharedTest`（包名不变，357 守恒不受影响）。
- `Color.kt` 注释提到的 ThemeContrastTest/SemanticContrastTest 实际不存在（已删），无额外牵连。
- `RankBadge.kt` 依赖的 `com.gimw.arco.domain.rank.RankTables`、`ArcoCharts` 依赖的 `domain.util.niceTicks` 已在 shared（W2/W3），同模块内引用更干净。

## 小步进度
- [x] A. git mv 11(+1 测试) 文件 + 加依赖 + ArcoAvatar expect/actual 契约
      - ArcoAvatar：`@Composable internal expect fun RemoteAvatarImage(url, cacheKey, modifier)`；
        androidMain actual = 原 Coil2 逻辑逐字保留（新增 `shared/androidMain` 依赖 `io.coil-kt:coil-compose:2.7.0`，
        与 :app 逐字同版本、不新增版本轴）；desktopMain actual = 默认占位图（真加载留 W7，可编译、不 crash）。
      - ChartGeometryTest 随迁 `shared/src/jvmSharedTest`（否则 app 测试看不到 ArcoCharts internal，门槛③ 编译必炸）。
- [x] B. 门槛①–⑥ 验收（见上表，全过）
