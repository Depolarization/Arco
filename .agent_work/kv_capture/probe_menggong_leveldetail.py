# -*- coding: utf-8 -*-
"""拉取猛弓（7027512957）的 level_detail 全字段，找「人数 / 模式 / 玩法」线索。"""
import json
import os

import requests

BASE = r"D:\Agent\session\rank-capture-20261009"
API = "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"


def headers():
    c = json.load(open(os.path.join(BASE, "creds.json"), encoding="utf-8"))
    raw = c["headers"]
    ck = [v for k, v in raw.items() if k.lower() == "cookie"][0]
    return {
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


def main():
    s = requests.Session()
    s.trust_env = False
    body = {"region": "cn_gf01", "level_id": "7027512957",
            "agg_req_list": [{"api_name": "level_detail"}]}
    r = s.post(API, headers=headers(), json=body, timeout=25)
    j = r.json()
    d = (((j.get("data") or {}).get("resp_map") or {}).get("level_detail") or {}).get("data") or {}
    print(json.dumps(d, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()
