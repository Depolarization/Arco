# -*- coding: utf-8 -*-
"""探针：确认「与我相关的、游玩过某关卡的好友」类端点，并列出能拿到的字段。

覆盖候选：
  ① ugc-api  levels/friend_rate                     —— 文档记为「好友评分名单 / 好友 uid 列表」
  ② ugc-api  levels/trend/user_friend_trend          —— 文档记为「好友按天游玩趋势（85 天）」
  ③ ugc-api  levels/friend                           —— 端点普查基线里出现但 0 次调用（未探明）
  ④ 米游社   level/full/info  api_name=playing_friend —— 抓包里出现过，含 uid/avatar/nickname/total

凭据只从本目录 session.json 读（stoken 纯服务端派生 ugc_token），不外泄、不落盘。
"""
import gzip
import json
import os
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import LEVEL_MENGGONG, gw, st, stage_token, vt  # noqa: E402

import requests  # noqa: E402

requests.packages.urllib3.disable_warnings()

MIYOUSHE = "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"
CREDS = r"D:\Agent\session\rank-capture-20261009\creds.json"


def decompress(b):
    if b[:2] == b"\x1f\x8b":
        return gzip.decompress(b)
    try:
        return zlib.decompress(b)
    except Exception:
        return b


def walk(buf, depth=0, maxdepth=6):
    """把 protobuf 递归打印成树；子消息用「可全解析为合法 tag」来判定。"""
    from capture import rd_varint  # noqa
    out = []
    i, n = 0, len(buf)
    while i < n and depth <= maxdepth:
        try:
            key, i = rd_varint(buf, i)
        except Exception:
            return out, False
        f, wt = key >> 3, key & 7
        if f == 0 or wt not in (0, 1, 2, 5):
            return out, False
        if wt == 0:
            v, i = rd_varint(buf, i)
            out.append("  " * depth + "f%d = %d" % (f, v))
        elif wt == 1:
            i += 8
            out.append("  " * depth + "f%d = <8B>" % f)
        elif wt == 5:
            i += 4
            out.append("  " * depth + "f%d = <4B>" % f)
        else:
            ln, i = rd_varint(buf, i)
            if i + ln > n:
                return out, False
            sub = buf[i:i + ln]
            i += ln
            try:
                txt = sub.decode("utf-8")
                printable = all(32 <= ord(c) < 127 or c in "\r\n\t" or ord(c) > 0x2000 for c in txt)
            except Exception:
                printable = False
            if printable and txt:
                out.append("  " * depth + "f%d = %r" % (f, txt[:120]))
            else:
                inner, ok = walk(sub, depth + 1, maxdepth)
                if ok and inner:
                    out.append("  " * depth + "f%d = {" % f)
                    out.extend(inner)
                    out.append("  " * depth + "}")
                else:
                    out.append("  " * depth + "f%d = <%dB>" % (f, ln))
    return out, True


def ugc(name, path, body, token, uid, region):
    print("=" * 78)
    print("[ugc-api] %s   path=%s" % (name, path))
    try:
        r = gw(path, body, token, uid, region)
        raw = decompress(r.content)
        print("  http=%s len=%s" % (r.status_code, len(raw)))
        tree, _ = walk(raw)
        if tree:
            print("\n".join("  " + t for t in tree[:60]))
        else:
            print("  (无字段 / 空响应)  hex=%s" % raw[:80].hex())
    except Exception as e:
        print("  ERR %s" % str(e)[:200])


def miyoushe_playing_friend():
    print("=" * 78)
    print("[米游社] level/full/info api_name=playing_friend")
    try:
        c = json.load(open(CREDS, encoding="utf-8"))
        raw = c["headers"]
        ck = [v for k, v in raw.items() if k.lower() == "cookie"][0]
        h = {
            "Content-Type": "application/json",
            "Accept-Encoding": "identity",
            "x-rpc-language": "zh-cn",
            "x-rpc-client_type": raw.get("x-rpc_client_type", "2"),
            "x-rpc-app_version": raw.get("x-rpc_app_version", "2.115.0"),
            "x-rpc-device_id": raw.get("x-rpc-device_id", ""),
            "x-rpc-game_env": "",
            "x-rpc-hoyolink_client_type": "2",
            "User-Agent": "Mozilla/5.0",
            "cookie": ck,
            "Referer": "https://www.miyoushe.com/",
        }
        body = {"region": "cn_gf01", "level_id": str(LEVEL_MENGGONG), "uid": "261958214",
                "agg_req_list": [{"api_name": "playing_friend"}]}
        s = requests.Session()
        s.trust_env = False
        j = s.post(MIYOUSHE, headers=h, json=body, timeout=25).json()
        print("  retcode=%s message=%s" % (j.get("retcode"), j.get("message")))
        rm = (j.get("data") or {}).get("resp_map") or {}
        pf = (rm.get("playing_friend") or {}).get("data") or {}
        print(json.dumps(pf, ensure_ascii=False, indent=2)[:1800])
    except Exception as e:
        print("  ERR %s" % str(e)[:200])


def main():
    sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
    token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
    L = LEVEL_MENGGONG

    # ① friend_rate：f1=level_id f2=lang f4=level_id
    ugc("friend_rate", "levels/friend_rate",
        vt(1, L) + st(2, "zh-cn") + vt(4, L), token, uid, region)

    # ② user_friend_trend：f1=level_id f2=lang f4=页码 f5=每页天数 f7='1'
    ugc("user_friend_trend", "levels/trend/user_friend_trend",
        vt(1, L) + st(2, "zh-cn") + vt(4, 1) + vt(5, 10) + st(7, "1"), token, uid, region)

    # ③ levels/friend（未探明）：先试 f1=level_id f2=lang
    ugc("levels/friend", "levels/friend",
        vt(1, L) + st(2, "zh-cn"), token, uid, region)

    # ④ 米游社 playing_friend
    miyoushe_playing_friend()


if __name__ == "__main__":
    main()
