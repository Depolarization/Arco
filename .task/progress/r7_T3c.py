import r7lib as L, json, time, threading, sys

recs = []
stop = False
L.su("settings put global http_proxy 10.255.255.1:8080")
print("proxy:", L.sh("settings get global http_proxy").strip())

def grab():
    nds = L.dump_fast() or []
    ver = [n for n in nds if n["text"] == "版本 0.0.9"]
    chk = [n for n in nds if "检查中" in (n["text"] or "")]
    fl = [n for n in nds if n["text"] == "检查更新失败，请检查网络后重试"]
    up = [n for n in nds if n["text"] == "发现新版本"]
    return dict(ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                checking=[(c["text"], c["x1"], c["y1"], c["x2"], c["y2"]) for c in chk],
                fail=bool(fl), up=bool(up),
                texts=[n["text"] for n in nds if n["text"]])

def worker():
    while not stop:
        t = time.time()
        r = grab()
        r["t"] = t
        recs.append(r)

# 导航到关于页（若不在）
def ensure_about():
    for _ in range(3):
        nds = L.dump_fast() or []
        ts = [n["text"] for n in nds if n["text"]]
        if "版本 0.0.9" in ts and "检查更新" in ts:
            return [n for n in nds if n["text"] == "检查更新"][0]
        if "发现新版本" in ts or "检查更新失败，请检查网络后重试" in ts:
            b = [n for n in nds if n["text"] in ("稍后", "确定")]
            if b:
                L.tap((b[0]["x1"] + b[0]["x2"]) // 2, (b[0]["y1"] + b[0]["y2"]) // 2); time.sleep(1.2); continue
        if "关于" in ts and any(t.startswith("由于段位") for t in ts):
            pass
        print("nav fallback dump:", json.dumps(ts, ensure_ascii=False)[:300])
        break
    return None

row = ensure_about()
if row is None:
    sys.exit("not on about page")
cy = (row["y1"] + row["y2"]) // 2

# 等待空闲态（无 Checking、无对话框）后再点击
for i in range(30):
    s = grab()
    if not s["checking"] and not s["fail"] and not s["up"] and s["ver"]:
        print("idle confirmed at wait#%d ver=%s" % (i, s["ver"]))
        break
    print("waiting idle:", json.dumps({k: v for k, v in s.items() if k != "texts"}, ensure_ascii=False))
    if s["fail"] or s["up"]:
        nds = L.dump_fast() or []
        b = [n for n in nds if n["text"] in ("稍后", "确定")]
        if b:
            L.tap((b[0]["x1"] + b[0]["x2"]) // 2, (b[0]["y1"] + b[0]["y2"]) // 2)
    time.sleep(1.5)
recs.clear()

th = threading.Thread(target=worker); th.start()
time.sleep(1.2)
click_at = time.time()
L.tap(540, cy)
time.sleep(25)
stop = True; th.join()

out = []
for r in recs:
    d = {k: v for k, v in r.items() if k != "t"}
    d["dt"] = round(r["t"] - click_at, 2)
    out.append(d)
    print("dt=%6.2fs ver=%s checking=%s fail=%s up=%s" % (d["dt"], d["ver"], [c[0] for c in d["checking"]], d["fail"], d["up"]))

# 终态后（关掉对话框）再取一次 bounds
post = None
for _ in range(5):
    nds = L.dump_fast() or []
    b = [n for n in nds if n["text"] in ("稍后", "确定")]
    if b:
        L.tap((b[0]["x1"] + b[0]["x2"]) // 2, (b[0]["y1"] + b[0]["y2"]) // 2); time.sleep(1.2)
    elif any(n["text"] == "版本 0.0.9" for n in nds):
        post = grab(); break
d = dict(post or {})
d["tag"] = "post-terminal"
print("POST:", json.dumps({k: v for k, v in d.items() if k != "texts"}, ensure_ascii=False))
out.append(d)
json.dump(out, open("r7_T3c.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)

L.su("settings put global http_proxy :0")
print("proxy cleared:", L.sh("settings get global http_proxy").strip())
