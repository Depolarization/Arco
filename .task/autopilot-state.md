# 自主推进 · 状态自保持（主代理维护，供定时器唤醒时自查）

> 🔴 **定时器唤醒时的判据**：若本文件 `state` = `running` 且监视器里有进行中的 W* 任务 ⇒ **忽略唤醒消息，什么都不做**。
> 只有 `state` = `blocked_needs_user` 或 `all_done` 时才需要动作。

## state: `running`

- 当前：**W1-SCAFFOLD 进行中**（qoder PID 18224，两个 Gradle daemon 在跑 = 正在下载 CMP 插件/编译）
- 派单顺序：W1 → W2 → W3 → (W4 可并行) → W5 → W6∥W7 → W8 → W9 → **WD-REVIEW**（静态审查）→ **WT-SMOKE**（冒烟）→ **最终报告**
- 已预置派单：W2-DOMAIN（`.task/dispatch/W2-DOMAIN.txt`）
- 派单计划与依赖图：`.task/windows-port-plan.md`
- 守候登记：已 `--wait-done W1-SCAFFOLD`（若登记丢失，用同命令重登记）

## 已完成（本次自主推进）
1. `8430f95` 移植范围正交化：ArcoNavHost 的 ROUTE_DETAIL 注释停用；spec/tasks 改为「不移植清单」+ AC-9 改写 + 死代码纪律 + 补回路径
2. `80543a9`/`046e0e4`/`f5985e7` 派单与计划落盘
3. Android 端验证：assembleDebug + **356 测试全绿**（范围调整无回归）

## 已知环境事实
- qoder `-p` 模式日志在**完成时**才落盘（0 字节 ≠ 卡住）
- 判活方式：`agent_monitor --text` + `tasklist` + `.task/events/activity.jsonl` 三重确认

## 下次唤醒若发现 W1 已结束
→ 读 `.agent_work/W1-SCAFFOLD.log` 与探针 → **独立验收**（重跑编译/测试）→ 校准 W2 路径 → 派 W2 → 更新本文件。
