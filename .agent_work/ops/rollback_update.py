# -*- coding: utf-8 -*-
"""撤包第 2 步的通用执行器：把上一版清单 json+sig 成对回滚到 GitHub main（Contents API 直更）。

用法（runbook §9.1 第 1-2 步；🔴 先按第 1 步完成 openssl 配对验签再用本脚本）：
  python rollback_update.py <本地.json> <本地.json.sig> [commit 说明前缀]

默认 commit 前缀 = "rollback: 回撤分发——清单回滚（防偷跑）"。
行为：GET 当前文件 sha → PUT 本地字节 → 复核远端 blob 字节 sha256 与本地一致 → 打印。
token 走 `git credential fill`（绝不落盘/打印）。绝不 git push origin main（728 提交分叉红线）。

2026-11-16 由 revert_manifest_1.0.5.py 泛化而来（1.0.5/62→1.0.4/59 实战首跑）。
"""
import base64
import hashlib
import json
import subprocess
import sys
import urllib.request

REPO = "Depolarization/Arco"
BRANCH = "main"
DEFAULT_PREFIX = "rollback: 回撤分发——清单回滚（防偷跑）"


def token() -> str:
    cred = subprocess.run(
        ["git", "credential", "fill"],
        input="protocol=https\nhost=github.com\n\n",
        capture_output=True,
        text=True,
    ).stdout
    return next(line.split("=", 1)[1] for line in cred.splitlines() if line.startswith("password="))


def req(tok: str, method: str, url: str, data=None, timeout=180):
    request = urllib.request.Request(
        url,
        data=data,
        headers={"Authorization": "Bearer " + tok, "Accept": "application/vnd.github+json"},
        method=method,
    )
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return response.status, response.read()


def put_file(tok: str, name: str, path: str, message: str) -> None:
    with open(path, "rb") as handle:
        content = handle.read()
    local_sha256 = hashlib.sha256(content).hexdigest()
    _, body = req(tok, "GET", f"https://api.github.com/repos/{REPO}/contents/{name}?ref={BRANCH}")
    current = json.loads(body)
    payload = json.dumps(
        {
            "message": message,
            "content": base64.b64encode(content).decode("ascii"),
            "sha": current["sha"],
            "branch": BRANCH,
        }
    ).encode("utf-8")
    _, body = req(tok, "PUT", f"https://api.github.com/repos/{REPO}/contents/{name}", data=payload)
    result = json.loads(body)
    remote_bytes = base64.b64decode(result["content"]["content"])
    remote_sha256 = hashlib.sha256(remote_bytes).hexdigest()
    ok = "OK" if remote_sha256 == local_sha256 else "MISMATCH!!"
    print(f"{name} -> commit {result['commit']['sha'][:8]} blob {result['content']['sha'][:8]} "
          f"sha256 {local_sha256[:16]} 复核 {ok}")
    if ok != "OK":
        sys.exit(1)


def main() -> None:
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(2)
    json_path, sig_path = sys.argv[1], sys.argv[2]
    prefix = sys.argv[3] if len(sys.argv) > 3 else DEFAULT_PREFIX
    tok = token()
    put_file(tok, "arco-update.json", json_path, f"{prefix}（清单）")
    put_file(tok, "arco-update.json.sig", sig_path, f"{prefix}（签名，配对已 openssl 验证）")


if __name__ == "__main__":
    main()
