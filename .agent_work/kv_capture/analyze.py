# -*- coding: utf-8 -*-
"""解析取证产物：猛弓真实 KV、records.f2 枚举、累计局数可得性"""
import os
import sys
import time
from collections import Counter, defaultdict

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from capture import parse, looks_text, as_signed  # noqa

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")


def read(name):
    return open(os.path.join(OUT, name + ".bin"), "rb").read()


def fld(items, n):
    return [v for f, wt, v in items if f == n]


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def ts(t):
    return time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(t))


# ---------------------------------------------------------------- P1 逐局流水
print("=" * 70)
print("P1  levels/game_records(7027512957, f2=2)  —— 猛弓真实逐局 KV")
print("=" * 70)
b = read("P1_game_records_menggong")
top = parse(b)
rows = []
for f, wt, v in top:
    if f == 4 and wt == 2:
        for f2, wt2, v2 in sub(v):
            if f2 == 1:
                rows.append(sub(v2))
print(f"记录条数 = {len(rows)}")
if not rows:
    print("（0 条）")
else:
    f2cnt = Counter()
    keycnt = Counter()
    recs = []
    for r in rows:
        play_at = fld(r, 1)
        enum = fld(r, 2)
        kv = {}
        order = []
        for _f, wt3, v3 in [x for x in r if x[0] == 3]:
            it = sub(v3)
            k = None
            cur = None
            tot = None
            for ff, ww, vv in it:
                if ff == 1:
                    k = (vv.decode("utf-8", "replace") if isinstance(vv, bytes) else str(vv))
                elif ff == 2:
                    cur = vv.decode("utf-8", "replace") if isinstance(vv, bytes) else str(vv)
                elif ff == 3:
                    tot = vv.decode("utf-8", "replace") if isinstance(vv, bytes) else str(vv)
            if k is not None:
                kv[k] = (cur, tot)
                order.append(k)
                keycnt[k] += 1
        e = enum[0] if enum else None
        f2cnt[e] += 1
        recs.append((play_at[0] if play_at else None, e, kv, order))
    print(f"键名集合 = {dict(keycnt)}")
    print(f"记录级 f2 枚举分布 = {dict(f2cnt)}")
    print(f"键出现顺序（首条）= {recs[0][3]}")
    print(f"时间范围：{ts(recs[-1][0])}  ~  {ts(recs[0][0])}")
    print()
    print(f"{'结算时刻':<20} {'f2':<4} " + " ".join(f"{k:<10}" for k in recs[0][3]))
    for p, e, kv, order in recs:
        cells = []
        for k in recs[0][3]:
            c, t = kv.get(k, (None, None))
            cells.append(f"{(c or '-')}/{t or '-'}")
        print(f"{ts(p):<20} {str(e):<4} " + " ".join(f"{c:<10}" for c in cells))

    # f2 枚举 vs K/D 交叉：看它是不是胜负
    print()
    print("—— 记录级 f2 与 击杀/阵亡 的交叉（判它是不是胜负）——")
    g = defaultdict(list)
    for p, e, kv, order in recs:
        k = kv.get("击杀", (None, None))[0]
        d = kv.get("阵亡", (None, None))[0]
        try:
            k, d = int(k), int(d)
        except Exception:
            continue
        g[e].append((k, d))
    for e in sorted(g, key=lambda x: (x is None, x)):
        v = g[e]
        kd = [round(a / max(b, 1), 2) for a, b in v]
        print(f"  f2={e}: n={len(v)}  平均K={sum(a for a,_ in v)/len(v):.2f} "
              f"平均D={sum(b for _,b in v)/len(v):.2f}  平均K/D={sum(kd)/len(kd):.2f}  "
              f"K>D 的局数={sum(1 for a,b in v if a>b)}")

# ---------------------------------------------------------------- P2 play_time
print()
print("=" * 70)
print("P2  levels/play_time(7027512957)  —— 累计时长 / 最后游玩 / 有没有局数字段")
print("=" * 70)
b = read("P2_play_time_menggong")
for f, wt, v in parse(b):
    if f == 4 and wt == 2:
        for f1, w1, v1 in sub(v):
            if f1 == 1:
                it = sub(v1)
                d = {}
                for ff, ww, vv in it:
                    if ww == 0:
                        d[ff] = as_signed(vv)
                    elif ww == 2:
                        s = looks_text(vv)
                        d[ff] = s if s is not None else f"bytes({len(vv)})"
                print("  行字段 →", d)
    elif f == 2 and wt == 2:
        print("  msg =", v.decode("utf-8", "replace"))

# ---------------------------------------------------------------- P3/P4 收藏
print()
print("=" * 70)
print("P3/P4  收藏夹：猛弓是否在收藏夹内、有没有累计局数")
print("=" * 70)
b = read("P4_collection_tiny_info")
ids = []
for f, wt, v in parse(b):
    if f == 4 and wt == 2:
        for f1, w1, v1 in sub(v):
            if f1 == 1:
                it = sub(v1)
                d = dict((ff, as_signed(vv)) for ff, ww, vv in it if ww == 0)
                ids.append(d)
print(f"tiny_info 收藏条目数 = {len(ids)}")
menggong_in_tiny = any(d.get(1) == 7027512957 for d in ids)
print(f"猛弓(7027512957) 在收藏夹内？ {menggong_in_tiny}")

b = read("P3_collection_list")
items = []


def walk(buf, depth=0):
    """找所有含 f1=7027512957 的条目块"""
    try:
        it = parse(buf)
    except Exception:
        return
    d = dict((ff, (as_signed(vv) if ww == 0 else vv)) for ff, ww, vv in it if ww in (0, 2))
    if d.get(1) == 7027512957:
        items.append((depth, d, buf))
    for ff, ww, vv in it:
        if ww == 2 and len(vv) >= 2:
            walk(vv, depth + 1)


walk(b)
print(f"collection/list 中命中猛弓 id 的块 = {len(items)} 个")
for depth, d, raw in items[:3]:
    print(f"  depth={depth} 字段 → " +
          ", ".join(f"f{k}={v}" for k, v in sorted(d.items())
                    if not isinstance(v, bytes) or len(v) < 40))

# 统计整个 collection/list 里有多少个"关卡条目"，以及每条的 f2（累计局数）
print()
print("—— collection/list 全部收藏条目的 (id, 累计局数f2, 热度f4, 评分f5) ——")


def collect_entries(buf, out, depth=0):
    try:
        it = parse(buf)
    except Exception:
        return
    for ff, ww, vv in it:
        if ww == 2 and len(vv) >= 2:
            try:
                subit = parse(vv)
            except Exception:
                continue
            nums = [as_signed(x) for g, w2, x in subit if w2 == 0 and g == 1]
            if nums and any(1_000_000 < n < 200_000_000_000 for n in nums):
                d = {}
                for g, w2, x in subit:
                    if w2 == 0:
                        d[g] = as_signed(x)
                    elif w2 == 2:
                        s = looks_text(x)
                        if s is not None and len(s) < 60:
                            d[g] = s
                out.append(d)
            collect_entries(vv, out, depth + 1)


entries = []
collect_entries(b, entries)
seen = {}
for d in entries:
    lid = d.get(1)
    if isinstance(lid, int) and lid not in seen:
        seen[lid] = d
print(f"去重后关卡条目 = {len(seen)}")
print(f"猛弓 7027512957 是否在 collection/list 中？ {7027512957 in seen}")
if 7027512957 in seen:
    print("  猛弓条目字段 →", seen[7027512957])

# ---------------------------------------------------------------- P5/P6
print()
print("=" * 70)
print("P5/P6  游玩史分页与最近游玩：能否给出非收藏关卡的累计局数")
print("=" * 70)
for n in ("P5_trend_page_1", "P5_trend_page_2", "P5_trend_page_3", "P6_user_latest_play_trend"):
    b = read(n)
    print(f"--- {n} ({len(b)}B) ---")
    for f, wt, v in parse(b):
        if wt == 2:
            s = looks_text(v)
            if s is not None and len(s) < 40:
                print(f"   f{f} = {s!r}")
            else:
                it = sub(v)
                if it:
                    d = {}
                    for ff, ww, vv in it:
                        if ww == 0:
                            d[ff] = as_signed(vv)
                        elif ww == 2:
                            ss = looks_text(vv)
                            d[ff] = ss if ss is not None and len(ss) < 40 else f"msg({len(vv)})"
                    print(f"   f{f}[] = {d}")
        elif wt == 0:
            print(f"   f{f} = {as_signed(v)}")
