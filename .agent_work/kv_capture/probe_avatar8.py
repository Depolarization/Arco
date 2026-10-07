# -*- coding: utf-8 -*-
"""第八轮：干净普查 —— 逐个 uid 调 home_info（一次只返回一个资料，无嵌套歧义）。

目的：
  1) 得到干净的 (f1, 有无自定义图) 交叉表，排除"评论区层级污染"。
  2) 弄清 900003 是什么（男/女之外是否存在第三态）。
只读。
"""
import json
import os
import random
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import (OUT, as_signed, gw, log, parse, stage_token, st, vt)  # noqa: E402


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def home_info(token, uid, region, target):
    body = vt(1, target) + st(2, "zh-cn")
    r = gw("creator/home_info", body, token, uid, region)
    raw = r.content
    nick, av = None, {}
    for f, wt, v in sub(raw):
        if f == 4 and wt == 2:
            for g, w2, x in sub(v):
                if g == 3 and w2 == 2:
                    nick = x.decode("utf-8", "replace")
                elif g == 4 and w2 == 2:
                    a = {}
                    for h, w3, y in sub(x):
                        if w3 == 0:
                            a[f"f{h}"] = as_signed(y)
                        elif w3 == 2:
                            a[f"f{h}"] = y.decode("utf-8", "replace")
                    av = a
    return r.status_code, nick, av


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    log(f"[auth] uid={uid}")

    big = json.load(open(os.path.join(OUT, "avatar_samples_big.json"),
                         encoding="utf-8"))
    groups = {"900001": [], "900002": [], "900003": []}
    for k, r in big.items():
        for t in r["types"]:
            if t in groups:
                groups[t].append(k)

    random.seed(20261007)
    targets = []
    for t in ("900001", "900002"):
        cand = sorted(set(groups[t]))
        targets += [(u, t) for u in random.sample(cand, min(45, len(cand)))]
    targets += [(u, "900003") for u in sorted(set(groups["900003"]))]  # 全取

    log(f"[census] 计划 {len(targets)} 次 home_info")
    rows = []
    for i, (target, claimed) in enumerate(targets, 1):
        try:
            code, nick, av = home_info(token, uid, region, int(target))
        except Exception as e:
            log(f"  [{i}/{len(targets)}] {target} ERR {e}")
            continue
        f1 = av.get("f1")
        has_img = bool(av.get("f4") or av.get("f5"))
        rows.append({"uid": target, "claimed_f1": claimed, "f1": f1,
                     "has_img": has_img, "nick": nick,
                     "f4": bool(av.get("f4")), "f5": bool(av.get("f5"))})
        if i % 20 == 0:
            log(f"  ...{i}/{len(targets)}")
        time.sleep(0.35)

    json.dump(rows, open(os.path.join(OUT, "avatar_census.json"), "w",
                         encoding="utf-8"), ensure_ascii=False, indent=1)

    from collections import Counter, defaultdict
    cross = defaultdict(Counter)
    for r in rows:
        cross[str(r["f1"])]["有图" if r["has_img"] else "无图"] += 1

    print("\n" + "=" * 70)
    print(f"干净普查（home_info 直连，n={len(rows)}）")
    print("=" * 70)
    print(f"{'f1':<10}{'无图':<10}{'有图':<10}{'合计':<10}{'有图占比'}")
    print("-" * 70)
    for k in sorted(cross):
        no = cross[k]["无图"]
        yes = cross[k]["有图"]
        tot = no + yes
        print(f"{k:<10}{no:<10}{yes:<10}{tot:<10}{yes/tot*100:.1f}%")
    print()
    print("=== 无图用户（f1=f4 的占位图应当按 f1 选）===")
    for r in rows:
        if not r["has_img"]:
            print(f"  f1={r['f1']:<9} uid={r['uid']:<12}{str(r['nick'])[:16]}")
    print()
    print("=== 与大样本 claimed 不符的（层级污染证据）===")
    bad = [r for r in rows if str(r["f1"]) != str(r["claimed_f1"])]
    print(f"  不符 {len(bad)} / {len(rows)}")
    for r in bad[:15]:
        print(f"    uid={r['uid']} claimed={r['claimed_f1']} home={r['f1']}")


if __name__ == "__main__":
    main()
