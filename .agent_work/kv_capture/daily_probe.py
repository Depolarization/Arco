# -*- coding: utf-8 -*-
"""M7 任务 B · stoken「滑动续期 vs 绝对 TTL」每日只读探测。

链路（与 App 的 S0 同源、纯只读）：
  session.json(stoken) -> stage_token 重签 ugc_token -> 一次 play_time 网关调用

记录：
  stoken_watch.csv（原始逐日数据；.gitignore 已排除 csv）
  stoken_watch.md （由 csv 重建的结论文档，可入库）
  watch.log（详细运行日志，.gitignore 已排除；stage_token 的输出全部收进这里）

🔴 纪律：
  - 只持久化 rc / 失败阶段 / HTTP 码 / 脱敏后的错误标记，绝不写 stoken、authkey、
    ugc_token、cookie、官方 JSON 原文；
  - 连续成功未满 7 天禁止下结论；任何时候不写「可永久保活」。

用法：python daily_probe.py        # 由 Windows 计划任务每日触发
"""
import contextlib
import csv
import json
import os
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

SESSION = os.path.join(HERE, "session.json")
CSV_PATH = os.path.join(HERE, "stoken_watch.csv")
MD_PATH = os.path.join(HERE, "stoken_watch.md")
LOG_PATH = os.path.join(HERE, "watch.log")

# 失败阶段标记（稳定枚举，不含任何原始内容）
STAGE_DERIVE = "derive_failed"
STAGE_GATEWAY = "gateway_failed"
STAGE_OK = "ok"


def sanitize_marker(msg):
    """网关 message -> 脱敏标记。只保留可安全留存的信号名。"""
    if msg is None:
        return "no_message"
    if msg == "success":
        return "success"
    if "UGC_TOKEN_INVALID" in msg:
        return "UGC_TOKEN_INVALID"
    return "other_error"


def probe_once():
    """跑一次完整探测，返回 (rc, stage, http_code, marker, age_days)。"""
    sess = json.load(open(SESSION, encoding="utf-8"))
    age_days = round((time.time() - int(sess.get("savedAt", 0))) / 86400, 2)

    # 延迟导入：capture.py 导入即产生输出，统一收进 watch.log
    from capture import stage_token, gw, packed, st, parse, looks_text, LEVEL_MENGGONG

    try:
        token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    except Exception:
        # SystemExit/HTTP 错误等：只记阶段，消息里可能含 authkey/JSON，绝不外留
        return 1, STAGE_DERIVE, "", "derive_error", age_days

    body = packed(1, [LEVEL_MENGGONG]) + st(2, "zh-cn") + st(4, "Watch")
    try:
        r = gw("levels/play_time", body, token, uid, region)
        msg = None
        try:
            for f, wt, v in parse(r.content):
                if f == 2 and wt == 2:
                    msg = looks_text(v)
        except Exception:
            pass
        marker = sanitize_marker(msg)
        ok = r.status_code == 200 and msg == "success"
        if ok:
            return 0, STAGE_OK, r.status_code, "success", age_days
        return 1, STAGE_GATEWAY, r.status_code, marker, age_days
    except Exception:
        return 1, STAGE_GATEWAY, "", "network_error", age_days


def append_row(row):
    exists = os.path.exists(CSV_PATH)
    with open(CSV_PATH, "a", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        if not exists:
            w.writerow(["date", "stoken_age_days", "rc", "stage", "http", "marker"])
        w.writerow(row)


def read_rows():
    if not os.path.exists(CSV_PATH):
        return []
    with open(CSV_PATH, encoding="utf-8") as f:
        return list(csv.DictReader(f))


def render_md(rows):
    total = len(rows)
    ok_streak = 0
    for r in reversed(rows):
        if r["rc"] == "0":
            ok_streak += 1
        else:
            break
    fails = [r for r in rows if r["rc"] != "0"]

    if fails:
        f0 = fails[0]
        verdict = (
            f"⚠️ 首次失败：{f0['date']}（stoken 已存活 {f0['stoken_age_days']} 天，"
            f"阶段 {f0['stage']}/{f0['marker']}）。需重新扫码取新 stoken 后另起观测，"
            "若多次重签都在【相同存活天数】失败 ⇒ 倾向绝对 TTL；数据不足，禁止结论。"
        )
    elif ok_streak >= 7:
        verdict = (
            f"🟡 连续 {ok_streak} 天每日重签+调用均 rc=0 ⇒ **倾向滑动续期**（用一次续一次）。"
            "仍非官方承诺，观测继续；任何一次失败都可能推翻本判断。"
        )
    else:
        verdict = (
            f"⏳ 观测中：连续成功 {ok_streak} 天，需 ≥7 天全 rc=0 才可做滑动续期的倾向性判断。"
            "证据不足，禁止下结论。"
        )

    lines = [
        "# stoken 寿命每日观测（M7 任务 B）",
        "",
        "> 目标：判定 stoken 是**滑动续期**（每日使用即续期）还是**绝对 TTL**（固定天数后失效，必须重扫）。",
        "> 方法：每日由 `daily_probe.py` 用既有 stoken 纯服务端重签 ugc_token 并做一次只读调用。",
        "> 🔴 原始凭据不落盘、不入库、不进云；本表只有 rc 与脱敏标记。",
        "",
        f"**当前判断：{verdict}**",
        "",
        "| 日期 | stoken 存活(天) | rc | 阶段 | HTTP | 标记 |",
        "|---|---|---|---|---|---|",
    ]
    for r in rows:
        lines.append(
            f"| {r['date']} | {r['stoken_age_days']} | {r['rc']} "
            f"| {r['stage']} | {r['http']} | {r['marker']} |"
        )
    open(MD_PATH, "w", encoding="utf-8", newline="\n").write("\n".join(lines) + "\n")


def main():
    os.makedirs(os.path.dirname(LOG_PATH), exist_ok=True)
    # capture / stage_token 的全部输出收进日志，stdout 只留一行摘要
    with open(LOG_PATH, "a", encoding="utf-8") as logf, \
            contextlib.redirect_stdout(logf), contextlib.redirect_stderr(logf):
        logf.write("\n===== run at %s =====\n" % time.strftime("%Y-%m-%d %H:%M:%S"))
        rc, stage, http, marker, age = probe_once()
        today = time.strftime("%Y-%m-%d")
        append_row([today, age, rc, stage, http, marker])
        render_md(read_rows())
    print("%s rc=%d stage=%s marker=%s age=%sd" % (today, rc, stage, marker, age))


if __name__ == "__main__":
    main()
