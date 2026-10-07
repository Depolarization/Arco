# CMT-PROBE — 评论体系探针

status: done

- 任务：验证 `bbs-api.miyoushe.com/community/ugc_community` 评论/点赞 API（只读打通 + 游标翻页 + 写端点边界）
- 脚本：`.agent_work/cmt_probe.py`（step1/step2/step3 分段可跑）
- 解释器：`C:/Users/oscur/.workbuddy-ai/binaries/python/versions/3.13.12/python.exe` + requests 2.34.2
  （该解释器原无 requests，已 `pip install --user` 装入用户目录；`.workbuddy-ai/**` 本体未改动）
- 凭证：`.agent_work/qr_cookies.txt`（扫码 cookie，日志只打印前 40 字符）
- 目标对象：uid=261958214 region=cn_gf01 level=24356922817（备用 28651890113）
- 改前闸门：`.task/evidence/CMT-PROBE_pre.md5`（comment_probe.py / UGC_CAPABILITY.md）

## Step1 只读端点（done）

| 端点 | 方法 | HTTP | retcode | 备注 |
|---|---|---|---|---|
| /web/api/reply/list | POST | 200 | **0** | 12 条 / total=12 / cursor.has_more=false；canonical 一击命中 |
| /web/api/level/detail | GET | 200 | 0 | 参数 {level_id, region, game_uid} + lang |
| /web/api/level/reply/sub_replies | POST | 200 | 0 | 需 `parent_reply_id` + `cursor{next,size,sort_type:SORT_TYPE_FLOOR_DESC}`（sub_reply_id 会 -1000430 参数无效） |
| /web/api/reply/detail | GET | 200 | 0 | 需 reply_id + level_id + region + uid（仅 reply_id 会 -1000430） |
| /web/api/level/reply/report/reason | GET | 200 | 0 | 直接可用 |
| /web/api/global_config | GET | 200 | 0 | 直接可用 |
| （补充）/web/api/reply/report/reason | GET | 404 | - | 此路径在本 host 不存在（404 page not found） |

- reply/list 响应 data keys：can_reply / user_play_time / my_reply / reply_list / total / cursor
- 首条评论字段：user_info, level_id, reply_id, is_recommend, content, is_owner, created_at,
  client_ip, floor_id, f_reply_id, r_user, sub_replies, self_operation, reply_stat
- 原始响应落盘：`.agent_work/cmt_raw/*.json`
- 关键请求头：x-rpc-client_type=4 / x-rpc-device_id=<已复用既有 UUID> / x-rpc-game_env="" /
  Accept-Encoding: identity / S.trust_env=False / Cookie 整行

## Step2 翻页验证（done）

| run | level | cursor.size | 页数 | 结果 |
|---|---|---|---|---|
| main | 24356922817 | 15 | 1 | 12 条一页取完，has_more=false（total=12 < 15 正常） |
| alt | 28651890113 | 15 | 1 | 该关卡无评论（total=0） |
| main_s10 | 24356922817 | **10** | **2** | p1=10条 has_more=true next="3"；p2=2条 has_more=false |

- **去重结论：跨 2 页共取回 12 条，unique=12，duplicates=0** ⇒ 游标 `next` 有效、可连续翻页
- 单页实收 12 条（size=15 请求）⇒ 推翻旧判断「服务端硬上限 10 条」
- 数据集仅此 2 个关卡（另一关卡 0 评论）⇒ 无法在更大数据集上继续翻页
- 详情：`.agent_work/cmt_paging.json`（含每页 reply_id 全列表 + 逐页原始响应 `cmt_raw/reply_list_*_p*.json`）

## Step3 写端点边界（done，无真实数据产生）

| 请求 | 载荷 | retcode | message | produced_real_data |
|---|---|---|---|---|
| POST /web/api/reply/like | reply_id="0", operation=1 | -1000430 | 参数无效 | false |
| POST /web/api/reply/like | reply_id="9999999999999999999"（格式合法但绝不存在） | **-4702404** | **评价不存在** | false |
| POST /web/api/reply/post | content="", reply_id="0" | -1000430 | 参数无效 | false |
| POST /web/api/subreply/post | content="", parent/sub="0" | -1000430 | 参数无效 | false |

- 诊断价值：like 用「格式合法假 ID」穿过参数校验层、命中业务层「评价不存在」
  ⇒ reply/like 参数名 {reply_id, operation, level_id, uid, region} 形状正确（bundle 原文一致）
- reply_id="0" 直接在参数校验层被拦（-1000430 参数无效，通用校验错误码）
- reply/post 红线内不做进一步逼近，仅有参数校验层拦截证据（bundle 实参 + 空载荷被拒）
- 全程未发送非空 content、未点赞任何真实评论、未调用 delete

## 收尾

- 结构化结果：`.agent_work/cmt_result.json`
- 原始响应：`.agent_work/cmt_raw/*.json`（13 个）
- 翻页明细：`.agent_work/cmt_paging.json`
