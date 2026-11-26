# Arco · 文档索引（DOC-INDEX）

> 🔴 **用途：把「你遇到的问题」映射到「该读哪份材料的哪一节」，避免通读 `.document/` 打爆上下文。**
> 读法纪律：**先查本索引 → 再定点读那一节 → 读不到再扩大范围。**
> 🔴 每条必须标**「何时读」**，不能只写"写的是什么"；**已被推翻的结论必须显式标注**。
>
> 📁 **2026-10-29 文档归拢**：工程根目录的 55 份文档（`ARCO-*.md`、`T9-*`、`T11-*`、数据库报告 html）
> 已全部移入 **`docs/`**。本索引与各文档里的 `ARCO-*.md` 裸文件名一律指 `docs/<同名文件>`；
> 源码/工作流注释里的文档引用也是裸文件名（grep 文件名即可命中 `docs/`），**无需改源码**。
> `.document/`（GIMW/千星奇域 时期的调研档案）**原地不动**，路由见 §3。

---

## 1. 权威层级（冲突时以此为准）

```
① 用户最新指令
② ARCO-产品设计规格.md（本工程唯一权威，v1.7）
③ 规格 §10 决策点中已裁决/默认生效的结论
④ .document/ 下的接口实测材料（数据事实的唯一来源）
⑤ GIMW 代码（auth/gateway/sync 的参考实现，可移植但不是规格）
⑥ GIGI 代码与 docs/superpowers/specs/（UI/主题/多账号/签名的参考实现）
```

---

## 2. 本工程内的材料

| 材料 | 何时读（触发场景） | 只看哪节 |
|---|---|---|
| **`ARCO-产品设计规格.md`** | 任何施工前；任何"这个功能怎么做"的问题 | §0 权威层级 · §10.0 决策状态 · §11.1 分期 · §12 施工准备；其余按主题定位 |
| `.task/START-HERE.md` | **每会话/每次压缩后第一件事** | 全部 |
| `.task/PITFALLS.md` | 动手前；以及踩到新坑时 | 全部（不长） |
| `.task/SUBAGENT_HANDBOOK.md` | 被派活的子代理开工前 | 全部 |
| `.task/任务清单-main.md` | 派发前查占用锁；每完成区块追加事件 | §2 占用锁 · §3 任务区块 |
| `.document/evidence/kv_capture/README.md` | 需要核对"某个字段当时是怎么测出来的" | 按结论编号定位；末尾有索引 |
| `.document/evidence/kv_capture/P1_game_records_menggong.bin` | 写指标单测 / 复算验收基准 | 用 `.agent_work/kv_capture/analyze.py` 解析 |
| `.document/evidence/ann-21900-season-raw.html` | 写赛季解析的**离线单测** | 全文（用它做输入） |

## 3. `.document/` 定点路由（🔴 别通读）

| 你的问题 | 读哪份 · 哪节 |
|---|---|
| 逐局记录 / 存档 kv 到底能拿到什么？窗口多长？ | `千星奇域-游玩记录与存档数据可得性.md` §1 §2 §3 §4 §9 §12 |
| 官方留存窗口几天？该多久同步一次？ | `千星奇域-存档留存窗口与启动频率策略.md` §2 §5 §7 |
| 鉴权链路（stoken / ltoken / ugc_token）怎么走？有什么坑？ | `LOG.md`「本轮踩到的两个坑」+ 规格 §12.3 |
| 收藏 / 热度 / 评分 / 趋势端点的字段定义？ | `D3-用户行为资产数据面.md` |
| 关卡详情 / 作者信息 / 公共统计字段？ | `D1-关卡数据面.md` |
| 评论 / 社交端点？ | `D2-评论社交数据面.md` |
| 某个端点是否存在过（全量普查）？ | `endpoint_census.md` · `endpoints_table.md` · `UGC_ENDPOINTS_UNPACKED.md` |
| PC 客户端（非网关）的接口？ | `PC_CLIENT_API.md` |

> ⚠️ **已知误标（读到时注意）**：`endpoint_census.md` 曾把 `cngf01-picture-download.yuanshen.com`
> 标成「关卡缩略图 CDN」——**不完整**，它同时是**头像 CDN**（规格 §2.7 已更正）。

## 4. 跨工程材料（🔴 只借"同一问题的成熟解法"，不得覆盖本工程决策）

| 材料 | 何时读 | 要点 |
|---|---|---|
| `D:\AndroidStudioProjects\GIMW\app\src\main\java\com\gimw\app\data\**` | 要写鉴权 / 网关 / protobuf / Room / 同步时 | **直接移植代码**；规格 §12.3 有映射表 |
| `D:\AndroidStudioProjects\GIGI\app\src\main\java\com\gigi\tcg\ui\theme\**` | 写主题 / 语义色时 | 固定色板 + `LocalSemanticColors`，**禁动态取色** |
| `D:\AndroidStudioProjects\GIGI\app\src\main\java\com\gigi\tcg\ui\{navigation,login,about}\**` | 写导航 / 登录墙 / 关于页时 | 骨架照抄，**去掉区服选择** |
| **`D:\AndroidStudioProjects\GIGI\docs\RELEASE-SIGNING.md`** | **做签名 / 打包 / 排签名报错时** | 本工程 §12.6 的母本（已真机验证） |
| `D:\AndroidStudioProjects\GIGI\docs\superpowers\specs\` | 想理解"为什么这么设计"时 | 只读设计依据 |
| `D:\AndroidStudioProjects\GIMW\.task\START-HERE.md` | 想看"长任务接续文件"的成熟范例时 | 本工程 START-HERE 的参照 |

## 5. Skill 路由（`D:\Agent\skill\`）

| skill | 何时读 |
|---|---|
| `task-execution` | 决定「派不派 / 怎么分档 / 怎么验收」时（**开工必读**） |
| `subagent-cli-ops` | 实际派发、判活、补派、选模型/通道时（**开工必读**） |
| `android-mcp` | 构建 APK、启停模拟器、adb 安装/点击/截图/dump/logcat 时 |
| `android-adb-testbed-tuning` | 要给真机做长期插电优化（ACC 充电上限等）时 | 
| `local-dev-env` | git push 到 github、Figma、真机代理/抓包时（**含本机红线**） |
| `workbuddy-share-transcript` | 要从分享链接接续别的 agent 的工作时 |
| `brainstorming` | ✅ **本工程设计已定稿，不再需要** |

## 6. 已作废 / 已推翻（🔴 读到不要采信）

| 结论 | 状态 |
|---|---|
| 「`f1` 不是性别/占位档枚举」 | ❌ **已作废**（规格 §2.7.2）：`900001` 男 / `900002` 女 / `900003` 官方默认 |
| 「无自定义头像时固定用占位·男」 | ❌ **已作废**：按 `f1` 三档选图 |
| 「服务端下发占位图」 | ❌ **已作废**：三张占位图是客户端静态资源，**必须内置** |
| 「米游社 uid = 游戏 uid」 | ❌ **已作废**：两套命名空间，无映射（规格 §C.7） |
| 「kv 结构是 `{键名, 当前值, 总值}`」 | ❌ **已作废**：第三位恒为常量 `"3"`，不参与计算 |
| 「赛季可三级兜底（官方/手动/推断）」 | ❌ **已作废**：只用官方公告（规格 §7.4） |
| 「未裁决项不得开工」 | ❌ **已作废**：改为三态分类，全部默认生效（规格 §10.0） |
