# -*- coding: utf-8 -*-
"""免登录探针：拉猛弓 developer_info（更新日志），确认字段面。
与 probe_heat_anon.py 同域名同头体系，只换 api_name。不带任何 Cookie。"""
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
    "x-rpc-device_id": "00000000-0000-0000-0000-000000000000",
}
BODY = {
    "region": "cn_gf01",
    "level_id": "7027512957",
    "agg_req_list": [{"api_name": "developer_info"}],
}
OUT = r".agent_work/evidence/heat_probe/developer_info_anon_20261015.json"


def main():
    s = requests.Session()
    s.trust_env = False
    r = s.post(URL, headers=H, json=BODY, timeout=25, verify=False)
    j = r.json()
    print("HTTP", r.status_code, "bytes", len(r.content), "retcode", j.get("retcode"))
    dn = (j["data"]["resp_map"]["developer_info"]["data"]
         .get("developer_news_response") or {})
    latest = dn.get("latest_update") or {}
    ul = dn.get("update_list") or []
    print("latest_update.version=%r content=%r" % (latest.get("version"), latest.get("content")))
    print("update_list 条数=%d" % len(ul))
    for e in ul:
        print("  %-8s content=%r" % (e.get("version"), (e.get("content") or "")[:40]))
    with open(OUT, "w", encoding="utf-8") as f:
        f.write(json.dumps(j, ensure_ascii=False, indent=1))
    print("SAVED:", OUT)


if __name__ == "__main__":
    main()
