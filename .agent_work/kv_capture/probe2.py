# -*- coding: utf-8 -*-
"""第二轮只读探测：非收藏关卡的「累计局数」到底藏在哪个端点"""
import json
import os
import sys
import time
import urllib.parse

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import requests  # noqa
from capture import (  # noqa
    HOST_UGC_API, GW_PREFIX, DEVICE_ID, UA, ds1, ds2, SALT_CT5, AUTH_APPID,
    PATH_UGC_TOKEN, vt, st, packed, parse, looks_text, as_signed,
    LEVEL_MENGGONG, OUT, log,
)


def reload_token():
    """从既有 stoken 现场重签 ugc_token（本轮沿用上一轮的 device_id）"""
    import capture
    sess = json.load(open(os.path.join(os.path.dirname(OUT), "session.json"), encoding="utf-8"))
    return capture.stage_token(sess["stoken"], sess["mid"], sess["aid"])


def gw(path, body, token, uid, region):
    url = f"https://{HOST_UGC_API}{GW_PREFIX}/{path}"
    headers = {
        "User-Agent": UA,
        "Content-Type": "application/x-protobuf",
        "Accept": "*/*",
        "X-Rpc-Language": "zh-cn",
        "X-Rpc-Ugc_hk4e_token": token,
        "X-Rpc-Ugc_login_uid": uid,
        "X-Rpc-Ugc_login_region": region,
        "X-Rpc-device_id": DEVICE_ID,
    }
    return requests.post(url, data=body, headers=headers, timeout=20)


def flat(v, depth=0, maxdepth=8):
    try:
        it = parse(v)
    except Exception:
        s = looks_text(v)
        return ["  " * depth + (repr(s) if s is not None else f"bytes({len(v)})")]
    if not it:
        return ["  " * depth + "<空>"]
    lines = []
    for f, wt, vv in it:
        pad = "  " * depth
        if wt == 0:
            lines.append(f"{pad}f{f} = {as_signed(vv)}")
        elif wt == 2:
            s = looks_text(vv)
            try:
                inner = parse(vv)
            except Exception:
                inner = []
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


def probe(name, path, body, token, uid, region, note=""):
    r = gw(path, body, token, uid, region)
    raw = r.content
    open(os.path.join(OUT, name + ".bin"), "wb").write(raw)
    with open(os.path.join(OUT, name + ".txt"), "w", encoding="utf-8") as f:
        f.write(f"### {name}\npath={path}\nhttp={r.status_code} bytes={len(raw)}\n"
                f"req_hex={body.hex()}\nnote={note}\n\n")
        f.write("\n".join(flat(raw)))
    log(f"[{name}] http={r.status_code} bytes={len(raw)}")
    return raw


if __name__ == "__main__":
    token, uid, region = reload_token()
    log(f"token 就绪 uid={uid} region={region}")
    ms = int(time.time() * 1000)
    L = LEVEL_MENGGONG

    # P7 关卡详情：是否含「我的」个人统计块
    probe("P7_level_detail", "levels/detail",
          vt(1, L) + st(2, "zh-cn") + st(4, f"LevelDetail_{L}"),
          token, uid, region, "看是否有个人游玩统计块")

    # P8 成就解锁进度（公共口径；顺便看结构）
    probe("P8_achievement_unlock", "levels/achievement/level_achievement_unlock_info",
          vt(1, L) + st(2, "zh-cn") + st(4, f"LevelDetail_{L}"),
          token, uid, region, "成就解锁分布")

    # P9 成就包
    probe("P9_achievement_multi", "levels/achievement/level_multi_info",
          packed(1, [L]) + st(2, "zh-cn"),
          token, uid, region, "关卡成就包")

    # P10 trend_page：换 tag 与游标，看是否出现 f6/f7/f8（计数族）
    for tag, pg in (("PlayActivity/1", 0), ("PlayActivity/1", 1),
                    ("Init/%d_6" % ms, 1), ("RequestLevelLibraryPage/%d_1" % ms, 1)):
        nm = f"P10_trend_{abs(hash(tag)) % 997}_{pg}"
        probe(nm, "levels/collection/user_play_trend_info_page",
              st(1, "zh-cn") + st(3, tag) + vt(4, pg),
              token, uid, region, f"tag={tag} f4={pg}")

    # P11 最近游玩趋势：换 tag 看槽位是否变化
    for tag in ("RequestLevelLibraryPage/%d_1" % ms, "Init/%d_6" % ms, "PlayActivity/1"):
        nm = f"P11_latest_{abs(hash(tag)) % 997}"
        probe(nm, "levels/collection/user_latest_play_trend_info",
              st(1, "zh-cn") + st(3, tag),
              token, uid, region, f"tag={tag}")

    # P12 结算推荐位（确认不是我的历史）
    probe("P12_settle_rec", "levels/settle/rec",
          st(1, "zh-cn") + st(3, "Settle_%d_1" % ms),
          token, uid, region, "结算推荐位")
    log("=== 第二轮探测完成 ===")
