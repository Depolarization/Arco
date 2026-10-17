status: done
owner: T-LOG
files:
  - shared/src/commonMain/kotlin/com/gimw/arco/platform/PlatformEnv.kt
  - shared/src/androidMain/kotlin/com/gimw/arco/platform/PlatformEnv.android.kt
  - shared/src/desktopMain/kotlin/com/gimw/arco/platform/PlatformEnv.desktop.kt
  - shared/src/desktopMain/kotlin/com/gimw/arco/platform/ArcoLog.desktop.kt
evidence:
  - "改前闸门 git diff --quiet => GATE_CLEAN"
  - "① grep -n 'val isDebug' 三处各命中: PlatformEnv.kt:28 / PlatformEnv.android.kt:50 / PlatformEnv.desktop.kt:34"
  - "② grep -c 'FLAG_DEBUGGABLE' PlatformEnv.android.kt = 1"
  - "③ grep -c 'ARCO_DEBUG' PlatformEnv.desktop.kt = 1"
  - "④ grep -n 'arco-' ArcoLog.desktop.kt 命中(LOG_PREFIX 常量 + 文档)"
  - "⑤ grep -c 'runCatching' ArcoLog.desktop.kt = 4 (全部 I/O 有兜底)"
  - "⑥ grep -n 'println' ArcoLog.desktop.kt 保留 5 处调用,stdout 行为不变"
blockers: []
summary: |
  PlatformEnv 契约加 isDebug(仅日志落盘开关,禁入业务分支):
    - Android=FLAG_DEBUGGABLE,读不到 context/applicationInfo 用 runCatching 兜底 false,绝不抛;
    - 桌面=System.getenv("ARCO_DEBUG")=="1",打包版从资源管理器启动无该变量 ⇒ false(正式版不落盘)。
  ArcoLog.desktop 在 println 之后追加 debug 文件 sink:
    - 目录 %APPDATA%\Arco\logs(缺则 ~\.arco\logs),mkdirs 失败静默降级为只 println;
    - 按天切 arco-yyyy-MM-dd.log,格式与 stdout 逐字相同(含异常摘要);
    - 仅 ARCO_DEBUG=1 写(release 一字节不写);新建当天文件时 pruneOldLogs 按名降序保留最近 7 个 arco-*.log;
    - synchronized(lock)+runCatching 包住全部 I/O,writer 懒初始化并按日复用(非每条 open/close)。
  自检六条全绿。未跑 gradlew(本工程约定子代理不跑);未改 ArcoLog.android.kt。
updated: 2026-10-17 21:14
