import subprocess, re, time, os, sys

ADB = os.path.expanduser("~/AppData/Local/Android/Sdk/platform-tools/adb.exe")
SERIAL = "2162f16c"
PKG = "com.gimw.arco"

def _run(args, timeout=30):
    return subprocess.run([ADB, "-s", SERIAL] + args, capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=timeout)

def sh(cmd, timeout=30):
    return _run(["shell", cmd], timeout).stdout

def su(cmd, timeout=30):
    return _run(["shell", "su -c '%s'" % cmd], timeout).stdout

def wake():
    su("input keyevent 224")
    time.sleep(0.4)

def tap(x, y):
    su("input tap %d %d" % (x, y))

NODE_RE = re.compile(r"<node\b[^>]*?/?>")
ATTR_RE = re.compile(r'([\w-]+)="([^"]*)"')

def dump():
    wake()
    sh("uiautomator dump /sdcard/r7d.xml >/dev/null 2>&1")
    out = _run(["exec-out", "cat /sdcard/r7d.xml"], timeout=30).stdout
    if "<hierarchy" not in out:
        return None
    nodes = []
    for m in NODE_RE.finditer(out):
        a = dict(ATTR_RE.findall(m.group(0)))
        b = a.get("bounds", "")
        xy = [int(v) for v in re.findall(r"\d+", b)]
        nodes.append(dict(
            text=a.get("text", ""), desc=a.get("content-desc", ""),
            rid=a.get("resource-id", ""), cls=a.get("class", ""),
            pkg=a.get("package", ""), clickable=a.get("clickable", ""),
            x1=xy[0] if len(xy) == 4 else -1, y1=xy[1] if len(xy) == 4 else -1,
            x2=xy[2] if len(xy) == 4 else -1, y2=xy[3] if len(xy) == 4 else -1,
        ))
    return nodes

def texts(nodes=None):
    nodes = nodes if nodes is not None else dump()
    if not nodes:
        return []
    return [n["text"] for n in nodes if n["text"]]

def find(nodes, key):
    return [n for n in nodes if key in (n["text"] or "") or key in (n["desc"] or "")]

def poll(key, n=40, interval=1.0, t0=None):
    """Poll until `key` appears in any node text/desc. Return (hits, first_ts, all_text)."""
    t0 = t0 if t0 is not None else time.time()
    for i in range(n):
        nds = dump()
        ts = time.time() - t0
        if nds:
            hits = find(nds, key)
            if hits:
                return dict(found=True, at=round(ts, 1), tries=i + 1, nodes=hits,
                            dump_texts=[x["text"] for x in nds if x["text"]])
        time.sleep(interval)
    return dict(found=False, at=None, tries=n)

def coldstart():
    su("am force-stop %s" % PKG)
    time.sleep(1.0)
    su("am start -n %s/.MainActivity" % PKG)
    time.sleep(5.0)

def cur_pkg():
    out = sh("dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | head -4")
    return out.strip()

def dump_fast():
    """Low-latency dump (~1.4s), no wake. Returns nodes or None."""
    out = _run(["exec-out", "uiautomator dump /dev/tty"], timeout=30).stdout
    if "<hierarchy" not in out:
        return None
    nodes = []
    for m in NODE_RE.finditer(out):
        a = dict(ATTR_RE.findall(m.group(0)))
        xy = [int(v) for v in re.findall(r"\d+", a.get("bounds", ""))]
        nodes.append(dict(text=a.get("text", ""), desc=a.get("content-desc", ""),
                          rid=a.get("resource-id", ""), cls=a.get("class", ""),
                          pkg=a.get("package", ""), clickable=a.get("clickable", ""),
                          x1=xy[0] if len(xy) == 4 else -1, y1=xy[1] if len(xy) == 4 else -1,
                          x2=xy[2] if len(xy) == 4 else -1, y2=xy[3] if len(xy) == 4 else -1))
    return nodes
