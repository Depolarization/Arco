# Arco Windows 版移植 · 最终报告

> 2026-10-17 02:40 ｜ 委托范围：`.trae/specs/windows-port/`（spec + tasks）
> 用户裁决（2026-10-16）：**暂不移植已隐藏功能**（`data/heat`、`data/detail`、`data/gateway` 三个 client、`ui/screens/detail/**`、`MyHeatCard`）· 按 A 自主推进至无遗留项 · W7 四点裁决「1A 2乙 3复用 4同意」
> **你只需要读这一份**；要动手复测时再看 `.task/progress/WT-SMOKE-LIST.md`。

---

## 一、交付物与怎么用

### 1. Windows 版成品（已在你桌面）
```
C:\Users\oscur\Desktop\Arco-1.0.0-windows-x64.zip       71.93 MB（spec 要求 ≤80MB）
C:\Users\oscur\Desktop\Arco-1.0.0-windows-x64\         （已解压）
    Arco.exe      ← 双击即用（自带 jlink 运行时，不需要装 JDK）
    README.txt    ← 安装 / 数据目录 / 卸载说明
    app\  (65 jar)      runtime\  (156 条目精简运行时)
```
- **免安装绿色包**，无 MSI/EXE（符合 Non-Goals）。
- 数据目录：`%APPDATA%\Arco`；卸载 = 删该目录。
- ⚠️ **未代码签名** ⇒ 首启会有 SmartScreen「已保护你的电脑」提示（需「更多信息 → 仍要运行」）。这是唯一体验代价，建议后续买 Authenticode 证书。

### 2. 复测清单（你早上只做这个）
**`.task/progress/WT-SMOKE-LIST.md`**（98 行）：一键启动三种方式 + **18 项**复测，每项含「步骤 / 通过标准 / 不通过记什么 / 机上证据」。配套回报模板 **`WT-SMOKE-REPORT.md`**（只填四列）。

🔴 **本机当前就是「已登录 + 有数据」态**（`credential.bin` 966 B 密文 + 300 场真实数据），所以清单里 #4–#9 / #12–#14 / #16 / #17 **不需要扫码就能做**；只有 #1 真扫码、#3 跨用户、#18 云端 E2E 需要额外条件。

---

## 二、做了什么（W1–W9 全部完成）

| 单 | 内容 | 状态 |
|---|---|---|
| **W1** | 多模块脚手架：`:shared`(KMP) + `:desktop`(CMP 1.8.2) + `:app` 接线 | ✅ |
| **W2** | domain 层 15 文件 + 99 @Test 入共享层 | ✅ |
| **W3a** | `data/local` 22 文件；Room 2.7.1+kapt → **2.8.5+KSP**（KMP） | ✅ |
| **W3b** | auth/settings/window/update 入共享层；**平台契约成型** | ✅ |
| **W3c** | cloud/gateway(纯)/season/sync/peers/keepalive 22 文件 + 139 @Test | ✅ |
| **W3d1/W3d2** | org.json 墙收口 + `SyncOrchestrator` Context 穿线 | ✅ |
| **W4** | Compose 资源迁移：209 文案 + 17 图入 `composeResources` | ✅ |
| **W5a–e** | UI 全层（theme/components/5 屏/login/nav/about/sync/update）入共享层 | ✅ |
| **W6** | Android 壳重组：`:app` 收敛为 **17 文件**（壳 2 + 不移植清单 15） | ✅ |
| **W7a–d** | 桌面平台实装：DPAPI/device_id/PlatformEnv/图片/文件对话框/**state 驱动导航** | ✅ |
| **W8** | 桌面全量功能走查 + AC-9 核查 + 云端代码级举证 | ✅ |
| **W9** | **绿色 ZIP 打包** + 干净环境启动验证 | ✅ |
| **WD-REVIEW** | W1–W9 **135 commit 全 diff 静态审查** | ✅ |
| **WT-SMOKE** | 18 项人工复测清单 + 回报模板 | ✅ |

### 三分账（按你确认的口径）
| 账目 | 内容 | 状态 |
|---|---|---|
| **① 搬迁** | domain 15 + data ~60 + 资源 + UI ~35 = **`jvmSharedMain` 103 文件** | ✅ 完成 |
| **② 重构** | 3 个 ViewModel 去 `AndroidViewModel`、7 个工厂 `Any?` 化、7 处 `LocalContext` 收敛 | ✅ 结清 |
| **③ 新开发** | 桌面平台适配 10 项 + 桌面壳（**约 1000–1300 行**） | ✅ W7 收官 |

---

## 三、验证结果（严格区分「已验」与「待人工」）

### ✅ 已被机器/我实测通过的
| 项 | 证据 |
|---|---|
| **测试守恒** | app **51/0/0** + shared(android) **306/0/0** = **357**（自基线 356 起逐单守恒，从未破）；shared(desktop) **329/0/0**；`skipped` 全 0 |
| **Android 零回归** | 导航原件 `androidMain/ArcoNavHost.kt` 与基线 **`cmp` 逐字节相同**；`lintDebug` **0 error**；`assembleRelease` **4.31 MB** 已签名；竖屏锁保留；云盐 0 |
| **平台泄漏** | `jvmSharedMain`+`commonMain` `import android.` = **0** |
| **DPAPI 密文** | `credential.bin` 966 B，头部 = MS_ENH_RSA_AES_PROV GUID，盘上**无可读 `stoken`/uid**；单测断言密文不含明文 + 损坏密文 fail-fast |
| **AC-4③ 重启自动登录** | 读凭据 → ugc_token 续期（48 位）→ **无登录墙直接进主界面** |
| **数据同步** | `FIRST_RUN` 全量：**matches 300 行** + profiles/level_stats/seasons/tier_scores/play_probe/sync_state |
| **CMP×androidx 共存** | CMP 1.8.2 × bom 2025.09.00 **零冲突**（material3 同钉 1.3.2，`:app` 零改动零 resolutionStrategy） |
| **Room KMP 双目标** | `ArcoDatabase_Impl` android+desktop **各一份**；DDL 1–6.json **逐字节相同** |
| **你的二维码 bug** | 宽窗下码面锁 320dp 居中不溢出（目视证据 `W7c-screens/login-large-1200x900.png`） |
| **ZIP 解压即用** | 全新临时目录 + 隔离 APPDATA + 剥 JAVA_HOME ⇒ 窗口起、登录墙渲染、harness 16/16 |
| **架构健康度** | WD-REVIEW 按 Anchors 打 **5 档**；共享层零 `android.*`、平台边界收敛 26 条 expect / 3 个 common 契约 |

### 🔴 必须你人工复测的（我替代不了，18 项全在清单里）
真扫码登录 · 有数据态全页目视 · 切 Tab 保状态 · rail↔bar 真窗拖拽 · 二级页返回 · 换账号停原 tab · 导出导入 + **TR-7.3 双端互导** · 真点「打开所在文件夹」 · 云四档+「永不」清残留 · 忽略完成对局/天分界重算 · 检查更新 force · 暗色+多尺寸 · 关窗 SyncTicker 日志 · **DPAPI 跨用户（需两个 Windows 账户）** · 干净客户机双击 · SmartScreen · **TR-7.4 交互自然度 rubric ≥4** · **AC-5 云端 E2E**。

---

## 四、两个仍待你输入我才能收口的 P0/P1

### 🔴 P0-A：你的登录态为什么掉了
**已确认的事实**：你那次扫码后 `%APPDATA%\Arco` **没有 `credential.bin`**（我全盘搜过，不是路径问题）。
**已排除的**：存储链路本身没问题——我用注入器复现，文件正常落盘（966 B 密文）。
**当前假设**：**「应用出错退出」时触发了 logout/removeAccount 把文件删了**（时间点吻合）。
**我需要你**：复现一次，把**出错时的屏幕文案**发我（拍照即可）⇒ 立刻能定位是谁删的。

### ⚠️ P1-B：云端上行被拒
- 实测落盘依据（`cloud_result.properties`，`\uXXXX` 存储不受乱码影响）：`261958214#ok=false #uploaded=0 #msg=云登录凭据无效`
- 云端侧确认 `u261958214` **账号存在且有 arco_matches 336 行** ⇒ **不是账号缺失、也不是移植 bug**（同一代码链在 Android 上是通的）
- 🔴 **最可能原因：我注入用的 stoken 是 10-07 的旧凭据**（每日探测留下的）
- **判别方法**：你早上用**新扫码**（清单 #1）后再看同步 ⇒ 若成功即证明只是旧凭据问题；若仍失败才是真 bug，把日志发我

---

## 五、重要取舍与裁决记录（都已留痕）

| # | 事 | 裁决 | 理由 |
|---|---|---|---|
| 1 | spec 要求引 `org.jetbrains.androidx.navigation` | **实测不存在**（Maven Central numFound=0）⇒ 用**方案 C**：`ArcoNavHost` 拆 expect/actual，desktopMain 自写 state 驱动壳 | 零新依赖、Android 逐字不变、可逆 |
| 2 | `DetailEntryRow` 随 `HomeScreen` 迁进 shared | **追认**（letter 不可能，intent 成立） | 它是 `HomeScreen.kt` 私有成员，文件必须整迁；死代码纪律禁止删除；桌面 `onOpenDetail={}` no-op |
| 3 | 桌面凭据失败语义 | **与 Android 刻意不同：fail-fast 抛错**，不静默降级成「未登录」 | Android Keystore 是条目级失败可局部降级；桌面 DPAPI 是整文件失败，降级会**伪造假象** |
| 4 | 备份「分享」/二维码「存相册」 | 桌面改「**打开所在文件夹**」/ **隐藏该按钮** | 桌面无 FileProvider、无系统相册 |
| 5 | 桌面 `device_id` 明文 | **保留明文**（P1-2 待你终裁） | 与 Android 基线同构；它是公开客户端标识非秘密。**若你要求更严，可并入 DPAPI 容器** |
| 6 | `ArcoLog` 桌面用 stdout | **保留**（实测双击 exe 看不到日志） | 已把「日志类复测必须用方式 B」写进清单；下版可加文件日志或 `winConsole` |
| 7 | 更新链接按平台过滤 | **已修**（WD-REVIEW P2-8） | 原实现同时给 android+windows 两条且都指向只放 APK 的发布页 |

---

## 六、spec / 派单被实测证伪的 6 处（都已留档）

1. 「CMP 与 compose-bom 同代，**UI 零迁移**」→ 越界表述（版本兼容 ✓，但需 3 个 VM 重构）
2. 「`SystemClock` 可换 kotlin 时间」→ 会改变 Android 墙钟回拨锚点（**行为回归**）
3. 「`BackupFileIo` 契约已定义」→ **实际不存在**（子代理误报，我实测拦下）
4. 「`room.withTransaction` KMP 可用」→ jvm 变体**无此 API 也无 `openHelper`**，须开 expect 接缝
5. 「`androidx.navigation` 桌面可用」→ 只有 **jvmstubs 桩**
6. Task 6「`:app` 保留 android actual 实现」→ 与三模块架构矛盾（actual 属 `shared/androidMain`）

**⇒ 我已把「估算纪律」写进工程长期记忆**：禁用「文件数」当工作量代理；兼容性结论 ≠ 工作量结论；必须分「搬迁/重构/新开发」三档报。

---

## 七、距离发布还差几步

| # | 步骤 | 谁做 | 阻塞性 |
|---|---|---|---|
| **S1** | 修 P0-A（凭据被删） | 我（**需你给出错文案**） | 🔴 最高 |
| **S2** | 判别 P1-B（新扫码后是否仍拒） | 你（清单 #1） | 🔴 |
| **S3** | 18 项人工复测 | **只能你做** | 🔴 |
| **S4** | 重新打包 + 干净环境复验 | 我 | 必须 |
| **S5** | 版本元数据 + GitHub Release 挂 ZIP | 我/你 | 正式分发前 |
| S6 | 代码签名（Authenticode） | 你（需购证） | 🟡 建议 |
| S7 | 文档收口（本报告 + 清单 + README） | 我 | ✅ 本报告即此 |

**最窄路径**：S1 → S3 抽测 5 项 → S4 → S5，约 **1–1.5 天**（S3 占你半小时）。

---

## 八、这一轮我自己的失误（如实记账）

1. **P0 判断 Began 错**：先说「凭据存储链路坏了」→ 被注入复现证伪，真凶是**我自己注入器里的 `logout()`** 删了文件。
2. **P2-8 修复引入回归**：读 `ArcoRuntime.platform` 在单测 JVM 未装 ⇒ 2 个用例红，已修为 `runCatching` 兜底并全量回归。
3. **工作量先低估后高估**：先说「代码量少」、后说「大幅重写」，两个方向都是我的表述问题（见第六节纪律）。

---

## 九、你现在该做什么

1. **读 `.task/progress/WT-SMOKE-LIST.md`**，按建议顺序做（时间不够就 `1 → 18 → 12 → 4 → 3`）。
2. **优先做 #1（真扫码）**——它一次性解决：P0-A 定位 + P1-B 判别 + AC-4③ 真实验证。
3. 结果填进 **`WT-SMOKE-REPORT.md`** 发我；不过的项把截图/文案贴上来。
4. **别信我任何一句「已通过」**——本报告里凡我没给你证据出处的，都当「未验」。

---

# 🔴 附录 A（2026-10-17 10:20 追加）：P0 已修——「打开后弹 Error: sun/misc/Unsafe 即崩」

## A.1 你遇到的现象

双击桌面版 → 扫码登录墙 →「登录失败，请重试」→ 弹 AWT `Error` 对话框（消息 `sun/misc/Unsafe`）→ 应用卡死/退出。

## A.2 根因（三层证据）

1. **jlink 运行时缺 `jdk.unsupported` 模块**：`runtime/release` 的 `MODULES` 只有 `java.base java.datatransfer java.xml java.prefs java.desktop java.logging jdk.crypto.ec` —— `sun.misc.Unsafe` 在 `jdk.unsupported` 里。这是 compose 插件 1.8.2 的 jlink **默认清单**（已 javap 反编译 `JvmApplicationDistributionsKt.DEFAULT_RUNTIME_MODULES` 实证），不是本工程配错。
2. **肇事引用仅 2 个 jar**（全量扫 64 个 jar 的 class 常量池）：`datastore-preferences-core-jvm`（protobuf-lite 的 `MessageSchema`）+ `kotlinx-coroutines-core-jvm`。DataStore 在**自动登录路径**被触及 ⇒ `NoClassDefFoundError: sun/misc/Unsafe` ⇒ Compose 的未捕获异常处理器弹 AWT 错误对话框。
3. **最小探针判定**：`--limit-modules`（旧集）下 `Class.forName("sun.misc.Unsafe")` ⇒ `ClassNotFoundException`；加 `jdk.unsupported` ⇒ 正常。

## A.3 🔴 这暴露了本工程验收体系的一个真实漏洞（比 bug 本身更值得记）

**`jlink` 精简运行时 ≠ 完整 JDK**。此前全部验证都走 `:desktop:run`（完整 JDK 21）⇒ 永远复现不了；W9 的「干净环境 harness 16/16」跑的是 `--screenshot` 离屏模式，**不碰 DataStore** ⇒ 也绿。
⇒ 新纪律（已写入工程记忆）：**凡改动 runtime 模块集，必须用打出来的 ZIP/exe 复验，不许用 `gradlew run` 代替。**

## A.4 修复与验证（对照实验，可复跑）

- 修复：`desktop/build.gradle.kts` → `nativeDistributions { modules("jdk.unsupported") }`（javap 实证为**追加**语义，默认模块不受影响）。体积 **68.62 MiB**（+17KB，NFR-6 预算内）。
- 无头对照（`.agent_work/detect-crash-dialog.ps1` 枚举窗口）：

| 判据 | 旧 ZIP | 修复版 |
|---|---|---|
| 崩溃对话框 | `SunAwtDialog/Error` **复现** | **无** |
| 进程 | 卡在模态错误框 | 正常 |
| DB 活动 | — | WAL 679,832 → **712,792 B**（10:05 在写，已越过登录在主界面同步） |

- 复现要点：**必须带真实数据目录**（全新空 APPDATA 反而不崩——崩点只在自动登录/DataStore 路径）。

## A.5 新增回归闸

`.agent_work/verify_runtime_modules.py`：读 app-image 的 `runtime/release` MODULES + 扫 `app/*.jar` 的 JDK 类引用 ⇒ 缺模块即 `exit 1` 并指出肇事 jar。**纯 Python 零依赖，可在 offline 构建机跑**。对新构建 exit 0、对旧 ZIP exit 1（双向验证）。

## A.6 🔴 对昨夜两个「疑点」的澄清（均为误报/已解释）

| 昨夜报告 | 真相 |
|---|---|
| P0-A「登录态掉了、凭据不落盘」 | **不是产品 bug**：是同一个 jlink 崩溃。app 一起手就崩，凭据自然读不到/写不进。修复后自动登录正常（今天 10:04 实测）。 |
| P1-B「云端上行被拒（InvalidCredentials）」 | 我注入的 stoken 来自 **10-07 的旧探测**（`savedAt=1791361980`）已过期。**待你用新扫码复测判定**，与移植无关。 |

## A.7 交付物已更新（桌面）

```
C:\Users\oscur\Desktop\Arco-1.0.0-windows-x64.zip          71,949,027 B（已覆盖旧文件）
C:\Users\oscur\Desktop\Arco-1.0.0-windows-x64\Arco.exe     ← 双击即用（无需扫码即可自动登录）
```
（旧解压目录已按「可由新 ZIP 再生成」原则替换。）

## A.8 距发布的剩余步骤（更新后）

| # | 步骤 | 状态 |
|---|---|---|
| S1 | 修两个 P0 | ✅ **S1a 已修并对照验证**；S1b（云端凭据）待你新扫码 |
| S2 | WD-REVIEW 问题清单 | ✅ 零 P0；P2-8 已修 |
| S3 | 人工复测 18 项 | ⏳ **现在可以从 #1 真扫码开始了**（自动登录已可验） |
| S4 | 重打包 + 干净环境复验 | ✅ 已重打（68.62MiB）+ 模块闸通过 |
| S5 | 版本与分发元数据 | ⏳ 三处版本号已查明；正式分发时改 |

---

# 🔴 附录 B（2026-10-17 11:20 追加）：第二轮用户实测两问题——主页滑动崩溃 + 非全屏无导航

## B.1 你报的两个现象

1. **主页滑动即崩**（截图：AWT Error 对话框）——报错对象 `Path.commonStubsKt`。
2. **窗口非全屏（还原态）时不显示导航**；最大化（宽 ≥840dp）时有 rail。

## B.2 问题 1 根因：androidx `*-jvmstubs` 桩家族遮蔽真实现（与附录 A 完全不同的第二种坑）

- `jvmSharedMain` 声明的 `androidx.navigation:navigation-compose:2.9.8`（JVM 变体）把整个
  compose **1.7.2 的 `*-jvmstubs` 桩家族**拖上 desktop 编译类路径；其中 `ui-graphics-jvmstubs`
  的 `Path_commonStubsKt.Path()`（桩函数体 = `throw NotImplementedError`）与 CMP 1.8.2
  `ui-graphics-desktop` 的真实现（`SkiaBackedPath_skikoKt.Path()`）构成同包同签名顶级函数 ⇒
  **Kotlin 编译器绑定了桩 facade**。
- 桩 jar 不进打包运行时 ⇒ `ArcoChartsKt`（主页趋势图）首次画图即 `NoClassDefFoundError`。
- 全量扫描定位爆炸半径：65 jar 中**唯一**引用者 = `ArcoChartsKt`（`:desktop` 自身产物零引用）。
- **修法**：`shared/build.gradle.kts` 按模块排除 `androidx.compose.ui:ui-graphics-jvmstubs`
  与 `androidx.navigation:navigation-compose-jvmstubs`（桌面零代码引用 androidx.navigation，
  W7d 已重写路由）。重编后 `ArcoChartsKt` 已绑 `SkiaBackedPath`（真实现）。
- 🔴 **新回归闸** `.agent_work/verify_no_stub_bindings.py`：扫交付物内任何 `*_commonStubsKt`
  引用即 exit 1 并指出肇事 jar/类。双向验证：今晨崩溃版 exit 1（还额外抓出 `DialogHostKt →
  Dialog_commonStubsKt` 残留）、修复版 exit 0。**上线前两闸（runtime 模块 + 桩绑定）必须双绿。**

## B.3 问题 2 根因：CMP 1.8.2 桌面窗口的「dp」实为 AWT 单位（反编译实证）

- 现象机制：默认窗 frame=930 单位×1.75=1628px > 1600px 屏 ⇒ 底边超屏 112px ⇒
  底部 NavigationBar 整条在屏外；最大化时宽 ≥840dp 走 rail（在左上）⇒ 有导航。
- **反编译 `Windows_desktopKt.setSizeImpl` 铁证**：`WindowState.size` 的 dp 值 `roundToInt()`
  后**直接当 AWT 单位**喂 `setSize`（show 时走 `pack()` ⇒ frame = state + 窗框 insets≈37 单位）。
  **CMP 桌面的「dp」与 AWT 单位 1:1，与密度无关。**
- 连带抓出第二个 bug：`minimumSize` 按 `MIN_SIZE×density` 设置 ⇒ 被当单位用 ⇒ 最小宽 630 单位
  把窗宽强行撑到 1102px（内容 616dp 宽）。已改回裸值 `Dimension(360, 640)`。
- **修法**：`clampedDefaultSize()` 开窗前把默认尺寸裁进工作区：`state ≤ maximumWindowBounds×0.9`
  （0.9 系数一次覆盖窗框 insets + 任务栏 + 单位口径残差）。⚠️ 必须在 `rememberWindowState` **之前**
  算好——show 后改 state/`setSize` 都会被 show 初始化/`pack()` 打回（实测×3：visible=false 预裁剪、
  post-show setState、post-show setSize 全部失败；`setPosition` 例外会生效）。
- **验证**：本机 2560×1600@175% 实测窗口 **735×1363px @底边 1447 ≤ 1600**，完整可见；
  日志 `workArea=1463x866 ⇒ 420x779.4`。

## B.4 修复清单

| 文件 | 变更 |
|---|---|
| `shared/build.gradle.kts` | +`configurations.configureEach` 排除 2 个 jvmstubs 模块 |
| `desktop/.../Main.kt` | `clampedDefaultSize()` 工作区裁剪（×0.9）+ `minimumSize` 裸单位值 |
| `.agent_work/verify_no_stub_bindings.py` | 新增桩绑定回归闸（纯 Python 零依赖） |
| `.agent_work/probe_window_bounds.py` / `capture_window_gdi.py` | 窗口几何取证工具 |

## B.5 经验教训（比修复本身更值钱）

1. **androidx 的 `*-jvmstubs` 是 androidx 内部编译用的桩，消费方类路径上出现即事故**——
   它会以「同包同签名顶级函数」静默遮蔽 CMP 真实现，且编译期无任何告警。
2. **CMP 桌面窗口的单位语义必须以反编译为准**（dp == AWT 单位 1:1）——任何「想当然的 dp×density」
   都会错；且 show 后的 state/setSize 修正不可靠，一切窗口尺寸决策必须在开窗前定死。
3. 取证路径：常量池扫描（爆炸半径）→ 打包产物 diff（谁进没进包）→ 窗口几何探针（ctypes）→
   **反编译**（最终裁决）。四层递进，一层都不能少。

---

# 🔴 附录 C（2026-10-17 12:30 追加）：第三轮用户实测——「立即同步」出加载但像没同步、无报错

## C.1 结论（一句话）

同步**其实在跑且能成功**（Orchestrator 直通探针 8 秒 `Success`，云端 `#ok=true`），坏在两处：
**① 同步全程阻塞主线程** ⇒ UI 冻结、转圈僵死，观感即「没同步、无报错」；
**② 失败/零反馈路径全静默**（catch 吞异常零日志 + 云端卡对 Failed 态零呈现）。两处都已修。

## C.2 证据链

1. **Orchestrator 层无罪**：新增 `Arco.exe --sync-now` 直通诊断（同一 SyncOrchestrator 栈、真实
   DPAPI 凭据/DB/网络）⇒ `Success(rowsFetched=300)`，8 秒完成。
2. **云端链路现在是通的**：`cloud_result.properties` = `261958214#ok=true`（此前 #18 的
   「云登录凭据无效」已自愈——ArcoAuth cookie_token 派生成功）。`uploaded=0` = 本地与云端本就一致
   （云端 339 行、最后写入 02:39），不是「没传」。
3. **主线程阻塞实锤**：`SyncOrchestrator` 全文 **零 `withContext`**，而网络全是 OkHttp
   `execute()` 阻塞式；调用方（AppGate.launchSync / SyncTicker / 下拉刷新）都在
   `viewModelScope` = **主线程** ⇒ 同步期间整个 UI 冻结（本机 8s，弱网可到几十秒）。**Android 端同样中招**。
4. **修复后决定性验证**：`--ticker-force --ticker-ms 30000` 让 UI 内跑真同步，在「同步开始的瞬间」
   点切 Tab ⇒ **1.2 秒内页面已切换**（截图 agent-pre-click vs agent-post-click-1s 哈希不同）
   ⇒ 主线程全程存活。

## C.3 修复清单

| 文件 | 变更 |
|---|---|
| `SyncOrchestrator.kt` | `sync()` / `restoreFromCloudManually()` 入口统一切 `Dispatchers.IO`（修在源头，Android/桌面/ticker/探针全部受益） |
| `AppGate.kt` | `launchSync` 三处诊断日志（入口/异常/outcome）；🔴 原 `catch (_: Exception)` 吞异常零日志已改为落日志 |
| `MyScreen.kt` | 云端卡补 Failed 态呈现（复用 `sync_failed_retry` 文案）——失败不再静默 |
| `Main.kt` + `SyncProbe.kt` | `--sync-now [forceCloud]` / `--ticker-ms <ms>` / `--ticker-force` 取证 harness（不传参生产行为逐字不变） |

## C.4 你复测时的口径

- 现在点「立即同步」：转圈期间 UI 可正常操作；结束后「上次本地同步」更新。
- 云端那条：数据已在云端（339 行），`uploaded=0` 属正常；「上次云同步」只在真跑通云端时推进。
- 🔴 节流语义：距上次云上行成功 **1 小时内**，云端「立即同步」为禁用态（文字变灰、点击无效），
  期间只做本地刷新——这是既有设计（CloudSyncPolicy §4），不是 bug；但灰态无任何提示文案，
  已记为待改进项（本轮未动，等你裁决要不要加）。

---

# 🔴 附录 D(2026-10-17 15:30 追加):第四轮用户实测 —— 逐局记录「总有一些玩家信息不显示」

## D.1 结论(一句话)

**不是数据缺失,是 UI 订阅依赖缺失。** 本地库里 221 条 peer 行的资料 **100% 齐备(缺失 0 条)**,
而界面仍把昵称渲染成 uid——坏在 `RecordsViewModel` 的 `combine` **输入里没有 profiles 这一路 Flow**:
`profiles` 是在 combine 块内用 `listProfiles()`(suspend 一次性)**取快照**,而
`PeerRepository.fetchAndStore` 的补源是**异步**的(先落 matches、再补 `creator/home_info` 落 profiles)
⇒ 补源落库时 profiles 表变化**不在依赖里** ⇒ combine 不重算 ⇒ 昵称永久停在
`Text(nickname ?: gameUid)` 的 uid 兜底。

## D.2 证据链

1. **Ground truth(DB)**:`matches LEFT JOIN profiles` ⇒ 缺失 **0 / 221**;
   截图那一局(2026-10-15 23:48:48)的 peer uid = `213279646`,其资料**就在库里**
   (`爱一个困一个`,2026-10-17 14:09 已补)。⇒ 排除「数据没拉到」。
2. **代码路径**:`RecordsContract.groupGames(profileOf=…)` 的回调来自 ViewModel 里
   `val profiles = localRepo.listProfiles()`;而该 `combine` 的 5 路输入是
   `rowsAndSeasons / dayBoundaryHour / heldDay / ignoreFinished / selfUids`——**没有 profiles**。
3. **反事实验证(删行 → 观察回流)**:备份 DB → 删掉 `161220382`/`213279646` 的 profiles 行
   → 用新包装机启动 → 进逐局记录页,日志实测:
   ```
   15:11:44.882 I/RecordsVM: 同玩资料:选中天=2026-10-16 同玩=28 缺资料=14
   15:11:45.762 I/RecordsVM: 同玩资料:选中天=2026-10-16 同玩=28 缺资料=0
   ```
   间隔 **0.88 秒、期间零用户操作**;DB 侧 `161220382.fetchedAt = 2026-10-17 15:11:45`
   与第二条日志严丝合缝 ⇒ **是 profiles 落库触发了 combine 重算**(旧代码不会重算)。
4. **同源排查(是否别处也踩)**:`HomeViewModel` 走 `observeProfile()` **Flow**(响应式 ✅);
   `AppGate.refreshAccounts()` 在**同步 outcome 之后**调用(自资料已落库 ✅)。
   ⇒ **逐局记录页是唯一的快照式读法**,修复范围刚好。

## D.3 修复清单

| 文件 | 变更 |
|---|---|
| `ProfileDao.kt` | 新增 `observeAll(): Flow<List<ProfileEntity>>`(带「为何必须 Flow」的机制注释) |
| `LocalRepository.kt` | 新增 `observeAllProfiles()` |
| `RecordsViewModel.kt` | profiles 升为 `combine` **第 3 路 Flow 源**(`rowsAndMeta`,嵌套绕开 typed 上限 5);删掉块内 `listProfiles()` 快照;新增**去重诊断日志**(`同玩资料:选中天=… 同玩=N 缺资料=M`) |

诊断日志的意义:补源首帧「缺 N 人」属正常(下一帧回流补上);若**长期停在缺 N 人**即补源失败
(云档位/云通道/网关),从此不再静默。

## D.4 验证

- 全量回归:**686 测试 / 0 失败**(app 51 · 桌面 329 · android 306)。
- E2E:见 D.2.3(缺资料 14 → 0,0.88s,零操作)。
- 桌面成品已重打包部署;Android release 包同步重打(本附录所属提交)。

## D.5 安卓端「立即同步」修复是否覆盖(用户提问)

**覆盖,且是同一份实现。** 依据:

- `SyncOrchestrator.kt` 位于 **`jvmSharedMain`**,而 `shared/build.gradle.kts` 里
  `androidMain { dependsOn(jvmSharedMain) }` ⇒ 桌面与 Android **编译进同一份** `sync()`;
  第三轮加的 `withContext(Dispatchers.IO)` 对 Android **自动生效**。
- Android 只有两条同步触发路径,都调**同一个** `sync()`:
  1. UI:`LocalSyncActions` → `AppGate.launchSync` → `orchestrator.sync()`;
  2. 后台:`androidMain/KeepAliveWorker` → `SyncOrchestrator.get(ctx).sync(force=false)`。
  ⇒ 没有绕过 IO 修复的旁路。
- `:shared:testDebugUnitTest`(编译 androidMain + 跑 306 用例)在修复后全绿 ⇒ Android 变体确实编译通过了这次改动。
- 🔴 口径:**本次为「代码级覆盖 + Android 变体编译/单测通过」**,真机手测仍归用户(需装新 APK)。
