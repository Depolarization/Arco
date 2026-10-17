#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""SMOKE-DESK-2 步骤④：只读枚举已运行的 Arco 窗口，实测几何 vs 屏物理高。"""
import ctypes
import ctypes.wintypes as wt
import sys

SCREEN_PHYSICAL_HEIGHT = 1600

user32 = ctypes.windll.user32
user32.SetProcessDPIAware()


class RECT(ctypes.Structure):
    _fields_ = [("L", wt.LONG), ("T", wt.LONG), ("R", wt.LONG), ("B", wt.LONG)]


def work_area():
    r = RECT()
    user32.SystemParametersInfoW(0x0048, 0, ctypes.byref(r), 0)  # SPI_GETWORKAREA
    return r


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


sw = user32.GetSystemMetrics(0)
sh = user32.GetSystemMetrics(1)
wa = work_area()
print(f"屏幕 {sw}x{sh}px | 工作区 L={wa.L} T={wa.T} R={wa.R} B={wa.B} ({wa.R - wa.L}x{wa.B - wa.T})")

wins = find_windows("Arco")
if not wins:
    print("RESULT=FAIL 未找到标题为 Arco 的可见窗口")
    sys.exit(1)

ok = True
for h in wins:
    r = RECT()
    user32.GetWindowRect(h, ctypes.byref(r))
    w, hh = r.R - r.L, r.B - r.T
    print(f"窗口 hwnd=0x{h:X}: {w}x{hh} @{r.L},{r.T} 底边={r.B} 最大化={bool(user32.IsZoomed(h))}")
    if r.B > SCREEN_PHYSICAL_HEIGHT:
        ok = False
        print(f"  🔴 底边 {r.B} > 屏物理高 {SCREEN_PHYSICAL_HEIGHT}")

print(f"Arco 窗口数={len(wins)}")
print(f"RESULT={'PASS' if ok else 'FAIL'} 判据=底边<={SCREEN_PHYSICAL_HEIGHT}")
sys.exit(0 if ok else 1)
