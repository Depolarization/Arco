import r7lib as L, json, time, threading, sys

recs = []
stop = False
events = []

L.su("svc power stayon usb")
L.su("settings put global http_proxy 10.255.255.1:8080")
print("stayon:", L.sh("dumpsys power | grep -m1 'mWakefulness='").strip())
L.wake()
L.su("input swipe 540 1700 540 700 300")  # unlock
time.sleep(2)
print("wake:", L.sh("dumpsys power | grep -m1 'mWakefulness='").strip(),
      "| proxy:", L.sh("settings get global http_proxy").strip())

def grab():
    nds = L.dump_fast() or []
    ver = [n for n in nds if n["text"] == "版本 0.0.9"]
    chk = [n for n in nds if "检查中" in (n["text"] or "")]
    fl = [n for n in nds if n["text"] == "检查更新失败，请检查网络后重试"]
    up = [n for n in nds if n["text"] == "发现新版本"]
    row = [n for n in nds if n["text"] == "检查更新"]
    return dict(ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                checking=[(c["text"], c["x1"], c["y1"], c["x2"], c["y2"]) for c in chk],
                fail=bool(fl), up=bool(up),
                row=[(r["x1"], r["y1"], r["x2"], r["y2"]) for r in row])

def worker():
    while not stop:
        t = time.time()
        r = grab(); r["t"] = t; recs.append(r)

# 需在关于页
for _ in range(8):
    s = grab()
    if s["ver"] and s["row"]:
        break
    if s["fail"] or s["up"]:
        nds = L.dump_fast() or []
        b = [n for n in nds if n["text"] in ("稍后", "确定")]
        if b:
            L.tap((b[0]["x1"] + b[0]["x2"]) // 2, (b[0]["y1"] + b[0]["y2"]) // 2); time.sleep(1.2)
    else:
        print("off about page:", json.dumps(s, ensure_ascii=False)[:200]); sys.exit(1)
else:
    sys.exit("cannot reach about page")

# 等空闲（唤醒可能触发自检）
for i in range(20):
    s = grab()
    if not s["checking"] and not s["fail"] and not s["up"] and s["ver"]:
        print("IDLE ok at #%d" % i); break
    events.append(dict(phase="pre-idle-wait", dt=None, state={k: v for k, v in s.items() if k != "row"}))
    time.sleep(1.5)
else:
    sys.exit("never idle")

cy = (s["row"][0][1] + s["row"][0][3]) // 2
print("about row bounds:", s["row"], "cy:", cy)
recs.clear()
th = threading.Thread(target=worker); th.start()
time.sleep(0.8)
click_at = time.time()
L.tap(540, cy)
time.sleep(22)
stop = True; th.join()

out = []
for r in recs:
    d = {k: v for k, v in r.items() if k != "t"}
    d["dt"] = round(r["t"] - click_at, 2)
    out.append(d)
    print("dt=%6.2fs ver=%s checking=%s fail=%s up=%s" % (d["dt"], d["ver"], [c[0] for c in d["checking"]], d["fail"], d["up"]))
nd = [r for r in out if r["checking"]]
nf = [r for r in out if r["fail"]]
print("SUMMARY checking_samples=%d first_checking_dt=%s fail_first_dt=%s ver_bounds_set=%s"
      % (len(nd), nd[0]["dt"] if nd else None, nf[0]["dt"] if nf else None,
         sorted({tuple(r["ver"][0]) for r in out if r["ver"]})))
json.dump(dict(recs=out, pre=events), open("r7_T3d.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)

L.su("settings put global http_proxy :0")
L.su("svc power stayon false")
print("cleanup proxy:", L.sh("settings get global http_proxy").strip(), "| stayon off sent")
