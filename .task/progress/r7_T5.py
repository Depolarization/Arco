import r7lib as L, json, time, sys

L.su("svc power stayon usb")

def page():
    nds = L.dump_fast() or []
    ts = [n["text"] for n in nds if n["text"]]
    return nds, ts

def findbtn(nds, label):
    b = [n for n in nds if n["text"] == label]
    return b[0] if b else None

def shot(tag):
    nds, ts = page()
    f = L.cur_pkg().split("\n")[0]
    d = dict(tag=tag, texts=ts, focus=f,
             dialog=bool([t for t in ts if t in ("发现新版本", "检查更新失败，请检查网络后重试")]),
             on_about=("版本 0.0.9" in ts))
    print("[%s] dialog=%s on_about=%s focus=%s\n      texts=%s" % (tag, d["dialog"], d["on_about"], d["focus"].split("Window{")[-1][:60], json.dumps(ts, ensure_ascii=False)[:220]))
    return d

log = []
# 清掉遗留对话框
for _ in range(4):
    nds, ts = page()
    b = findbtn(nds, "确定") or findbtn(nds, "稍后")
    if b:
        L.tap((b["x1"] + b["x2"]) // 2, (b["y1"] + b["y2"]) // 2); time.sleep(1.3)
    else:
        break
# 到关于页
if "版本 0.0.9" not in page()[1]:
    sys.exit("not on about page: " + json.dumps(page()[1], ensure_ascii=False)[:200])

log.append(shot("T5.before-open"))
# 1) 打开对话框
row = [n for n in page()[0] if n["text"] == "检查更新"][0]
L.tap(540, (row["y1"] + row["y2"]) // 2)
for i in range(30):
    nds, ts = page()
    if "发现新版本" in ts:
        break
    time.sleep(0.8)
d = shot("T5.dialog-open")
log.append(d)
later = findbtn(page()[0], "稍后")
download = findbtn(page()[0], "前往下载")
print("btn 稍后 bounds:", later, "\nbtn 前往下载 bounds:", download)

# 2) 点「稍后」
L.tap((later["x1"] + later["x2"]) // 2, (later["y1"] + later["y2"]) // 2)
time.sleep(1.5)
log.append(shot("T5.after-later"))

# 3) 再点「检查更新」→ 对话框 → 点「前往下载」
row = [n for n in page()[0] if n["text"] == "检查更新"][0]
L.tap(540, (row["y1"] + row["y2"]) // 2)
for i in range(30):
    nds, ts = page()
    if "发现新版本" in ts:
        break
    time.sleep(0.8)
log.append(shot("T5.dialog-reopen"))
dl = findbtn(page()[0], "前往下载")
if dl is None:
    sys.exit("no download button")
L.tap((dl["x1"] + dl["x2"]) // 2, (dl["y1"] + dl["y2"]) // 2)
time.sleep(3.0)
log.append(shot("T5.after-download"))
time.sleep(3.0)
log.append(shot("T5.after-download+3s"))
print("RESOLVED BROWSER ACTIVITY:", L.sh("dumpsys activity activities | grep -m1 'mResumedActivity'").strip())
json.dump(log, open("r7_T5.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
L.su("svc power stayon false")
