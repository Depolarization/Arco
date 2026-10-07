# -*- coding: utf-8 -*-
"""千星头像系统取证（第 6 轮）：扩大样本寻找「多人共用 key」的预设头像。

判据：自定义头像 hash 唯一；男头/女头预设若由服务端下发，必然**多人共用同一 key**。
"""
import json
import os
import sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import OUT, as_signed, gw, log, parse, stage_token, st, vt  # noqa: E402

LEVELS = [
    24256184985, 24356922817, 28498621183, 28651890113, 28733827902,
    32958442680, 37194776626, 41456104233, 45694132064, 62850320126,
    71473401232, 93156888884, 101505055981, 114389957869, 7027512957,
]
PAGES = 5
SIZE = 20


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def msg(field, payload: bytes) -> bytes:
    from capture import varint
    return bytes([(field << 3) | 2]) + varint(len(payload)) + payload


def harvest_authors(buf, depth=0, maxd=8, out=None):
    if out is None:
        out = []
    if depth > maxd:
        return out
    items = sub(buf)
    if not items:
        return out
    nums = {f: as_signed(v) for f, wt, v in items if wt == 0}
    strs = {f: v.decode("utf-8", "replace") for f, wt, v in items if wt == 2}
    avs = []
    for f, wt, v in items:
        if wt == 2:
            for h, w3, y in sub(v):
                if w3 == 0 and as_signed(y) in (900001, 900002, 900003):
                    av = {"f1": as_signed(y), "f4": None, "f5": None, "f6": None}
                    for h2, w4, y2 in sub(v):
                        if w4 == 0:
                            av[f"f{h2}"] = as_signed(y2)
                        elif w4 == 2 and h2 in (4, 5):
                            av[f"f{h2}"] = y2.decode("utf-8", "replace")
                    avs.append(av)
    uid = nums.get(1)
    if uid and 10_000_000 < uid < 1_000_000_000 and avs:
        nick = None
        for k in (2, 3):
            s = strs.get(k)
            if s and s.isprintable() and not s.replace(".", "").isdigit():
                nick = s
                break
        out.append({"uid": uid, "nick": nick, "avatar": avs[0]})
    for f, wt, v in items:
        if wt == 2 and len(v) >= 2:
            harvest_authors(v, depth + 1, maxd, out)
    return out


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    log("[auth] ok")

    authors = []
    for lid in LEVELS:
        n_lv = 0
        for page in range(PAGES):
            cur = st(1, str(page * SIZE)) + vt(2, SIZE) + vt(3, 1)
            body = vt(1, lid) + st(2, "zh-cn") + msg(3, cur)
            r = gw("comment/hots", body, token, uid, region)
            raw = r.content
            got = harvest_authors(raw)
            if page == 0:
                open(os.path.join(OUT, f"B_hots_{lid}_p0.bin"), "wb").write(raw)
            n_lv += len(got)
            authors.extend(got)
            if len(raw) < 40 or len(got) < 5:
                break
        log(f"[hots {lid}] authors={n_lv}")

    prof = {}
    for a in authors:
        u = a["uid"]
        av = a["avatar"]
        rec = prof.setdefault(u, {"niks": set(), "types": set(), "full": set(),
                                  "thumb": set(), "n": 0})
        if a.get("nick"):
            rec["niks"].add(a["nick"])
        rec["types"].add(av.get("f1"))
        if av.get("f4"):
            rec["full"].add(av["f4"])
        if av.get("f5"):
            rec["thumb"].add(av["f5"])
        rec["n"] += 1

    n_custom = sum(1 for r in prof.values() if r["full"] or r["thumb"])
    print("\n" + "=" * 96)
    print(f"样本用户 = {len(prof)}（有自定义图 {n_custom} / 无 {len(prof) - n_custom}）")
    print("=" * 96)

    print("\nf1 分布：")
    print("  有自定义图:", dict(Counter(t for r in prof.values() if (r['full'] or r['thumb'])
                                    for t in r["types"])))
    print("  无自定义图:", dict(Counter(t for r in prof.values() if not (r['full'] or r['thumb'])
                                    for t in r["types"])))

    print("\n★★ 重复头像 key（共用 ⇒ 预设/占位图）")
    for kind in ("full", "thumb"):
        cnt = Counter(k for r in prof.values() for k in r[kind])
        dup = {k: v for k, v in cnt.items() if v > 1}
        print(f"  [{kind}] 唯一={len(cnt)} 重复={len(dup)}")
        for k, v in sorted(dup.items(), key=lambda kv: -kv[1])[:12]:
            users = [r for r, rr in prof.items() if k in rr[kind]]
            ts = sorted({str(t) for r in users for t in prof[r]["types"]})
            print(f"    ×{v} f1={ts} {k[:60]}")
            print(f"        users={users}")

    json.dump({str(k): {"n": v["n"], "types": sorted(str(x) for x in v["types"]),
                        "full": sorted(x for x in v["full"] if x),
                        "thumb": sorted(x for x in v["thumb"] if x),
                        "niks": sorted(v["niks"])}
               for k, v in prof.items()},
              open(os.path.join(OUT, "avatar_samples_big.json"), "w", encoding="utf-8"),
              ensure_ascii=False, indent=1)
    print(f"\n已落盘 out/avatar_samples_big.json（{len(prof)} 用户）")


if __name__ == "__main__":
    main()
