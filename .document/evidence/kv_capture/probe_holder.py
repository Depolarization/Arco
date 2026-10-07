# -*- coding: utf-8 -*-
"""找「千星奇域默认占位头像」（f1=900003 对应的那张图）的直链。

思路：用户给的 user_info JSON（uid/nickname/avatar-URL）形态上像米游社的
用户资料接口。先验证「欧(221445043)→男头URL」「青柠檬(118234121)→女头URL」
能否被某个接口复现；能复现就用同一接口查 344751954 / 313928399 拿第三张图。

只读。
"""
import json
import os
import sys

import requests

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")

UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/120.0 Safari/537.36")

MALE = "a2411b4ea43592c9e8225b88a08c80da_8848621592773736386"
FEMALE = "9af264338c53b222754ed72b8a5190d7_7273255220510621943"

# GT：已知头像的用户
GT = {221445043: "欧(男头)", 118234121: "青柠檬(女头)",
      344751954: "杜蘅(900003)", 313928399: "火花花连线中~(900003)",
      261958214: "Oscuro(自定义)"}


def try_url(name, url, headers=None):
    try:
        r = requests.get(url, headers=headers or {"User-Agent": UA},
                         timeout=12, allow_redirects=True)
        txt = r.text[:600]
        print(f"\n--- {name} ---")
        print(f"  GET {url}")
        print(f"  http={r.status_code} ct={r.headers.get('Content-Type','')} "
              f"len={len(r.content)}")
        for uid, who in GT.items():
            if str(uid) in txt:
                print(f"  ★ 命中 uid {uid} ({who})")
        hit = [k for k in ("a2411b4e", "9af26433", "static-resource-v2",
                           "picture-download") if k in txt]
        if hit:
            print(f"  关键词: {hit}")
        print(f"  片段: {txt[:400]!r}")
        return r
    except Exception as e:
        print(f"\n--- {name} ---\n  ERR {type(e).__name__}: {e}")
        return None


def main():
    os.makedirs(OUT, exist_ok=True)

    cands = [
        ("bbs getUserFullInfo",
         "https://bbs-api.miyoushe.com/user/wapi/getUserFullInfo?uid=221445043"),
        ("bbs getUserInfo",
         "https://bbs-api.miyoushe.com/user/api/getUserInfo?uid=221445043"),
        ("takumi user api",
         "https://api-takumi.miyoushe.com/user/api/getUserInfo?uid=221445043"),
        ("bbs userInfo by uid list",
         "https://bbs-api.miyoushe.com/user/wapi/getUserInfo?uid=221445043"),
    ]
    for name, url in cands:
        try_url(name, url)

    # 顺便验证：已知两张占位图仍可下载
    print("\n" + "=" * 70)
    print("已知占位图连通性复核")
    print("=" * 70)
    for label, h in (("男", MALE), ("女", FEMALE)):
        u = f"https://fastcdn.mihoyo.com/static-resource-v2/2025/10/11/{h}.png"
        try:
            r = requests.get(u, headers={"User-Agent": UA}, timeout=12)
            print(f"  [{r.status_code}] {r.headers.get('Content-Type','')} "
                  f"{len(r.content):>7}B  占位·{label}")
        except Exception as e:
            print(f"  [ERR] {label}: {e}")


if __name__ == "__main__":
    main()
