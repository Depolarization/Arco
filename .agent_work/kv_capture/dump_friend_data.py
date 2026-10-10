# -*- coding: utf-8 -*-
"""导出「好友」端点① ② 的真实返回数据（含 uid → 千星昵称 解析），供用户判断存疑语义。

① levels/friend_rate            —— uid 列表 + f2
② levels/trend/user_friend_trend —— 日期 → 好友 uid + f2/f5/f7
（昵称用 creator/home_info 的 f1=uid 解析；这是他人 PII，仅供本地判断用）
"""
import gzip
import json
import os
import sys
import time
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import LEVEL_MENGGONG, gw, rd_varint, st, stage_token, vt  # noqa: E402

import requests  # noqa: E402

requests.packages.urllib3.disable_warnings()
L = LEVEL_MENGGONG
MY_UID = 261958214


def dec(b):
    if b[:2] == b"\x1f\x8b":
        return gzip.decompress(b)
    try:
        return zlib.decompress(b)
    except Exception:
        return b


def fields(buf):
    out, i, n = [], 0, len(buf)
    while i < n:
        try:
            key, i = rd_varint(buf, i)
        except Exception:
            break
        f, wt = key >> 3, key & 7
        if wt == 0:
            v, i = rd_varint(buf, i); out.append((f, v, None))
        elif wt == 1:
            out.append((f, None, buf[i:i + 8])); i += 8
        elif wt == 5:
            out.append((f, None, buf[i:i + 4])); i += 4
        elif wt == 2:
            ln, i = rd_varint(buf, i); out.append((f, None, buf[i:i + ln])); i += ln
        else:
            break
    return out


def fv(buf, fno):
    for f, v, _ in fields(buf):
        if f == fno and v is not None:
            return v
    return None


def fb(buf, fno):
    for f, v, b in fields(buf):
        if f == fno and b is not None:
            return b
    return None


def home_info(uid, token, region):
    """creator/home_info: f1 = uid → 千星昵称 f4.f3"""
    try:
        r = gw("creator/home_info", vt(1, uid), token, str(MY_UID), region)
        raw = dec(r.content)
        f4 = fb(raw, 4)
        if not f4:
            return None
        return fb(f4, 3).decode("utf-8", "replace") if fb(f4, 3) else None
    except Exception:
        return None


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))

    # ---------- ① friend_rate ----------
    r = gw("levels/friend_rate", vt(1, L) + st(2, "zh-cn") + vt(4, L), token, uid, region)
    raw = dec(r.content)
    fr = []
    f4 = fb(raw, 4)
    if f4:
        for f, v, b in fields(f4):
            if f != 1 or not b:
                continue
            inner = fb(b, 1)
            u = fv(inner, 1) if inner else None
            val = fv(b, 2)
            if u:
                fr.append((u, val))
    print("① friend_rate  共 %d 条" % len(fr))

    # ---------- ② user_friend_trend ----------
    trend = []
    for page in (1, 2):
        r2 = gw("levels/trend/user_friend_trend",
                vt(1, L) + st(2, "zh-cn") + vt(4, page) + vt(5, 10) + st(7, "1"),
                token, uid, region)
        blk = fb(dec(r2.content), 4)
        if not blk:
            continue
        for f, v, b in fields(blk):
            if f != 2 or not b:
                continue
            date = None
            rows = []
            for f2, v2, b2 in fields(b):
                if f2 == 1 and b2:
                    date = b2.decode("utf-8", "replace")
                if f2 == 2 and b2:
                    u = fv(fb(b2, 1), 1)
                    rows.append((u, fv(b2, 2), fv(b2, 5), fv(b2, 7)))
            if date:
                trend.append((date, rows))
    print("② user_friend_trend  共 %d 天" % len(trend))

    # ---------- 昵称解析 ----------
    all_uids = sorted({u for u, _ in fr} | {u for _, rows in trend for u, *_ in rows if u})
    print("待解析 uid 数 = %d" % len(all_uids))
    names = {}
    for u in all_uids:
        names[u] = home_info(u, token, region)
        time.sleep(0.35)

    print()
    print("=== ① friend_rate（uid / 昵称 / f2）===")
    for u, val in sorted(fr, key=lambda x: (x[1] if x[1] is not None else -1)):
        print("  %-10s %-22s f2=%s" % (u, names.get(u) or "(无千星昵称)", val))

    print()
    print("=== ② user_friend_trend（日期 → 好友 / f2 / f5 / f7）===")
    for date, rows in sorted(trend, key=lambda x: x[0]):
        for u, v2, v5, v7 in rows:
            print("  %s  %-10s %-22s f2=%s f5=%s f7=%s"
                  % (date, u, names.get(u) or "(无千星昵称)", v2, v5, v7))

    json.dump({"friend_rate": [[u, names.get(u), v] for u, v in fr],
               "friend_trend": [[d, [[u, names.get(u), v2, v5, v7] for u, v2, v5, v7 in rows]]
                                for d, rows in trend]},
              open(os.path.join(HERE, "out", "friend_dump.json"), "w", encoding="utf-8"),
              ensure_ascii=False, indent=1)
    print()
    print("已落盘 out/friend_dump.json")


if __name__ == "__main__":
    main()
