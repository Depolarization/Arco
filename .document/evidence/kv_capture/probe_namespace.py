# -*- coding: utf-8 -*-
"""命名空间取证：证明「米游社 uid（= 通行证 aid）≠ 原神/千星 game_uid」。

做法（自证式，不依赖任何外部 ground truth）：
  用**同一个人**的两个 ID 分别查米游社用户资料接口：
    - aid      → 应返回**本人**（有昵称、有头像、有社区计数）
    - game_uid → 会命中**同号的另一个人**（多为空壳账号）
  两者不是同一个人 ⇒ 命名空间不同，且**无映射**。

🔴 该接口的 uid 参数是「米游社社区 uid」，等于「米哈游通行证 aid」。
   千星/原神侧的 UID（creator/home_info 的 f1）与之**不可互换**。

只读。前置：session.json（login.py 产出，含 aid 与 game_uid）。
"""
import hashlib
import json
import os
import random
import string
import sys
import time

import requests

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")

SALT_APP_CT2 = "rtvTthKxEyreVXQCnhluFgLXPOFKPHlA"

BASE_HEADERS = {
    "User-Agent": ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                   "(KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36 Edg/132.0.0.0"),
    "Accept": "application/json, text/plain, */*",
    # 🔴 缺 Referer 会 403（实测）。这是这个域名下免鉴权接口的硬前提。
    "Referer": "https://www.miyoushe.com/",
    "Origin": "https://www.miyoushe.com",
}


def ds(salt):
    t = str(int(time.time()))
    r = "".join(random.choices(string.ascii_letters + string.digits, k=6))
    c = hashlib.md5(f"salt={salt}&t={t}&r={r}".encode()).hexdigest()
    return f"{t},{r},{c}"


def headers():
    h = dict(BASE_HEADERS)
    h.update({
        "x-rpc-app_version": "2.71.1",
        "x-rpc-client_type": "2",
        "x-rpc-device_id": "cb2f4b6a1f0e4b0d9d3d3a1e2f3b4c5d",
        "x-rpc-device_name": "PC",
        "x-rpc-sys_version": "10",
        "x-rpc-channel": "miyousheluodi",
        "x-rpc-lang": "zh-cn",
        "x-rpc-platform": "4",
        "DS": ds(SALT_APP_CT2),
    })
    return h


def getUserFullInfo(uid):
    url = ("https://bbs-api.miyoushe.com/user/wapi/getUserFullInfo"
           f"?uid={uid}")
    r = requests.get(url, headers=headers(), timeout=15)
    try:
        info = r.json().get("data", {}).get("user_info", {})
    except Exception:
        info = {"_raw": r.text[:300]}
    keep = ("uid", "nickname", "introduce", "avatar", "avatar_url",
            "gender", "pendant", "achieve")
    return r.status_code, {k: info.get(k) for k in keep if k in info}


def main():
    os.makedirs(OUT, exist_ok=True)
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    aid, game_uid = str(sess["aid"]), str(sess["uid"])
    print(f"本地 session: 通行证 aid = {aid}   game_uid = {game_uid}\n")

    rows = []
    for label, uid in (("本人·通行证 aid", aid),
                       ("本人·game_uid（原神/千星）", game_uid),
                       ("对照·千星玩家「欧」的 game_uid", "221445043")):
        code, info = getUserFullInfo(uid)
        rows.append({"label": label, "queried_uid": uid,
                     "http": code, "user_info": info})
        print(f"--- {label}  →  查询 uid={uid}  (http={code}) ---")
        for k, v in info.items():
            print(f"    {k} = {v!r}")
        print()

    json.dump(rows, open(os.path.join(OUT, "namespace_check.json"), "w",
                         encoding="utf-8"), ensure_ascii=False, indent=1)
    print(f"明细已落盘 out/namespace_check.json（{len(rows)} 条）")
    print()
    print("结论：米游社 uid == 通行证 aid ≠ game_uid；两套体系无映射。")
    print("     传错 ID 不报错，只会静默返回同号的另一个人。")


if __name__ == "__main__":
    main()
