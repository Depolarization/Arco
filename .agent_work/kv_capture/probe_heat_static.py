# -*- coding: utf-8 -*-
"""探针：免鉴权 static 主机 static/levels/tiny_info —— 全量关卡卡片（含 f4 游玩计数 / f5 万分制评分）。
从 GIMW 文档 D1 §1.13 得知：GET ugc-api-static.mihoyo.com/ugc_gateway/v1/static/levels/tiny_info?raw_body=...
本探针只读。"""
import sys, os, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import requests
from capture import dump_pb, UA, DEVICE_ID

requests.packages.urllib3.disable_warnings()
HOSTS = ["https://ugc-api-static.mihoyo.com/ugc_gateway/v1/static/levels/tiny_info",
         "https://ugc-api-static.mihoyo.com/ugc_gateway/v1/static/levels/tiny_info"]
H = {"User-Agent": UA, "Accept": "*/*", "X-Rpc-Language": "zh-cn", "X-Rpc-device_id": DEVICE_ID}

for u in HOSTS[:1]:
    for label, params in [("query raw_body=''", {"raw_body": ""}), ("无参", {})]:
        try:
            r = requests.get(u, headers=H, params=params, timeout=20)
            print("=== %s | %s => http=%s bytes=%s" % (u.split('/v1/')[1], label, r.status_code, len(r.content)))
            if r.status_code == 200 and len(r.content) > 100:
                tree = dump_pb(r.content)
                print("\n".join(tree[:35]))
                open(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'evidence', 'heat_probe', 'static_tiny_sample.bin'), 'wb').write(r.content)
            else:
                print("  body:", r.content[:120])
        except Exception as e:
            print("ERR", u, label, type(e).__name__, e)
        break
