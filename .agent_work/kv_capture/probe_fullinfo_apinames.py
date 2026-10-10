# -*- coding: utf-8 -*-
"""枚举米游社 level/full/info 的 agg_req_list.api_name 候选，找隐藏端点。

背景：已知可用 api_name = level_detail / game_record / reply_card / playing_friend /
      recommend_level / developer_info / config。
目的：试探是否存在「赛季列表 / 段位历史 / 排行榜」类 api_name。
判据：返回体里出现该 key 且 data 非空 / retcode==0 且不是 "api_name not found"。
"""
import json
import os
import time

import requests

BASE = r"D:\Agent\session\rank-capture-20261009"
API = "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"
UID = "261958214"
REGION = "cn_gf01"
LEVEL = "7027512957"   # 猛弓

CANDS = [
    "level_detail", "game_record", "reply_card", "playing_friend",
    "recommend_level", "developer_info", "config",
    # 猜测
    "season", "seasons", "season_list", "season_info", "season_status",
    "tier", "tier_info", "tier_list", "rank", "rank_info", "rank_list",
    "leaderboard", "leader_board", "ladder", "ranking",
    "level_tier", "level_rank", "user_level_tier", "user_level_tier_best_record",
    "play_time", "play_record", "level_stat", "level_stats", "stat",
    "achievement", "collection", "user_info", "user_level_info",
]


def headers():
    c = json.load(open(os.path.join(BASE, "creds.json"), encoding="utf-8"))
    raw = c["headers"]
    ck = [v for k, v in raw.items() if k.lower() == "cookie"][0]
    return {
        "Content-Type": "application/json",
        "Accept-Encoding": "identity",
        "x-rpc-language": "zh-cn",
        "x-rpc-client_type": raw.get("x-rpc_client_type", "2"),
        "x-rpc-app_version": raw.get("x-rpc-app_version", "2.115.0"),
        "x-rpc-device_id": raw.get("x-rpc-device_id", ""),
        "x-rpc-game_env": "",
        "x-rpc-hoyolink_client_type": "2",
        "User-Agent": "Mozilla/5.0",
        "cookie": ck,
        "Referer": "https://www.miyoushe.com/",
    }


def main():
    s = requests.Session()
    s.trust_env = False
    h = headers()
    for name in CANDS:
        body = {
            "region": REGION,
            "level_id": LEVEL,
            "uid": UID,
            "agg_req_list": [{"api_name": name}],
        }
        try:
            r = s.post(API, headers=h, json=body, timeout=20)
            j = r.json()
            rm = ((j.get("data") or {}).get("resp_map") or {})
            entry = rm.get(name)
            if entry is None:
                print("%-34s ❌ 无该 key（resp_map=%s）" % (name, list(rm.keys())))
            else:
                d = entry.get("data")
                rc = entry.get("retcode")
                msg = (entry.get("message") or "")[:60]
                size = len(json.dumps(d, ensure_ascii=False)) if d else 0
                mark = "✅" if (rc == 0 and size > 2) else "🟡"
                print("%-34s %s rc=%s size=%s %s" % (name, mark, rc, size, msg))
        except Exception as e:
            print("%-34s ERR %s" % (name, str(e)[:70]))
        time.sleep(0.35)


if __name__ == "__main__":
    main()
