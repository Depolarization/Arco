# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

- 当前：**W3d2-SYNC 进行中**（后台 task `VVdZNL`；`SyncOrchestrator` 走 ArcoDatabase 式 Context 穿线入 shared + keepalive 入 androidMain）
- 派单顺序：W1 ✅ → W2 ✅ → W3a ✅ → W3b ✅ → W3c ✅ → W3d1 ✅ → **W3d2 🔄** → W4 → W5 → W6∥W7 → W8 → W9 → **WD-REVIEW** → **WT-SMOKE** → **最终报告**
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W3d2-SYNC`（丢失则重登记）

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化
2. **`11d45a2` W1-SCAFFOLD ✅**（`:shared` KMP + `:desktop` CMP 1.8.2 + `:app` 接线；①–⑦ 全过，含 `:desktop:run` 真启动窗口）
3. **`aa39c4f` W2-DOMAIN ✅**（15 主文件 + 10 测试入 shared）
4. **`f8a3ddd` W3a-DATA-LOCAL ✅**（`data/local/**` 22 文件；Room 2.7.1+kapt → **2.8.5+KSP**；DDL 1–6.json 逐字节相同）
5. **`ed92b1b` W3b-DATA-PLATFORM ✅**（auth/settings/window/update 入 shared；契约 `platform/{PlatformEnv,ArcoRuntime,ArcoLog}` + `CredentialStore`/`DeviceIdStore`/`BackupFileIo`）
6. **W3c-DATA-NET ✅**（cloud/gateway纯/season/sync纯/peers/keepalive 共 22 文件 + 139 @Test 入 shared；守恒 357）
7. **W3d（第一版）❌ 采样事故**：子代理输出退化（44.6KB 无意义重复）、零改动零提交 ⇒ 主代理拆小重派
8. **W3d1-GATEWAY ✅**（`OwnRecordsClient` + `LevelFullInfoClient` 入 shared；`Log`→`ArcoLog`、`android.util.Base64`→`java.util.Base64`；守恒 357；jvmSharedMain 零 `import android.`）

## 🔴 org.json 裁决的**推翻与更正**（重要）
- 先前裁决「不引 org.json 依赖、改 kotlinx.serialization 重写」——**已被实证推翻**。
- 主代理实测：把 `org.json:json:20240303` 加进 `jvmSharedMain.dependencies` 后，
  `:app:assembleDebug` + `:app:checkDebugDuplicateClasses` + **`:app:minifyReleaseWithR8`（R8 混淆）全部 BUILD SUCCESSFUL、零重类错误**。
- ⇒ 结论：**保留 org.json**（JSON 行为零变化），只改 `Log`/`Base64`。**实证优先于理论担忧**。

## 当前基线（供后续派单引用）
- `:app:testDebugUnitTest` = **88 / 0 / 0**
- `:shared:desktopTest` = **270 / 0 / 0**；`:shared:testDebugUnitTest` = **269 / 0 / 0**
- android 口径合计 **357**（守恒）
- 版本：Kotlin 2.1.20 / AGP 8.9.1 / Gradle 8.14.5 / CMP 1.8.2 / Room 2.8.5 / KSP 2.1.20-1.0.32 / sqlite-bundled 2.7.1 / kotlinx-serialization 1.8.1 / **org.json 20240303** / desugar_jdk_libs 2.1.5

## 🔴 遗留项登记（后续单必须收口）
| 项 | 收口单 |
|---|---|
| `data/sync/SyncOrchestrator` + `keepalive/{KeepAliveSchedule,KeepAliveWorker}` | **W3d2**（进行中） |
| desktop `createSyncOrchestrator` 实装（本单只给可编译占位） | **W7** |
| `data/transfer/{BackupCodec,BackupModels,BackupRepository}` 仍留 :app | **W5** |
| desktop `CredentialStore`/`DeviceIdStore`/`PlatformEnv` 仅「可编译」 | **W7** |
| desktop `arcoDatabaseInstance` 单例与 `~/.arco` 路径为临时 | **W7** |
| `Any?` 型平台上下文 | **W7** |

## 已知环境事实 / 纪律
- 🔴 跑 Gradle 必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`（shell 默认 java 1.8）
- qoder `-p` 日志**完成时**才落盘（0 字节 ≠ 卡住）；判活：监视器 + tasklist + `.task/events/activity.jsonl`
- 🔴 子代理探针停 `doing` 但进程已退出 ⇒ **视为未完成**，主代理必须自己复跑
- 🔴 子代理会并发 commit ⇒ 主代理避免在其运行期间同时 `git commit`
- 🔴 所有 W* 单都改 `shared/build.gradle.kts` ⇒ **严格串行**
- 🔴 qoder 参数是 `--permission-mode`（连字符）
- 🔴 平台泄漏门禁口径一律用 `import android\.`
- 🔴 **子代理会输出退化**（W3d 实例）⇒ 派单要**小**、要**短**；退化后**拆更小重派**或主代理自己做
- 🔴 **Context 穿线范式**（照抄 `ArcoDatabase`）：jvmSharedMain 伴生成员 `fun get(c: Any? = null) = expectFn(c)` + `expect fun` + androidMain actual（`require(c is Context)`）+ desktopMain actual

## 下次唤醒若发现 W3d2 已结束
→ 读 `.agent_work/W3d2-SYNC.log` 与探针 → **独立验收**（两目标编译 + `:app:assembleDebug` + 0 failures + `app + shared(android) = 357` 守恒 + `import android.`=0 + `android.util.Log/Base64`=0 + app 下 sync/keepalive 已空）→ 派 **W4**（派单已备 `.task/dispatch/W4-RES.txt`）→ 更新本文件。
