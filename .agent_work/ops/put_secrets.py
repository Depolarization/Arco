# -*- coding: utf-8 -*-
"""向 GitHub 仓库 Actions Secrets 写入 Secret（PyNaCl sealed box 加密，GitHub Secrets API 标准流程）。
用法（🔴 值一律走环境变量，绝不写进本文件）：
  GH_TOKEN=<github_pat> SUPABASE_URL=... SUPABASE_ANON_KEY=... SUPABASE_SERVICE_ROLE_KEY=... \
    python put_secrets.py [名字...]
不传名字 = 写全部存在的环境变量。
"""
import base64
import json
import os
import sys
import urllib.request

sys.path.insert(0, r"C:/Users/oscur/.workbuddy-ai/binaries/python/envs/default/site-pyyaml")
from nacl import encoding, public  # PyNaCl

REPO = "Depolarization/Arco"
TOKEN = os.environ["GH_TOKEN"]

# 允许写入的 Secret 白名单（防误传任意值）
ALLOWED = ["SUPABASE_URL", "SUPABASE_ANON_KEY", "SUPABASE_SERVICE_ROLE_KEY"]


def api(method: str, path: str, payload=None):
    req = urllib.request.Request(
        f"https://api.github.com/repos/{REPO}/{path}",
        method=method,
        headers={
            "Authorization": f"Bearer {TOKEN}",
            "Accept": "application/vnd.github+json",
            "Content-Type": "application/json",
        },
        data=json.dumps(payload).encode() if payload is not None else None,
    )
    with urllib.request.urlopen(req) as r:
        body = r.read()
        return r.status, json.loads(body) if body else None


# 1. 取仓库公钥（libsodium sealed box 加密用）
_, pk = api("GET", "actions/secrets/public-key")
pk_obj = public.PublicKey(pk["key"].encode(), encoding.Base64Encoder())
sealed = public.SealedBox(pk_obj)

# 2. 逐个加密上传（值从环境变量取，绝不硬编码）
names = sys.argv[1:] or ALLOWED
for name in names:
    assert name in ALLOWED, f"{name} 不在白名单"
    value = os.environ.get(name)
    assert value, f"环境变量 {name} 未设置"
    enc = base64.b64encode(sealed.encrypt(value.encode())).decode()
    status, body = api(
        "PUT",
        f"actions/secrets/{name}",
        {"encrypted_value": enc, "key_id": pk["key_id"]},
    )
    print(f"{name}: HTTP {status} {'OK' if status in (201, 204) else body}")

# 3. 回读清单确认
_, secrets = api("GET", "actions/secrets?per_page=10")
print("repo secrets 现有：", [s["name"] for s in secrets["secrets"]])
