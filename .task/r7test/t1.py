import time
from r7 import *

KEYS = ["发现新版本", "前往下载", "稍后", "版本 0.0.9", "基线版本", "来源", "已是最新", "检查更新失败"]

wake()
su("input swipe 540 1600 540 600 300")  # 解锁滑动（无锁屏则无害）
time.sleep(0.5)
su("am force-stop com.gimw.arco")
time.sleep(1.0)
t0 = time.time()
su("am start -n com.gimw.arco/.MainActivity")
log = [f"t0={ts()} force-stop+start"]
hit = None
for i in range(40):
    time.sleep(1.0)
    xml = dump(f"t1_poll{i:02d}")
    el = time.time() - t0
    texts = [n["text"] for n in nodes(xml)]
    matched = [k for k in KEYS if any(k in t for t in texts)]
    log.append(f"[{el:5.1f}s] poll{i:02d} matched={matched}")
    if "发现新版本" in matched:
        hit = (el, xml, texts)
        break
if hit:
    el, xml, texts = hit
    log.append(f"HIT at {el:.1f}s")
    log.append("ALL TEXTS: " + " | ".join(texts))
else:
    log.append("NO HIT in 40 polls")
open("t1_result.txt", "w", encoding="utf-8").write("\n".join(log))
print("\n".join(log[-8:]))
