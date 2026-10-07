# -*- coding: utf-8 -*-
"""
Arco 真机取证脚本（纯服务端链路，不需要开游戏）

链路：App 版扫码 -> stoken(5字段cookie) -> ltoken -> 角色发现 -> genAuthKey -> ugc_token
      -> ugc_gateway 只读调用（game_records / play_time / collection/list / tiny_info /
         user_play_trend_info_page / user_latest_play_trend_info）

常量全部取自 GIMW 已实测可用的实现，不自行猜测：
  QrLoginSession.kt / AuthManager.kt / DsSigner.kt / GatewayClient.kt
用法：
  python capture.py            # 建码 -> 写 qr.png/qr.html -> 轮询 -> 取证
"""
import hashlib
import json
import os
import random
import string
import sys
import time
import urllib.parse

import requests

# ------------------------------------------------------------------ 常量
HOST_PASSPORT = "passport-api.miyoushe.com"
HOST_TAKUMI = "api-takumi.mihoyo.com"
HOST_UGC_API = "ugc-api.mihoyo.com"

APP_ID = "bll8iq97cem8"
APP_VERSION = "2.71.1"
CLIENT_TYPE_APP = "2"
CLIENT_TYPE_GAME = "5"
DEVICE_NAME = "MI 10"
GAME_BIZ = "hk4e_cn"
DEFAULT_REGION = "cn_gf01"
AUTH_APPID = "ugc_login"

SALT_APP_CT2 = "rtvTthKxEyreVXQCnhluFgLXPOFKPHlA"
SALT_CT5 = "xV8v4Qu54lUKrEYFZkJhB8cuOh9Asafs"

PATH_CREATE_QR = "/account/ma-cn-passport/app/createQRLogin"
PATH_QUERY_STATUS = "/account/ma-cn-passport/app/queryQRLoginStatus"
PATH_GET_LTOKEN = "/account/auth/api/getLTokenBySToken"
PATH_BINDING_ROLES = "/binding/api/getUserGameRolesByCookie"
PATH_GEN_AUTH_KEY = "/binding/api/genAuthKey"
PATH_UGC_TOKEN = "/ugc_login/v1/client/ugc_token"

UA = "Arco/0.1 (Android; read-only)"
GW_PREFIX = "/ugc_gateway/v1"

LEVEL_MENGGONG = 7027512957

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "out")
os.makedirs(OUT, exist_ok=True)
DEVICE_ID_FILE = os.path.join(HERE, "device_id.txt")


def log(*a):
    print(*a, flush=True)


# ------------------------------------------------------------------ DS 签名
def ds1(salt):
    t = int(time.time())
    r = "".join(random.choice(string.ascii_letters + string.digits) for _ in range(6))
    h = hashlib.md5(f"salt={salt}&t={t}&r={r}".encode()).hexdigest()
    return f"{t},{r},{h}"


def ds2(salt, body="", query=""):
    t = int(time.time())
    r = random.randint(100001, 200000)
    h = hashlib.md5(f"salt={salt}&t={t}&r={r}&b={body}&q={query}".encode()).hexdigest()
    return f"{t},{r},{h}"


# ------------------------------------------------------------------ protobuf 最小实现
def varint(n):
    if n < 0:
        n += 1 << 64
    out = bytearray()
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.append(b | 0x80)
        else:
            out.append(b)
            break
    return bytes(out)


def tag(f, wt):
    return varint((f << 3) | wt)


def vt(f, n):
    return tag(f, 0) + varint(int(n))


def st(f, s):
    b = s.encode("utf-8")
    return tag(f, 2) + varint(len(b)) + b


def packed(f, nums):
    payload = b"".join(varint(int(n)) for n in nums)
    return tag(f, 2) + varint(len(payload)) + payload


def rd_varint(buf, i):
    n = 0
    shift = 0
    while True:
        b = buf[i]
        i += 1
        n |= (b & 0x7F) << shift
        if not (b & 0x80):
            return n, i
        shift += 7


def parse(buf, start=0, end=None):
    """通用 PB 解析 -> [(field, wiretype, raw_value)]"""
    if end is None:
        end = len(buf)
    i = start
    out = []
    while i < end:
        key, i = rd_varint(buf, i)
        f, wt = key >> 3, key & 7
        if wt == 0:
            v, i = rd_varint(buf, i)
            out.append((f, 0, v))
        elif wt == 1:
            out.append((f, 1, buf[i:i + 8]))
            i += 8
        elif wt == 2:
            ln, i = rd_varint(buf, i)
            out.append((f, 2, buf[i:i + ln]))
            i += ln
        elif wt == 5:
            out.append((f, 5, buf[i:i + 4]))
            i += 4
        else:
            raise ValueError(f"unsupported wiretype {wt} at {i}")
    return out


def as_signed(u64):
    return u64 - (1 << 64) if u64 >= (1 << 63) else u64


def looks_text(b):
    try:
        s = b.decode("utf-8")
    except Exception:
        return None
    if not s:
        return ""
    printable = sum(1 for c in s if c.isprintable() or c in "\r\n\t")
    return s if printable / len(s) > 0.9 else None


def dump_pb(buf, indent=0, depth=0):
    """把 PB 打成可读树；数值同时给无符号/有符号解释"""
    lines = []
    try:
        items = parse(buf)
    except Exception as e:
        # 可能是 packed / 非消息体：退回 hex
        return [" " * indent + f"<非消息体 {e}> hex={buf.hex()}"]
    for f, wt, v in items:
        pad = " " * indent
        if wt == 0:
            s = as_signed(v)
            extra = f"  (signed={s})" if s != v else ""
            lines.append(f"{pad}f{f} = varint {v}{extra}")
        elif wt == 2:
            txt = looks_text(v)
            if txt is not None and depth >= 0:
                lines.append(f"{pad}f{f} = str {txt!r}")
            # 尝试按消息再解一层
            if len(v) >= 2:
                try:
                    sub = parse(v)
                    if sub:
                        lines.append(f"{pad}f{f} = msg {{")
                        lines.extend(dump_pb(v, indent + 2, depth + 1))
                        lines.append(f"{pad}}}")
                        continue
                except Exception:
                    pass
            lines.append(f"{pad}f{f} = bytes({len(v)}) {v.hex()}")
        else:
            lines.append(f"{pad}f{f} = wt{wt} {v.hex()}")
    return lines


# ------------------------------------------------------------------ HTTP 帮助
def load_device_id():
    if os.path.exists(DEVICE_ID_FILE):
        return open(DEVICE_ID_FILE, encoding="utf-8").read().strip()
    import uuid
    d = str(uuid.uuid4())
    open(DEVICE_ID_FILE, "w", encoding="utf-8").write(d)
    return d


DEVICE_ID = load_device_id()


def post_json(host, path, body_obj, extra_headers=None, timeout=15):
    url = f"https://{host}{path}"
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "User-Agent": UA,
        "x-rpc-app_id": APP_ID,
        "x-rpc-app_version": APP_VERSION,
        "x-rpc-client_type": CLIENT_TYPE_APP,
        "x-rpc-device_id": DEVICE_ID,
        "x-rpc-device_name": DEVICE_NAME,
        "x-rpc-device_model": DEVICE_NAME,
        "x-rpc-sys_version": "13",
        "x-rpc-channel": "nochannel",
        "DS": ds1(SALT_APP_CT2),
    }
    if extra_headers:
        headers.update(extra_headers)
    r = requests.post(url, data=json.dumps(body_obj, separators=(",", ":")),
                      headers=headers, timeout=timeout)
    return r


def get_json(host, path, query="", extra_headers=None, timeout=15):
    url = f"https://{host}{path}" + (("?" + query) if query else "")
    headers = {
        "Accept": "application/json",
        "User-Agent": UA,
        "x-rpc-app_id": APP_ID,
        "x-rpc-app_version": APP_VERSION,
        "x-rpc-client_type": CLIENT_TYPE_APP,
        "x-rpc-device_id": DEVICE_ID,
        "x-rpc-device_name": DEVICE_NAME,
        "x-rpc-device_model": DEVICE_NAME,
        "x-rpc-channel": "nochannel",
    }
    if extra_headers:
        headers.update(extra_headers)
    r = requests.get(url, headers=headers, timeout=timeout)
    return r


# ------------------------------------------------------------------ 阶段 1：扫码
def stage_qr():
    r = post_json(HOST_PASSPORT, PATH_CREATE_QR, {})
    j = r.json()
    log(f"[createQRLogin] http={r.status_code} retcode={j.get('retcode')} message={j.get('message')}")
    if j.get("retcode") != 0:
        raise SystemExit("建码失败：" + json.dumps(j, ensure_ascii=False)[:400])
    data = j["data"]
    url_qr = data["url"]
    ticket = data["ticket"]
    log(f"[createQRLogin] ticket={ticket[:8]}... url={url_qr}")

    # 出图：PNG（本地 qrcode 库）+ HTML（预览面板兜底）
    png = os.path.join(HERE, "qr.png")
    try:
        import qrcode
        img = qrcode.make(url_qr)
        img.save(png)
        log(f"[QR] PNG 已写出：{png}")
    except Exception as e:
        log(f"[QR] PNG 生成失败（{e}），改用 HTML 兜底")
        png = None
    html = os.path.join(HERE, "qr.html")
    with open(html, "w", encoding="utf-8") as f:
        f.write(
            "<html><body style='background:#1e1e1e;color:#eee;font-family:sans-serif;"
            "display:flex;flex-direction:column;align-items:center;justify-content:center;height:100vh;margin:0'>"
            "<h3>米游社扫码登录（App 版）</h3>"
            f"<img src='qr.png' width='320' height='320' style='background:#fff;padding:12px;border-radius:12px'/>"
            f"<p style='font-size:12px;opacity:.6;max-width:640px;word-break:break-all'>{url_qr}</p>"
            "</body></html>"
        )
    log(f"[QR] HTML 已写出：{html}")
    return ticket, url_qr, png, html


def poll_qr(ticket, max_sec=240):
    deadline = time.time() + max_sec
    last = None
    while time.time() < deadline:
        time.sleep(3)
        r = post_json(HOST_PASSPORT, PATH_QUERY_STATUS, {"ticket": ticket})
        j = r.json()
        rc = j.get("retcode")
        data = j.get("data") or {}
        status = data.get("status")
        if status != last:
            log(f"[poll] retcode={rc} status={status}")
            last = status
        if rc == -3501:
            raise SystemExit("二维码已过期")
        if rc == -3505:
            raise SystemExit("扫码已取消")
        if rc != 0:
            continue
        s = (status or "").strip().lower().replace("_", "")
        if s == "confirmed":
            tokens = data.get("tokens") or []
            stok = None
            for t in tokens:
                if str(t.get("token_type")) == "1":
                    stok = t.get("token")
            ui = data.get("user_info") or {}
            mid = ui.get("mid")
            aid = ui.get("aid")
            if not stok:
                raise SystemExit("官方 Confirmed 但未下发 stoken（协议变更）")
            log(f"[poll] 已确认：stoken len={len(stok)} mid={mid} aid={aid}")
            return stok, mid, aid
    raise SystemExit("轮询超时，未检测到确认")


# ------------------------------------------------------------------ 阶段 2：换票
def stage_token(stoken, mid, aid):
    stoken_cookie = f"stoken={stoken}"
    if mid:
        stoken_cookie += f"; mid={mid}; account_mid_v2={mid}"
    if aid:
        stoken_cookie += f"; stuid={aid}; account_id={aid}"
    log(f"[cookie] 5 字段已拼：字段数={len(stoken_cookie.split(';'))}")

    # ltoken 派生（必须 GET）
    r = get_json(HOST_TAKUMI, PATH_GET_LTOKEN, "", {"Cookie": stoken_cookie})
    j = r.json()
    ltoken = None
    if j.get("retcode") == 0:
        d = j.get("data") or {}
        for k in ("ltoken", "token", "ltoken_v2"):
            if d.get(k):
                ltoken = d[k]
                break
    log(f"[ltoken] retcode={j.get('retcode')} len={len(ltoken) if ltoken else 0}")

    # 角色发现
    game_uid, region = None, DEFAULT_REGION
    if ltoken and aid:
        ck = f"ltoken={ltoken}; ltuid={aid}"
        r = get_json(HOST_TAKUMI, PATH_BINDING_ROLES,
                     urllib.parse.urlencode({"game_biz": GAME_BIZ}),
                     {"Cookie": ck, "DS": ds1(SALT_APP_CT2)})
        j = r.json()
        log(f"[roles] retcode={j.get('retcode')}")
        if j.get("retcode") == 0:
            lst = (j.get("data") or {}).get("list") or []
            for o in lst:
                log(f"        role biz={o.get('game_biz')} uid={o.get('game_uid')} "
                    f"region={o.get('region')} name={o.get('nickname')}")
                if o.get("game_biz") == GAME_BIZ:
                    if game_uid is None or o.get("region") == DEFAULT_REGION:
                        game_uid = o.get("game_uid")
                        region = o.get("region") or DEFAULT_REGION
    if not game_uid:
        # 兜底：沿用本工程此前实测的官服角色（LOG.md 记载 uid=261958214 / Oscuro）
        game_uid, region = "261958214", DEFAULT_REGION
        log(f"[roles] 角色发现失败，兜底使用 uid={game_uid} region={region}")
    log(f"[roles] 采用 game_uid={game_uid} region={region}")

    # genAuthKey
    body_obj = {"auth_appid": AUTH_APPID, "game_biz": GAME_BIZ,
                "game_uid": int(game_uid), "region": region}
    r = post_json(HOST_TAKUMI, PATH_GEN_AUTH_KEY, body_obj, {"Cookie": stoken_cookie})
    j = r.json()
    log(f"[genAuthKey] retcode={j.get('retcode')} message={j.get('message')}")
    if j.get("retcode") != 0:
        raise SystemExit("genAuthKey 失败：" + json.dumps(j, ensure_ascii=False)[:400])
    d = j["data"]
    authkey = d.get("authkey") or d.get("auth_key") or d.get("authkey_v2")
    log(f"[genAuthKey] authkey len={len(authkey)}")

    # ugc_token（DS2：查询串逐字符一致）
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
    }
    url = f"https://{HOST_UGC_API}{PATH_UGC_TOKEN}?{raw_q}"
    h2 = dict(headers)
    h2["Accept"] = "application/json"
    h2["User-Agent"] = UA
    rr = requests.get(url, headers=h2, timeout=15)
    j = rr.json()
    log(f"[ugc_token] retcode={j.get('retcode')} message={j.get('message')}")
    if j.get("retcode") != 0:
        raise SystemExit("ugc_token 失败：" + json.dumps(j, ensure_ascii=False)[:400])
    d = j["data"]
    token = d.get("ugc_token") or d.get("token") or d.get("client_token")
    log(f"[ugc_token] token len={len(token)} expire={d.get('expire')} "
        f"uid={d.get('uid')} region={d.get('region')}")
    return token, str(d.get("uid") or game_uid), str(d.get("region") or region)


# ------------------------------------------------------------------ 阶段 3：网关取证
def gw(path, body, token, uid, region):
    url = f"https://{HOST_UGC_API}{GW_PREFIX}/{path}"
    headers = {
        "User-Agent": UA,
        "Content-Type": "application/x-protobuf",
        "Accept": "*/*",
        "X-Rpc-Language": "zh-cn",
        "X-Rpc-Ugc_hk4e_token": token,
        "X-Rpc-Ugc_login_uid": uid,
        "X-Rpc-Ugc_login_region": region,
        "X-Rpc-device_id": DEVICE_ID,
    }
    r = requests.post(url, data=body, headers=headers, timeout=20)
    return r


def probe(name, path, body, token, uid, region, note=""):
    r = gw(path, body, token, uid, region)
    raw = r.content
    p = os.path.join(OUT, name + ".bin")
    open(p, "wb").write(raw)
    txt = os.path.join(OUT, name + ".txt")
    with open(txt, "w", encoding="utf-8") as f:
        f.write(f"### {name}\npath={path}\nhttp={r.status_code} bytes={len(raw)}\n"
                f"req_hex={body.hex()}\nnote={note}\n\n")
        f.write("\n".join(dump_pb(raw)))
    log(f"[{name}] http={r.status_code} bytes={len(raw)} -> {txt}")
    return raw


def main():
    log(f"device_id={DEVICE_ID}")
    ticket, url_qr, png, html = stage_qr()
    log("=" * 60)
    log("请用米游社 App 扫 qr.png（或打开 qr.html）")
    log(f"二维码原文：{url_qr}")
    log("=" * 60)
    # 总预算 20 分钟；官方 ticket TTL 约 180s，过期即自动重建新码并刷新 qr.png
    overall = time.time() + 20 * 60
    stoken = mid = aid = None
    while stoken is None:
        try:
            stoken, mid, aid = poll_qr(ticket, max_sec=180)
        except SystemExit as e:
            msg = str(e)
            if "过期" not in msg or time.time() >= overall:
                raise
            log("[poll] 二维码过期，自动重建…")
            ticket, url_qr, png, html = stage_qr()
            log(f"[QR] 新码：{url_qr}")
    log("[poll] 扫码已确认")
    token, uid, region = stage_token(stoken, mid, aid)
    log(f"=== 凭据就绪 uid={uid} region={region} ===")

    ms = int(time.time() * 1000)

    # P1 猛弓逐局流水（关键：真实 KV）
    probe("P1_game_records_menggong", "levels/game_records",
          vt(1, LEVEL_MENGGONG) + vt(2, 2) + st(3, "zh-cn") + st(5, f"1/{LEVEL_MENGGONG}"),
          token, uid, region, "f2=2 全量逐局流水；看 f3 的关卡自定义 kv")

    # P2 play_time（累计秒 + 最后游玩）—— 非收藏关卡也能拿
    probe("P2_play_time_menggong", "levels/play_time",
          packed(1, [LEVEL_MENGGONG]) + st(2, "zh-cn") + st(4, "Chip"),
          token, uid, region, "单关：看有无 f4/f5 之外的新字段")

    # P3 收藏夹全量（含每关累计局数 item.f2）
    probe("P3_collection_list", "levels/collection/list",
          st(1, "zh-cn") + st(3, f"RequestLevelLibraryPage/{ms}_1"),
          token, uid, region, "收藏夹；item.f2=累计局数")

    # P4 收藏夹轻量索引
    probe("P4_collection_tiny_info", "levels/collection/tiny_info",
          st(1, "zh-cn") + st(3, f"Init/{ms}_6"),
          token, uid, region, "id + 收藏时刻")

    # P5 游玩史分页（游标在 f4）
    for pg in (1, 2, 3):
        probe(f"P5_trend_page_{pg}", "levels/collection/user_play_trend_info_page",
              st(1, "zh-cn") + st(3, "PlayActivity/1") + vt(4, pg),
              token, uid, region, f"翻页 f4={pg}")

    # P6 最近游玩趋势
    probe("P6_user_latest_play_trend", "levels/collection/user_latest_play_trend_info",
          st(1, "zh-cn") + st(3, f"RequestLevelLibraryPage/{ms}_1"),
          token, uid, region, "最近 2 个槽位")

    log("=== 取证完成，产物在 out/ ===")


if __name__ == "__main__":
    main()
