# -*- coding: utf-8 -*-
"""一次性探针：creator/home_info 对 peer 157777921 与控制组（自己 261958214）的返回。
只读：只发 home_info 读请求。用于定位「同玩者资料缺失」是端点不回还是客户端没拉。
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "kv_capture"))

from capture import OUT, dump_pb, gw, log, stage_token, st, vt  # noqa: E402

TARGETS = [
    (157777921, "同玩者(截图中的peer)"),
    (261958214, "我自己(对照)"),
    (277195128, "我的另一个账号(对照2)"),
]


def sub(v):
    try:
        from capture import parse
        return parse(v)
    except Exception:
        return []


def main():
    sess = json.load(open(os.path.join(HERE, "..", "kv_capture", "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    log(f"[auth] token len={len(token)} uid={uid} region={region}")

    for target_uid, who in TARGETS:
        body = vt(1, target_uid) + st(2, "zh-cn")
        r = gw("creator/home_info", body, token, uid, region)
        raw = r.content
        out = os.path.join(HERE, f"probe_peer_{target_uid}.txt")
        with open(out, "w", encoding="utf-8") as f:
            f.write(f"### creator/home_info f1={target_uid} ({who})\n"
                    f"req_hex={body.hex()}\nhttp={r.status_code} bytes={len(raw)}\n\n")
            f.write("\n".join(dump_pb(raw)))
        log(f"[{target_uid} {who}] http={r.status_code} bytes={len(raw)}")
        rec = {"uid": target_uid, "who": who, "bytes": len(raw)}
        for f, wt, v in sub(raw):
            if f == 1 and wt == 2:
                rec["status"] = v.decode("utf-8", "replace")
            elif f == 4 and wt == 2:
                prof = {}
                for g, w2, x in sub(v):
                    if g == 3 and w2 == 2:
                        prof["nickname"] = x.decode("utf-8", "replace")
                    elif g == 4 and w2 == 2:
                        av = {}
                        for h, w3, y in sub(x):
                            av[f"f{h}"] = y.decode("utf-8", "replace") if w3 == 2 else str(y)
                        prof["avatar"] = av
                    elif w2 == 0:
                        prof[f"f{g}"] = str(x)
                    else:
                        prof[f"f{g}"] = x.decode("utf-8", "replace") if isinstance(x, bytes) else str(x)
                rec["profile"] = prof
            else:
                rec.setdefault("other", []).append((f, wt, v.hex() if isinstance(v, bytes) else str(v)))
        print(json.dumps(rec, ensure_ascii=False, indent=1))
        print(f"  -> 详情: {out}")


if __name__ == "__main__":
    main()
