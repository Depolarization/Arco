# SORT-PROBE — 评论「任意排序」能力探针

status: done

- 任务：实测「客户端能否实现任意排序（热度 / 时间…）」——千星奇域聚合 App 的核心产品前提
- 脚本：`.agent_work/sort_probe.py`（`all` / `step1` / `step2` / `step3` / `analyze` 分段可跑）
- 解释器：`C:/Users/oscur/.workbuddy-ai/binaries/python/versions/3.13.12/python.exe`
- 凭证：`.agent_work/qr_cookies.txt`（日志与报告只出现前 40 字符，实测未泄漏第 41 字符及之后）
- 对象：uid=261958214 region=cn_gf01 level=24356922817（total=12 条评论）
- 改前闸门：`.task/evidence/SORT-PROBE_pre.md5`（UGC_CAPABILITY.md / CMT_RISK_ASSESSMENT.md / cmt_raw/reply_list_main_p1.json）
- 红线遵守：全程只 POST `/web/api/reply/list`（只读）；无 like / post / delete；串行间隔 0.6s

## Step1 sort_type 穷举（done）

- 21 个候选（2 前端已证 + 16 命名推测 + 3 边界对照），同一关卡、`size=15`、`next=""`
- 结果：**retcode==0 仅 3 个**（HOT / FLOOR_DESC / FLOOR_ASC）；16 个 `-502`；2 个 `-1000430 参数无效`
- 错误码分层：空串与缺键 → `-1000430 参数无效`（参数校验层拦下）；
  非空未知串 → `-502 Something went wrong...please retry later`（穿过校验层后在业务层炸）
- 原始响应 21 份：`.agent_work/sort_raw/sort_s1_*.json`

## Step2 顺序差异分析（done）

| sort_type | retcode | n | 实际排序依据 | 判定 |
|---|---|---|---|---|
| SORT_TYPE_HOT | 0 | 12 | like_count 降序(nonstrict) | 与热序逐位一致 ⇒ 即默认序 |
| SORT_TYPE_FLOOR_DESC | 0 | **9** | created_at 降序(strict) + floor_id 降序(strict) | **★ 真时间倒序**（最新在前） |
| SORT_TYPE_FLOOR_ASC | 0 | 9 | 同上，与 FLOOR_DESC **完全同序** | 升序未生效 / 被忽略 |
| 其余 18 个候选 | 非 0 | 0 | — | 服务端拒绝 |

- **无任何候选产生「同 12 条、顺序不同」的全集重排** ⇒ 服务端不存在第二种全集排序
- ★★★ 重大发现：`SORT_TYPE_FLOOR_DESC` 给出**严格时间倒序**（最新在前）——前端 bundle 里有此枚举，
  但网页端 UI 未暴露；**但只返回 9/12 条，丢失的恰是 like_count>0 的 3 条**（floor 2/7/10）
  ⇒ 该枚举只覆盖「未获赞」子集，不能作为唯一数据源
- 副产品：服务端 `cursor.sort_type` **永远回显 `SORT_TYPE_FLOOR_DESC`**（即使请求发的是 HOT）

## Step3 客户端排序可行性 + Q1/Q2/Q3（done）

- 一次 `size=15` 取回全量 12 条，纯本地 6 种排序全部成功（6×12 条完整序列已落盘）
- Q1：最新 3 条在热序中位于第 **4 / 5 / 3** 位；最旧 3 条位于第 **12 / 1 / 11** 位
  ⇒ 热序既非正序也非倒序，最新真实评论被埋没，**痛点实测成立**
- Q2：早 3 条均赞 2.33、近 3 条均赞 0.67，`ratio=(近+1)/(早+1)=0.500` → 判定**高开低走**
  （临界命中，阈值与伪代码已写入报告）
- Q3：**翻页口径是致命坑**
  - 变体 A（`next` 与 `sort_type` 均跟随服务端回显）：12/12 unique、0 重复 ✓
  - 变体 B（每页钉死 `SORT_TYPE_HOT`）：**死循环** —— next 停在 "5"，第 2 页起返回同一批 5 条，
    仅覆盖 8/12，重复 32 条，4 条评论永远取不到 ✗
  - 变体 A 虽无重复，但拼接序列 = 第1页热序 + 第2/3页楼层倒序 ⇒ **跨页顺序不自洽，必须本地重排**
- 类型坑：`like_count` / `reply_count` 在 JSON 中是**字符串**，`int()` 缺失会导致 "10" < "9" 的错排

## 收尾

- 结构化结果：`.agent_work/sort_result.json`（step1 21 候选 + step2 21 行 + step3 全量）
- 原始响应：`.agent_work/sort_raw/*.json`（54 份）
- 核心交付：`.agent_work/SORT_CAPABILITY.md`
