# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

- 当前：**W3d-ORGJSON 进行中**（后台 task `bRTElp`；SyncOrchestrator/OwnRecordsClient/LevelFullInfoClient 去 org.json（改 kotlinx.serialization）后迁入 shared）
- 派单顺序：W1 ✅ → W2 ✅ → W3a ✅ → W3b ✅ → W3c ✅ → **W3d 🔄** → W4 → W5 → W6∥W7 → W8 → W9 → **WD-REVIEW** → **WT-SMOKE** → **最终报告**
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W3d-ORGJSON`（丢失则重登记）

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化
2. **`11d45a2` W1-SCAFFOLD ✅**（`:shared` KMP + `:desktop` CMP 1.8.2 + `:app` 接线；①–⑦ 全过，含 `:desktop:run` 真启动窗口）
3. **`aa39c4f` W2-DOMAIN ✅**（15 主文件 + 10 测试入 shared）
4. **`f8a3ddd` W3a-DATA-LOCAL ✅**（`data/local/**` 22 文件；Room 2.7.1+kapt → **2.8.5+KSP**；DDL 1–6.json 逐字节相同）
5. **`ed92b1b` W3b-DATA-PLATFORM ✅**（auth 8 / settings 1 / window 2 / update 6 入 shared；契约 `PlatformEnv`/`ArcoRuntime`/`ArcoLog`/`CredentialStore`/`DeviceIdStore`/`BackupFileIo` 成型）
   - 🔴 追认两处「偏离派单」：① 子代理**拒绝**我要求的「SystemClock→kotlin 时间」（会改变 Android 墙钟回拨检测锚点=行为回归，**它是对的**）② transfer/keepalive 顺延（受「禁改 ui」+ Android 专属 API 约束）
6. **W3c-DATA-NET ✅**（cloud 8 / gateway纯 4 / season 5 / sync纯 3 / peers 1 / keepalive 2 入 shared；**139 @Test 随迁**；七门槛全过、守恒 357）
   - 🔴 发现 **org.json 墙**（Android 框架自带、桌面类路径无）⇒ 裁决**不引依赖**、改 kotlinx.serialization 重写 ⇒ 开 **W3d**
   - 🔴 追认：`internal→public`（跨模块必需）；测试资源上 classpath 的两处 `shared/build.gradle.kts` 接线

## 当前基线（供后续派单引用）
- `:app:testDebugUnitTest` = **88 / 0 / 0**
- `:shared:desktopTest` = **270 / 0 / 0**；`:shared:testDebugUnitTest` = **269 / 0 / 0**
- android 口径合计 **357**（守恒）
- 版本：Kotlin 2.1.20 / AGP 8.9.1 / Gradle 8.14.5 / CMP 1.8.2 / Room 2.8.5 / KSP 2.1.20-1.0.32 / sqlite-bundled 2.7.1 / kotlinx-serialization 1.8.1 / desugar_jdk_libs 2.1.5

## 🔴 遗留项登记（后续单必须收口）
| 项 | 收口单 |
|---|---|
| `data/gateway/{OwnRecordsClient,LevelFullInfoClient}` + `data/sync/SyncOrchestrator` + keepalive Schedule/Worker 的 org.json | **W3d**（进行中） |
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

## 下次唤醒若发现 W3d 已结束
→ 读 `.agent_work/W3d-ORGJSON.log` 与探针 → **独立验收**（两目标编译 + `:app:assembleDebug` + 0 failures + `app + shared(android) = 357` 守恒 + `org.json` 残留=0 + `import android\.`=0）→ 派 **W4** → 更新本文件。
