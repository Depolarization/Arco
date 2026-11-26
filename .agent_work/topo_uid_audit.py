# -*- coding: utf-8 -*-
"""UID 形态审计：验证"同一玩家裂成两个节点"假设。只输出统计，不输出 key / uid 明细。"""
import json
import os
import sys
import urllib.request

BASE = "https://auvlvmmvelfdovwbhlvv.supabase.co/rest/v1/"


def fetch_all(path, key):
    out, page, step = [], 0, 1000
    while True:
        req = urllib.request.Request(
            f"{BASE}{path}&limit={step}&offset={page * step}",
            headers={"apikey": key, "Authorization": "Bearer " + key},
        )
        with urllib.request.urlopen(req, timeout=60) as r:
            batch = json.load(r)
        out.extend(batch)
        if len(batch) < step:
            break
        page += 1
    return out


def norm(uid):
    return uid[1:] if uid.startswith("u") else uid


def main():
    key = os.environ["SRK"]
    rows = fetch_all("arco_friend_level_reports?select=cloud_uid,friend_uid", key)
    print(f"总行数: {len(rows)}")

    cu_pref = sum(1 for r in rows if r["cloud_uid"].startswith("u"))
    fu_pref = sum(1 for r in rows if r["friend_uid"].startswith("u"))
    nonnum = [v for r in rows for v in (r["cloud_uid"], r["friend_uid"])
              if not norm(v).isdigit()]
    print(f"cloud_uid 带 u 前缀: {cu_pref}/{len(rows)}  friend_uid 带 u 前缀: {fu_pref}/{len(rows)}")
    print(f"非纯数字形态（归一化后）: {len(nonnum)}")

    directed = {(r["cloud_uid"], r["friend_uid"]) for r in rows}
    self_rows = [e for e in directed if norm(e[0]) == norm(e[1])]
    print(f"自报行（cloud_uid == friend_uid 归一化后）: {len(self_rows)} 条有向")

    nodes = {v for e in directed for v in e}
    bare = {norm(n) for n in nodes}
    dup = [b for b in bare if ("u" + b) in nodes and b in nodes]
    print(f"建图节点: {len(nodes)}  归一化后: {len(bare)}  同时以 uX 和 X 存在的玩家: {len(dup)}")

    reps = {norm(a) for a, _ in directed}
    print(f"上报者（归一化）: {len(reps)}")

    # 归一化后的互报对（对比脚本现算的 0）
    d2 = {(norm(a), norm(b)) for a, b in directed if norm(a) != norm(b)}
    mutual2 = {frozenset(e) for e in d2 if (e[1], e[0]) in d2}
    print(f"归一化后互报对: {len(mutual2)}  （原口径算出 0 —— 前缀不对称导致漏检）")

    # 10-10 调研已知互报对是否浮现
    pair = {frozenset(("277195128", "261958214"))}
    print(f"已知调研对 277195128/261958214 在归一化互报中: {bool(pair & mutual2)}")

    # 节点度口径影响
    import collections
    deg2 = collections.Counter()
    for a, b in d2:
        deg2[a] += 1
        deg2[b] += 1
    print(f"归一化后节点（含全部触点）: {len(deg2)}")


if __name__ == "__main__":
    main()
