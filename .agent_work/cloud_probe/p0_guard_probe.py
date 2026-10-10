#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Arco · P0 闸门「真路径」探针：用真 access_token 直连 PostgREST，
验证闸门在 `authenticated` 角色下同样生效（而不只是在控制台的高权限角色下生效）。

前置：`.agent_work/p0-hardening.sql` 的 §1–§4 已在控制台执行完毕。
环境：ARCO_CLOUD_SALT 必须已设置（用于派生旧路径密码换 token）。

默认只跑「零写入」用例；会写数据的用例必须显式开 --batch-test。

用法：
    ARCO_CLOUD_SALT=... python p0_guard_probe.py
    ARCO_CLOUD_SALT=... python p0_guard_probe.py --batch-test   # 追加批量闸用例
"""
import argparse
import base64
import hashlib
import hmac
import json
import os
import sys
import urllib.error
import urllib.request

ENV_ID = "mw-mb1-d0g66zqrs01c46114"
BASE = f"https://{ENV_ID}.api.tcloudbasegateway.com"
PGREST = f"{BASE}/v1/rdb/rest"
TABLE = "arco_matches"

# 哨兵值：绝不与真实数据冲突，且便于清理
SENTINEL_GAME_UID = "__p0probe__"
SENTINEL_LEVEL_ID = "__p0probe__"
SENTINEL_PLAY_AT_BASE = 9_000_000_000_000  # 远未来，客户端永不产生

GAME_UID = "261958214"

CLEANUP_SQL = f"DELETE FROM public.{TABLE} WHERE game_uid = '{SENTINEL_GAME_UID}';"


def b32(src: bytes) -> str:
    return base64.b32encode(src).decode().rstrip("=")


def cloud_password(salt: str, game_uid: str) -> str:
    raw = hmac.new(salt.encode(), game_uid.encode(), hashlib.sha256).digest()
    return "Aa1" + b32(raw)[:29]


def request(method: str, url: str, token: str = None, body=None, prefer: str = None):
    data = None if body is None else json.dumps(body).encode()
    headers = {"Accept": "application/json"}
    if data is not None:
        headers["Content-Type"] = "application/json; charset=utf-8"
    if token:
        headers["Authorization"] = "Bearer " + token
    if prefer:
        headers["Prefer"] = prefer
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()
    except Exception as e:  # noqa: BLE001
        return -1, f"{type(e).__name__}: {e}"


def signin():
    salt = os.environ.get("ARCO_CLOUD_SALT", "")
    if not salt:
        print("❌ 未设置 ARCO_CLOUD_SALT")
        sys.exit(2)
    st, body = request("POST", f"{BASE}/auth/v1/signin", None,
                       {"username": "u" + GAME_UID,
                        "password": cloud_password(salt, GAME_UID)})
    if st != 200:
        print(f"❌ signin 失败 HTTP {st}: {body[:300]}")
        sys.exit(3)
    d = json.loads(body)
    return d["access_token"], d["sub"]


def row(uid: str, i: int, raw_kv: str = "[]"):
    return {
        "cloud_uid": uid,
        "game_uid": SENTINEL_GAME_UID,
        "level_id": SENTINEL_LEVEL_ID,
        "play_at": SENTINEL_PLAY_AT_BASE + i,
        "kill": 0, "death": 0, "assist": 0,
        "result": "FINISHED", "result_raw": None,
        "raw_kv": raw_kv, "schema_version": 2, "synced_at": 0,
    }


def count_sentinel(token: str) -> int:
    st, body = request(
        "GET",
        f"{PGREST}/{TABLE}?game_uid=eq.{SENTINEL_GAME_UID}&select=play_at",
        token,
    )
    if st != 200:
        return -1
    try:
        return len(json.loads(body))
    except Exception:  # noqa: BLE001
        return -1


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--batch-test", action="store_true",
                    help="追加「501 行批量」用例（若闸门失效会写入 501 行哨兵数据，需手工清理）")
    args = ap.parse_args()

    token, sub = signin()
    print("=" * 74)
    print("Arco · P0 闸门真路径探针（角色 = authenticated，RLS 生效）")
    print("=" * 74)
    print(f"sub (= cloud_uid) = {sub}")
    before = count_sentinel(token)
    print(f"哨兵行（跑前）= {before}")

    results = []

    # ---- 用例 1（零写入·正向对照）：重复投递一行已存在的行 ----
    #   resolution=ignore-duplicates ⇒ 不产生新行；用来证明「鉴权 → RLS → 触发器 → PostgREST」整条路是通的
    st, body = request(
        "GET", f"{PGREST}/{TABLE}?cloud_uid=eq.{sub}&select=play_at&limit=1", token)
    ok_control = False
    if st == 200 and json.loads(body):
        pa = json.loads(body)[0]["play_at"]
        dup = {"cloud_uid": sub, "game_uid": GAME_UID, "level_id": "7027512957",
               "play_at": pa, "kill": None, "death": None, "assist": None,
               "result": None, "result_raw": None, "raw_kv": "[]",
               "schema_version": None, "synced_at": 0}
        st2, body2 = request("POST", f"{PGREST}/{TABLE}", token, [dup],
                             prefer="resolution=ignore-duplicates,return=minimal")
        ok_control = st2 in (200, 201, 204)
        print(f"\n[1] 正向对照（重复行，零写入）: HTTP {st2} -> "
              f"{'PASS 整条路通' if ok_control else 'FAIL ' + body2[:200]}")
    else:
        print(f"\n[1] 正向对照: 无法取到样本行（HTTP {st}），跳过")
    results.append(("1 正向对照(零写入)", ok_control))

    # ---- 用例 2（零写入·负向）：raw_kv = 4097 字节，必须被 CHECK 拒绝 ----
    st, body = request("POST", f"{PGREST}/{TABLE}", token,
                       [row(sub, 1, raw_kv="x" * 4097)],
                       prefer="resolution=ignore-duplicates,return=minimal")
    ok2 = st >= 400 and ("raw_kv" in body or "check" in body.lower())
    print(f"\n[2] 负向 raw_kv=4097B: HTTP {st} -> {'PASS 被拒' if ok2 else 'FAIL 竟然通过'}")
    print(f"    响应: {body[:260]}")
    results.append(("2 raw_kv 长度闸", ok2))

    # ---- 用例 3（零写入·负向）：一次批量跨两个 cloud_uid，必须被拒 ----
    r1, r2 = row(sub, 2), row(sub, 3)
    r2["cloud_uid"] = sub + "x"  # 非法：既违反 RLS，也违反单-uid 约束
    st, body = request("POST", f"{PGREST}/{TABLE}", token, [r1, r2],
                       prefer="resolution=ignore-duplicates,return=minimal")
    ok3 = st >= 400
    print(f"\n[3] 负向 跨 cloud_uid 批量: HTTP {st} -> {'PASS 被拒' if ok3 else 'FAIL 竟然通过'}")
    print(f"    响应: {body[:260]}")
    print("    注：本用例通常由 **RLS 策略**先拒（而非单-uid 闸）；"
          "单-uid 闸本身已由控制台克隆表用例 6.3 覆盖。")
    results.append(("3 跨 uid 批量", ok3))

    # ---- 用例 4（会写数据·负向，需 --batch-test）：501 行批量，必须被批量闸拒绝 ----
    if args.batch_test:
        st, body = request("POST", f"{PGREST}/{TABLE}", token,
                           [row(sub, 1000 + i) for i in range(501)],
                           prefer="resolution=ignore-duplicates,return=minimal")
        ok4 = st >= 400 and "batch too large" in body
        print(f"\n[4] 负向 501 行批量: HTTP {st} -> {'PASS 被拒' if ok4 else 'FAIL 竟然通过'}")
        print(f"    响应: {body[:260]}")
        results.append(("4 批量上限闸", ok4))
        after4 = count_sentinel(token)
        if after4 > before:
            print(f"    🔴 哨兵行由 {before} 增至 {after4} —— 闸门未生效，请执行清理 SQL：")
            print(f"       {CLEANUP_SQL}")
        else:
            print(f"    哨兵行仍为 {after4}（零污染）✓")
    else:
        print("\n[4] 批量上限闸：未跑（加 --batch-test 启用；有写入风险，见脚本头注释）")

    # ---- 汇总 ----
    print("\n" + "=" * 74)
    for name, ok in results:
        print(f"  {'✅ PASS' if ok else '❌ FAIL'}  {name}")
    if not all(ok for _, ok in results):
        print("\n🔴 存在 FAIL —— 闸门未按预期生效，请回控制台核对 §5 落地核对输出。")
    else:
        print("\n✅ 真路径全部通过：闸门在 authenticated 角色下同样生效。")
    print("=" * 74)
    return 0 if all(ok for _, ok in results) else 1


if __name__ == "__main__":
    sys.exit(main())
