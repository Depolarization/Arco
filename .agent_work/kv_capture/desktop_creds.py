# -*- coding: utf-8 -*-
"""读取 Windows 版本地凭据（%APPDATA%\\Arco\\credential.bin，DPAPI CurrentUser）。

只读：解密后仅在内存中使用；本模块的列表打印只输出 uid/region/过期时间等元信息，
绝不打印 ugc/stoken/cookie 明文。
"""
import ctypes
import json
import os
import sys
import time
from ctypes import wintypes

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

CRED_FILE = os.path.join(os.environ["APPDATA"], "Arco", "credential.bin")
CONTAINER_MAGIC = "ARCO-DPAPI-V1"
CRYPTPROTECT_UI_FORBIDDEN = 0x1


class DATA_BLOB(ctypes.Structure):
    _fields_ = [("cbData", wintypes.DWORD),
                ("pbData", ctypes.POINTER(ctypes.c_char))]


def dpapi_unprotect(data):
    crypt32 = ctypes.windll.crypt32
    kernel32 = ctypes.windll.kernel32
    buf = ctypes.create_string_buffer(data, len(data))
    blob_in = DATA_BLOB(len(data), ctypes.cast(buf, ctypes.POINTER(ctypes.c_char)))
    blob_out = DATA_BLOB()
    ok = crypt32.CryptUnprotectData(
        ctypes.byref(blob_in), None, None, None, None,
        CRYPTPROTECT_UI_FORBIDDEN, ctypes.byref(blob_out))
    if not ok:
        raise OSError("CryptUnprotectData failed err=%d" % ctypes.GetLastError())
    try:
        return ctypes.string_at(blob_out.pbData, blob_out.cbData)
    finally:
        kernel32.LocalFree(blob_out.pbData)


def load_records(path=CRED_FILE):
    raw = open(path, "rb").read()
    plain = dpapi_unprotect(raw).decode("utf-8")
    lines = plain.split("\n")
    if lines[0].strip() != CONTAINER_MAGIC:
        raise ValueError("container magic mismatch")
    active = None
    records = []
    for line in lines[1:]:
        line = line.rstrip("\r")
        if line.startswith("ACTIVE\t"):
            active = line[len("ACTIVE\t"):]
        elif line.startswith("REC\t"):
            rec = json.loads(line[len("REC\t"):])
            records.append(rec)
    return active, records


def describe(records, active):
    now_ms = int(time.time() * 1000)
    print("accounts=%d active=%s" % (len(records), (active or "-")[:8]))
    for r in records:
        exp = int(r.get("ugc_exp") or 0)
        print("  uid=%-10s region=%s ak=%s ugc=%s exp=%s(%s) sck=%s stoken=%s aid=%s upd=%s"
              % (r.get("uid"), r.get("rg"), (r.get("ak") or "")[:8],
                 "yes" if r.get("ugc") else "no",
                 exp, "valid" if exp > now_ms else "EXPIRED",
                 "yes" if r.get("sck") else "no",
                 "yes" if r.get("stoken") else "no",
                 r.get("aid"), r.get("upd")))


def pick(records, uid_prefix):
    hits = [r for r in records if (r.get("uid") or "").startswith(uid_prefix)]
    if not hits:
        raise SystemExit("no credential for uid prefix %s" % uid_prefix)
    if len(hits) > 1:
        raise SystemExit("ambiguous uid prefix %s: %s" % (uid_prefix, [h.get("uid") for h in hits]))
    return hits[0]


def refresh_ugc(rec):
    """用本地保存的 5 字段 stoken cookie 换新 ugc_token（不做角色发现、不打昵称）。"""
    import urllib.parse

    import requests

    from capture import (APP_ID, APP_VERSION, AUTH_APPID, CLIENT_TYPE_GAME,
                         DEVICE_ID, DEVICE_NAME, GAME_BIZ, HOST_TAKUMI,
                         HOST_UGC_API, PATH_GEN_AUTH_KEY, PATH_UGC_TOKEN,
                         SALT_CT5, UA, ds2, post_json)

    uid = str(rec.get("uid") or "")
    region = rec.get("rg") or "cn_gf01"
    r = post_json(HOST_TAKUMI, PATH_GEN_AUTH_KEY,
                  {"auth_appid": AUTH_APPID, "game_biz": GAME_BIZ,
                   "game_uid": int(uid), "region": region},
                  {"Cookie": rec["sck"]})
    j = r.json()
    if j.get("retcode") != 0:
        raise SystemExit("genAuthKey failed rc=%s" % j.get("retcode"))
    authkey = j["data"].get("authkey") or j["data"].get("auth_key") or j["data"].get("authkey_v2")
    raw_q = ("authkey=" + urllib.parse.quote(authkey, safe="")
             + "&auth_appid=" + AUTH_APPID
             + "&authkey_ver=1&sign_type=2&lang=zh-cn")
    headers = {
        "x-rpc-app_id": APP_ID,
        "x-rpc-app_version": APP_VERSION,
        "x-rpc-client_type": CLIENT_TYPE_GAME,
        "x-rpc-device_name": DEVICE_NAME,
        "x-rpc-device_model": DEVICE_NAME,
        "x-rpc-channel": "nochannel",
        "DS": ds2(SALT_CT5, body="", query=raw_q),
        "x-rpc-device_id": DEVICE_ID,
        "Accept": "application/json",
        "User-Agent": UA,
    }
    rr = requests.get("https://%s%s?%s" % (HOST_UGC_API, PATH_UGC_TOKEN, raw_q),
                      headers=headers, timeout=15)
    j2 = rr.json()
    if j2.get("retcode") != 0:
        raise SystemExit("ugc_token failed rc=%s" % j2.get("retcode"))
    d = j2["data"]
    token = d.get("ugc_token") or d.get("token") or d.get("client_token")
    got_uid = str(d.get("uid") or uid)
    if got_uid != uid:
        raise SystemExit("refresh uid mismatch: want %s got %s" % (uid, got_uid))
    return token, got_uid, str(d.get("region") or region)


def ensure_ugc(rec):
    """返回 (ugc_token, uid, region)；本地 ugc 过期则用 sck 走 genAuthKey + ugc_token。"""
    now_ms = int(time.time() * 1000)
    exp = int(rec.get("ugc_exp") or 0)
    uid = str(rec.get("uid") or "")
    region = rec.get("rg") or "cn_gf01"
    if rec.get("ugc") and exp > now_ms + 60000:
        return rec["ugc"], uid, region
    return refresh_ugc(rec)


if __name__ == "__main__":
    a, rs = load_records()
    describe(rs, a)
