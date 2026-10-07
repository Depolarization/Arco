# -*- coding: utf-8 -*-
"""千星奇域头像取证：creator/home_info 是否给千星头像 + hash 如何拼 URL。

前置：session.json（login.py 产出，stoken 寿命 >=5 天）。
只读：本脚本只发 GET/POST 读请求，绝不发写请求。
"""
import json
import os
import sys

import requests

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import (OUT, as_signed, dump_pb, gw, log, parse,  # noqa: E402
                     stage_token, st, varint, vt)

AVATAR_CDN = "cngf01-picture-download.yuanshen.com"
PLACEHOLDER_MALE = ("https://fastcdn.mihoyo.com/static-resource-v2/2025/10/11/"
                    "a2411b4ea43592c9e8225b88a08c80da_8848621592773736386.png")
PLACEHOLDER_FEMALE = ("https://fastcdn.mihoyo.com/static-resource-v2/2025/10/11/"
                      "9af264338c53b222754ed72b8a5190d7_7273255220510621943.png")

# 读语料里出现过的几个 uid（含我自己）
TARGETS = [
    (261958214, "我自己"),
    (124330981, "轰鸣木桩作者"),
    (108689284, "饭团Fine"),
    (312162743, "愚龙众第四席"),
]


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    log(f"[auth] token len={len(token)} uid={uid} region={region}")

    rows = []
    for target_uid, who in TARGETS:
        body = vt(1, target_uid) + st(2, "zh-cn")
        r = gw("creator/home_info", body, token, uid, region)
        raw = r.content
        name = f"A_avatar_{target_uid}"
        open(os.path.join(OUT, name + ".bin"), "wb").write(raw)
        with open(os.path.join(OUT, name + ".txt"), "w", encoding="utf-8") as f:
            f.write(f"### creator/home_info f1={target_uid} ({who})\n"
                    f"req_hex={body.hex()}\nhttp={r.status_code} bytes={len(raw)}\n\n")
            f.write("\n".join(dump_pb(raw)))
        log(f"[{name}] http={r.status_code} bytes={len(raw)}")

        top = sub(raw)
        rec = {"uid": target_uid, "who": who, "bytes": len(raw)}
        for f, wt, v in top:
            if f == 1 and wt == 2:
                rec["status"] = v.decode("utf-8", "replace")
            elif f == 4 and wt == 2:
                # f4 = { f1=uid, f3=昵称, f4=头像块(nested), f5=计数 }
                prof = {}
                for g, w2, x in sub(v):
                    if g == 1 and w2 == 0:
                        prof["resp_uid"] = as_signed(x)
                    elif g == 3 and w2 == 2:
                        prof["nickname"] = x.decode("utf-8", "replace")
                    elif g == 4 and w2 == 2:
                        av = {}
                        for h, w3, y in sub(x):
                            if w3 == 0:
                                av[f"f{h}"] = as_signed(y)
                            elif w3 == 2:
                                av[f"f{h}"] = y.decode("utf-8", "replace")
                        prof["avatar"] = av
                        prof["avatar_hex"] = x.hex()
                    elif g == 5 and w2 == 0:
                        prof["count_f5"] = as_signed(x)
                rec["profile"] = prof
            else:
                rec.setdefault("other", []).append((f, wt))
        rows.append(rec)

    print("\n" + "=" * 78)
    print("creator/home_info 逐 uid 结果")
    print("=" * 78)
    for rec in rows:
        p = rec.get("profile") or {}
        print(f"\nuid={rec['uid']} ({rec['who']})  bytes={rec['bytes']} "
              f"status={rec.get('status')}")
        print(f"  昵称        = {p.get('nickname')!r}")
        print(f"  count(f5)   = {p.get('count_f5')}")
        av = p.get("avatar")
        if av:
            print(f"  头像块      = {av}")
            print(f"  原图 key    = {av.get('f4')}")
            print(f"  缩略图 key  = {av.get('f5')}")
        else:
            print("  头像块      = ❌ 无（该用户未设置自定义头像 ⇒ UI 用占位头像）")
        if rec.get("other"):
            print(f"  其它字段     = {rec['other']}")

    # ---- 头像 URL 拼装实验 ----
    print("\n" + "=" * 78)
    print("头像 URL 拼装实验（假设 URL = https://<cdn>/<key>）")
    print("=" * 78)
    cand = []
    for rec in rows:
        p = rec.get("profile") or {}
        av = p.get("avatar") or {}
        for key, label in (("f5", "缩略图(_thn)"), ("f4", "原图")):
            h = av.get(key)
            if isinstance(h, str) and len(h) > 40:
                cand.append((f"{rec['who']} uid={rec['uid']} {label}",
                             f"https://{AVATAR_CDN}/{h}"))
    for who, url in cand:
        try:
            rr = requests.get(url, timeout=15, allow_redirects=True,
                              headers={"User-Agent": "Arco/0.1 (Android; read-only)"})
            print(f"  [{rr.status_code}] {rr.headers.get('Content-Type',''):<14}"
                  f" {len(rr.content):>8}B  {who}")
        except Exception as e:
            print(f"  [ERR] {who}: {e}")
        print(f"        {url}")

    print("\n" + "=" * 78)
    print("用户提供的占位头像 URL 连通性")
    print("=" * 78)
    for label, url in (("占位男头", PLACEHOLDER_MALE), ("占位女头", PLACEHOLDER_FEMALE)):
        try:
            rr = requests.get(url, timeout=15,
                              headers={"User-Agent": "Arco/0.1 (Android; read-only)"})
            print(f"  [{rr.status_code}] {rr.headers.get('Content-Type','')} "
                  f"{len(rr.content)}B  {label}")
        except Exception as e:
            print(f"  [ERR] {label}: {e}")


if __name__ == "__main__":
    main()
