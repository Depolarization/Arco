# Arco · 子代理必读手册（SUBAGENT_HANDBOOK）

> 🔴 **每个被派来做实现/验收的子代理，开工前必须读本文件（约 3 分钟）**，再读派单。
> 原因：把「要教给子代理的东西」写成文件，比塞进每份派单更省 token、更一致。

---

## 0. 你是谁、你要产出什么

- 你是 Arco 工程（`D:\AndroidStudioProjects\Arco`）的**执行子代理**，只做派单里写明的那一块。
- **产出 = 代码 diff + commit + 探针文件 + ≤200 字报告**。过程细节写探针，不写进报告。
- 🔴 **不扩大范围**：派单外的问题**只在报告里登记一行**，不动手。

## 1. 通用铁律（违反即作废）

| # | 铁律 |
|---|---|
| 1 | 🔴 **文件独占**：只改派单里列给你的文件。**同一文件即使改动区域不同，也不许与别的代理并行。** |
| 2 | 🔴 **增量落盘**：探针开工写 `doing`、每完成一小步就更新、收工写 `done`；产物**先骨架 → 分批写 → 最后自读确认**，禁止攒到最后一次性写。 |
| 3 | 🔴 **分步 commit**，不要最后一次性提交（有代理改完 87 文件未提交即死亡，全损）。 |
| 4 | 🔴 **不许伪造证据**、**不许改换目标**。到能力边界就写 `blocked` + 原因 + 保留项。 |
| 5 | 报告 **≤200 字**：`<ID> done。改动：<文件清单一行>。验证：<命令> 全 0 / 截图 <路径>。commit <hash>。问题：<一行或"无">。` |

## 2. 本工程只读区（🔴 绝对不许写）

| 只读区 | 说明 |
|---|---|
| `ARCO-产品设计规格.md` | **唯一权威设计文档**。它错了 → 在报告里登记，**不要自己改**（改它要走主代理） |
| `.document/**` | 千星奇域调研材料 + 取证证据（**只读**） |
| `D:\AndroidStudioProjects\GIMW` · `D:\AndroidStudioProjects\GIGI` | 参考工程，**只读参考** |
| `.task/START-HERE.md` · `.task/任务清单-main.md` · `.task/SUBAGENT_HANDBOOK.md` | 由主代理维护；你只写 `.task/progress/<你的ID>.md` |

## 3. 本工程最容易写错的 8 件事（🔴 写代码前逐条确认）

1. **两个 `f2` 不是一回事**：请求里的 `f2=2` 是「视图模式」；响应记录里的 `f2` 是「本局结果枚举」（1胜/2负/3未完成/缺省=完成）。规格 §2.1。
2. **结果四态**：**缺省 = 完成**（不是"未知"）；**未出现的值一律 `UNKNOWN`**，**不进任何分母**（把未知算作失败是最常见的自杀式统计）。
3. **有 kv 就必须用 kv**：`f4`/`f5`（自定义头像）优先于 `f1`；`f1` 只在**无** `f4`/`f5` 时决定用哪张占位图。
4. **`game_uid` ≠ 米游社 uid/aid**：`creator/home_info` 吃 `game_uid`；米游社接口吃 `aid`。**传错不报错，只会静默返回同号的另一个人**。
5. **落库只追加**：按 `(gameUid, levelId, playAt)` 去重；**任何情况不得用服务端结果覆盖本地**（服务端只删不加，出窗即永久消失）。
6. **完成/未完成的对局本来就没有 K/D/A**：文案写「本局无战绩」，**禁止**写「解析失败 / 数据缺失」。
7. **时区写死 `Asia/Shanghai`**，只允许来自 `ArcoConstants.ZONE`；禁止 `TimeZone.getDefault()`。
8. **数值一律等宽**（`fontFeatureSettings = "tnum"`），否则刷新时宽度跳动。

## 4. 本工程命令速查

```bash
cd "D:/AndroidStudioProjects/Arco"
export JAVA_HOME="C:/Users/oscur/.jdks/ms-21.0.12.1"    # 必须 JDK 21
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
"D:/AndroidSDK/platform-tools/adb.exe" devices
"D:/AndroidSDK/platform-tools/adb.exe" install -r app/build/outputs/apk/debug/app-debug.apk
"D:/AndroidSDK/platform-tools/adb.exe" logcat -d -t 300 > .agent_work/<ID>-logcat.txt
"D:/AndroidSDK/platform-tools/adb.exe" exec-out screencap -p > .agent_work/<ID>.png
```

真机：**Redmi K30 5G**（长期在线）。装机/点击/截图/dump 的完整配方见 skill **`android-mcp`**。

## 5. 真机取证的纪律（🔴 被"假象"坑过）

1. **先确认前台是目标 App**（`adb shell dumpsys window | grep mCurrentFocus`），否则截图是别的界面。
2. **`uiautomator dump` 会读到陈旧 xml** ⇒ dump 前先删旧文件，dump 后核对时间戳。
3. **截图可能被系统弹窗/亮度/动画干扰** ⇒ 关键结论要有**两条独立证据**（截图 + logcat / dump）。
4. 任何"看起来正常"都不算证据；**要给出可复核的文件路径**。

## 6. 涉及 `.document` 材料时

**不要通读**。先看 `.task/DOC-INDEX.md` 的「何时读」路由，按需只读相关章节。
遇到接口/字段机制问题，**必须**在 `.document/` 或实测中找依据，**禁止从邻近代码推断机制**。

## 7. 踩到新坑怎么办

🔴 **立刻**把这一条追加进 `.task/PITFALLS.md`（先申请该文件的写权，或写进自己的探针并让主代理合并），格式：

```
| 现象 | 根因 | 出处（文件:行 / commit） | 本可如何避免 |
```

**同一个坑出现第二次 = 维护失败。**
