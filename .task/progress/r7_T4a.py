import r7lib as L, json, time, threading, sys

def state():
    nds = L.dump_fast() or []
    ts = [n["text"] for n in nds if n["text"]]
    ver = [n for n in nds if n["text"] == "版本 0.0.9"]
    row = [n for n in nds if n["text"] == "检查更新" and n["x1"] < 100]  # About 行在左侧
    up = [n for n in nds if n["text"] == "发现新版本"]
    fl = [n for n in nds if n["text"] == "检查更新失败，请检查网络后重试"]
    chk = [n for n in nds if "检查中" in (n["text"] or "")]
    return nds, ts, ver, row, up, fl, chk

def dismiss():
    for _ in range(5):
        nds, ts, ver, row, up, fl, chk = state()
        if up or fl:
            b = [n for n in nds if n["text"] in ("稍后", "确定")]
            if b:
                L.tap((b[0]["x1"] + b[0]["x2"]) // 2, (b[0]["y1"] + b[0]["y2"]) // 2)
                time.sleep(1.3); continue
        return

# 1) 清场：确保关于页 + 无对话框
dismiss()
for _ in range(6):
    nds, ts, ver, row, up, fl, chk = state()
    if ver and row and not up and not fl:
        break
    dismiss(); time.sleep(1)
else:
    sys.exit("cannot reach clean about page: " + json.dumps(ts, ensure_ascii=False))

# 2) 离线状态下静置 20s，观察是否自发弹「检查更新失败」（自动重查？）
print("svc:", L.su("svc wifi disable; svc data disable") or "-")
t_off = time.time()
idle = []
for i in range(10):
    nds, ts, ver, row, up, fl, chk = state()
    idle.append(dict(dt=round(time.time() - t_off, 1), up=bool(up), fl=bool(fl),
                     ver=[(v["x1"], v["y1"], v["x2"], v["y2"]) for v in ver],
                     texts=ts[:10]))
    print("idle dt=%5.1fs up=%s fail=%s" % (idle[-1]["dt"], idle[-1]["up"], idle[-1]["fl"]))
    if fl:
        break
    time.sleep(1.5)
spont = bool(fl)
json.dump(dict(spontaneous_fail_dialog=spont, idle=idle), open("r7_T4_idle.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
dismiss()
json.dump(dict(spontaneous_fail_dialog=spont, idle=idle), open("r7_T4_idle.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
