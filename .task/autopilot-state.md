# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

> 🔴 **用户 2026-10-16 20:41 明确裁决：按 A 继续推进到 W9**（口径：主要重写平台适配部分代码）。
> 且要求：**W7 新开发部分开工前先出设计草案给用户过目**。汇报一律用「搬迁/重构/新开发」三分账。

- 当前：**W8-WALKTHROUGH 进行中**（后台 task `5lfnNp`；桌面全量功能走查 + AC-9 不移植清单核查 + 云端代码级举证）
- 派单顺序：W1 ✅ → W2 ✅ → W3（a/b/c/d1/d2）✅ → W4 ✅ → W5（a/b/c/d/e）✅ → **W6 ✅** → **W7（a/b/c/d）✅** → **W8 🔄** → W9 → **WD-REVIEW** → **WT-SMOKE** → **最终报告**
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W8-WALKTHROUGH`（丢失则重登记）
- 🎯 **W7（Task 7 桌面壳与平台 actual）收官**：`:desktop` 已有 应用壳 + SyncTicker(30min) + 退出清理 + **DPAPI 凭据** + device_id 文件 + PlatformEnv(`%APPDATA%\Arco`) + 桌面 SyncOrchestrator/PeerRepository 装配 + 桌面图片加载 + 桌面备份文件对话框 + **桌面 state 驱动导航（rail/bar 断点 + 首访保活）**；`NotImplementedError` **0**；**Android 侧零改动**（导航原件 `cmp` 逐字节相同）；桌面 rail 主界面已目视成立。
- 🔴 **导航阻塞已按方案 C 收口**（`ArcoNavHostRoot` expect + androidMain 8 行转发 + desktopMain state 壳）；**spec Task 5 的 `org.jetbrains.androidx.navigation:navigation-compose` 假设是错的**（不存在）。
- 🔴 **新留档：CMP 1.8.2 fork 三处差异**：① `NavigationRail` 在 fork 里是 wrap 宽的 Column（需显式钉宽度）② `HorizontalDivider` 内部带 `fillMaxWidth()`（放进 Row 会把 `weight(1f)` 内容压成 0 宽）③ `ImageComposeScene.render()` 时间恒 0 ⇒ 动画冻结，**会被误判成「点击不换页」的 bug**。
- 🔴 **用户报的「二维码太大需滚动」已闭环**（`isDesktop` 门控 `widthIn(max=320.dp)`，Android 不加约束；目视证据 `.task/progress/W7c-screens/login-large-1200x900.png`）。
- 🔴 **人工复测清单（累计）**：① DPAPI 跨用户解密失败 ② `openUrl` 真跳浏览器 ③ 真点导出/导入对话框（含取消无反应）④ TR-7.3 双端互导 ⑤ 真扫码登录+重启自动登录 ⑥ QR/头像目视 ⑦ 真点「打开所在文件夹」⑧ TR-7.4 交互自然度 ⑨ **真登录后切 Tab 保状态 + rail↔bar 断点 + 二级页返回 + 换账号停原 tab**
- 🔴 **W6 验证实测**：`:app:lintDebug` **0 error** · `:app:assembleRelease` **4.31 MB**（spec 要求 4–6 MB）· 竖屏锁保留 · 云盐 0 · `:app` 收敛为 **17 文件**（壳 2 + 不移植清单 15）
- 🔴 **W6 spec 描述已更正**：原写「`:app` 保留 android actual 实现」与三模块架构矛盾（actual 属 `:shared/androidMain`，实测 20 文件）
- 🔴 **「干完不收工」已出现 2 次**（W4、W5b）⇒ 判据 = 探针已写「判定」+ 工作区干净 + 无新 commit ⇒ 主代理 `Stop-Process`。
- 🔴 **子代理自述与实测不符已拦下 3 处**：① W3d 输出退化零改动 ② W3b 声称「已定义 `BackupFileIo` 契约」实测不存在 ③ W3b 的 `SystemClock` 派单要求被实测证伪。⇒ 纪律：**一律不采信自述，逐项复算**。
- 🔴 **我的派单假设被实测推翻 2 处**（子代理纠正得对）：① `SystemClock` 不能改（会变墙钟回拨锚点）② `room.withTransaction` 在 jvm 变体**不存在**（须开 expect 接缝）。⇒ 派单里的技术断言也要被验收。
- 🔴 **W5 最大风险已解除（W5a 实证）**：CMP 1.8.2 × androidx bom 2025.09.00 **直接共存**，`:app` 零改动、零 `resolutionStrategy`；material3 两边同钉 **1.3.2**，runtime/foundation/ui 抬到 **1.9.1**。

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化
2. **`11d45a2` W1-SCAFFOLD ✅**（`:shared` KMP + `:desktop` CMP 1.8.2 + `:app` 接线；①–⑦ 全过，含 `:desktop:run` 真启动窗口）
3. **`aa39c4f` W2-DOMAIN ✅**（15 主文件 + 10 测试入 shared）
4. **`f8a3ddd` W3a-DATA-LOCAL ✅**（`data/local/**` 22 文件；Room 2.7.1+kapt → **2.8.5+KSP**；DDL 1–6.json 逐字节相同）
5. **`ed92b1b` W3b-DATA-PLATFORM ✅**（auth/settings/window/update 入 shared；契约 `platform/{PlatformEnv,ArcoRuntime,ArcoLog}` + `CredentialStore`/`DeviceIdStore`/`BackupFileIo`）
6. **W3c-DATA-NET ✅**（cloud/gateway纯/season/sync纯/peers/keepalive 22 文件 + 139 @Test；守恒 357）
7. **W3d（第一版）❌ 采样事故**：输出退化、零改动 ⇒ 主代理拆小重派
8. **W3d1-GATEWAY ✅**（`OwnRecordsClient`+`LevelFullInfoClient`；`Log`→`ArcoLog`、`Base64`→`java.util.Base64`）
9. **W3d2-SYNC ✅**（`SyncOrchestrator` 走 ArcoDatabase 式 Context 穿线；keepalive→androidMain；ArcoLog 补 3 参重载）
   - 🔴 **W3（Task 3 数据层）实质收官**：`data/**` 约 60 文件入 shared；357 用例全绿守恒；`jvmSharedMain` 零 `import android.`；**R8 通过**
10. **W4-RES ✅**（`ui/theme`+`ui/components` 之外的资源层：209 文案 + 17 drawable 入 `shared/src/commonMain/composeResources/`；`:app` 16 个 UI 文件 **259 处 `R.*` → `Res.*`**，**不动任何 UI 文件**）
    - 主代理终验：209 键与迁移前**逐字相同**；204 个被引用键**零缺失**；`R.*` 残留 **0**、`Res.*` 用法 **274** 处
    - 🔴 20→17 的 drawable 偏差**有据**：3 个 `ic_launcher_*.xml` 被 `mipmap-anydpi-v26/*.xml` 与 `values-v31/themes.xml`(splash) 引用 ⇒ 必须留 `:app`
    - 🔴 子代理**干完不收工**（工作全提交后进程仍空转 30 分钟）⇒ 主代理停掉（新失败模式，已记纪律）

## 🔴 org.json 裁决的**推翻与更正**（重要）
- 先前裁决「不引 org.json 依赖、改 kotlinx.serialization 重写」——**已被实证推翻**。
- 实测：`org.json:json:20240303` 加入 `jvmSharedMain` 后，`:app:assembleDebug` + `checkDebugDuplicateClasses` + **`minifyReleaseWithR8` 全部 BUILD SUCCESSFUL、零重类**。
- ⇒ **保留 org.json**（JSON 行为零变化）。**实证优先于理论担忧**。

## 当前基线（供后续派单引用）
- `:app:testDebugUnitTest` = **88 / 0 / 0**
- `:shared:desktopTest` = **270 / 0 / 0**；`:shared:testDebugUnitTest` = **269 / 0 / 0**
- android 口径合计 **357**（守恒）
- 版本：Kotlin 2.1.20 / AGP 8.9.1 / Gradle 8.14.5 / CMP 1.8.2 / Room 2.8.5 / KSP 2.1.20-1.0.32 / sqlite-bundled 2.7.1 / kotlinx-serialization 1.8.1 / org.json 20240303 / work-runtime-ktx 2.10.2 / desugar_jdk_libs 2.1.5

## 🔴 遗留项登记（后续单必须收口）
| 项 | 收口单 |
|---|---|
| `data/transfer/{BackupCodec,BackupModels,BackupRepository}` 仍留 :app | **W5** |
| desktop `createSyncOrchestrator` 实装（现为 `NotImplementedError("W7")`） | **W7** |
| desktop `CredentialStore`/`DeviceIdStore`/`PlatformEnv` 仅「可编译」 | **W7** |
| desktop `arcoDatabaseInstance` 单例与 `~/.arco` 路径为临时 | **W7** |
| `Any?` 型平台上下文 | **W7** |
| UI 层整体迁入 shared（含 `Res.*` 已就绪） | **W5** |

## 已知环境事实 / 纪律
- 🔴 跑 Gradle 必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`（shell 默认 java 1.8）
- qoder `-p` 日志**完成时**才落盘（0 字节 ≠ 卡住）；判活：监视器 + tasklist + `.task/events/activity.jsonl`
- 🔴 子代理探针停 `doing` 但进程已退出 ⇒ **视为未完成**，主代理必须自己复跑
- 🔴 子代理会并发 commit ⇒ 主代理避免在其运行期间同时 `git commit`
- 🔴 所有 W* 单都改 `shared/build.gradle.kts` ⇒ **严格串行**
- 🔴 qoder 参数是 `--permission-mode`（连字符）
- 🔴 平台泄漏门禁口径一律用 `import android\.`
- 🔴 **子代理会输出退化**（W3d 实例）⇒ 派单要**小**、要**短**；退化后拆更小重派
- 🔴 **Context 穿线范式**（照抄 `ArcoDatabase`）：jvmSharedMain 伴生成员 `fun get(c: Any? = null) = expectFn(c)` + `expect fun` + androidMain actual（`require(c is Context)`）+ desktopMain actual

## 下次唤醒若发现 W4 已结束
→ 读 `.agent_work/W4-RES.log` 与探针 → **独立验收**（两目标编译 + `:app:assembleDebug` + app 88 / shared 270·269 + `R.string/R.drawable` 残留=0 + 209 键逐字一致 + 204 唯一键零丢失）→ 派 **W5**（UI 迁入；需先写派单）→ 更新本文件。
