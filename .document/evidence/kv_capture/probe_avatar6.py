# -*- coding: utf-8 -*-
"""第六轮头像取证：用用户提供的 ground truth（默认男头 / 默认女头）定案 f1 语义。

ground truth（用户提供）：
  uid 221445043 昵称「欧」      → 默认男头（占位图 a2411b4e...）
  uid 118234121 昵称「青柠檬」  → 默认女头（占位图 9af26433...）

对照（此前已采）：
  261958214 Oscuro        自定义图  f1=900002
  108689284 饭团Fine      自定义图  f1=900003
  312162743 愚龙众第四席   无自定义图 f1=900002
  124330981 高山流水       自定义图  f1=900002

只读，不发写请求。
"""
import json
import os
import sys

import requests

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import (OUT, as_signed, dump_pb, gw, log, parse,  # noqa: E402
                     stage_token, st, vt)

AVATAR_CDN = "cngf01-picture-download.yuanshen.com"

TARGETS = [
    (221445043, "★默认男头·欧", "GT-MALE"),
    (118234121, "★默认女头·青柠檬", "GT-FEMALE"),
    (261958214, "我自己(自定义)", "CUSTOM"),
    (124330981, "高山流水(自定义)", "CUSTOM"),
    (108689284, "饭团Fine(自定义)", "CUSTOM"),
    (312162743, "愚龙众第四席(无图)", "NONE"),
]


def sub(v):
    try:
        return parse(v)
    except Exception:
        return []


def dump_full(raw, prefix=""):
    """递归 dump，把 varint 全按 signed 显示，string 尝试 utf-8。"""
    lines = []
    for f, wt, v in sub(raw):
        if wt == 0:
            lines.append(f"{prefix}f{f}(varint) = {as_signed(v)}")
        elif wt == 2:
            try:
                s = v.decode("utf-8")
                if s.isprintable() and len(s) < 120:
                    lines.append(f"{prefix}f{f}(str) = {s!r}")
                    continue
            except Exception:
                pass
            inner = sub(v)
            if inner:
                lines.append(f"{prefix}f{f}(msg, {len(v)}B):")
                lines.extend(dump_full(v, prefix + "  "))
            else:
                lines.append(f"{prefix}f{f}(bytes) = {v.hex()[:80]}")
        else:
            lines.append(f"{prefix}f{f}(wt{wt}) = {v.hex()[:40]}")
    return lines


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    log(f"[auth] token len={len(token)} uid={uid} region={region}")

    results = []
    for target_uid, who, tag in TARGETS:
        body = vt(1, target_uid) + st(2, "zh-cn")
        r = gw("creator/home_info", body, token, uid, region)
        raw = r.content
        name = f"A6_{target_uid}"
        open(os.path.join(OUT, name + ".bin"), "wb").write(raw)
        with open(os.path.join(OUT, name + ".txt"), "w", encoding="utf-8") as f:
            f.write(f"### creator/home_info f1={target_uid} ({who}) [{tag}]\n"
                    f"req_hex={body.hex()}\nhttp={r.status_code} bytes={len(raw)}\n\n")
            f.write("\n".join(dump_pb(raw)))
        log(f"[{name}] http={r.status_code} bytes={len(raw)}")

        rec = {"uid": target_uid, "who": who, "tag": tag, "bytes": len(raw),
               "full": dump_full(raw)}
        # 提取 f4 资料块
        for f, wt, v in sub(raw):
            if f == 4 and wt == 2:
                av = {}
                for g, w2, x in sub(v):
                    if g == 1 and w2 == 0:
                        rec["resp_uid"] = as_signed(x)
                    elif g == 3 and w2 == 2:
                        rec["nickname"] = x.decode("utf-8", "replace")
                    elif g == 4 and w2 == 2:
                        a = {}
                        for h, w3, y in sub(x):
                            if w3 == 0:
                                a[f"f{h}"] = as_signed(y)
                            elif w3 == 2:
                                a[f"f{h}"] = y.decode("utf-8", "replace")
                        av = a
                        rec["avatar_hex"] = x.hex()
                    elif g == 5 and w2 == 0:
                        rec["count_f5"] = as_signed(x)
                rec["avatar"] = av
        results.append(rec)

    json.dump(results, open(os.path.join(OUT, "avatar_gt.json"), "w",
                            encoding="utf-8"), ensure_ascii=False, indent=1)

    print("\n" + "=" * 84)
    print("creator/home_info —— ground truth 对照表")
    print("=" * 84)
    hdr = f"{'uid':<12}{'标签':<10}{'昵称':<14}{'f1':<10}{'有原图f4':<10}{'有缩略f5':<10}{'f6':<6}{'bytes'}"
    print(hdr)
    print("-" * 84)
    for rec in results:
        av = rec.get("avatar") or {}
        f1 = av.get("f1")
        has4 = "✅" if isinstance(av.get("f4"), str) else "—"
        has5 = "✅" if isinstance(av.get("f5"), str) else "—"
        f6 = av.get("f6", "—")
        print(f"{rec['uid']:<12}{rec['tag']:<10}{str(rec.get('nickname'))[:12]:<14}"
              f"{str(f1):<10}{has4:<10}{has5:<10}{str(f6):<6}{rec['bytes']}")

    print("\n" + "=" * 84)
    print("逐个用户的完整字段 dump")
    print("=" * 84)
    for rec in results:
        print(f"\n--- {rec['uid']} {rec['who']} [{rec['tag']}] "
              f"nickname={rec.get('nickname')!r} ---")
        print(f"  头像块原始 hex = {rec.get('avatar_hex')}")
        for line in rec["full"]:
            print("  " + line)

    # ---- 假设检验 ----
    print("\n" + "=" * 84)
    print("假设检验：f1 能否区分 男头/女头")
    print("=" * 84)
    gt = {r["tag"]: (r.get("avatar") or {}).get("f1")
          for r in results if r["tag"].startswith("GT")}
    print(f"  GT 男头 f1 = {gt.get('GT-MALE')}")
    print(f"  GT 女头 f1 = {gt.get('GT-FEMALE')}")
    if gt.get("GT-MALE") is not None and gt.get("GT-FEMALE") is not None:
        if gt["GT-MALE"] != gt["GT-FEMALE"]:
            print("  ⇒ ✅ 两者不同！f1 可区分男女")
        else:
            print("  ⇒ ❌ 两者相同！f1 不能区分男女")

    # 再下两张占位图，与已知形态对比
    print("\n" + "=" * 84)
    print("URL 连通性复核")
    print("=" * 84)
    for rec in results:
        av = rec.get("avatar") or {}
        for key in ("f5", "f4"):
            h = av.get(key)
            if isinstance(h, str) and len(h) > 40:
                url = f"https://{AVATAR_CDN}/{h}"
                try:
                    rr = requests.get(url, timeout=15,
                                      headers={"User-Agent": "Arco/0.1 (Android; read-only)"})
                    print(f"  [{rr.status_code}] {len(rr.content):>7}B "
                          f"{rec['tag']:<12}{key} {h[:40]}...")
                except Exception as e:
                    print(f"  [ERR] {rec['uid']} {key}: {e}")


if __name__ == "__main__":
    main()
