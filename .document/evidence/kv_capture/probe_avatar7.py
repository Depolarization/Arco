# -*- coding: utf-8 -*-
"""第七轮：交叉验证 —— 评论区嵌入块的 f1 是否与 home_info 同源。

若同一 uid 在两条来源给出相同 f1 ⇒ 大样本可信；
若不同 ⇒ 我在评论块里抓错了嵌套层级，大样本作废。
只读。
"""
import json
import os
import random
import sys

import requests

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import (OUT, as_signed, dump_pb, gw, log, parse,  # noqa: E402
                     stage_token, st, vt)

AVATAR_CDN = "cngf01-picture-download.yuanshen.com"


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def probe_home_info(token, uid, region, target_uid):
    body = vt(1, target_uid) + st(2, "zh-cn")
    r = gw("creator/home_info", body, token, uid, region)
    raw = r.content
    nickname = None
    avatar = {}
    for f, wt, v in sub(raw):
        if f == 4 and wt == 2:
            for g, w2, x in sub(v):
                if g == 3 and w2 == 2:
                    nickname = x.decode("utf-8", "replace")
                elif g == 4 and w2 == 2:
                    a = {}
                    for h, w3, y in sub(x):
                        if w3 == 0:
                            a[f"f{h}"] = as_signed(y)
                        elif w3 == 2:
                            a[f"f{h}"] = y.decode("utf-8", "replace")
                    avatar = a
    return r.status_code, raw, nickname, avatar


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    log(f"[auth] uid={uid}")

    big = json.load(open(os.path.join(OUT, "avatar_samples_big.json"),
                         encoding="utf-8"))

    random.seed(20261007)
    buckets = {"900001": [], "900002": [], "900003": []}
    for k, r in big.items():
        for t in r["types"]:
            if t in buckets:
                buckets[t].append(k)
    picks = []
    for t in ("900001", "900002", "900003"):
        cand = sorted(set(buckets[t]))
        picks += [(u, t) for u in random.sample(cand, min(4, len(cand)))]
    # 顺带把两个 GT 也带上做基准
    picks = [(221445043, "GT-男"), (118234121, "GT-女")] + picks

    print("\n" + "=" * 100)
    print("交叉验证：大样本 f1  vs  home_info 实测 f1")
    print("=" * 100)
    print(f"{'uid':<12}{'大样本f1':<10}{'home_info f1':<14}{'一致?':<8}"
          f"{'home_info有自定义图?':<22}{'昵称'}")
    print("-" * 100)
    ok = bad = 0
    detail = []
    for target, t in picks:
        code, raw, nick, av = probe_home_info(token, uid, region, int(target))
        hf1 = av.get("f1")
        has_img = isinstance(av.get("f4"), str) and isinstance(av.get("f5"), str)
        big_has = None
        if target in big:
            big_has = bool([x for x in big[target]["full"] if x]
                           or [x for x in big[target]["thumb"] if x])
        match = "✅" if str(hf1) == str(t) else "❌"
        if str(hf1) == str(t):
            ok += 1
        elif not str(t).startswith("GT"):
            bad += 1
        print(f"{target:<12}{str(t):<10}{str(hf1):<14}{match:<8}"
              f"{('有' if has_img else '无'):<22}{str(nick)[:14]}")
        detail.append({"uid": target, "big": t, "home": hf1,
                       "has_img": has_img, "nick": nick, "big_has_img": big_has})
        open(os.path.join(OUT, f"A7_{target}.bin"), "wb").write(raw)

    json.dump(detail, open(os.path.join(OUT, "avatar_crosscheck.json"), "w",
                           encoding="utf-8"), ensure_ascii=False, indent=1)
    print("-" * 100)
    print(f"一致 {ok} / 不一致 {bad}")
    print("\n结论：", "两条来源同源，大样本可信" if bad == 0
          else "🔴 两条来源不同源 —— 大样本的 f1 抓错了层级，必须作废")


if __name__ == "__main__":
    main()
