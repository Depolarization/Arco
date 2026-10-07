# -*- coding: utf-8 -*-
"""千星头像取证（第 7 轮）：把用户头像与官方占位图做感知哈希比对。

目的：判定「男头 / 女头」这两张官方占位图**是否会被服务端下发给用户**。
方法：下载若干用户的缩略头像 + 两张占位图 → dHash 比对 → 距离≈0 即同一张图。
"""
import io
import json
import os
import sys
from collections import Counter

import requests
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
CDN = "https://cngf01-picture-download.yuanshen.com"
PH = {
    "占位·男": ("https://fastcdn.mihoyo.com/static-resource-v2/2025/10/11/"
                "a2411b4ea43592c9e8225b88a08c80da_8848621592773736386.png"),
    "占位·女": ("https://fastcdn.mihoyo.com/static-resource-v2/2025/10/11/"
                "9af264338c53b222754ed72b8a5190d7_7273255220510621943.png"),
}
UA = {"User-Agent": "Arco/0.1 (Android; read-only)"}
SAMPLE_PER_TYPE = 22


def dhash(img, size=12):
    g = img.convert("L").resize((size + 1, size), Image.LANCZOS)
    px = list(g.getdata())
    bits = []
    for r in range(size):
        row = px[r * (size + 1):(r + 1) * (size + 1)]
        bits += [1 if row[c] > row[c + 1] else 0 for c in range(size)]
    return bits


def hamming(a, b):
    return sum(x != y for x, y in zip(a, b))


def fetch(url):
    r = requests.get(url, timeout=20, headers=UA)
    if r.status_code != 200:
        return None, r.status_code, 0
    return Image.open(io.BytesIO(r.content)), r.status_code, len(r.content)


def main():
    data = json.load(open(os.path.join(OUT, "avatar_samples_big.json"),
                          encoding="utf-8"))
    # 按 f1 分组抽样，且只取有 thumb 的
    buckets = {}
    for uid, r in data.items():
        if not r["thumb"]:
            continue
        key = tuple(r["types"])
        buckets.setdefault(key, []).append((uid, r))
    print("f1 分组样本池：", {str(k): len(v) for k, v in buckets.items()})

    picked = []
    for k, lst in buckets.items():
        picked += lst[:SAMPLE_PER_TYPE]
    print(f"抽样用户数 = {len(picked)}\n")

    ph_bits = {}
    print("=" * 88)
    print("官方占位图")
    print("=" * 88)
    for name, url in PH.items():
        img, code, size = fetch(url)
        if img is None:
            print(f"  {name}: HTTP {code} 下载失败")
            continue
        ph_bits[name] = dhash(img)
        print(f"  {name}: {img.size} {img.mode} {size}B dHash={''.join(map(str, ph_bits[name][:16]))}…")

    print("\n" + "=" * 88)
    print("用户头像 vs 占位图（dHash 距离，144 位；≤8 视为同一张图）")
    print("=" * 88)
    hits = Counter()
    identical = []
    results = []
    for uid, r in picked:
        key = r["thumb"][0]
        url = f"{CDN}/{key}"
        img, code, size = fetch(url)
        if img is None:
            continue
        h = dhash(img)
        row = {"uid": uid, "f1": r["types"], "size": img.size, "bytes": size}
        best = None
        for name, pb in ph_bits.items():
            d = hamming(h, pb)
            row[name] = d
            if best is None or d < best[1]:
                best = (name, d)
        row["best"] = best
        results.append(row)
        if best[1] <= 8:
            hits[best[0]] += 1
            identical.append((uid, r["types"], best))

    print(f"{'uid':<12}{'f1':<9}{'尺寸':<12}{'字节':<8}{'距占位男':<10}{'距占位女':<10}")
    for row in results[:45]:
        print(f"{row['uid']:<12}{'/'.join(row['f1']):<9}"
              f"{str(row['size']):<12}{row['bytes']:<8}"
              f"{row.get('占位·男'):<10}{row.get('占位·女'):<10}")

    print("\n" + "=" * 88)
    print(f"★ 与占位图相似（dHash ≤ 8）的用户数 = {len(identical)} / {len(results)}")
    print(f"  命中分布：{dict(hits)}")
    for uid, t, best in identical[:20]:
        print(f"    {uid}  f1={t}  →  {best[0]}  距离={best[1]}")

    md = [min(r.get('占位·男', 999), r.get('占位·女', 999)) for r in results]
    if md:
        md.sort()
        print(f"\n  最小距离分布（前 12）：{md[:12]}")
        print(f"  距离中位数 = {md[len(md)//2]}")

    json.dump(results, open(os.path.join(OUT, "avatar_phash.json"), "w",
                            encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
