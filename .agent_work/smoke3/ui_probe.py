#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Arco 桌面真窗 UI 探针（SMOKE-UI-3 专用工具；只读观察 + 受控点击/滚轮/缩放）。
用法（全部在 D:/AndroidStudioProjects/Arco 下用 C:/Python314/python.exe 跑）:
  ui_probe.py info                          # 窗口/客户区/密度信息
  ui_probe.py click <fx> <fy>               # 按客户区比例坐标点一下（0~1）
  ui_probe.py scroll <fx> <fy> <notches>    # 滚轮，负=向下滚（内容上移）
  ui_probe.py shot <name>                   # 客户区截屏 → .task/progress/WT-SMOKE-shots/agent-<name>.bmp
  ui_probe.py reghash <file.bmp> <x1> <y1> <x2> <y2>  # 区域(比例)指纹：均值/方差/校验和
  ui_probe.py resize <frameWpx> <frameHpx>  # 按物理px缩放外框
  ui_probe.py close                         # WM_CLOSE 关窗
  ui_probe.py alive                         # 窗口还在吗（0=在）
"""
import ctypes
import ctypes.wintypes as wt
import os
import struct
import sys
import time

user32 = ctypes.windll.user32
gdi32 = ctypes.windll.gdi32
user32.SetProcessDPIAware()

SHOTS = r"D:\AndroidStudioProjects\Arco\.task\progress\WT-SMOKE-shots"


class RECT(ctypes.Structure):
    _fields_ = [("L", wt.LONG), ("T", wt.LONG), ("R", wt.LONG), ("B", wt.LONG)]


def find_win():
    out = []

    @ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)
    def cb(h, l):
        if user32.IsWindowVisible(h):
            n = user32.GetWindowTextLengthW(h)
            if n:
                b = ctypes.create_unicode_buffer(n + 1)
                user32.GetWindowTextW(h, b, n + 1)
                if b.value == "Arco":
                    out.append(h)
        return True

    user32.EnumWindows(cb, 0)
    return out[0] if out else None


def client_box(h):
    cr = RECT()
    user32.GetClientRect(h, ctypes.byref(cr))
    pt = wt.POINT(0, 0)
    user32.ClientToScreen(h, ctypes.byref(pt))
    return pt.x, pt.y, cr.R - cr.L, cr.B - cr.T


def foreground(h):
    user32.ShowWindow(h, 9)  # SW_RESTORE
    user32.SetForegroundWindow(h)
    time.sleep(0.4)


def click(fx, fy):
    h = find_win()
    if not h:
        print("NO_WINDOW"); return 1
    foreground(h)
    x, y, w, hh = client_box(h)
    px, py = int(x + fx * w), int(y + fy * hh)
    user32.SetCursorPos(px, py)
    time.sleep(0.15)
    user32.mouse_event(2, 0, 0, 0, 0)
    time.sleep(0.08)
    user32.mouse_event(4, 0, 0, 0, 0)
    print(f"CLICK {px},{py} (client {w}x{hh})")
    return 0


def scroll(fx, fy, notches):
    h = find_win()
    if not h:
        print("NO_WINDOW"); return 1
    foreground(h)
    x, y, w, hh = client_box(h)
    user32.SetCursorPos(int(x + fx * w), int(y + fy * hh))
    time.sleep(0.15)
    for _ in range(abs(notches)):
        user32.mouse_event(0x0800, 0, 0, -120 if notches < 0 else 120, 0)
        time.sleep(0.12)
    print(f"SCROLL {notches} notches")
    return 0


def shot(name):
    h = find_win()
    if not h:
        print("NO_WINDOW"); return 1
    foreground(h)
    time.sleep(0.3)
    x, y, w, hh = client_box(h)
    if w <= 0 or hh <= 0:
        print("BAD_CLIENT"); return 1
    hdc = user32.GetDC(0)
    mem = gdi32.CreateCompatibleDC(hdc)
    bmp = gdi32.CreateCompatibleBitmap(hdc, w, hh)
    gdi32.SelectObject(mem, bmp)
    ok = gdi32.BitBlt(mem, 0, 0, w, hh, hdc, x, y, 0x00CC0020)
    os.makedirs(SHOTS, exist_ok=True)
    path = os.path.join(SHOTS, f"agent-{name}.bmp")
    row = (w * 3 + 3) & ~3
    buf = ctypes.create_string_buffer(row * hh)

    class BI(ctypes.Structure):
        _fields_ = [("biSize", wt.DWORD), ("biWidth", wt.LONG), ("biHeight", wt.LONG),
                    ("biPlanes", wt.WORD), ("biBitCount", wt.WORD), ("biCompression", wt.DWORD),
                    ("biSizeImage", wt.DWORD), ("biX", wt.LONG), ("biY", wt.LONG),
                    ("biClrUsed", wt.DWORD), ("biClrImportant", wt.DWORD)]

    bi = BI(40, w, -hh, 1, 24, 0, 0, 0, 0, 0, 0)
    gdi32.GetDIBits(mem, bmp, 0, hh, buf, ctypes.byref(bi), 0)
    with open(path, "wb") as f:
        f.write(b"BM" + (54 + len(buf.raw)).to_bytes(4, "little") + b"\x00" * 4 + (54).to_bytes(4, "little"))
        f.write(ctypes.string_at(ctypes.byref(bi), 40))
        f.write(buf.raw)
    # 采样统计：非黑判定（跳过 BMP 头，取每行首像素）
    data = buf.raw
    n = min(w * hh, 200000)
    step = max(1, (w * hh) // n)
    tot = cnt = dark = 0
    for i in range(0, len(data) - 3, 3 * step):
        b, g, r = data[i], data[i + 1], data[i + 2]
        tot += (r + g + b); cnt += 1
        if r + g + b < 30:
            dark += 1
    avg = tot / max(cnt, 1) / 3
    gdi32.DeleteObject(bmp); gdi32.DeleteDC(mem); user32.ReleaseDC(0, hdc)
    print(f"SHOT {path} BitBlt={bool(ok)} avg_brightness={avg:.1f} dark_ratio={dark / max(cnt, 1):.2f}"
          + ("  ⚠️疑似全黑(GPU表面未捕获)" if avg < 2 else ""))
    return 0


def reghash(path, x1, y1, x2, y2):
    with open(path, "rb") as f:
        data = f.read()
    w = struct.unpack_from("<i", data, 18)[0]
    hh = abs(struct.unpack_from("<i", data, 22)[0])
    off = 54
    row = (w * 3 + 3) & ~3
    px, py, px2, py2 = int(x1 * w), int(y1 * hh), int(x2 * w), int(y2 * hh)
    tot = cnt = 0
    for yy in range(py, min(py2, hh)):
        base = off + yy * row
        for xx in range(px, min(px2, w)):
            i = base + xx * 3
            b, g, r = data[i], data[i + 1], data[i + 2]
            tot += r * 299 + g * 587 + b * 114
            cnt += 1
    print(f"REGHASH {os.path.basename(path)} ({px},{py})-({px2},{py2}) cnt={cnt} lum_sum={tot}")
    return 0


def resize(fw, fh):
    h = find_win()
    if not h:
        print("NO_WINDOW"); return 1
    # SWP_NOMOVE(0x2) | SWP_NOZORDER(0x4)；🔴 不可带 SWP_NOSIZE(0x1)——首轮派单因误带 0x1 导致 resize 全部无效
    user32.SetWindowPos(h, 0, 0, 0, int(fw), int(fh), 0x0002 | 0x0004)
    time.sleep(1.2)
    r = RECT()
    user32.GetWindowRect(h, ctypes.byref(r))
    print(f"RESIZE → frame {r.R - r.L}x{r.B - r.T}")
    return 0


def close():
    h = find_win()
    if not h:
        print("NO_WINDOW"); return 1
    user32.PostMessageW(h, 0x0010, 0, 0)  # WM_CLOSE
    time.sleep(2)
    print("CLOSED" if not find_win() else "STILL_OPEN")
    return 0


def main():
    a = sys.argv[1:]
    if not a:
        print(__doc__); return 2
    c = a[0]
    if c == "info":
        h = find_win()
        if not h:
            print("NO_WINDOW"); return 1
        r = RECT(); user32.GetWindowRect(h, ctypes.byref(r))
        x, y, w, hh = client_box(h)
        print(f"HWND=0x{h:X} frame={r.R - r.L}x{r.B - r.T}@({r.L},{r.T}) client={w}x{hh}@({x},{y})")
        return 0
    if c == "click": return click(float(a[1]), float(a[2]))
    if c == "scroll": return scroll(float(a[1]), float(a[2]), int(a[3]))
    if c == "shot": return shot(a[1])
    if c == "reghash": return reghash(a[1], float(a[2]), float(a[3]), float(a[4]), float(a[5]))
    if c == "resize": return resize(int(a[1]), int(a[2]))
    if c == "close": return close()
    if c == "alive": print("ALIVE" if find_win() else "GONE"); return 0
    print(__doc__); return 2


if __name__ == "__main__":
    sys.exit(main())
