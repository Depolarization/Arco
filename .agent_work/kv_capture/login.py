# -*- coding: utf-8 -*-
"""
只做登录并落盘 stoken 现场（不调业务接口）。
stoken 实测寿命 ≥5 天 ⇒ 之后任何探测脚本都能凭 session.json 自签 ugc_token，无需再扫码。

用法： python login.py
产物： session.json（含 stoken/mid/aid/uid/region）· qr.png · qr.html
🔴 session.json 含凭据，仅存本机，绝不上行、绝不入 git（见 .gitignore）
"""
import json
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from capture import (  # noqa
    DEVICE_ID, log, stage_qr, poll_qr, stage_token, HERE,
)

SESSION = os.path.join(HERE, "session.json")


def main():
    log(f"device_id={DEVICE_ID}")
    ticket, url_qr, png, html = stage_qr()
    log("=" * 60)
    log("请用米游社 App 扫 qr.png（或打开 qr.html）")
    log(f"二维码原文：{url_qr}")
    log("=" * 60)
    overall = time.time() + 20 * 60
    stoken = mid = aid = None
    while stoken is None:
        try:
            stoken, mid, aid = poll_qr(ticket, max_sec=180)
        except SystemExit as e:
            if "过期" not in str(e) or time.time() >= overall:
                raise
            log("[poll] 二维码过期，自动重建…")
            ticket, url_qr, png, html = stage_qr()
            log(f"[QR] 新码：{url_qr}")
    token, uid, region = stage_token(stoken, mid, aid)
    json.dump({"stoken": stoken, "mid": mid, "aid": aid,
               "uid": uid, "region": region,
               "savedAt": int(time.time())},
              open(SESSION, "w", encoding="utf-8"), ensure_ascii=False, indent=2)
    log(f"[session] 已落盘 {SESSION}（uid={uid} region={region}）")
    log("=== 登录完成，后续探测无需再扫码（stoken 有效 ≥5 天）===")


if __name__ == "__main__":
    main()
