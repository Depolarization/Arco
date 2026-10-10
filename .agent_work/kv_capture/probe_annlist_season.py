# -*- coding: utf-8 -*-
"""拉取官方公告列表（hk4e-api，免鉴权），打印千星奇域分组 + 全部「活动」标签条目的时间区间。

目的：验证「用活动条目的 start_time/end_time 作为赛季起止」是否成立。
"""
import json
import urllib.parse

import requests

requests.packages.urllib3.disable_warnings()

BASE = "https://hk4e-api.mihoyo.com/common/hk4e_cn/announcement/api/getAnnList"
Q = {
    "game": "hk4e",
    "game_biz": "hk4e_cn",
    "lang": "zh-cn",
    "bundle_id": "hk4e_cn",
    "platform": "pc",
    "region": "cn_gf01",
    "level": "60",
    "uid": "261958214",
}


def main():
    s = requests.Session()
    s.trust_env = False
    r = s.get(BASE + "?" + urllib.parse.urlencode(Q), timeout=25, verify=False)
    j = r.json()
    print("retcode=%s message=%s  http=%s" % (j.get("retcode"), j.get("message"), r.status_code))
    groups = (j.get("data") or {}).get("list") or []
    for g in groups:
        items = g.get("list") or []
        # 只关心千星奇域分组 与 含「活动」标签的条目
        names = {i.get("type_label") for i in items}
        for it in items:
            tl = it.get("type_label") or ""
            tag = it.get("tag_label") or ""
            title = it.get("title") or ""
            if ("千星" in tl) or ("赛季" in title) or (tag == "活动"):
                print("  [%-6s][%-4s] ann_id=%-6s %s ~ %s  | %s"
                      % (tl, tag, it.get("ann_id"), it.get("start_time"), it.get("end_time"), title[:52]))
    print()
    print("=== 千星奇域分组标题 ===")
    for g in groups:
        items = g.get("list") or []
        if items and any("千星" in (i.get("type_label") or "") for i in items):
            print("  type_list id=%s name=%s 条数=%s" % (g.get("type_id"), g.get("type_name"), len(items)))


if __name__ == "__main__":
    main()
