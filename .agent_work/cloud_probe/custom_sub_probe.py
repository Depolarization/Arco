#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Arco · §7-2 闭合实验：自定义登录返回的 sub 与旧账号 sub 是否同一值？

用途：把 `ARCO-云侧安全加固方案.md` §7-2 的「未定」变成定论。
依赖：① 自定义登录私钥 JSON（控制台 → 身份认证 → 登录方式 → 自定义登录 → 启用 → 下载私钥）
      ② @cloudbase/node-sdk（本机已装在 node workspace，见 NODE_PATH）
      ③ 环境变量 ARCO_CLOUD_SALT（旧路径 signin 需要）

🔴 本脚本不落盘任何凭据；私钥只以路径形式传入，由 node 子进程直接读取。

用法：
    ARCO_CLOUD_SALT=... python custom_sub_probe.py \
        --key "C:/path/to/tcb_custom_login.json" \
        [--custom-user-id 2108002008697171969] \
        [--game-uid 261958214]
"""
import argparse
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
import base64
import hashlib
import hmac

ENV_ID = "mw-mb1-d0g66zqrs01c46114"
BASE = f"https://{ENV_ID}.api.tcloudbasegateway.com"
NODE = r"C:\Users\oscur\.workbuddy-ai\binaries\node\versions\22.22.2-6\node.exe"
NODE_PATH = r"C:\Users\oscur\.workbuddy-ai\binaries\node\workspace\node_modules"
HERE = os.path.dirname(os.path.abspath(__file__))
ISSUE_TICKET_JS = os.path.join(HERE, "issue_ticket.js")


def b32(src: bytes) -> str:
    return base64.b32encode(src).decode().rstrip("=")


def cloud_password(salt: str, game_uid: str) -> str:
    raw = hmac.new(salt.encode(), game_uid.encode(), hashlib.sha256).digest()
    return "Aa1" + b32(raw)[:29]


def post(path: str, body: dict, tag: str):
    req = urllib.request.Request(
        BASE + path, data=json.dumps(body).encode(),
        headers={"Content-Type": "application/json; charset=utf-8"},
    )
    try:
        with urllib.request.urlopen(req, timeout=25) as r:
            return r.status, json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read().decode())
        except Exception:
            return e.code, {"raw": "<non-json>"}
    except Exception as e:  # noqa: BLE001
        return -1, {"error": f"{type(e).__name__}: {e}"}


def old_sub(game_uid: str):
    salt = os.environ.get("ARCO_CLOUD_SALT", "")
    if not salt:
        return None, "ARCO_CLOUD_SALT 未设置，跳过旧路径对照"
    st, d = post("/auth/v1/signin", {"username": "u" + game_uid,
                                    "password": cloud_password(salt, game_uid)}, "old-signin")
    if st != 200:
        return None, f"旧路径 signin 失败 HTTP {st}: {d}"
    return d.get("sub"), None


def issue_ticket(key_path: str, custom_user_id: str):
    env = dict(os.environ)
    env["NODE_PATH"] = NODE_PATH
    env["TCB_CUSTOM_LOGIN_KEY"] = key_path
    env["TCB_CUSTOM_USER_ID"] = custom_user_id
    env["TCB_ENV"] = ENV_ID
    p = subprocess.run([NODE, ISSUE_TICKET_JS], capture_output=True, text=True,
                       env=env, timeout=90)
    if p.returncode != 0:
        return None, f"签发 ticket 失败(exit {p.returncode}): {p.stderr.strip()[:600]}"
    ticket = p.stdout.strip().splitlines()[-1].strip()
    if not ticket:
        return None, "签发 ticket 返回空"
    return ticket, None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--key", required=True, help="自定义登录私钥 JSON 路径")
    ap.add_argument("--custom-user-id", default="2108002008697171969",
                    help="打算用作 customUserId 的值（默认取旧 sub）")
    ap.add_argument("--game-uid", default="261958214")
    args = ap.parse_args()

    if not os.path.exists(args.key):
        print(f"❌ 私钥文件不存在：{args.key}")
        return 2

    print("=" * 74)
    print("Arco · §7-2 闭合实验：自定义登录 sub vs 旧账号 sub")
    print("=" * 74)

    # --- 1) 旧账号 sub（用户名密码路径）---
    o_sub, o_err = old_sub(args.game_uid)
    print(f"\n[1] 旧路径 signin(username=u{args.game_uid})")
    if o_err:
        print(f"    ⚠️  {o_err}")
    else:
        print(f"    sub = {o_sub}")

    # --- 2) 用自定义登录私钥签发 ticket ---
    print(f"\n[2] 用私钥签发 ticket(customUserId={args.custom_user_id!r})")
    ticket, t_err = issue_ticket(args.key, args.custom_user_id)
    if t_err:
        print(f"    ❌ {t_err}")
        return 3
    print(f"    ticket = {ticket[:48]}… (len={len(ticket)})")

    # --- 3) /auth/v1/signin/custom ---
    print("\n[3] POST /auth/v1/signin/custom")
    st, d = post("/auth/v1/signin/custom",
                 {"provider_id": "custom", "ticket": ticket}, "custom-signin")
    print(f"    HTTP {st}")
    if st != 200:
        print(f"    ❌ 响应：{json.dumps(d, ensure_ascii=False)[:500]}")
        return 4
    c_sub = d.get("sub")
    print(f"    sub = {c_sub}")
    print(f"    其它顶层字段：{sorted(d.keys())}")

    # --- 4) 判定 ---
    print("\n" + "=" * 74)
    if o_sub is None:
        print("结论：只拿到自定义登录的 sub，旧 sub 未取到（盐未配置），无法对比。")
        print(f"      customUserId={args.custom_user_id!r} → sub={c_sub}")
        verdict = "UNKNOWN"
    elif str(c_sub) == str(o_sub):
        print(f"✅ 结论：**相同**  （sub = {c_sub}）")
        print("   ⇒ customUserId 取旧 sub 即可做到历史数据零迁移（§4.5 的 M1 可省）。")
        verdict = "SAME"
    else:
        print(f"❌ 结论：**不同**  旧 sub = {o_sub}  ／  自定义登录 sub = {c_sub}")
        print("   ⇒ 旧云端数据成为孤儿。按用户授权清空即可（§4.5 的 M2 路径）。")
        verdict = "DIFFERENT"
    print("=" * 74)
    print(f"VERDICT={verdict}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
