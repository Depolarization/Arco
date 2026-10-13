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
        chk = [n for n in nds if "检查中" in (n["text"] or "")]
        dlg = [n for n in nds if (n["text"] or "") == "发现新版本"]
        recs.append(dict(t=t, ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                         checking=[c["text"] for c in chk], dialog=bool(dlg),
                         texts=[n["text"] for n in nds if n["text"]][:12]))

# 前置：确保在关于页且无对话框
for _ in range(3):
    nds = L.dump_fast() or []
    if any(n["text"] == "发现新版本" for n in nds):
        d = [n for n in nds if n["text"] == "稍后"][0]
        L.tap((d["x1"] + d["x2"]) // 2, (d["y1"] + d["y2"]) // 2)
        time.sleep(1.2)
    elif any(n["text"] == "检查更新" for n in nds):
        break
    else:
        print("state:", json.dumps([n["text"] for n in nds if n["text"]], ensure_ascii=False))
        sys.exit("not on about page")
nds = L.dump_fast()
row = [n for n in nds if n["text"] == "检查更新"][0]
cy = (row["y1"] + row["y2"]) // 2

th = threading.Thread(target=worker); th.start()
time.sleep(1.0)
click_at = time.time()
L.tap(540, cy)
time.sleep(8)
stop = True; th.join()

for r in recs:
    r["dt"] = round(r["t"] - click_at, 2)
    print("dt=%6.2fs ver=%s checking=%s dialog=%s" % (r["dt"], r["ver"], r["checking"], r["dialog"]))
json.dump(recs, open("r7_T3b.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
