# -*- coding: utf-8 -*-
"""探针：用 session.json 派生 ugc_token，打 ugc-api 关卡卡片端点，找「总热度」类字段。
只读：不写任何库、不改任何文件（除本脚本自身）。"""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import requests
from capture import stage_token, gw, HOST_UGC_API, GW_PREFIX, dump_pb, post_json, HOST_TAKUMI, PATH_GEN_AUTH_KEY, DEVICE_ID

requests.packages.urllib3.disable_warnings()
HERE = os.path.dirname(os.path.abspath(__file__))
d = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
try:
    token, uid, region = stage_token(d["stoken"], d.get("mid"), d.get("aid"))
    print("ugc_token OK len=%d uid=%s region=%s" % (len(token), uid, region))
except SystemExit as e:
    print("⚠️ token 派生失败（凭据可能过期）：", e)
    raise SystemExit(1)

# levels/batch_tiny_info：关卡卡片批量（含 f4 游玩计数 / f5 万分制评分）
# 请求体：f1 为关卡 id 列表（混淆/bytes，先试简单 packed）
LEV = 7027512957
from capture import vt, st, packed, varint, tag
# 试 body: f1(1)=level_id
body = vt(1, LEV)
for name, path, b in [
    ("batch_tiny", "levels/batch_tiny_info", body),
    ("play_time", "levels/play_time", vt(1, LEV)),
]:
    r = gw(path, b, token, uid, region)
    print("\n===== %s http=%s bytes=%s =====" % (name, r.status_code, len(r.content)))
    print("\n".join(dump_pb(r.content)[:60]))
