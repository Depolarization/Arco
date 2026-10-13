import r7lib as L, json, time, threading, sys

stop = False
recs = []

def worker():
    while not stop:
        t = time.time()
        nds = L.dump_fast()
        if nds is None:
            continue
        ver = [n for n in nds if n["text"] == "版本 0.0.9"]
        row = [n for n in nds if n["text"] == "检查更新"]
        chk = [n for n in nds if "检查中" in (n["text"] or "")]
        fail = [n for n in nds if (n["text"] or "") == "检查更新失败，请检查网络后重试"]
        recs.append(dict(t=t,
                         ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                         checkrow=[(r["x1"], r["y1"], r["x2"], r["y2"]) for r in row],
                         checking=[(c["text"], c["x1"], c["y1"], c["x2"], c["y2"]) for c in chk],
                         fail=bool(fail),
                         failtexts=[n["text"] for n in nds if n["text"]]))

print("net off:", L.su("svc wifi disable; svc data disable") or "-")
time.sleep(3.0)
print("wifi state:", " ".join(L.sh("dumpsys wifi | grep -m1 'mWifiEnabled'").split()),
      "| data:", " ".join(L.sh("dumpsys telephony.registry | grep -m1 'sDataConnectionState='").split()))

for _ in range(4):
    nds = L.dump_fast() or []
    ts = [n["text"] for n in nds if n["text"]]
    if any(t in ("发现新版本", "检查更新失败，请检查网络后重试") for t in ts):
        ok = [n for n in nds if n["text"] in ("稍后", "确定")]
        if ok:
            L.tap((ok[0]["x1"] + ok[0]["x2"]) // 2, (ok[0]["y1"] + ok[0]["y2"]) // 2); time.sleep(1.2); continue
    if "检查更新" in ts:
        break
    sys.exit("not on about page: " + json.dumps(ts, ensure_ascii=False))

nds = L.dump_fast()
row = [n for n in nds if n["text"] == "检查更新"][0]
cy = (row["y1"] + row["y2"]) // 2
th = threading.Thread(target=worker); th.start()
time.sleep(1.0)
click_at = time.time()
L.tap(540, cy)
deadline = click_at + 50
while time.time() < deadline and not (recs and recs[-1]["fail"]):
    time.sleep(1.0)
t_hit = recs[-1]["t"] if recs and recs[-1]["fail"] else None
time.sleep(1.0)
stop = True; th.join()

out = []
for r in recs:
    d = dict(r); d["dt"] = round(r["t"] - click_at, 2); del d["t"]
    out.append(d)
    print("dt=%6.2fs ver=%s checkrow=%s checking=%s fail=%s" % (d["dt"], d["ver"], d["checkrow"], [c[0] for c in d["checking"]], d["fail"]))
json.dump(dict(click_to_fail_s=round(t_hit - click_at, 2) if t_hit else None, recs=out),
          open("r7_T4.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("CLICK->FAIL = %.2fs" % (t_hit - click_at) if t_hit else "CLICK->FAIL = None")
