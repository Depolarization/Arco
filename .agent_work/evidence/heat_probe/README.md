# 热度/详情页 链路实测证据索引

> 日期：2026-10-15 ｜ 任务：热度/推荐率采样 + 奇域详情页
> 🔴 本目录下的 `.json` 原始响应按工程既有约定**不入 git**（`.agent_work/**/*.json` 被 ignore）——
> 但**可完全再生产**：跑下面的复现命令即可重新生成。脚本与本文档已入库。

## 证据清单与复现方式

| 证据文件 | 内容 | 复现命令 | 关键实测值 |
|---|---|---|---|
| `level_detail_anon_20261015.json` | 免登录关卡详情 | `python .agent_work/kv_capture/probe_heat_anon.py` | `retcode=0`、5613 B、`hot_score="2860"`、`good_rate="68%"`、`limit_play_num 4/8` |
| `developer_info_anon_20261015.json` | 免登录更新日志 | `python .agent_work/kv_capture/probe_developer_info.py` | `update_list` 5 条、`latest_update.version="3.21"`、**`content` 为空串** |
| `reply_list_anon_20261015.json` | 免登录评论第 1 页 | `python .agent_work/kv_capture/probe_reply_list.py` | `retcode=0`、23339 B、`total=2257`、本页 20 条、`cursor.next="20" has_more=true` |

> `probe_developer_info.py` 由 `probe_heat_anon.py` 改 `api_name` 即可（本目录生成时用的即该变体）。

## 三条决定性结论（2026-10-15 实测）

1. **`level/full/info` 的 `level_detail` 完全免登录** —— 无任何 Cookie，仅 `Referer` + `x-rpc-*` 头即 `retcode=0`。
 ⇒ 热度当前值（`hot_score`）+ 推荐率（`good_rate`）**无需凭据即可拉取**，GH Actions 每日采样因此可行。
2. **`reply/list` 评论免登录** —— `uid="0"` 即可，`total=2257`。
 ⇒ 详情页评论区不依赖登录态。
3. **游戏内 ugc-api 必需 `ugc_token`** —— 免 token 直连返回 `UGC_ERROR_UGC_TOKEN_INVALID`。
 ⇒ 热度/评论走**米游社 web 域**，不走 ugc-api。

## 字段面速查（与 GIMW 的差异，以本实测为准）

| 项 | 本工程实测 | GIMW 模型 | 影响 |
|---|---|---|---|
| 评论点赞字段 | `reply_stat.like_count` | `like_num` | 解析时按实测 |
| 评论子回复 | `sub_replies[]`（首条给 2 条，疑官方预览） | 完整楼中楼需再拉 | UI 必须标「非全量」 |
| `hot_score` / `good_rate` | 均为**字符串**（`"2860"` / `"68%"`），无数据时字面量 `"--"` | — | 解析 + `"--"`→null 不补 0 |
| 更新日志 content | **空串** `""` | — | 空串≠null，UI 需兼容 |
| 创作者中心 `get_stage_detail` | 非作者 `retcode=10010001` | 仅作者 | ⇒ 「总热度」官方字段**不可用**，已裁决不做 |

## 跨会话注意

- 若上述 json 被清掉，**不要当「链路坏了」**——按表内命令重新生成即可（接口无凭据依赖）。
- 复现前确认本机能访问 `bbs-api.miyoushe.com`。
