# W7d-DESKTOP-NAV ｜ 状态：**done**

> 2026-10-17 ｜ JAVA_HOME=`C:/Users/oscur/.jdks/ms-21.0.12.1` ｜ 全程 `--offline`
> 上游：W7c-DESKTOP-SHELL.md（壳已成型；导航阻塞已举证；主代理裁决**方案 C**）

## 结论
桌面登录后主界面**通了**：路由层按平台拆开——`jvmSharedMain` 只留 `expect ArcoNavHostRoot()`，
Android actual = **逐字未改**的 NavGraph 原件（`git mv` 到 androidMain，rename 100%），
桌面 actual = `desktopMain` 的 state 驱动导航壳（Scaffold + ≥840dp NavigationRail / <840dp NavigationBar，
页面全部复用共享 Screen）。零新依赖、零版本改动、Android 侧行为不变、可整体回退。
切 Tab 保状态用「首访后不销毁 + 不可见页 alpha=0」实现（不是 rememberSaveable，桌面没有 Bundle 保存通道）。
门槛①–⑦ **全绿**；离屏截图 11 张（含 2 张真点击换页）。

## Commits
- `4f2a38d` 导航根拆 expect/actual + ArcoNavHost 原件逐字迁 androidMain
- `fe76a8d` 桌面 state 驱动导航壳（rail/bar 断点 + 首访保活）
- `a699cd1` 离屏 harness 覆盖登录后主界面（rail/bar + 四 tab + 真点击）
- （本 commit）探针

## 🔴 与派单字面要求的冲突与处置（精神优先）
派单 [1] 要求 androidMain 的 `ArcoNavHost.kt` **一字不改**，[2] 又要求 expect 与它**同签名**。
Kotlin 硬约束：jvmSharedMain 有 `expect fun ArcoNavHost()` 时，androidMain 必须写 `actual`，
否则「actual 缺失 + 重复声明」⇒ 两条不可能同时成立。
处置：**expect 另起名 `ArcoNavHostRoot()`**（AppGate 唯一调用点改这一行），androidMain 新增 3 行 actual
转发到原件 ⇒ 原件保持 rename 100%（门槛④成立），Android 导航逻辑一行未动。
签名对齐：原件本就是**零参** `@Composable fun ArcoNavHost()`（无 onAbout 参数，about 由内部路由给），
故 expect 同为零参，不存在默认值/参数名漂移。

## 门槛①–⑦（实测）
| # | 判据 | 实测 |
|---|---|---|
| ① | `:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin` | ✅ BUILD SUCCESSFUL（仅 HomeScreen 既有 deprecation 警告） |
| ② | `:app:assembleDebug` | ✅ BUILD SUCCESSFUL |
| ③ | 三套测试 0 失败/0 错误 + 守恒 | ✅ app **51/0/0/0** + shared(android) **306/0/0/0** ⇒ **守恒 357**；shared(desktop) **329/0/0/0**；skipped 全 0。回退壳代码后 `:shared:desktopJar`/`:shared:desktopTest` 仍 **UP-TO-DATE** ⇒ Gradle 输入哈希证明被测代码与跑测时逐字节同一 |
| ④ | androidMain `ArcoNavHost.kt` 逐字节相同 | ✅ `git diff -M --summary HEAD~3 HEAD` ⇒ **rename …(100%)**；`git show HEAD~3:<旧路径> \| diff --strip-trailing-cr - <新路径>` ⇒ **IDENTICAL**（本机 `core.autocrlf=true`，工作树是 CRLF、仓库 blob 是 LF，故 cmp 必须做行尾归一；文件本身 `git mv` 后未被任何工具重写过） |
| ⑤ | 离屏截图覆盖登录后主界面 | ✅ 11 张（清单见下），rail/bar 断点两侧 + 四 tab 全可达 + 2 张真点击换页 |
| ⑥ | `grep "import android\." jvmSharedMain+commonMain` | ✅ **0** |
| ⑦ | 桌面 nav 文件零业务复制 | ✅ 该文件非注释行里 `androidx.navigation` / `ViewModel` / `com.gimw.arco.data` / `com.gimw.arco.domain` 命中数 **0**；import 只有 compose + 六个共享 Screen + Res + ArcoSpacing + LocalAccounts |

## 截图清单（`.task/progress/W7d-screens/`，工作树内、未入库以免 binary 膨胀）
- `main-rail-1200x900.png` — **≥840dp：左侧 NavigationRail**（80dp、头部图标、四栏、选中胶囊）+ 内容 = HomeScreen 原件
- `main-bar-420x900.png` — **<840dp：底部 NavigationBar** 四栏 + 内容 = HomeScreen
- `tab-home-420x900.png` / `tab-records-420x900.png` / `tab-rank-420x900.png` / `tab-my-420x900.png` — 四 Tab 各一张，标题与选中项逐一对应（游玩/逐局记录/段位/我的）
- `main-bar-click-my-420x900.png` — 起始 home，**真点击**底部「我的」⇒ 标题/内容/选中胶囊一起到「我的」
- `main-rail-click-my-1200x900.png` — 同上，宽窗点 rail 的「我的」
- `login-min-360x640.png` / `login-default-420x900.png` / `login-large-1200x900.png` — W7c 登录墙三尺寸（回归未破）
> 复跑：`JAVA_HOME=… ./gradlew --offline :desktop:run --args="--screenshot .task/progress/W7d-screens"`（harness 渲完自动退出；
> 产物落在 `desktop/.task/...`，需 `cp` 到本目录，已随手删掉 `desktop/.task`）。

## 🔴 本单新发现的两个 CMP 1.8.2 fork 差异（会咬人，留档）
1. **NavigationRail 在 fork 里是 wrap 宽的 Column**：Android 原件头部那个 `Modifier.fillMaxWidth()` 的 Box
   会把整条 rail 撑到全宽 ⇒ 内容区被挤没（离屏实测：宽窗只剩中间一条 rail）。桌面显式钉 `width(80.dp)`（material3 规范值）。
2. **HorizontalDivider 内部带 `fillMaxWidth()`**：放进 Row 会吃光整行宽度 ⇒ 后面的 `weight(1f)` 内容区**压成 0 宽**
   （症状：rail 出来了、内容全空）。桌面换成等价的 1dp 竖线（`width(1.dp).fillMaxHeight().background(outlineVariant)`）。
3. **harness 陷阱（不是产品缺陷）**：`ImageComposeScene.render()` 默认时间恒 0 ⇒ 动画时钟冻结，
   material3 选中指示器动画永远走不完，一度被误判成「点了不换页的导航壳 bug」。修法是每帧推进 16ms 并多渲若干帧。
   ⇒ 结论：**桌面壳的选中态代码本身是对的**（曾为此做的 body 提升已回退）。

## 未做/边界（明确不越权）
- 未引任何新依赖、未改任何版本（CMP 仍 1.8.2、navigation-compose 仍 2.9.8，桌面侧现在**根本不碰它**）。
- 未动不移植清单：`ui/screens/detail/**`、`MyHeatCard.kt`、`data/heat|detail`、gateway 三 client 全部原样。
- 桌面 `ROUTE_DETAIL` 仍不存在（奇域详情暂不移植）⇒ `HomeScreen(onOpenDetail = {})` 给 no-op，与 Android 的停用路由同语义。
- `seasons` 路由桌面照登记（about/seasons 二级页 + 返回箭头），与 Android 一样当前无一级入口触发。
- 主界面截图走 `ProbeProviders` 桩 provider（假账号 000000000、动作全 no-op、不读凭据/不联网），
  因为 AppGate 的「登录墙→Main」判定要读 DPAPI 真凭据，本机不可复现；**真登录后的主界面仍需人工复测**。

## 人工复测项（交 WT-SMOKE）
1. 🔴 **真登录后切 Tab 保状态**：登录 → 滚动「逐局记录」/在「我的」展开折叠项 → 切走再切回 ⇒ 位置与输入应保留
   （桌面靠「页面不销毁」，比 Android 的 saveState 更黏，理论上只会更好，但需真人确认无重复请求/无卡顿）。
2. 🔴 **真窗口拉宽 ≥840dp 看 rail、缩窄看底部 bar**：断点两侧离屏已取证，真窗目视（含拖窗口时 rail↔bar 切换是否顺）。
3. 真登录后点「我的 → 关于」二级页：返回箭头出现、返回后停在「我的」原滚动位。
4. 换账号（切到另一 uid）后应重建路由并停在最近停留的 tab（`DesktopTabMemory` 语义，与 Android V39-C 对齐）。
5. 登录墙不受影响（W7c 已真渲染取证，本单未碰）；`login-*.png` 三张回归未破。

---

## ✅ 主代理独立终验（2026-10-17 00:2x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| ①② 编译 | ✅ 全 BUILD SUCCESSFUL |
| ③ 三套测试 | ✅ app **51/0/0**、shared desktop **329/0/0**、shared android **306/0/0**；**守恒 51+306 = 357** |
| ⑥ 平台泄漏 | ✅ `jvmSharedMain`+`commonMain` `import android.` = **0** |
| **④ Android 原件逐字不变** | ✅ `git show 9712610:.../ArcoNavHost.kt` vs `git show HEAD:shared/src/androidMain/.../ArcoNavHost.kt`：**`cmp` 逐字节相同** |
| ⑦ 桌面 nav 零业务复制 | ✅ android actual 仅 8 行转发（`ArcoNavHostRoot()` → `ArcoNavHost()`），零路由决策 |
| 截图 | ✅ **11 张**在 `.task/progress/W7d-screens/` |

**🔴 桌面主界面目视确认**：`main-rail-1200x900.png` —— 左侧 **NavigationRail 四栏**（游玩/逐局记录/段位/我的，**宽度正常未被撑宽**）、标题「游玩」、个人卡（探针账号 000000000）、近 30 天分区、「还没有数据」空态 +「立即同步」按钮。⇒ **桌面主界面真可达，导航壳成立。**

**对子代理「派单字面冲突」说明的裁定**：✅ **接受**。`expect` 函数不可能让 actual 同名且原文件一字不改（actual 必须带 `actual` 关键字）⇒ 用另名 `ArcoNavHostRoot()` 作 expect、原 `ArcoNavHost()` 保持 rename 100%，再由 8 行 actual 转发。**这是唯一能同时满足「expect 契约」与「Android 原件一字不改」的做法，正确。**

**W7d 状态：done（主代理已终验）**

**🎯 W7（Task 7 桌面壳与平台 actual）收官判定**：`:desktop` 已有 应用壳 + SyncTicker + 30 分钟定时同步 + 退出清理 + DPAPI 凭据 + device_id 文件 + PlatformEnv（`%APPDATA%\Arco`）+ 桌面 SyncOrchestrator/PeerRepository 装配 + 桌面图片加载 + 桌面备份文件对话框 + **桌面 state 驱动导航（rail/bar 断点 + 首访保活）**；`NotImplementedError` **0**；Android 侧**零改动**（导航原件逐字节相同）。
**遗留（全部「待人工」，交 WT-SMOKE）**：真扫码登录 / 真登录后切 Tab 保状态 / rail↔bar 真窗目视 / TR-7.3 双端互导 / DPAPI 跨用户解密失败 / TR-7.4 交互自然度。
