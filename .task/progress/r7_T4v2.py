import r7lib as L, json, time, threading, sys

recs = []
stop = False
L.su("svc power stayon usb")

def grab():
    nds = L.dump_fast() or []
    ver = [n for n in nds if n["text"] == "版本 0.0.9"]
    chk = [n for n in nds if "检查中" in (n["text"] or "")]
    fl = [n for n in nds if n["text"] == "检查更新失败，请检查网络后重试"]
    up = [n for n in nds if n["text"] == "发现新版本"]
    row = [n for n in nds if n["text"] == "检查更新" and n["x1"] < 100]
    dlgtitle = [n for n in nds if n["text"] == "检查更新" and n["x1"] > 100]
    return dict(sample=None, ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                checking=[c["text"] for c in chk], fail=bool(fl), up=bool(up),
                row=[(r["x1"], r["y1"], r["x2"], r["y2"]) for r in row],
                dlg_title_present=bool(dlgtitle),
                texts=[n["text"] for n in nds if n["text"]])

def worker():
    while not stop:
        s0 = time.time()
        r = grab()
        r["t_start"] = s0; r["t_end"] = time.time(); recs.append(r)

# 断网
L.su("svc wifi disable; svc data disable")
time.sleep(4)
print("net:", L.sh("dumpsys connectivity | grep -m1 'Active default network'").strip() or "NO ACTIVE NETWORK")
L.wake(); time.sleep(1)

# 确保关于页且无对话框
for _ in range(8):
    s = grab()
    if s["fail"] or s["up"] or s["dlg_title_present"]:
        nds = L.dump_fast() or []
        b = [n for n in nds if n["text"] in ("稍后", "确定")]
        if b:
            L.tap((b[0]["x1"] + b[0]["x2"]) // 2, (b[0]["y1"] + b[0]["y2"]) // 2); time.sleep(1.2); continue
    if s["ver"] and s["row"] and not s["checking"]:
        break
    time.sleep(1.2)
else:
    sys.exit("not clean about page: " + json.dumps(s, ensure_ascii=False)[:300])

cy = (s["row"][0][1] + s["row"][0][3]) // 2
th = threading.Thread(target=worker); th.start()
time.sleep(0.5)
click_at = time.time()
L.tap(540, cy)
dl = click_at + 45
while time.time() < dl:
    if recs and recs[-1]["fail"]:
        break
    time.sleep(0.3)
stop = True
th.join()

out = []
for r in recs:
    d = {k: v for k, v in r.items() if k not in ("t_start", "t_end", "texts")}
    d["dt_start"] = round(r["t_start"] - click_at, 2)
    d["dt_end"] = round(r["t_end"] - click_at, 2)
    out.append(d)
    print("dt[%.2f..%.2f] checking=%s fail=%s ver=%s" % (d["dt_start"], d["dt_end"], d["checking"], d["fail"], d["ver"]))
first_fail = next((r for r in out if r["fail"]), None)
last_ok = [r for r in out if not r["fail"]][-1] if any(not r["fail"] for r in out) else None
print("CLICK->FAIL: <=%.2fs (dialog first visible at dump ending %.2fs); lower bound %.2fs"
      % (first_fail["dt_end"] if first_fail else -1, first_fail["dt_end"] if first_fail else -1,
         last_ok["dt_end"] if last_ok else 0))
json.dump(dict(click_to_fail_upper=first_fail["dt_end"] if first_fail else None,
               click_to_fail_lower=last_ok["dt_end"] if last_ok else None, recs=out,
               net=L.sh("dumpsys connectivity | grep -m1 'Active default network'").strip()),
          open("r7_T4v2.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)

# 对话框完整文本
nds = L.dump_fast() or []
print("FAIL DIALOG TEXTS:", json.dumps([n["text"] for n in nds if n["text"]], ensure_ascii=False))
json.dump([n["text"] for n in nds if n["text"]], open("r7_T4v2_dlgtexts.json", "w", encoding="utf-8"), ensure_ascii=False)

L.su("svc wifi enable; svc data enable; svc power stayon false")
time.sleep(6)
print("net restored:", L.sh("dumpsys connectivity | grep -m1 'Active default network'").strip())
