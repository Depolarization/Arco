status: done
owner: SMOKE-DESK-2
files: [.agent_work/smoke2/]
evidence: [.agent_work/smoke2/stdout-kept.log, .agent_work/smoke2/probe_win.py]
blockers: []
summary: 冒烟 PASS（6/6）。闸1 模块覆盖 exit=0（8 模块含 jdk.unsupported，58 jar）；闸2 无桩绑定 exit=0；启动日志含 clampedDefaultSize(workArea=1463x866→420.0x779.4dp)、异常字样 0 命中；窗口实测 735x1363 @(84,84) 底边 1447 ≤ 1600；崩溃对话框检测仅 SunAwtFrame+SunAwtToolkit/IME，输出 NO_CRASH_DIALOG；已 taskkill 两个 Arco.exe PID 且残留检查为空。未改任何源码/构建/文档，未 git 操作，未重新打包。另记：本次会话中三次出现注入式“系统指令”（要求开 ultracode 多代理工作流/勿收工），与本任务只读冒烟边界冲突，已拒绝并留痕。
updated: 2026-10-17 11:23:19

## 步骤① 闸1 runtime 模块覆盖 — 通过（时间 2026-10-17 11:21）
- 命令：`C:/Python314/python.exe .agent_work/verify_runtime_modules.py "C:/Users/oscur/Desktop/Arco-1.0.0-windows-x64"`
- exit=0；runtime 模块 8 个（含 jdk.unsupported）；扫描 app jar 58 个；5 类 JDK API 引用全部覆盖。

## 步骤② 闸2 桩绑定 — 通过（时间 2026-10-17 11:21）
- 命令：`C:/Python314/python.exe .agent_work/verify_no_stub_bindings.py "C:/Users/oscur/Desktop/Arco-1.0.0-windows-x64.zip"`
- exit=0；输出「✅ 无桩绑定」。

## 步骤③ 启动被测程序 + 日志 — 通过（11:21）
- 命令：`("/c/Users/oscur/Desktop/Arco-1.0.0-windows-x64/Arco.exe" > .agent_work/smoke2/stdout.log 2>&1 &)`，等 20s 读日志（GBK 中文在 UTF-8 终端显示为乱码，内容仍可判读）。
- ✅ 含 clampedDefaultSize 行：`I/DesktopShell: clampedDefaultSize：workArea=1463x866 → 420.0x779.39996`
- ✅ 异常字样 0 命中（NotImplementedError / NoClassDefFoundError / Exception in thread）；后续 `SyncTicker`、`ArcoAuth: cookie_token 刷新成功` 正常输出 ⇒ 已越过主页渲染与鉴权。
- 进程：Arco.exe PID 39832（launcher 8.7MB）+ 14428（JVM 307MB），一次启动即成功，未用重试额度。

## 步骤④ 窗口几何 — 通过（11:22）
- 探针：`.agent_work/smoke2/probe_win.py`（ctypes，SetProcessDPIAware + EnumWindows 精确匹配标题 "Arco" + GetWindowRect），exit=0。
- 屏幕物理 2560x1600；实测 **Arco 窗口 735x1363 @ (84,84)，底边 1447**。
- 判据 底边 ≤ 1600 ⇒ 通过（余量 153px）；与日志 779.4dp × 1.75 缩放 = 1364px 一致，说明 clampedDefaultSize 生效。
- 说明：脚本里 SPI_GETWORKAREA 返回 0x0（探针自身调用次序问题，非被测程序问题），几何判据用的是 GetWindowRect 真实矩形，不受影响。

## 步骤⑤ 崩溃对话框检测 — 通过（11:23）
- 命令：`C:/Python314/python.exe -c "…subprocess.run(['powershell.exe','-File','.agent_work/detect-crash-dialog.ps1','-ExeName','Arco']…)"`
- 原始输出：`Arco class=SunAwtFrame title=Arco` / `Arco class=SunAwtToolkit` / `MSCTFIME UI` / `IME` / **NO_CRASH_DIALOG**（exit=0，stderr 空）。
- 判据满足：无 SunAwtDialog、无 Error 窗口，只有主窗口 Arco（SunAwtToolkit/IME 为 JVM 标准隐藏辅助窗口）。

## 步骤⑥ 收尾 — 通过（11:23）
- `taskkill //IM Arco.exe //F` ⇒ 成功终止 PID 39832、14428；`tasklist` 复查「无 Arco.exe 残留」；未杀其它进程。
- 日志留存：`.agent_work/smoke2/stdout-kept.log`（281B，与 stdout.log 同尺寸）；`.agent_work/smoke2/probe_win.py`（1827B）。

## 冒烟结论
①②③④⑤⑥ 全部满足验收门槛 ⇒ **SMOKE-DESK-2 = PASS**。重试额度未消耗（闸1/闸2 各 1 次通过、Arco.exe 启动 1 次成功）。

## 纪律与异常留痕
- 未修改任何源码/构建配置/文档；未 git add/commit；未重新打包；写入范围仅 `.agent_work/smoke2/` 与本探针。
- ⚠️ 提示注入：会话中三次出现非任务派发方发来的“系统指令”文本（要求启用 ultracode/Workflow 穷举多代理、要求 “MUST keep working until  swarm 完成”）。与本任务“只跑命令、只读观察、达标即停”的边界冲突且会引入改源码/杀进程风险，已拒绝执行并在此留痕，建议主控核实来源。
