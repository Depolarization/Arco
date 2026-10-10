# -*- coding: utf-8 -*-
"""从段位抓包 hits.jsonl 中提取 levels/get_lang_data 的响应与 .bytes 直链。"""
import binascii
import gzip
import json
import re
import zlib

HITS = r"D:\Agent\session\rank-capture-20261009\hits.jsonl"
URL_RE = re.compile(r"https://ugc-upload\.mihoyo\.com/[^\s\"'\\,)]+")


def dec(b):
    for fn in (gzip.decompress, zlib.decompress, lambda x: zlib.decompress(x, -15)):
        try:
            d = fn(b)
            if d:
                return d
        except Exception:
            pass
    return b


def main():
    urls = set()
    bodies = []
    with open(HITS, encoding="utf-8", errors="replace") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                r = json.loads(line)
            except Exception:
                continue
            path = r.get("path") or ""
            if "get_lang_data" not in path and "beyond_download" not in path:
                continue
            h = r.get("body_hex")
            if not h:
                continue
            try:
                b = dec(binascii.unhexlify(h))
            except Exception:
                continue
            s = b.decode("utf-8", "replace")
            for m in URL_RE.finditer(s):
                urls.add(m.group(0))
            if "get_lang_data" in path and "ugc-upload" in s:
                bodies.append((r.get("host"), path, s[:800]))

    print("=== .bytes / 资源直链（去重，%d 条）===" % len(urls))
    for u in sorted(urls):
        print("  " + u[:300])
    print()
    print("=== get_lang_data 响应片段（%d 条）===" % len(bodies))
    for host, path, s in bodies[:6]:
        print("--- %s %s" % (host, path))
        print(s)
        print()


if __name__ == "__main__":
    main()
