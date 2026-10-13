import r7lib as L, json, time

L.su("svc power stayon usb")
L.su("am force-stop %s" % L.PKG)
time.sleep(1.5)
L.wake()
t0 = time.time()
L.su("am start -n %s/.MainActivity" % L.PKG)

SNACK_KEYS = ["当前已是最新版本", "检查更新失败", "未找到可打开链接的浏览器", "检查中"]
seen = []
dialog_at = None
for i in range(42):
    nds = L.dump_fast() or []
    ts = [n["text"] for n in nds if n["text"]]
    dt = round(time.time() - t0, 1)
    snack = [t for t in ts if any(k in t for k in SNACK_KEYS)]
    dlg = "发现新版本" in ts
    if dialog_at is None and dlg:
        dialog_at = dt
    seen.append(dict(dt=dt, dialog=dlg, snack=snack, texts=ts))
    print("dt=%5.1fs dialog=%s snack=%s tabtexts=%s" % (dt, dlg, snack, json.dumps(ts[:8], ensure_ascii=False)))
    if dialog_at is not None and dt > 30:
        break
    time.sleep(0.6)
json.dump(dict(dialog_at=dialog_at, recs=seen), open("r7_T6.json", "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("SUMMARY dialog_first_at=%ss ; snackbar-hits=%s" % (dialog_at, sorted({s for r in seen for s in r["snack"]})))
print("FOCUS:", L.cur_pkg().split("\n")[0])
L.su("svc power stayon false")
