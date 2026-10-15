# -*- coding: utf-8 -*-
"""免登录探针：拉猛弓 level/full/info 的 level_detail，确认热度/推荐率字段。
不带任何 Cookie，只用官方必需的 Referer + x-rpc-* 头。"""
import json
import requests

requests.packages.urllib3.disable_warnings()

URL = "https://bbs-api.miyoushe.com/community/ugc_community/web/api/level/full/info"
H = {
    "Content-Type": "application/json",
    "Referer": "https://www.miyoushe.com/",
    "User-Agent": "Mozilla/5.0",
    "x-rpc-language": "zh-cn",
    "x-rpc-client_type": "2",
    "x-rpc-app_version": "2.115.0",
    "x-rpc-hoyolink_client_type": "2",
    "x-rpc-device_id": "00000000-0000-0000-0000-000000000000",
}
BODY = {
    "region": "cn_gf01",
    "level_id": "7027512957",
    "uid": "261958214",
    "agg_req_list": [{"api_name": "level_detail"}],
}

s = requests.Session()
s.trust_env = False
r = s.post(URL, headers=H, json=BODY, timeout=25, verify=False)
print("HTTP", r.status_code, "bytes", len(r.content))
j = r.json()
print("retcode=%s message=%s" % (j.get("retcode"), j.get("message")))
data = j.get("data") or {}
rm = data.get("resp_map") or {}
print("resp_map keys:", list(rm.keys()))
ld = (rm.get("level_detail") or {})
print("level_detail envelope retcode:", ld.get("retcode"))
inner = (ld.get("data") or {}).get("level_detail") or (ld.get("data") or {})
print("inner keys:", list(inner.keys())[:40])
for k in ("hot_score", "good_rate", "hot_score_icon", "good_rate_icon",
          "level_name", "show_limit_play_num_str", "limit_play_num_min", "limit_play_num_max"):
    if k in inner:
        print("  %-26s = %r" % (k, inner[k]))
print("\n--- FULL level_detail (truncated 3000) ---")
print(json.dumps(inner, ensure_ascii=False)[:3000])
