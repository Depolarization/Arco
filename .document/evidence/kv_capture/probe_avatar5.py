# -*- coding: utf-8 -*-
"""千星头像取证（第 8 轮）：全量下载有图用户头像，与两张官方占位图比对。

要回答：选了「男头 / 女头」的用户，其头像会不会以图片形式存在 CDN 上？
若会 ⇒ 必然出现「与占位图内容相同」的用户 ⇒ 可据此反推 f1 语义。
若不会 ⇒ 确认占位图是纯客户端兜底，服务端不记录该选择。
"""
import io
import json
import os
import sys
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor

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


def dhash(img, size=12):
    g = img.convert("L").resize((size + 1, size), Image.LANCZOS)
    px = list(g.get_flattened_data()) if hasattr(g, "get_flattened_data") else list(g.getdata())
    bits = []
    for r in range(size):
        row = px[r * (size + 1):(r + 1) * (size + 1)]
        bits += [1 if row[c] > row[c + 1] else 0 for c in range(size)]
    return bits


def dh(img):
    return sum(b << i for i, b in enumerate(dhash(img)))


def ham(a, b):
    v = a ^ b
    return bin(v).count("1")


def fetch_img(url):
    try:
        r = requests.get(url, timeout=25, headers=UA)
        if r.status_code != 200:
            return None, r.status_code, 0
        return Image.open(io.BytesIO(r.content)).convert("RGB"), 200, len(r.content)
    except Exception:
        return None, -1, 0


def main():
    data = json.load(open(os.path.join(OUT, "avatar_samples_big.json"), encoding="utf-8"))
    targets = [(uid, r["thumb"][0], r["types"]) for uid, r in data.items() if r["thumb"]]
    print(f"有图用户数 = {len(targets)}")

    ph = {}
    for name, url in PH.items():
        img, code, size = fetch_img(url)
        ph[name] = dh(img)
        print(f"  {name}: {img.size} {size}B")

    def work(item):
        uid, key, types = item
        img, code, size = fetch_img(f"{CDN}/{key}")
        if img is None:
            return {"uid": uid, "types": types, "ok": False, "code": code}
        h = dh(img)
        d1, d2 = ham(h, ph["占位·男"]), ham(h, ph["占位·女"])
        return {"uid": uid, "types": types, "ok": True, "size": img.size,
                "bytes": size, "d_male": d1, "d_female": d2}

    rows = []
    with ThreadPoolExecutor(max_workers=10) as ex:
        for i, r in enumerate(ex.map(work, targets), 1):
            rows.append(r)
            if i % 100 == 0:
                print(f"  ...{i}/{len(targets)}")

    ok = [r for r in rows if r["ok"]]
    bad = [r for r in rows if not r["ok"]]
    print(f"\n下载成功 {len(ok)} / 失败 {len(bad)}")

    print("\n" + "=" * 92)
    print("★ 与官方占位图的 dHash 距离分布（144 位；≤8 = 同一张图）")
    print("=" * 92)
    for label, key in (("占位·男", "d_male"), ("占位·女", "d_female")):
        ds = sorted(r[key] for r in ok)
        print(f"  {label}: min={ds[0]}  p10={ds[len(ds)//10]}  中位={ds[len(ds)//2]}  max={ds[-1]}")
        print(f"      最近 10 个距离 = {ds[:10]}")

    near = sorted(ok, key=lambda r: min(r["d_male"], r["d_female"]))[:15]
    print("\n  最接近占位图的前 15 个用户：")
    for r in near:
        print(f"    uid={r['uid']:<11} f1={'/'.join(r['types']):<8} "
              f"{str(r['size']):<12} d男={r['d_male']:<5} d女={r['d_female']:<5}")

    hit = [r for r in ok if min(r["d_male"], r["d_female"]) <= 8]
    print(f"\n🔴 判定为「就是占位图」的用户数 = {len(hit)} / {len(ok)}")
    if hit:
        print("  命中用户的 f1 分布：", dict(Counter(t for r in hit for t in r["types"])))
        for r in hit[:20]:
            which = "占位·男" if r["d_male"] < r["d_female"] else "占位·女"
            print(f"    uid={r['uid']} f1={r['types']} → {which} (d={min(r['d_male'], r['d_female'])})")
    else:
        print("  ⇒ 没有任何用户头像等于官方占位图")

    json.dump(rows, open(os.path.join(OUT, "avatar_full_compare.json"), "w",
                         encoding="utf-8"), ensure_ascii=False, indent=1)


if __name__ == "__main__":
    main()
