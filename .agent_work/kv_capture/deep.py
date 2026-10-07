# -*- coding: utf-8 -*-
"""深挖 P5/P6：非收藏关卡到底能不能拿到「累计局数」"""
import os
import sys
import time
from collections import Counter

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from capture import parse, looks_text, as_signed  # noqa

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")
read = lambda n: open(os.path.join(OUT, n + ".bin"), "rb").read()
sub = lambda v: (parse(v) if _ok(v) else [])


def _ok(v):
    try:
        parse(v)
        return True
    except Exception:
        return False


def flat(v, depth=0, maxdepth=6):
    """递归展平成可读行"""
    lines = []
    if depth > maxdepth:
        return lines
    it = sub(v)
    if not it:
        s = looks_text(v)
        return ["  " * depth + (repr(s) if s is not None else f"bytes({len(v)})")]
    for f, wt, vv in it:
        pad = "  " * depth
        if wt == 0:
            lines.append(f"{pad}f{f} = {as_signed(vv)}")
        elif wt == 2:
            s = looks_text(vv)
            inner = sub(vv)
            if s is not None and not inner:
                lines.append(f"{pad}f{f} = {s!r}")
            elif inner:
                lines.append(f"{pad}f{f} {{")
                lines.extend(flat(vv, depth + 1, maxdepth))
                lines.append(f"{pad}}}")
            else:
                lines.append(f"{pad}f{f} = bytes({len(vv)})")
        else:
            lines.append(f"{pad}f{f} = wt{wt}")
    return lines


def ts(t):
    return time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(t))


for n in ("P5_trend_page_1", "P5_trend_page_2", "P6_user_latest_play_trend"):
    print("=" * 72)
    print(n)
    print("=" * 72)
    print("\n".join(flat(read(n))))
    print()

# 汇总：trend_page / latest_trend 里出现过哪些 level_id、各带哪些数值字段
print("=" * 72)
print("汇总：游玩史端点里的关卡 id 与其数值字段")
print("=" * 72)


def rows_of(buf, container=6):
    out = []
    for f, wt, v in parse(buf):
        if f == container and wt == 2:
            it = sub(v)
            if not it:
                continue
            d = {}
            names = {}
            for ff, ww, vv in it:
                if ww == 0:
                    d[ff] = as_signed(vv)
                elif ww == 2:
                    s = looks_text(vv)
                    if s is not None and len(s) < 60:
                        names[ff] = s
                    else:
                        subit = sub(vv)
                        nums = [as_signed(x) for g, w2, x in subit if w2 == 0]
                        if nums:
                            d[ff] = nums
            # 关卡 id 通常嵌在 f2 子消息里
            lid = None
            for ff, ww, vv in it:
                if ww == 2:
                    for g, w2, x in sub(vv):
                        if g == 1 and w2 == 0:
                            lid = as_signed(x)
                            break
                if lid:
                    break
            out.append((lid, names, d))
    return out


for n in ("P5_trend_page_1", "P5_trend_page_2", "P6_user_latest_play_trend"):
    print(f"--- {n} ---")
    for lid, names, d in rows_of(read(n)):
        nm = names.get(2) or names.get(1) or "?"
        nums = {k: v for k, v in d.items() if isinstance(v, int)}
        lists = {k: v for k, v in d.items() if isinstance(v, list)}
        extra = {}
        for k, v in d.items():
            if isinstance(v, int) and 1_700_000_000 < v < 2_000_000_000:
                extra[f"f{k}(ts)"] = ts(v)
        print(f"  id={lid} name={nm!r} 数值={nums} 子数组={lists} 时间={extra}")
