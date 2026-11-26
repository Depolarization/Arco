"""把 v1.0.3 的两个资产上传到 GitHub Release，并校验远端 size 与本地一致。"""
import json
import os
import sys
import urllib.error
import urllib.request

TOKEN_FILE = os.path.join(os.environ["TEMP"], ".arco_tok")
RELEASE_ID = 430640765
REPO = "Depolarization/Arco"
FILES = [
    r"C:\Users\oscur\Desktop\Arco-Windows\Arco-1.0.3.APK",
    r"C:\Users\oscur\Desktop\Arco-Windows\Arco-1.0.3-windows-x64-20261101.zip",
]

tok = open(TOKEN_FILE, encoding="utf-8").read().strip()

for path in FILES:
    name = os.path.basename(path)
    data = open(path, "rb").read()
    url = (f"https://uploads.github.com/repos/{REPO}/releases/{RELEASE_ID}/assets"
           f"?name={urllib.parse.quote(name)}")
    req = urllib.request.Request(url, method="POST", data=data, headers={
        "Authorization": f"Bearer {tok}",
        "Accept": "application/vnd.github+json",
        "Content-Type": "application/octet-stream",
        "Content-Length": str(len(data)),
    })
    try:
        with urllib.request.urlopen(req, timeout=600) as r:
            d = json.load(r)
        ok = d["size"] == len(data)
        print(f"{name}: uploaded state={d['state']} remote={d['size']} local={len(data)} "
              f"{'OK' if ok else 'SIZE-MISMATCH'}")
        if not ok:
            sys.exit(1)
    except urllib.error.HTTPError as e:
        print(f"{name}: HTTP {e.code} {e.read().decode()[:400]}")
        sys.exit(1)
