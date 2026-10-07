# -*- coding: utf-8 -*-
"""千星头像系统取证（第 5 轮）：男头 / 女头 / 自定义 三选一到底怎么编码。

思路：
  A) 批量源 —— comment/hots 每条评论内嵌作者头像块 {f1, f4, f5, f6}，一次请求最多 20 个样本。
  B) 批量源 —— levels/publish_trend/list 的 item.f6 = 作者信息（也含头像块）。
  C) 精查源 —— creator/home_info 一个个 uid 查（含从 level_id 反推的作者 uid）。
判据：
  🔴 自定义头像 = 每个用户 hash 唯一；占位头像（男/女） = 多个用户共用同一 hash。
  ⇒ 找「重复出现的 f4/f5」即可定位占位图；再与 f1 交叉，看 f1 是否随占位图变化。
只读：绝不发写请求。
"""
import json
import os
import sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import OUT, as_signed, gw, log, parse, stage_token, st, vt  # noqa: E402

# 从 .document 收集到的 9 位 uid + 由 P3 收藏列表反推的作者 uid
UID_SEEDS = [
    261958214, 124330981, 108689284, 312162743, 263919815, 112417538, 277195128,
    379733842, 340874411, 108690845, 181270446, 112966200, 238702524, 258884804,
    266832553, 342447545, 224524812, 187271049, 292031017, 282381192, 288768981,
    258046908, 312162743, 303887012, 184900181, 154618195, 289285471, 229439678,
    391968400, 317832114, 299989984, 295193340, 275949121, 262477382, 253990148,
    222681079, 185671151, 212311986, 261614718, 100385061, 312162743,
]

HOT_LEVELS = [7027512957]


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def msg(field, payload: bytes) -> bytes:
    """wire type 2 的子消息（st 只接受 str，故单列）。"""
    from capture import varint
    return bytes([(field << 3) | 2]) + varint(len(payload)) + payload


def harvest_avatar_blocks(buf, depth=0, maxd=8, out=None):
    """递归找出「头像块」：msg 内 f1 为 90000x 且可能带 f4/f5 字符串。"""
    if out is None:
        out = []
    if depth > maxd:
        return out
    items = sub(buf)
    if not items:
        return out
    # 先看这一层是不是头像块
    nums = {f: as_signed(v) for f, wt, v in items if wt == 0}
    strs = {f: v.decode("utf-8", "replace") for f, wt, v in items if wt == 2}
    if nums.get(1) in (900001, 900002, 900003) and 1 in nums:
        out.append({"f1": nums.get(1), "f4": strs.get(4), "f5": strs.get(5),
                    "f6": nums.get(6), "raw_len": len(buf)})
        # 继续往里找（一般没有）
    for f, wt, v in items:
        if wt == 2 and len(v) >= 2:
            harvest_avatar_blocks(v, depth + 1, maxd, out)
    return out


def harvest_authors(buf, depth=0, maxd=8, out=None):
    """递归找出「作者块」：{f1=uid, f2/f3=昵称, 内嵌头像块}。"""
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
            a = harvest_avatar_blocks(v, 0, 4)
            avs.extend(a)
    uid = nums.get(1)
    if uid and 1_0000_0000 < uid < 1_000_000_000 and avs:
        nick = None
        for k in (2, 3):
            s = strs.get(k)
            if s and s.isprintable() and not any(ch.isdigit() for ch in s[:1]):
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
    log(f"[auth] ok uid={uid}")

    authors = []

    # ---- A) comment/hots 批量采 ----
    for lid in HOT_LEVELS:
        for page in range(0, 4):
            cur = st(1, str(page * 20)) + vt(2, 20) + vt(3, 1)
            body = vt(1, lid) + st(2, "zh-cn") + msg(3, cur)
            r = gw("comment/hots", body, token, uid, region)
            raw = r.content
            name = f"B_hots_{lid}_p{page}"
            open(os.path.join(OUT, name + ".bin"), "wb").write(raw)
            got = harvest_authors(raw)
            log(f"[{name}] bytes={len(raw)} authors={len(got)}")
            authors.extend(got)
            if len(raw) < 40 or not got:
                break

    # ---- B) publish_trend/list ----
    for tab in ("All", "FirstPublish"):
        body = st(1, "zh-cn") + st(5, tab)
        r = gw("levels/publish_trend/list", body, token, uid, region)
        raw = r.content
        name = f"B_pubtrend_{tab}"
        open(os.path.join(OUT, name + ".bin"), "wb").write(raw)
        got = harvest_authors(raw)
        log(f"[{name}] bytes={len(raw)} authors={len(got)}")
        authors.extend(got)

    # ---- C) creator/home_info 精查 ----
    for tuid in dict.fromkeys(UID_SEEDS):
        body = vt(1, tuid) + st(2, "zh-cn")
        r = gw("creator/home_info", body, token, uid, region)
        raw = r.content
        got = harvest_authors(raw)
        for g in got:
            g["src"] = "home_info"
        authors.extend(got)

    # ---- 汇总 ----
    prof = {}
    for a in authors:
        uid_ = a["uid"]
        av = a["avatar"]
        rec = prof.setdefault(uid_, {"uid": uid_, "niks": set(), "types": set(),
                                     "full": set(), "thumb": set(), "n": 0})
        if a.get("nick"):
            rec["niks"].add(a["nick"])
        rec["types"].add(av.get("f1"))
        if av.get("f4"):
            rec["full"].add(av["f4"])
        if av.get("f5"):
            rec["thumb"].add(av["f5"])
        rec["n"] += 1

    print("\n" + "=" * 100)
    print(f"样本用户数 = {len(prof)}（原始作者块 {len(authors)} 条）")
    print("=" * 100)
    print(f"{'uid':<12}{'昵称':<16}{'f1':<9}{'自定义?':<8}{'采样':<6}")
    for uid_, r in sorted(prof.items(), key=lambda kv: -(kv[1]['n'])):
        nick = "/".join(sorted(r["niks"]))[:14]
        t = "/".join(str(x) for x in sorted(r["types"], key=lambda x: (x is None, x)))
        custom = "否" if (not r["full"] and not r["thumb"]) else "是"
        print(f"{uid_:<12}{nick:<16}{t:<9}{custom:<8}{r['n']:<6}")

    print("\n" + "=" * 100)
    print("★ f1 取值分布（只看『自定义?=是』的样本，判断 f1 是否等于『自定义』开关）")
    print("=" * 100)
    c_yes = Counter()
    c_no = Counter()
    for r in prof.values():
        has = bool(r["full"] or r["thumb"])
        for t in r["types"]:
            (c_yes if has else c_no)[t] += 1
    print(f"  有自定义 key 的样本：{dict(c_yes)}")
    print(f"  无自定义 key 的样本：{dict(c_no)}")

    print("\n" + "=" * 100)
    print("★★ 重复头像 key（🔴 多人共用同一 key ⇒ 该 key 就是占位图）")
    print("=" * 100)
    for kind in ("full", "thumb"):
        cnt = Counter()
        for r in prof.values():
            for k in r[kind]:
                cnt[k] += 1
        dup = {k: v for k, v in cnt.items() if v > 1}
        print(f"\n  [{kind}] 唯一 key 数={len(cnt)}  重复 key 数={len(dup)}")
        for k, v in sorted(dup.items(), key=lambda kv: -kv[1]):
            users = [str(r['uid']) for r in prof.values() if k in r[kind]]
            ts = set()
            for r in prof.values():
                if k in r[kind]:
                    ts |= r["types"]
            print(f"    ×{v}   f1={sorted(x for x in ts if x is not None)}   {k[:52]}")
            print(f"          users={users}")

    json.dump({str(k): {"niks": sorted(v["niks"]), "types": sorted(
        str(x) for x in v["types"]), "full": sorted(x for x in v["full"] if x),
        "thumb": sorted(x for x in v["thumb"] if x), "n": v["n"]}
        for k, v in prof.items()},
        open(os.path.join(OUT, "avatar_samples.json"), "w", encoding="utf-8"),
        ensure_ascii=False, indent=1)
    print(f"\n明细已落盘 out/avatar_samples.json（{len(prof)} 个用户）")

    # ---- D) 典型样本的完整字段树（排查有没有漏看的字段） ----
    probes = [112417538, 300664659, 310106216, 229439678,     # 900001 有 key
              263370104, 258884804, 184900181, 224524812,     # 900001 无 key
              261958214, 263919815, 183987689, 100161917,      # 900002 有/无
              108689284, 181270446]                            # 900003
    print("\n" + "=" * 100)
    print("典型样本的完整字段树（avatar 块逐字段列出）")
    print("=" * 100)
    for tuid in probes:
        body = vt(1, tuid) + st(2, "zh-cn")
        r = gw("creator/home_info", body, token, uid, region)
        raw = r.content
        name = f"C_full_{tuid}"
        open(os.path.join(OUT, name + ".bin"), "wb").write(raw)
        items = sub(raw)
        desc = []
        for f, wt, v in items:
            if f == 4 and wt == 2:
                for g, w2, x in sub(v):
                    if g == 4 and w2 == 2:
                        inner = [(h, w3, (as_signed(y) if w3 == 0
                                          else y.decode("utf-8", "replace")))
                                 for h, w3, y in sub(x)]
                        desc.append(f"avatar={inner}")
                    elif w2 == 0:
                        desc.append(f"f{g}={as_signed(x)}")
                    elif w2 == 2:
                        desc.append(f"f{g}={x.decode('utf-8', 'replace')!r}")
            elif wt == 0:
                desc.append(f"f{f}={as_signed(v)}")
        print(f"  uid={tuid:<11} bytes={len(raw):<5} {' | '.join(desc)}")


if __name__ == "__main__":
    main()
