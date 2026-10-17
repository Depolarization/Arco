#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""对已运行的 Arco 窗口：DPI / 矩形复测 + GDI 屏幕拷贝取证底部栏是否可见。"""
import ctypes
import ctypes.wintypes as wt

user32 = ctypes.windll.user32
gdi32 = ctypes.windll.gdi32
user32.SetProcessDPIAware()

class RECT(ctypes.Structure):
    _fields_ = [("L", wt.LONG), ("T", wt.LONG), ("R", wt.LONG), ("B", wt.LONG)]

def find_windows(title="Arco"):
    out = []
    @ctypes.WINFUNCTYPE(wt.BOOL, wt.HWND, wt.LPARAM)
    def cb(h, l):
        if user32.IsWindowVisible(h):
            n = user32.GetWindowTextLengthW(h)
            if n:
                buf = ctypes.create_unicode_buffer(n + 1)
                user32.GetWindowTextW(h, buf, n + 1)
                if buf.value == title:
                    out.append(h)
        return True
    user32.EnumWindows(cb, 0)
    return out

wins = find_windows()
if not wins:
    print("无窗口")
    raise SystemExit(1)
h = wins[0]
r = RECT()
user32.GetWindowRect(h, ctypes.byref(r))
dpi = user32.GetDpiForWindow(h)
cr = RECT()
user32.GetClientRect(h, ctypes.byref(cr))
print(f"窗口: {r.R-r.L}x{r.B-r.T}px @({r.L},{r.T})  客户区 {cr.R-cr.L}x{cr.B-cr.T}px  DPI={dpi} (scale={dpi/96:.2f})")
print(f"420dp×scale = {420*dpi/96:.0f}px / 900dp×scale = {900*dpi/96:.0f}px (+标题栏≈{int(31*dpi/96)}px)")
print(f"屏幕物理高 = {user32.GetSystemMetrics(1)}px ⇒ 窗口底 {r.B} 超出 {r.B - user32.GetSystemMetrics(1)}px")

# GDI 屏幕拷贝窗口区域（DWM 合成后的屏幕内容）
w, hgt = r.R - r.L, r.B - r.T
hdc_screen = user32.GetDC(0)
hdc_mem = gdi32.CreateCompatibleDC(hdc_screen)
hbmp = gdi32.CreateCompatibleBitmap(hdc_screen, w, hgt)
gdi32.SelectObject(hdc_mem, hbmp)
# 截可视部分（窗口可能超出屏幕）：clip 到屏幕
cw, ch = min(w, user32.GetSystemMetrics(0) - max(0, r.L)), min(hgt, user32.GetSystemMetrics(1) - max(0, r.T))
user32.BitBlt(hdc_mem, 0, 0, cw, ch, hdc_screen, max(0, r.L), max(0, r.T), 0x00CC0020)  # SRCCOPY

class BMPINFOHEADER(ctypes.Structure):
    _fields_ = [("biSize", wt.DWORD), ("biWidth", wt.LONG), ("biHeight", wt.LONG),
                ("biPlanes", wt.WORD), ("biBitCount", wt.WORD), ("biCompression", wt.DWORD),
                ("biSizeImage", wt.DWORD), ("biXPelsPerMeter", wt.LONG), ("biYPelsPerMeter", wt.LONG),
                ("biClrUsed", wt.DWORD), ("biClrImportant", wt.DWORD)]

bi = BMPINFOHEADER(ctypes.sizeof(BMPINFOHEADER), cw, -ch, 1, 24, 0, 0, 0, 0, 0, 0)
row_size = (cw * 3 + 3) & ~3
buf = ctypes.create_string_buffer(row_size * ch)
gdi32.GetDIBits(hdc_mem, hbmp, 0, ch, buf, ctypes.byref(bi), 0)
with open(r"D:\AndroidStudioProjects\Arco\.agent_work\out\arco_window_capture.bmp", "wb") as f:
    f.write(b"BM" + (14 + 40 + len(buf.raw)).to_bytes(4, "little") + b"\x00\x00\x00\x00" + (54).to_bytes(4, "little"))
    f.write(b"BM\x00\x00\x00\x00".replace(b"BM\x00\x00\x00\x00", b""))  # placeholder cleanup
# 重写干净 BMP
pixels = bytearray(buf.raw)
with open(r"D:\AndroidStudioProjects\Arco\.agent_work\out\arco_window_capture.bmp", "wb") as f:
    file_size = 14 + 40 + len(pixels)
    f.write(b"BM")
    f.write(file_size.to_bytes(4, "little"))
    f.write(b"\x00\x00\x00\x00")
    f.write((54).to_bytes(4, "little"))
    f.write(ctypes.string_at(ctypes.byref(bi), 40))
    f.write(bytes(pixels))
print(f"已截屏 {cw}x{ch}px -> .agent_work/out/arco_window_capture.bmp")
gdi32.DeleteObject(hbmp); gdi32.DeleteDC(hdc_mem); user32.ReleaseDC(0, hdc_screen)
