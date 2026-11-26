# -*- coding: utf-8 -*-
"""复跑前置检查（实操手册 §8）：验证 SRK、拉边表、检查昵称覆盖。SRK 不打印不落盘。

stdin: 每行一个候选 JWT（来自本地日志 grep）
stdout: 仅统计信息
"""
import base64
import json
import sqlite3
import sys
import urllib.request

BASE = "https://auvlvmmvelfdovwbhlvv.supabase.co/rest/v1/"
DB = r"C:\Users\oscur\AppData\Roaming\Arco\arco.db"


def pick_srk(lines):
    for ln in lines:
        ln = ln.strip()
        if not ln.startswith("eyJ"):
            continue
        try:
            payload = ln.split(".")[1]
            payload += "=" * (-len(payload) % 4)
            claims = json.loads(base64.urlsafe_b64decode(payload))
        except Exception:
            continue
        if claims.get("role") == "service_role":
            return ln
    return None


def main():
    srk = pick_srk(sys.stdin)
    if not srk:
        print("SRK: 未在日志中找到 role=service_role 的 JWT")
        sys.exit(2)
    print("SRK: 已命中 service_role（不打印）")

    req = urllib.request.Request(
        BASE + "arco_friend_level_reports?select=cloud_uid,friend_uid",
        headers={"apikey": srk, "Authorization": "Bearer " + srk},
    )
    with urllib.request.urlopen(req, timeout=60) as r:
        rows = json.load(r)
    directed = {(r["cloud_uid"], r["friend_uid"]) for r in rows}
    reporters = {a for a, _ in directed}
    print(f"边表: {len(rows)} 行 / 去重有向 {len(directed)} / 上报者 {len(reporters)}")

    nick, missing = {}, []
    c = sqlite3.connect(DB)
    try:
        for uid, n in c.execute("select gameUid, nickname from profiles"):
            nick[str(uid)] = (n or "").strip()
    finally:
        c.close()
    print(f"桌面库 profiles: {len(nick)} 行")
    for rep in sorted(reporters):
        bare = rep[1:] if rep.startswith("u") else rep
        if not nick.get(bare):
            missing.append(rep)
    print(f"上报者昵称覆盖（桌面库）: {len(reporters) - len(missing)}/{len(reporters)}"
          + (f"  缺: {','.join(missing)}" if missing else ""))
    sys.exit(0)


if __name__ == "__main__":
    main()
