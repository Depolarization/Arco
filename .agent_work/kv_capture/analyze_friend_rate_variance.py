# -*- coding: utf-8 -*-
"""friend_rate 返回变化归因：连续拉取之间，变的是顺序、标记，还是好友集合？

只读；uid 名单仅本地落盘。
"""
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import LEVEL_MENGGONG, gw, stage_token, vt, st  # noqa: E402
from probe_friend_rate_shapes import dec, read_fields, first_field  # noqa: E402

OUT = os.path.join(HERE, "out")
L = LEVEL_MENGGONG


def entries_of(raw):
    """返回 [(uid, marker)]，按 wire 顺序。"""
    top, _ = read_fields(raw)
    cont = first_field(top, 4, 2)
    if cont is None:
        return []
    es, _ = read_fields(cont["b"])
    out = []
    for e in es:
        if e["w"] != 2:
            continue
        lvl1, _ = read_fields(e["b"])
        inner = first_field(lvl1, 1, 2)
        if inner is None:
            continue
        lvl2, _ = read_fields(inner["b"])
        u = first_field(lvl2, 1, 0)
        mk = first_field(lvl1, 2, 0) or first_field(lvl2, 2, 0)
        if u:
            out.append((u["v"], mk["v"] if mk else None))
    return out


def pull(token, uid, region, body):
    r = gw("levels/friend_rate", body, token, uid, region)
    raw = dec(r.content)
    return raw, entries_of(raw)


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    body = vt(1, L) + st(2, "zh-cn") + vt(4, L)

    pulls = []
    for i in range(3):
        raw, es = pull(token, uid, region, body)
        pulls.append(es)
        open(os.path.join(OUT, "variance_%d_%s.bin" % (i + 1, uid)), "wb").write(raw)
        print("pull#%d bytes=%d sha16=%s n=%d" %
              (i + 1, len(raw), hashlib.sha256(raw).hexdigest()[:16], len(es)))
        print("  order   = %s" % [u for u, _ in es])
        print("  markers = %s" % dict((u, m) for u, m in es))

    sets = [set(u for u, _ in es) for es in pulls]
    maps = [dict(es) for es in pulls]
    print()
    print("set_equal=%s marker_map_equal=%s order_equal=%s"
          % (sets[0] == sets[1] == sets[2],
             maps[0] == maps[1] == maps[2],
             [u for u, _ in pulls[0]] == [u for u, _ in pulls[1]] == [u for u, _ in pulls[2]]))
    print("pairwise order changed: #1->#2=%s #2->#3=%s"
          % ([u for u, _ in pulls[0]] != [u for u, _ in pulls[1]],
             [u for u, _ in pulls[1]] != [u for u, _ in pulls[2]]))

    # 与 2026-10-10 首测（friend_dump.json）对比：集合变化与标记稳定性
    old = json.load(open(os.path.join(OUT, "friend_dump.json"), encoding="utf-8"))["friend_rate"]
    old_map = dict((int(u), m) for u, _name, m in old if m is not None)
    now_map = maps[0]
    print()
    print("vs 2026-10-10: old=%d now=%d" % (len(old_map), len(now_map)))
    print("  gone   = %s" % sorted(set(old_map) - set(now_map)))
    print("  added  = %s" % sorted(set(now_map) - set(old_map)))
    changed = sorted((u, old_map[u], now_map[u]) for u in set(old_map) & set(now_map)
                     if old_map[u] != now_map[u])
    print("  marker_changed = %s" % changed)

    json.dump({"pulls": [[[u, m] for u, m in es] for es in pulls],
               "sets_equal": sets[0] == sets[1] == sets[2],
               "markers_equal": maps[0] == maps[1] == maps[2],
               "vs_1010": {"gone": sorted(set(old_map) - set(now_map)),
                           "added": sorted(set(now_map) - set(old_map)),
                           "marker_changed": changed}},
              open(os.path.join(OUT, "variance_%s.json" % uid), "w", encoding="utf-8"),
              indent=1)


if __name__ == "__main__":
    main()
