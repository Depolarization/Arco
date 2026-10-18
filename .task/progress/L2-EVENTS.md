# L2-EVENTS

status: done

## 任务
在安卓 MainActivity 与桌面 Main.kt 各加一个「回前台」事件同步钩子，调 `EventSyncTrigger.fromEvent()`。

## 独占文件（均已改）
- desktop/src/main/kotlin/com/gimw/arco/desktop/Main.kt
- app/src/main/java/com/gimw/arco/MainActivity.kt

## 禁止（均未犯）
- 跑 gradle（任何任务）
- 改其它文件
- 动 EventSyncTrigger / SyncOrchestrator
- git add -A

## 交付
- A) MainActivity.kt:35 `lifecycle.addObserver(LifecycleEventObserver { ... ON_RESUME -> lifecycleScope.launch { EventSyncTrigger.fromEvent() } })`
- B) Main.kt:118-130 `rememberCoroutineScope` + `DisposableEffect(Unit)` 绑 `window.addWindowFocusListener`，
  只在 `windowGainedFocus` 触发；`windowLostFocus` 空实现。
  **偏离说明**：`window` 是 WindowScope 接收者，在独立 @Composable `DesktopShellRoot` 内不可见，
  故按任务书授权的回退方案内联到 `Window(...)` 内容 lambda 顶层（`window.minimumSize` 之后、`ArcoTheme` 之前），
  生命周期语义不变（离开组合即 onDispose 解绑）。
- C) 两处注释均含「是什么 / 为什么 / 与冷却的关系」三要素，中文风格对齐壳内现有注释。

## 自检输出
```
$ grep -n "EventSyncTrigger" <两文件>
app/src/main/java/com/gimw/arco/MainActivity.kt:10:  import ...EventSyncTrigger
app/src/main/java/com/gimw/arco/MainActivity.kt:37:  lifecycleScope.launch { EventSyncTrigger.fromEvent() }
desktop/src/main/kotlin/com/gimw/arco/desktop/Main.kt:19:  import ...EventSyncTrigger
desktop/src/main/kotlin/com/gimw/arco/desktop/Main.kt:122: focusScope.launch { EventSyncTrigger.fromEvent() }
（各 ≥1 处调用 ✅）

$ grep -n "focusLost\|windowLostFocus" desktop/.../Main.kt
114:  // 🔴 只监听 focusGained：focusLost 是「切走」不是「回来」…   （仅注释）
126:  override fun windowLostFocus(e: java.awt.event.WindowEvent?) = Unit   （空实现 ✅）

$ git show --stat HEAD
 app/src/main/java/com/gimw/arco/MainActivity.kt    | 20 ++++++++++++++
 .../src/main/kotlin/com/gimw/arco/desktop/Main.kt  | 32 ++++++++++++++++++++++
 2 files changed, 52 insertions(+)
（只这两个文件 ✅；仓库另有的 .agent_work/kv_capture/stoken_watch.md 改动为开工前既存，未纳入本 commit）
```

## 提交
c5675b7 — L2-EVENTS: 双端壳加「回前台」事件同步钩子（安卓 ON_RESUME / 桌面 focusGained -> EventSyncTrigger.fromEvent）

## 备注
构建/测试由主代理统一跑（本单禁跑 gradle）。