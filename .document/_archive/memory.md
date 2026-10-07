# 自动化：千星奇域 UGC 逐局流水每日轮询

## 执行方式（固定，勿改）
- 工作目录必须是 `C:\Users\oscur\WorkBuddy AI\2026-09-27-10-58-19\polling`
- Python：`C:\Users\oscur\.workbuddy-ai\binaries\python\versions\3.13.12\python.exe`
- 顺序：`poll_daily.py`（82 请求 / ~30 s）→ `analyze.py`（0 请求）
- 落盘：`.agent_work/polling/ugc_poll.db` + `raw/gr_<YYYYMMDD>.jsonl`；摘要追加 `polling/LOG.md`
- 只读；禁写端点；不改系统代理；不用内置 subagent

## 执行历史

### 2026-10-03 21:00（run#3）— 成功
- 鉴权正常（stoken 自 09-27 起第 6 天仍有效，无需扫码）
- 7 关有流水 / 33 条 / 新增 1 / 消失 2 / Σ = 1,691,368 s = 469.82 h
- **W 收窄至 [30.9181, 30.9356) 天（宽 ≈25 min）**，「整 31 天」假说被证伪
- 无需用户介入

### 参考基线
- run#0：2026-09-29 种子，7 关 / 38 条
- run#2：2026-10-02 02:00，7 关 / 34 条 / +5 / −2 / Σ=469.80 h，W ∈ [30.9181, 31.0987)

## 注意事项
- 若 `genAuthKey` rc≠0 / cookie 缺字段 ⇒ stoken 过期，必须让用户用米游社扫码重登刷新
  `.agent_work/stoken_cookies.txt`，**不得猜测或伪造凭据**
- 上界只能取「上限免疫」的消失事件（该关条数远未达任何上限，只能由时间窗解释）；
  保守起见脚本取的是免疫事件，若采信「13 条存在 ⇒ 12 条上限已证伪」上界可再收紧约 0.003 d
