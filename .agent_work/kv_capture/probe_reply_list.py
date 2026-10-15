# -*- coding: utf-8 -*-
"""探针：免登录拉猛弓评论 reply/list（GIMW UgcWebClient 的参数格式：uid + cursor{next,size,sort_type}）。
用途：确认详情页评论链路免鉴权可得 + 字段面。只读。"""
import sys, os, json
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import requests
from capture import UA, DEVICE_ID

requests.packages.urllib3.disable_warnings()
URL = "https://bbs-api.miyoushe.com/community/ugc_community/web/api/reply/list"
H = {
    "Referer": "https://www.miyoushe.com/",
    "User-Agent": UA,
    "x-rpc-language": "zh-cn",
    "x-rpc-client_type": "2",
    "x-rpc-app_version": "2.115.0",
    "x-rpc-device_id": DEVICE_ID,
    "Content-Type": "application/json",
}

def main():
    body = {"uid": "0", "region": "cn_gf01", "level_id": "7027512957",
            "cursor": {"next": "", "size": 20, "sort_type": "SORT_TYPE_HOT"}}
    r = requests.post(URL, headers=H, json=body, timeout=25)
    j = r.json()
    d = j.get("data") or {}
    cl = d.get("reply_list") or []
    print("retcode=%s total=%s 本页=%s has_more=%s bytes=%s" % (
        j.get("retcode"), d.get("total"), len(cl),
        (d.get("cursor") or {}).get("has_more"), len(r.content)))
    if cl:
        c = cl[0]
        print("首条键:", list(c.keys()))
        ui = c.get("user_info") or {}
        print("  user_info 键:", list(ui.keys()))
        rs = c.get("reply_stat") or {}
        print("  reply_stat 键:", list(rs.keys()))
        print("  昵称=%r 内容=%r is_recommend=%s is_owner=%s floor_id=%s 赞=%s 回复=%s 子回复数=%s" % (
            ui.get("nickname"), (c.get("content") or "")[:40], c.get("is_recommend"),
            c.get("is_owner"), c.get("floor_id"), rs.get("like_num"),
            rs.get("reply_num"), len(c.get("sub_replies") or [])))
    out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "evidence", "heat_probe", "reply_list_anon_20261015.json")
    open(out, "w", encoding="utf-8").write(json.dumps(j, ensure_ascii=False, indent=1))
    print("SAVED:", out)

if __name__ == "__main__":
    main()
