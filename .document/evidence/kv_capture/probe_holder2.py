# -*- coding: utf-8 -*-
"""尝试用米游社社区接口拿「uid → 头像 URL」，验证能否复现用户给的男/女占位图。

若能复现 欧(221445043)→男头URL、青柠檬(118234121)→女头URL，
就用同一接口查 344751954 / 313928399 拿「默认占位头像」直链。
只读。
"""
import hashlib
import json
import os
import random
import string
import time

import requests

HERE = os.path.dirname(os.path.abspath(__file__))
UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
      "(KHTML, like Gecko) Chrome/120.0 Safari/537.36")

SALT_CT2 = "rtvTthKxEyreVXQCnhluFgLXPOFKPHlA"   # App
SALT_CT5 = "xV8v4Qu54lUKrEYFZkJhB8cuOh9Asafs"   # Web
SALT_CT4 = "xV8v4Qu54lUKrEYFZkJhB8cuOh9Asafs"   # 部分实现也用这个

TARGETS = {221445043: "欧(男头)", 118234121: "青柠檬(女头)",
           344751954: "杜蘅(900003)", 313928399: "火花花连线中~(900003)"}


def ds(salt):
    t = str(int(time.time()))
    r = "".join(random.choices(string.ascii_letters + string.digits, k=6))
    c = hashlib.md5(f"salt={salt}&t={t}&r={r}".encode()).hexdigest()
    return f"{t},{r},{c}"


def headers(ct, appver, salt):
    return {
        "User-Agent": UA,
        "Accept": "application/json",
        "x-rpc-app_version": appver,
        "x-rpc-client_type": str(ct),
        "x-rpc-device_id": "cb2f4b6a1f0e4b0d9d3d3a1e2f3b4c5d",
        "x-rpc-device_name": "PC",
        "x-rpc-sys_version": "10",
        "x-rpc-channel": "miyousheluodi",
        "x-rpc-lang": "zh-cn",
        "x-rpc-language": "zh-cn",
        "DS": ds(salt),
    }


COMBOS = [
    ("bbs getUserFullInfo ct2", 2, "2.71.1", SALT_CT2,
     "https://bbs-api.miyoushe.com/user/wapi/getUserFullInfo?uid={uid}"),
    ("bbs getUserFullInfo ct4", 4, "2.71.1", SALT_CT4,
     "https://bbs-api.miyoushe.com/user/wapi/getUserFullInfo?uid={uid}"),
    ("bbs getUserFullInfo ct5", 5, "5.11.1", SALT_CT5,
     "https://bbs-api.miyoushe.com/user/wapi/getUserFullInfo?uid={uid}"),
    ("bbs getUserInfo ct5", 5, "5.11.1", SALT_CT5,
     "https://bbs-api.miyoushe.com/user/wapi/getUserInfo?uid={uid}"),
    ("takumi getUserFullInfo ct5", 5, "5.11.1", SALT_CT5,
     "https://api-takumi.miyoushe.com/user/wapi/getUserFullInfo?uid={uid}"),
]


def main():
    uid_probe = 221445043
    for name, ct, ver, salt, tpl in COMBOS:
        url = tpl.format(uid=uid_probe)
        try:
            r = requests.get(url, headers=headers(ct, ver, salt), timeout=15)
            txt = r.text[:500]
            print(f"\n--- {name} ---")
            print(f"  http={r.status_code} len={len(r.content)}")
            if "a2411b4e" in r.text:
                print("  ★★★ 命中男头占位图 hash！接口可复现")
            if "static-resource" in r.text:
                print("  ★ 响应含 static-resource 链接")
            print(f"  {txt[:300]!r}")
        except Exception as e:
            print(f"\n--- {name} ---\n  ERR {type(e).__name__}: {e}")


if __name__ == "__main__":
    main()
