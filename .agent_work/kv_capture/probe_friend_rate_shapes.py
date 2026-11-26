# -*- coding: utf-8 -*-
"""levels/friend_rate 参数语义 + 响应结构共性（只读探针，2026-10-29）。

回答两个问题：
1. 请求里到底哪个字段在选关卡？f2/f4 是否必需？（参数文档需要实测依据）
2. 响应结构在不同关卡、不同时刻是否稳定？还是只有「内容」在变？
   目的：把「数据变化」（好友增删/顺序/f2 标记）与「格式变化」区分开，
   避免把临时字节差异误判成接口改版。

做法：
  A. 多关卡扫描（baseline：f1=level_id + f2=zh-cn + f4=level_id），记录：
     顶层字段清单、f4 容器条目数、条目形状签名、f2 标记分布、条目长度分布。
  B. 选一个非空关卡做请求矩阵：f1 only / f4 only / 无语言 / 无效关卡 / 跨关卡交叉。
  C. 同一关卡连续拉 3 次，比对 sha256 与结构化摘要（看字节层面是否稳定）。

只读：仅 POST friend_rate；uid 名单只落本地 out/，不打印中文、不写服务端。
"""
import argparse
import gzip
import hashlib
import json
import os
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

from capture import LEVEL_MENGGONG, gw, rd_varint, st, stage_token, vt  # noqa: E402

OUT = os.path.join(HERE, "out")
os.makedirs(OUT, exist_ok=True)

# 候选关卡：7027512957 = 梦工（10-10 首测同款）；其余取自本机历史抓包/记录的 10 位数 id。
CANDIDATES = [
    7027512957,
    1498867559,
    1114654929,
    2078442065,
    1450773368,
    1445040887,
    1918212988,
    1345164683,
    2003295109,
]


def dec(b):
    if b[:2] == b"\x1f\x8b":
        return gzip.decompress(b)
    try:
        return zlib.decompress(b)
    except Exception:
        return b


def read_fields(buf):
    """严格字段遍历（wire-2 推进 body；解析失败即返回 err）。"""
    out, i, n = [], 0, len(buf)
    while i < n:
        try:
            key, j = rd_varint(buf, i)
        except Exception as e:
            return out, "bad tag@%d:%s" % (i, e)
        f, wt = key >> 3, key & 7
        if f == 0 or wt not in (0, 1, 2, 5):
            return out, "illegal f%d/w%d@%d" % (f, wt, i)
        if wt == 0:
            try:
                v, j = rd_varint(buf, j)
            except Exception as e:
                return out, "bad varint@%d:%s" % (j, e)
            out.append({"f": f, "w": 0, "v": v})
        elif wt == 1:
            if j + 8 > n:
                return out, "short fixed64@%d" % j
            out.append({"f": f, "w": 1, "b": buf[j:j + 8]})
            j += 8
        elif wt == 5:
            if j + 4 > n:
                return out, "short fixed32@%d" % j
            out.append({"f": f, "w": 5, "b": buf[j:j + 4]})
            j += 4
        else:
            try:
                ln, j = rd_varint(buf, j)
            except Exception as e:
                return out, "bad len@%d:%s" % (j, e)
            if j + ln > n:
                return out, "short body f%d len=%d rest=%d@%d" % (f, ln, n - j, j)
            out.append({"f": f, "w": 2, "b": buf[j:j + ln], "len": ln})
            j += ln
        i = j
    return out, None


def first_field(fields, number, wire=None):
    for x in fields:
        if x["f"] == number and (wire is None or x["w"] == wire):
            return x
    return None


def summarize(raw):
    """返回结构化摘要：顶层形状、容器条目形状、uid 列表、标记分布。"""
    top, err = read_fields(raw)
    s = {
        "err": err,
        "bytes": len(raw),
        "sha16": hashlib.sha256(raw).hexdigest()[:16],
        "top": [],
        "container": False,
        "entries": 0,
        "uids": [],
        "markers": {},
        "entry_shapes": {},
        "entry_lens": {},
        "container_len": None,
        "extras": [],
    }
    for x in top:
        if x["w"] == 2:
            try:
                txt = x["b"].decode("utf-8")
                printable = txt.isprintable() and len(txt) <= 40
            except Exception:
                printable = False
            s["top"].append("f%d/w2/len%d%s" % (
                x["f"], x["len"], ("/" + txt) if printable else ""))
        else:
            s["top"].append("f%d/w%d/v%s" % (x["f"], x["w"], x.get("v")))
        if x["w"] == 2 and x["f"] not in (4,):
            s["extras"].append("top f%d/w2 len%d" % (x["f"], x["len"]))

    cont = first_field(top, 4, 2)
    if cont is None:
        return s
    s["container"] = True
    s["container_len"] = cont["len"]
    entries, eerr = read_fields(cont["b"])
    if eerr:
        s["err"] = "container:" + eerr
        return s
    s["entries"] = len(entries)
    for e in entries:
        if e["w"] != 2:
            s["entry_shapes"]["non-msg f%d/w%d" % (e["f"], e["w"])] = \
                s["entry_shapes"].get("non-msg f%d/w%d" % (e["f"], e["w"]), 0) + 1
            continue
        s["entry_lens"][e["len"]] = s["entry_lens"].get(e["len"], 0) + 1
        lvl1, err1 = read_fields(e["b"])
        if err1:
            s["entry_shapes"]["bad-entry:" + err1] = \
                s["entry_shapes"].get("bad-entry:" + err1, 0) + 1
            continue
        inner = first_field(lvl1, 1, 2)
        if inner is None:
            s["entry_shapes"]["entry-no-f1-msg"] = \
                s["entry_shapes"].get("entry-no-f1-msg", 0) + 1
            continue
        lvl2, err2 = read_fields(inner["b"])
        if err2:
            s["entry_shapes"]["bad-inner:" + err2] = \
                s["entry_shapes"].get("bad-inner:" + err2, 0) + 1
            continue
        # 规范形：entry f1(msg) 的 body = { f1 varint=uid }，f2 标记在**条目层**（entry body）。
        # 兼容形：f2 若被挪进内层，也能识别（不改变 uid 提取）。
        u = first_field(lvl2, 1, 0)
        mk = first_field(lvl1, 2, 0) or first_field(lvl2, 2, 0)
        uid = u["v"] if u else None
        marker = mk["v"] if mk else None
        shape = "entry{f1 msg}\x1e{f1 varint}"
        if mk is not None and first_field(lvl1, 2, 0) is not None:
            shape += " + entry-f2"
        elif mk is not None:
            shape += " + inner-f2"
        else:
            shape += " (no marker)"
        s["entry_shapes"][shape] = s["entry_shapes"].get(shape, 0) + 1
        if uid is not None:
            s["uids"].append(uid)
        mkkey = str(marker)
        s["markers"][mkkey] = s["markers"].get(mkkey, 0) + 1
    return s


def call(path, body, token, uid, region):
    r = gw(path, body, token, uid, region)
    return r.status_code, dec(r.content)


def print_summary(tag, http, s):
    print("[%s] http=%s bytes=%d sha16=%s" % (tag, http, s["bytes"], s["sha16"]))
    print("   top=%s" % s["top"])
    print("   container=%s len=%s entries=%s markers=%s"
          % (s["container"], s["container_len"], s["entries"], s["markers"]))
    print("   entry_lens=%s" % s["entry_lens"])
    print("   shapes=%s" % s["entry_shapes"])
    if s["err"]:
        print("   ERR=%s" % s["err"])
    print("   uid_count=%d uid_sha16=%s"
          % (len(s["uids"]),
             hashlib.sha256(",".join(map(str, sorted(s["uids"]))).encode()).hexdigest()[:16]))
    print("")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--uid", default=None,
                    help="Windows 版本地凭据的 uid 前缀（如 277）；缺省用 session.json 的 261")
    args = ap.parse_args()

    if args.uid:
        import desktop_creds
        _active, records = desktop_creds.load_records()
        rec = desktop_creds.pick(records, args.uid)
        token, uid, region = desktop_creds.ensure_ugc(rec)
        source = "desktop-cred"
    else:
        sess = json.load(open(os.path.join(HERE, "session.json"), encoding="utf-8"))
        token, uid, region = stage_token(sess["stoken"], sess.get("mid"), sess.get("aid"))
        source = "session.json"
    suffix = str(uid)
    print("account=%s source=%s region=%s" % (uid, source, region))
    report = {"account": uid, "source": source, "scanned": {}, "matrix": {}, "repeat": {}}

    # ---------- A. 多关卡扫描 ----------
    print("=" * 80)
    print("A. 多关卡扫描（baseline: f1=L + f2=zh-cn + f4=L）")
    print("=" * 80)
    nonempty = []
    for L in CANDIDATES:
        body = vt(1, L) + st(2, "zh-cn") + vt(4, L)
        http, raw = call("levels/friend_rate", body, token, uid, region)
        s = summarize(raw)
        report["scanned"][str(L)] = {k: s[k] for k in
                                     ("err", "bytes", "sha16", "top", "container",
                                      "entries", "markers", "entry_shapes", "entry_lens",
                                      "container_len")}
        report["scanned"][str(L)]["uid_count"] = len(s["uids"])
        report["scanned"][str(L)]["uids"] = s["uids"]
        print_summary("scan L=%d" % L, http, s)
        if s["uids"]:
            nonempty.append((L, s))
        if raw:
            open(os.path.join(OUT, "friend_rate_L%d_%s.bin" % (L, suffix)), "wb").write(raw)

    # ---------- B. 请求矩阵 ----------
    print("=" * 80)
    print("B. 请求矩阵（L1=首测关，L2=另一个非空关）")
    print("=" * 80)
    L1 = LEVEL_MENGGONG
    L2 = None
    for L, s in nonempty:
        if L != L1:
            L2 = L
            break
    if L2 is None:
        L2 = CANDIDATES[1]
    print("L1=%d  L2=%d" % (L1, L2))

    variants = [
        ("baseline f1+f2+f4", vt(1, L1) + st(2, "zh-cn") + vt(4, L1)),
        ("f1 only", vt(1, L1)),
        ("f1+f4 no lang", vt(1, L1) + vt(4, L1)),
        ("f4 only", vt(4, L1)),
        ("cross f1=L2 f4=L1", vt(1, L2) + st(2, "zh-cn") + vt(4, L1)),
        ("cross f1=L1 f4=L2", vt(1, L1) + st(2, "zh-cn") + vt(4, L2)),
        ("invalid level f1=1 f4=1", vt(1, 1) + st(2, "zh-cn") + vt(4, 1)),
    ]
    for name, body in variants:
        http, raw = call("levels/friend_rate", body, token, uid, region)
        s = summarize(raw)
        report["matrix"][name] = {"http": http, "req_hex": body.hex(),
                                  "bytes": s["bytes"], "top": s["top"],
                                  "entries": s["entries"], "uids": s["uids"],
                                  "markers": s["markers"], "err": s["err"]}
        print_summary(name, http, s)

    # ---------- C. 同一关卡连续拉 3 次 ----------
    print("=" * 80)
    print("C. 同关卡连续 3 次（字节是否稳定）")
    print("=" * 80)
    body = vt(1, L1) + st(2, "zh-cn") + vt(4, L1)
    hashes = []
    for i in range(3):
        http, raw = call("levels/friend_rate", body, token, uid, region)
        s = summarize(raw)
        hashes.append(s["sha16"])
        print_summary("repeat#%d" % (i + 1), http, s)
    report["repeat"] = {"level": L1, "sha16": hashes,
                        "all_identical": len(set(hashes)) == 1}

    with open(os.path.join(OUT, "friend_rate_shapes_%s.json" % suffix), "w", encoding="utf-8") as f:
        json.dump(report, f, ensure_ascii=False, indent=1)
    print("已落盘 out/friend_rate_shapes_%s.json" % suffix)


if __name__ == "__main__":
    main()
