# -*- coding: utf-8 -*-
"""只读探针：查猛弓（7027512957）在米游社 level/full/info 下的 game_record 块。

目的：官方已删除猛弓的段位系统 ⇒ 必须现场确认该接口对猛弓**还返回什么**：
  tier_card / played_time / played_cnt / season_status / season_status_left_time / rank_type
对照组：一个仍有段位的关卡（37092284029），用于确认端点本身可用。

凭据只从 D:/Agent/session/rank-capture-20261009/creds.json 读（只读，不外泄）。
"""
import json
import os
import sys
import time

import requests

BASE = r"D:\Agent\session\rank-capture-20261009"
API = "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"
UID = "261958214"
REGION = "cn_gf01"
TARGETS = [("猛弓(无段位系统)", "7027512957"), ("对照(有段位)", "37092284029")]


def headers():
    c = json.load(open(os.path.join(BASE, "creds.json"), encoding="utf-8"))
    raw = c["headers"]
    ck = [v for k, v in raw.items() if k.lower() == "cookie"][0]
    return {
        "Content-Type": "application/json",
        "Accept-Encoding": "identity",
        "x-rpc-language": "zh-cn",
        "x-rpc-client_type": raw.get("x-rpc-client_type", "2"),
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
    s.trust_env = False          # 绕过本机系统代理，避免被 mitmdump 二次劫持
    for label, lid in TARGETS:
        body = {
            "level_id": lid,
            "region": REGION,
            "uid": UID,
            "agg_req_list": [{"api_name": "game_record"}],
        }
        print("=" * 78)
        print("[%s] level_id=%s" % (label, lid))
        try:
            r = s.post(API, headers=headers(), json=body, timeout=20)
            print("  http=%s len=%s" % (r.status_code, len(r.content)))
            j = r.json()
            print("  retcode=%s message=%s" % (j.get("retcode"), j.get("message")))
            rm = ((j.get("data") or {}).get("resp_map") or {})
            print("  resp_map keys: %s" % list(rm.keys()))
            gr = rm.get("game_record") or {}
            print("  game_record.retcode=%s" % gr.get("retcode"))
            d = ((gr.get("data") or {}).get("get_game_record_response") or {})
            print("  ---- get_game_record_response 全字段 ----")
            print(json.dumps(d, ensure_ascii=False, indent=2)[:3000])
        except Exception as e:
            print("  ERR %s" % str(e)[:200])
        time.sleep(0.5)


if __name__ == "__main__":
    main()
