import subprocess, re, time, os, sys

ADB = os.path.expanduser("~/AppData/Local/Android/Sdk/platform-tools/adb.exe")
SERIAL = "2162f16c"
OUT = os.path.dirname(os.path.abspath(__file__))

def sh(args, shell=False):
    r = subprocess.run(args, capture_output=True, text=True, timeout=60)
    return r.stdout + r.stderr

def adb(*args):
    return sh([ADB, "-s", SERIAL, *args])

def su(cmd):
    return adb("shell", f"su -c '{cmd}'")

def wake():
    su("input keyevent 224"); time.sleep(0.4)

def dump(tag="d"):
    """uiautomator dump -> local xml path, returns xml text"""
    adb("shell", "uiautomator dump /sdcard/r7t.xml >/dev/null 2>&1")
    p = os.path.join(OUT, f"dump_{tag}.xml")
    adb("pull", "/sdcard/r7t.xml", p)
    try:
        return open(p, encoding="utf-8", errors="replace").read()
    except FileNotFoundError:
        return ""

NODE = re.compile(r'<node[^>]*?>')
BOUNDS = re.compile(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"')
TEXT = re.compile(r'\btext="([^"]*)"')

def nodes(xml):
    out = []
    for m in NODE.finditer(xml):
        s = m.group(0)
        t = TEXT.search(s)
        b = BOUNDS.search(s)
        if t and b and t.group(1).strip():
            x1, y1, x2, y2 = map(int, b.groups())
            out.append({"text": t.group(1), "bounds": (x1, y1, x2, y2),
                        "cx": (x1 + x2) // 2, "cy": (y1 + y2) // 2})
    return out

def find(xml, key, exact=False):
    res = []
    for n in nodes(xml):
        if (n["text"] == key) if exact else (key in n["text"]):
            res.append(n)
    return res

def tap(x, y):
    su(f"input tap {x} {y}")

def tap_node(n):
    tap(n["cx"], n["cy"])

def ts():
    return time.strftime("%H:%M:%S")

if __name__ == "__main__":
    wake()
    xml = dump("probe")
    for n in nodes(xml):
        print(n["bounds"], n["text"][:80])
