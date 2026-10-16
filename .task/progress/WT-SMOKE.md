---
id: WT-SMOKE
status: done
updated: 2026-10-17 02:5x
---

# WT-SMOKE ｜ 状态：**done**

> 2026-10-17 ｜ 依据：`.task/windows-port-plan.md` §收尾必做-2、`.trae/specs/windows-port/tasks.md` TR-7.1–7.4 / TR-8.1–8.4 / TR-9.1–9.3、
> W7a/W7b/W7c/W7d/W8/W9 探针「人工复测」节、`.task/autopilot-state.md`（注入凭据后的机上闭环事实）。
> 本单：**只做清单，不做真复测**（扫码/双账户/文件对话框本机不可自动化）。

## 产出
- **`.task/progress/WT-SMOKE-LIST.md`（主交付物）**：启动方式 A（绿色 ZIP，含双击哪个 exe / 系统要求 / 数据目录 / 卸载 / SmartScreen / **A 看不到日志**）+ 方式 B（`:desktop:run`，含日志脚本与 GBK 乱码坑）+ 方式 B-补（`--inject-credential`）+ **18 项**逐项「步骤/预期/不通过记什么/机上证据」+ #4 逐块展开 + 4 项补充（P0 文案 / 干净客户机 / SmartScreen / 两个 rubric）+ 回报指引（含优先序 1→18→12→4→3）。
- `.task/progress/WT-SMOKE-REPORT.md`：回报模板（用户只填 `结果/看到什么/截图·日志/备注` 四列；预填全部「待人工」；#4 逐块打勾表；#17/#18 需抄回的原文位）。

## 开工前逐项核实的机上一手事实（本单实测）
- ZIP **真在盘上**：`desktop/build/greenZip/Arco-1.0.0-windows-x64.zip` = 71,932,006 B；交付副本 `.agent_work/out/` 同大小 ⇒ **方式 A 成立**（不是「未产出只给 B」）。
- 截图**逐个确认存在**：`W7c-screens/` 3 + `W7d-screens/` 11 + `W8-screens/` 5 + `W9-screens/` 3 ⇒ 清单里引用的文件名全部可点开。
- `%APPDATA%\Arco` 现状：`credential.bin` 966 B、`arco.db-wal` 403 KB（注入后 300 场）、`device_id` 32 B、`cloud_result.properties` 243 B ⇒ **本机现在就是「已登录+有数据」态**，故 #4~#9/#12~#14/#16/#17 可先做。
- **`cloud_result.properties` 键形实测**：`<uid>#ok/#msg/#uploaded/#at`；当前 `261958214#ok=false`、`#uploaded=0`、`#msg=云登录凭据无效`（`\uXXXX` 存 ⇒ **不受管道 GBK 乱码影响**）⇒ #18 有了可核对的落盘判据。
- 🔴 **新发现的清单级事实（读码所得，非引用）**：`ArcoLog.desktop.kt` = `println` only，全项目**无文件日志器**；`Arco.cfg` **无 `[Win]`/win-console** ⇒ **双击 `Arco.exe` 看不到日志** ⇒ #17 与崩溃堆栈类**强制方式 B**；且日志中文会变 `?` ⇒ 判据一律用 ASCII `grep SyncTicker`（`Main.kt:118/131`）。
- #15 读码校准：`UpdateDialogs.kt:59-71` 强制态单按钮 + `onDismissRequest = {}`（不可关）、`:47` 走 `openUrl`；⚠️ `downloadUrlFor` 只优先 `platform=android` 链接否则回落发布页 ⇒ **桌面点下载大概率打开 Android 包/发布页**，已在清单里预声明为「设计口径、非崩溃」，避免用户误报。
- #3 口径修正：按 W7a 裁决写成「**fail-fast，表现以你实际看到的记录**」，不把「会弹友好报错框」当成预期去误导用户。

## 纪律自查
- 🔴 **零伪造**：两份文件里**没有任何一项标「已通过」**；已修的 #12、已代验的 #2/#3/#4 前置态一律写「已有机上证据/已代验，仍需真人复核」。
- 覆盖 **18/18**；唯一不能给真人步骤的是 **FR-6 赛季页**（全项目 `navigate(ROUTE_SEASONS)` 命中 0，**两端均无一级入口**）⇒ 并入 §1.1 并明确标「不适用 + 原因」。
- 未改任何产品代码；未 `git add -A`（只加本单 3 个 doc 文件）。

## 遗留 / 请主代理定夺
1. **README.txt 有一句与实测不符**：`desktop/packaging/README.txt` 写数据目录「里面是本地数据库、凭据缓存**与日志**」，但桌面**无文件日志器**（日志仅 stdout，GUI 启动器不附着控制台）⇒ 建议下版 README 改「与导出/同步状态文件」，或给 jpackage 加 `winConsole`。本单不改（非本单范围）。
2. `autopilot-state.md` 记 stoken「抓于 10-15」，而 `.agent_work/kv_capture/session.json` 盘上时间是 **10-07** ⇒ 清单按「更旧」写，主代理若要给用户更强结论需复核。
