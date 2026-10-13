import r7lib as L, json, time, threading, sys

recs = []
stop = False

def worker():
    while not stop:
        t = time.time()
        nds = L.dump_fast() or []
        ver = [n for n in nds if n["text"] == "版本 0.0.9"]
        row = [n for n in nds if n["text"] == "检查更新" and n["x1"] < 100]
        chk = [n for n in nds if "检查中" in (n["text"] or "")]
        fl = [n for n in nds if n["text"] == "检查更新失败，请检查网络后重试"]
        up = [n for n in nds if n["text"] == "发现新版本"]
        recs.append(dict(t=t,
                         ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                         checkrow=[(r["x1"], r["y1"], r["x2"], r["y2"]) for r in row],
                         checking=[(c["text"], c["x1"], c["y1"], c["x2"], c["y2"]) for c in chk],
                         fail=bool(fl), up_to_date_check_title=bool(up),
                         texts=[n["text"] for n in nds if n["text"]]))

nds = L.dump_fast() or []
ts = [n["text"] for n in nds if n["text"]]
if not any(t == "版本 0.0.9" for t in ts):
    sys.exit("not clean about page: " + json.dumps(ts, ensure_ascii=False))
if any(t in ("发现新版本", "检查更新失败，请检查网络后重试") for t in ts):
    sys.exit("dialog present before click")

row = [n for n in nds if n["text"] == "检查更新"][0]
cy = (row["y1"] + row["y2"]) // 2
print("about row 检查更新 bounds =", (row["x1"], row["y1"], row["x2"], row["y2"]), "cy=", cy)

th = threading.Thread(target=worker); th.start()
time.sleep(0.6)
click_at = time.time()
L.tap(540, cy)
deadline = click_at + 45
while time.time() < deadline:
    if recs and recs[-1]["fail"]:
        break
    time.sleep(0.4)
t_hit = recs[-1]["t"] if recs and recs[-1]["fail"] else None
stop = True; th.join()

out = []
for r in recs:
    d = {k: v for k, v in r.items() if k != "t"}
    d["dt"] = round(r["t"] - click_at, 2)
    out.append(d)
    print("dt=%6.2fs ver=%s checkrow=%s checking=%s fail=%s" % (d["dt"], d["ver"], d["checkrow"], [c[0] for c in d["checking"]], d["fail"]))
json.dump(dict(click_to_fail_s=(round(t_hit - click_at, 2) if t_hit else None),
               net_state=L.sh("dumpsys connectivity | grep -E 'NetworkAgentInfo.*state' | head -3"),
               recs=out),
          open("r7_T4.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("CLICK->FAIL =", (round(t_hit - click_at, 2) if t_hit else None))
