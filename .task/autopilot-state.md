# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

- 当前：**W3b-DATA-PLATFORM 进行中**（后台 task `beAqjI`；auth + 平台契约 + keepalive/settings/window/transfer/update）
- 派单顺序：W1 ✅ → W2 ✅ → W3a ✅ → **W3b 🔄 → W3c** → W4 → W5 → W6∥W7 → W8 → W9 → **WD-REVIEW** → **WT-SMOKE** → **最终报告**
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W3b-DATA-PLATFORM`（丢失则重登记）

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化
2. **`11d45a2` W1-SCAFFOLD ✅**（`:shared` KMP + `:desktop` CMP 1.8.2 + `:app` 接线；①–⑦ 全过，含 `:desktop:run` 真启动窗口）
3. **`aa39c4f` W2-DOMAIN ✅**（15 主文件 + 10 测试入 shared；shared 双目标 100/0/0、app 257/0/0、合计 357=356+1）
4. **`f8a3ddd` W3a-DATA-LOCAL ✅**（`data/local/**` 22 文件入 shared；Room 2.7.1+kapt → **2.8.5+KSP**；七门槛全过；**DDL 1–6.json 逐字节相同**；app 257 / shared 101 / shared 100）
   - 🔴 追认子代理的 `kotlinx-serialization 1.7.3→1.8.1`（room-migration 2.8.5 运行时下限，证据充分）
   - 🔴 采纳子代理指出的门禁口径修正：`grep "import android"` → `grep "import android\."`（前者对含 Room 代码不可满足）

## 当前基线（供后续派单引用）
- `:app:testDebugUnitTest` = **257 / 0 / 0**
- `:shared:desktopTest` = **101 / 0 / 0**；`:shared:testDebugUnitTest` = **100 / 0 / 0**
- 版本：Kotlin 2.1.20 / AGP 8.9.1 / Gradle 8.14.5 / CMP 1.8.2 / Room 2.8.5 / KSP 2.1.20-1.0.32 / sqlite-bundled 2.7.1 / kotlinx-serialization 1.8.1 / desugar_jdk_libs 2.1.5

## 已知环境事实 / 纪律
- 🔴 跑 Gradle 必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`（shell 默认 java 1.8）
- qoder `-p` 日志**完成时**才落盘（0 字节 ≠ 卡住）；判活：监视器 + tasklist + `.task/events/activity.jsonl`
- 🔴 子代理探针停 `doing` 但进程已退出 ⇒ **视为未完成**，主代理必须自己复跑
- 🔴 子代理会并发 commit ⇒ 主代理避免在其运行期间同时 `git commit`
- 🔴 所有 W* 单都改 `shared/build.gradle.kts` ⇒ **严格串行**
- 🔴 qoder 参数是 `--permission-mode`（连字符）
- 🔴 平台泄漏门禁口径一律用 `import android\.`

## 下次唤醒若发现 W3b 已结束
→ 读 `.agent_work/W3b-DATA-PLATFORM.log` 与探针 → **独立验收**（两目标编译 + app assembleDebug + app 257 + shared 101/100 + `import android\.`=0）→ 派 W3c → 更新本文件。
