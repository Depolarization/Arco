# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

- 当前：**W3a-DATA-LOCAL 进行中**（后台 task `lwf4TW`；qoder 子代理 PID 32028；Room KMP + data/local）
- 派单顺序：W1 ✅ → W2 ✅ → **W3a 🔄 → W3b → W3c** → W4 → W5 → W6∥W7 → W8 → W9 → **WD-REVIEW** → **WT-SMOKE** → **最终报告**
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W3a-DATA-LOCAL`（丢失则重登记）

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化（ROUTE_DETAIL 注释停用；spec/tasks「不移植清单」+ AC-9 改写 + 死代码纪律）
2. **`11d45a2` W1-SCAFFOLD ✅**：`:shared` KMP + `:desktop` CMP 1.8.2 + `:app` 接线；①–⑦ 全过（含 `:desktop:run` 真启动窗口）；app 356/0/0；commonMain 零 android import
   - 🔴 主代理修子代理 3 处编译缺陷：shared 缺 `compose.runtime`、jvmShared 源集未连 common、`WindowState` 用 `IntSize`（应 `DpSize`）
3. **`aa39c4f` W2-DOMAIN ✅**：15 主文件 + 10 测试迁入 shared；门禁 ①–⑥ 全过
   - shared 双目标 **100/0/0**；app **257/0/0**；合计 **357 = 356 + 1** 无丢失；jvmSharedMain 零 android import
   - 🔴 主代理修 `HomeScreen.kt:681` 跨模块 smart-cast（`MatchStatsSummary` 迁 shared 后成跨模块 public 属性）——子代理正确未擅改 `ui/**` 并上报
4. W3 切分决策 + W3a/W3b/W3c 派单全部落盘（含逐文件实测耦合面表）

## 已知环境事实 / 纪律
- 🔴 跑 Gradle 必须 `JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"`（shell 默认 java 是 1.8，JAVA_HOME 空）
- qoder `-p` 模式日志**完成时**才落盘（0 字节 ≠ 卡住）；判活：监视器 + tasklist + `.task/events/activity.jsonl`
- 🔴 **子代理探针停 `doing` 但进程已退出 ⇒ 视为未完成**，主代理必须自己复跑编译/测试
- 🔴 **子代理会并发 commit** ⇒ 主代理在子代理运行期间避免同时 `git commit`（防 index.lock 竞态）
- 🔴 所有 W* 单都改 `shared/build.gradle.kts` ⇒ **严格串行**
- 🔴 qoder 参数是 `--permission-mode`（连字符），不是 `--permission_mode`

## 下次唤醒若发现 W3a 已结束
→ 读 `.agent_work/W3a-DATA-LOCAL.log` 与探针 → **独立验收**（`:shared` 两目标编译 + KSP 双目标生成 ArcoDatabase_Impl + `:app:assembleDebug` + 测试数不回归）→ 校准并派 W3b → 更新本文件。
