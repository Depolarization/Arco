# -*- coding: utf-8 -*-
"""一次性验证脚本：stoken → cookie_token → 调 arco-auth（验证 auth_ok 计数路径）。

只读 + 一次正常登录：不写任何业务表，只在服务端留下一条 auth_ok 匿名计数。
"""
import json
import os
import sys
import urllib.parse
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
SESSION = os.path.join(HERE, "..", "kv_capture", "session.json")
AUTH_FN = "https://auvlvmmvelfdovwbhlvv.supabase.co/functions/v1/arco-auth"
ANON_KEY = "sb_publishable_r5EaKDOYUWZA2dwdvqxnxw_tML4tfkG"
COOKIE_INFO = "https://api-takumi.mihoyo.com/auth/api/getCookieAccountInfoBySToken"


def get_json(url: str, cookie: str):
    req = urllib.request.Request(url, headers={"Cookie": cookie, "Accept": "application/json",
                                              "User-Agent": "okhttp/4.12.0"})
    with urllib.request.urlopen(req, timeout=20) as r:
        return json.loads(r.read().decode("utf-8"))


def main():
    s = json.load(open(SESSION, encoding="utf-8"))
    stoken, mid, aid, uid = s["stoken"], s.get("mid"), s.get("aid"), s["uid"]
    cookie = f"stoken={stoken}"
    if mid:
        cookie += f"; mid={mid}; account_mid_v2={mid}"
    if aid:
        cookie += f"; stuid={aid}; account_id={aid}"

    j = get_json(COOKIE_INFO, cookie)
    data = j.get("data") or {}
    cookie_token = data.get("cookie_token") or ""
    print(f"[cookie_token] retcode={j.get('retcode')} len={len(cookie_token)}")
    if not cookie_token:
        print("  未取到 cookie_token（协议变更或凭据失效）⇒ 放弃验证")
        return 1

    body = json.dumps({
        "cookieToken": cookie_token,
        "accountId": str(aid),
        "gameUid": str(uid),
        "version": "1.0.1",
        "platform": "android",
    }).encode("utf-8")
    req = urllib.request.Request(
        AUTH_FN, data=body, method="POST",
        headers={"Content-Type": "application/json", "apikey": ANON_KEY, "Accept": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            payload = json.loads(r.read().decode("utf-8"))
            token = payload.get("token") or ""
            print(f"[arco-auth] HTTP {r.status} token_len={len(token)} expiresAt={payload.get('expiresAt')}")
            return 0
    except urllib.error.HTTPError as e:
        print(f"[arco-auth] HTTP {e.code} body={e.read().decode('utf-8', 'replace')[:120]}")
        return 1


if __name__ == "__main__":
    sys.exit(main())
