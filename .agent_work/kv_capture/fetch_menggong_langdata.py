# -*- coding: utf-8 -*-
"""下载猛弓关卡 lang_data 的 .bytes，抽出创作者写的规则文本。

签名直链来自段位抓包（hits.jsonl）里 get_lang_data 的响应；auth_key 有时效，过期则需重取。
"""
import re
import sys

import requests

requests.packages.urllib3.disable_warnings()

URL = ("https://ugc-upload.mihoyo.com/ugcprodgf/resource/cn_gf01/54030801005094/"
       "20261009/c9fdfa84-0f86-4b04-a09a-aba6c9078d09.bytes"
       "?auth_key=1791541359-261c3e9d5aefc575-0-7b64d82773978fd1816068b2c4eb97a5")

HDR = {
    "Host": "ugc-upload.mihoyo.com",
    "User-Agent": "UnityPlayer/2017.4.30f1 (UnityWebRequest/1.0, libcurl/7.51.0-DEV)",
    "Accept": "*/*",
    "Accept-Encoding": "identity",
    "X-Unity-Version": "2017.4.30f1",
}


def main():
    s = requests.Session()
    s.trust_env = False
    r = s.get(URL, headers=HDR, timeout=30, verify=False)
    print("http=%s len=%s ctype=%s" % (r.status_code, len(r.content), r.headers.get("content-type")))
    if r.status_code != 200:
        print("（auth_key 可能已过期，需重取）")
        return
    b = r.content
    for enc in ("utf-8", "utf-16", "utf-16-le", "gbk"):
        try:
            t = b.decode(enc)
        except Exception:
            continue
        if "段位" in t or "排位" in t:
            print("=== decode=%s（含段位关键词）===" % enc)
            print(t[:6000])
            return
    # 退化：打印可打印片段
    print("=== 未按常见编码解出中文，打印原始可读片段 ===")
    txt = b.decode("utf-8", "replace")
    for m in re.finditer(r"[\u4e00-\u9fff][^\x00]{0,200}", txt):
        print(m.group(0)[:300])


if __name__ == "__main__":
    main()
