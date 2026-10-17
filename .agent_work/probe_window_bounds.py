#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""窗口取证（问题2：非全屏无导航）：启动 Arco.exe → 实测窗口矩形 vs 屏幕工作区。"""
import ctypes
import ctypes.wintypes as wt
import subprocess
import sys
import time

user32 = ctypes.windll.user32
user32.SetProcessDPIAware()

EXE = r"C:\Users\oscur\Desktop\Arco-1.0.0-windows-x64\Arco.exe"

class RECT(ctypes.Structure):
    _fields_ = [("L", wt.LONG), ("T", wt.LONG), ("R", wt.LONG), ("B", wt.LONG)]

def work_area():
    r = RECT()
    # SPI_GETWORKAREA = 0x0048
    user32.SystemParametersInfoW(0x0048, 0, ctypes.byref(r), 0)
    return r

def screen_size():
    return user32.GetSystemMetrics(0), user32.GetSystemMetrics(1)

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

wa = work_area()
sw, sh = screen_size()
print(f"屏幕: {sw}x{sh}px  工作区: T={wa.T} B={wa.B} (高 {wa.B - wa.T}px)")

proc = subprocess.Popen([EXE])
print(f"已启动 PID={proc.pid}，等 18s 过登录墙…")
time.sleep(18)

wins = find_windows()
if not wins:
    print("未找到 Arco 主窗口")
    sys.exit(1)
for h in wins:
    r = RECT()
    user32.GetWindowRect(h, ctypes.byref(r))
    zoomed = user32.IsZoomed(h)
    print(f"窗口 hwnd=0x{h:X}: L={r.L} T={r.T} R={r.R} B={r.B}  宽={r.R-r.L}px 高={r.B-r.T}px  最大化={bool(zoomed)}")
    print(f"  窗口底边 {r.B} vs 工作区底 {wa.B} ⇒ 底部{'超出 ' + str(r.B - wa.B) + 'px（底部栏被裁出屏幕）' if r.B > wa.B else '未超出'}")
    # 客户区高度（Compose 内容）以 100% 密度近似 dp
    cr = RECT()
    user32.GetClientRect(h, ctypes.byref(cr))
    print(f"  客户区: {cr.R-cr.L}x{cr.B-cr.T}px")
