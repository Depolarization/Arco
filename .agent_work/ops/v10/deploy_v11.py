"""部署 arco-auth v11（纯签名机）到 Supabase，并回读版本号。

用法：python .agent_work/ops/v10/deploy_v11.py
PAT 来源：环境变量 SUPABASE_ACCESS_TOKEN；未设置时回退 .agent_work/jwt_keys/access_token.txt
（只读，不打印、不写盘）。

Management API 端点：POST /v1/projects/{ref}/functions/deploy?slug=arco-auth
multipart 字段：metadata（JSON 字符串）+ files（可重复，filename = index.ts / deno.json）
"""

import json
import os
import sys
import time
import uuid
import urllib.error
import urllib.request

REF = "auvlvmmvelfdovwbhlvv"
SLUG = "arco-auth"
ROOT = r"D:\AndroidStudioProjects\Arco"
SRC_DIR = os.path.join(ROOT, "supabase", "functions", "arco-auth")
TOKEN_FILE = os.path.join(ROOT, ".agent_work", "jwt_keys", "access_token.txt")
API = f"https://api.supabase.com/v1/projects/{REF}/functions/{SLUG}"
DEPLOY = f"https://api.supabase.com/v1/projects/{REF}/functions/deploy?slug={SLUG}"


def die(msg: str) -> None:
    print("[deploy-v11] FAIL:", msg)
    sys.exit(1)


def token() -> str:
    tok = os.environ.get("SUPABASE_ACCESS_TOKEN", "").strip()
    if not tok and os.path.exists(TOKEN_FILE):
        with open(TOKEN_FILE, "r", encoding="utf-8") as fh:
            tok = fh.read().strip()
    if len(tok) < 20:
        die("无可用 PAT（SUPABASE_ACCESS_TOKEN / access_token.txt）")
    return tok


def multipart(fields: list[tuple[str, str, str | None]]) -> tuple[bytes, str]:
    """fields: (name, content, filename|null)。filename=None ⇒ 普通表单字段。"""
    boundary = "----arco" + uuid.uuid4().hex
    chunks: list[bytes] = []
    for name, content, filename in fields:
        if filename is None:
            head = f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n'
        else:
            head = (
                f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"; filename="{filename}"\r\n'
                "Content-Type: text/plain; charset=utf-8\r\n\r\n"
            )
        chunks.append(head.encode("utf-8"))
        chunks.append(content.encode("utf-8"))
        chunks.append(b"\r\n")
    chunks.append(f"--{boundary}--\r\n".encode("utf-8"))
    return b"".join(chunks), f"multipart/form-data; boundary={boundary}"


def http(url: str, tok: str, method: str = "GET", data: bytes | None = None, ctype: str | None = None):
    headers = {"Authorization": f"Bearer {tok}", "apikey": tok}
    if ctype:
        headers["Content-Type"] = ctype
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=180) as resp:
            raw = resp.read().decode("utf-8", "replace")
            return resp.status, (json.loads(raw) if raw.strip() else {})
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:800]
        die(f"HTTP {exc.code} {url} — {detail}")


def main() -> None:
    tok = token()

    index_ts = open(os.path.join(SRC_DIR, "index.ts"), "r", encoding="utf-8").read()
    deno_json = open(os.path.join(SRC_DIR, "deno.json"), "r", encoding="utf-8").read()

    _, before = http(API, tok)
    print(f"[deploy-v11] before version={before.get('version')} status={before.get('status')}")

    metadata = {
        "name": SLUG,
        "entrypoint_path": "index.ts",
        "import_map_path": "deno.json",
        "verify_jwt": False,
    }
    body, ctype = multipart(
        [
            ("metadata", json.dumps(metadata), None),
            ("file", index_ts, "index.ts"),
            ("file", deno_json, "deno.json"),
        ]
    )
    status, result = http(DEPLOY, tok, method="POST", data=body, ctype=ctype)
    print(f"[deploy-v11] deploy HTTP {status} result={json.dumps(result, ensure_ascii=False)[:400]}")

    time.sleep(2)
    _, after = http(API, tok)
    print(
        f"[deploy-v11] after version={after.get('version')} status={after.get('status')} "
        f"import_map_path={after.get('import_map_path')} verify_jwt={after.get('verify_jwt')}"
    )
    if after.get("version") == before.get("version"):
        die("版本号未变化，部署未生效")
    if after.get("status") != "ACTIVE":
        die(f"函数状态不是 ACTIVE：{after.get('status')}")
    print("[deploy-v11] OK")


if __name__ == "__main__":
    main()
