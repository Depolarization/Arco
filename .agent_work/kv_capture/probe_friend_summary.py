# -*- coding: utf-8 -*-
"""汇总「好友」三端点的可量化信息（修正版）。

① levels/friend_rate            —— 玩过该关的好友 uid 列表（结构：f4 → 重复 f1 → {f1={f1=uid}, f2=val}）
② levels/trend/user_friend_trend —— 按天：哪些好友哪天玩过（f4=页码, f5=每页天数）
③ 米游社 playing_friend          —— 正在游玩该关的好友（uid/avatar/nickname）+ total
"""
import gzip
import json
import os
import sys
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


def first_varint(buf, fno):
    for f, v, _ in fields(buf):
        if f == fno and v is not None:
            return v
    return None


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))

    # ---------- ① friend_rate ----------
    r = gw("levels/friend_rate", vt(1, L) + st(2, "zh-cn") + vt(4, L), token, uid, region)
    raw = dec(r.content)
    print("① levels/friend_rate   http=%s len=%d" % (r.status_code, len(raw)))
    pairs = []
    for f, v, b in fields(raw):
        if f != 4 or not b:
            continue
        for f2, v2, b2 in fields(b):          # 重复的 f1
            if f2 != 1 or not b2:
                continue
            fu = first_varint(b2, 1)           # f1 = {f1 = uid}
            inner_uid = first_varint(fields(b2)[0][2], 1) if fields(b2) and fields(b2)[0][2] else None
            val = first_varint(b2, 2)
            pairs.append((fu, inner_uid, val))
    uids = [p[0] or p[1] for p in pairs]
    print("   好友 uid 个数 = %d" % len(uids))
    print("   uid 列表 = %s" % uids)
    print("   含我自己(%d)? %s" % (MY_UID, MY_UID in uids))
    dist = {}
    for _, _, v in pairs:
        dist[v] = dist.get(v, 0) + 1
    print("   f2 取值分布 = %s" % dist)

    # ---------- ② user_friend_trend ----------
    print()
    print("② levels/trend/user_friend_trend（翻到空页为止，f5=10）")
    dates, per_date, all_uids = [], {}, set()
    for page in range(1, 12):
        r2 = gw("levels/trend/user_friend_trend",
                vt(1, L) + st(2, "zh-cn") + vt(4, page) + vt(5, 10) + st(7, "1"),
                token, uid, region)
        f2s = fields(dec(r2.content))
        block = next((b for f, v, b in f2s if f == 4 and b), None)
        got = 0
        if block:
            for f, v, b in fields(block):
                if f != 2 or not b:
                    continue
                date, fr = None, []
                for f2, v2, b2 in fields(b):
                    if f2 == 1 and b2:
                        date = b2.decode("utf-8", "replace")
                    if f2 == 2 and b2:
                        for f3, v3, b3 in fields(b2):
                            if f3 == 1 and b3:
                                u = first_varint(b3, 1)
                                if u:
                                    fr.append(u)
                if date:
                    dates.append(date); per_date[date] = len(fr)
                    all_uids.update(str(x) for x in fr); got += 1
        print("   page %-2d 新增日期 %d（累计 %d）" % (page, got, len(dates)))
        if got == 0:
            break
    if dates:
        print("   日期跨度 = %s ~ %s（共 %d 天）" % (min(dates), max(dates), len(dates)))
        print("   去重好友 uid 数 = %d" % len(all_uids))
        print("   含我自己? %s" % (str(MY_UID) in all_uids))
        print("   逐日好友数 = %s" % dict(sorted(per_date.items())))

    # ---------- ③ playing_friend ----------
    print()
    print("③ 米游社 level/full/info api_name=playing_friend")
    c = json.load(open(r"D:\Agent\session\rank-capture-20261009\creds.json", encoding="utf-8"))
    raw_h = c["headers"]
    ck = [v for k, v in raw_h.items() if k.lower() == "cookie"][0]
    h = {"Content-Type": "application/json", "Accept-Encoding": "identity", "x-rpc-language": "zh-cn",
         "x-rpc-client_type": raw_h.get("x-rpc_client_type", "2"),
         "x-rpc_app_version": raw_h.get("x-rpc_app_version", "2.115.0"),
         "x-rpc-device_id": raw_h.get("x-rpc-device_id", ""), "x-rpc-game_env": "",
         "x-rpc-hoyolink_client_type": "2", "User-Agent": "Mozilla/5.0", "cookie": ck,
         "Referer": "https://www.miyoushe.com/"}
    s = requests.Session(); s.trust_env = False
    j = s.post("https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info",
               headers=h, json={"region": "cn_gf01", "level_id": str(L), "uid": str(MY_UID),
                                "agg_req_list": [{"api_name": "playing_friend"}]}, timeout=25).json()
    pf = (((j.get("data") or {}).get("resp_map") or {}).get("playing_friend") or {}).get("data") or {}
    resp = pf.get("get_playing_friend_response") or {}
    infos = resp.get("user_infos") or []
    print("   total = %s ｜ 本次返回 %d 条 ｜ 字段 = %s"
          % (resp.get("total"), len(infos), list(infos[0].keys()) if infos else "无"))
    for it in infos:
        print("     uid=%-10s %s" % (it.get("uid"), it.get("nickname")))


if __name__ == "__main__":
    main()
