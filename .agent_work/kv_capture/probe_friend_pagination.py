# -*- coding: utf-8 -*-
"""① levels/friend_rate 分页/完整性只读探针（2026-10-29）。

问题（用户）：好友只有十几条时接口返回全部；若有几十上百好友，是否仍完整返回？是否存在翻页参数？

做法：同一关卡发变体请求，用**正确推进 wire-2 body** 的 fields() 解析，对比 uid 集合与响应长度：
  - baseline：f1=level_id + f2="zh-cn" + f4=level_id（既有口径，10-10 探针同款）
  - f4=1 / f4=2：若 f4 是页码，列表应变化
  - 去掉 f4：若 f4 是页码/必需参数，列表应变空或报错
  - f5=10 + f7="1"：② user_friend_trend 的分页参数，若 ① 也吃这套，列表应变化

只读：仅 POST friend_rate，不写任何服务端状态；输出只落本地（uid 名单仅本地可读）。
结论回填 docs/ARCO-好友关系拓扑-可行性报告-2026-10-26.md §3。
"""
import gzip
import json
import os
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import LEVEL_MENGGONG, gw, rd_varint, st, stage_token, vt  # noqa: E402

L = LEVEL_MENGGONG


def dec(b):
    if b[:2] == b"\x1f\x8b":
        return gzip.decompress(b)
    try:
        return zlib.decompress(b)
    except Exception:
        return b


def fields(buf):
    """顶层字段遍历：🔴 wire-2 必须把 i 推进过 body（旧探针助手漏过这一步，曾导致 0 uid 误判）。"""
    out, i, n = [], 0, len(buf)
    while i < n:
        try:
            key, i = rd_varint(buf, i)
        except Exception:
            break
        f, wt = key >> 3, key & 7
        if wt == 0:
            v, i = rd_varint(buf, i)
            out.append((f, v, None))
        elif wt == 1:
            out.append((f, None, buf[i:i + 8]))
            i += 8
        elif wt == 5:
            out.append((f, None, buf[i:i + 4]))
            i += 4
        elif wt == 2:
            ln, i = rd_varint(buf, i)
            if ln is None or i + ln > n:
                break
            out.append((f, None, buf[i:i + ln]))
            i += ln
        else:
            break
    return out


def fv(buf, fno):
    for f, v, _ in fields(buf):
        if f == fno and v is not None:
            return v
    return None


def fb(buf, fno):
    for f, v, b in fields(buf):
        if f == fno and b is not None:
            return b
    return None


def uids_of(raw):
    """真实结构：顶层 f2="success" + 顶层 f4 容器；容器内条目 f1(msg){f1(msg){f1=uid}, f2=标记}。"""
    out = []
    f4 = fb(raw, 4)
    if not f4:
        return out
    for f, _v, b in fields(f4):
        if f != 1 or not b:
            continue
        inner = fb(b, 1)
        u = fv(inner, 1) if inner else None
        if u:
            out.append(u)
    return out


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))

    variants = [
        ("baseline f4=L", vt(1, L) + st(2, "zh-cn") + vt(4, L)),
        ("f4=1（若为页码）", vt(1, L) + st(2, "zh-cn") + vt(4, 1)),
        ("f4=2（若为页码）", vt(1, L) + st(2, "zh-cn") + vt(4, 2)),
        ("无 f4", vt(1, L) + st(2, "zh-cn")),
        ("f5=10 + f7=1（仿②分页参数）", vt(1, L) + st(2, "zh-cn") + vt(4, L) + vt(5, 10) + st(7, "1")),
    ]

    results = {}
    for name, body in variants:
        r = gw("levels/friend_rate", body, token, uid, region)
        raw = dec(r.content)
        us = uids_of(raw)
        results[name] = us
        print("%-32s http=%s bytes=%d uid数=%d 去重=%d" % (name, r.status_code, len(raw), len(us), len(set(us))))

    base = set(results["baseline f4=L"])
    print()
    for name, us in results.items():
        s = set(us)
        print("%-32s 与baseline相同=%s base独有=%d 变体独有=%d" % (name, s == base, len(base - s), len(s - base)))

    print()
    print("baseline uid 名单（本地留痕）= %s" % sorted(base))


if __name__ == "__main__":
    main()
