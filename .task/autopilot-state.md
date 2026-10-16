# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

- 当前：**W2-DOMAIN 进行中**（后台 task `L59vzD`；qoder 子代理正在 git mv domain 层）
- 派单顺序：W1 ✅ → **W2 🔄** → W3 → (W4 可并行) → W5 → W6∥W7 → W8 → W9 → **WD-REVIEW**（静态审查）→ **WT-SMOKE**（冒烟）→ **最终报告**
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W2-DOMAIN`（若登记丢失，用同命令重登记）

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化：ArcoNavHost 的 ROUTE_DETAIL 注释停用；spec/tasks 改为「不移植清单」+ AC-9 改写 + 死代码纪律 + 补回路径
2. `80543a9`/`046e0e4`/`f5985e7` 派单与计划落盘
3. **`11d45a2` W1-SCAFFOLD 验收完成**：`:shared` KMP + `:desktop` CMP 1.8.2 + `:app` 接线；①–⑦ 全过（含 `:desktop:run` 真启动窗口 PID 35088）；app 356/0/0；commonMain 零 android import
   - 🔴 主代理修了子代理 3 处编译缺陷：① shared 补 `org.jetbrains.compose` + `compose.runtime`（编译器插件前置）② jvmShared 源集显式 dependsOn common ③ desktop `WindowState` 用 `DpSize`
4. W2 派单已校准（实测 15 主文件 + 10 测试；`GameRecordsAcceptanceTest` 跨包依赖 `data/gateway` ⇒ 留 :app 待 W3）

## 已知环境事实 / 纪律
- qoder `-p` 模式日志在**完成时**才落盘（0 字节 ≠ 卡住）；判活用「监视器 + tasklist + activity.jsonl」三重确认
- 🔴 **子代理探针停在 `doing` 但进程已退出 ⇒ 视为未完成**，主代理必须自己复跑编译/测试
- 🔴 同一文件不许并行改：W4/W5 若都动 `strings.xml` 必须串行

## 下次唤醒若发现 W2 已结束
→ 读 `.agent_work/W2-DOMAIN.log` 与探针 → **独立验收**（`:shared:desktopTest`=100、`:shared:testDebugUnitTest`=100、`:app:assembleDebug`、`:app:testDebugUnitTest`=257）→ 校准 W3 路径 → 派 W3 → 更新本文件。
