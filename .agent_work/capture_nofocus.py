import ctypes
import ctypes.wintypes as wt
import sys

user32 = ctypes.windll.user32
gdi32 = ctypes.windll.gdi32


def find_win(title="Arco"):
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
    return out[0] if out else None


def main(dst):
    h = find_win()
    if not h:
        print("NO_WINDOW")
        return 1
    rc = wt.RECT()
    user32.GetWindowRect(h, ctypes.byref(rc))
    w, hgt = rc.right - rc.left, rc.bottom - rc.top

    hdc_screen = user32.GetDC(0)
    hdc_mem = gdi32.CreateCompatibleDC(hdc_screen)
    hbmp = gdi32.CreateCompatibleBitmap(hdc_screen, w, hgt)
    gdi32.SelectObject(hdc_mem, hbmp)

    # 2 = PW_RENDERFULLCONTENT：把窗口自己渲染进我们的 DC，**不需要它在前台**
    ok = user32.PrintWindow(h, hdc_mem, 2)

    class BI(ctypes.Structure):
        _fields_ = [("biSize", wt.DWORD), ("biWidth", wt.LONG), ("biHeight", wt.LONG),
                    ("biPlanes", wt.WORD), ("biBitCount", wt.WORD), ("biCompression", wt.DWORD),
                    ("biSizeImage", wt.DWORD), ("biXPelsPerMeter", wt.LONG),
                    ("biYPelsPerMeter", wt.LONG), ("biClrUsed", wt.DWORD),
                    ("biClrImportant", wt.DWORD)]

    bi = BI(40, w, -hgt, 1, 32, 0, 0, 0, 0, 0, 0)
    row = w * 4
    buf = ctypes.create_string_buffer(row * hgt)
    got = gdi32.GetDIBits(hdc_mem, hbmp, 0, hgt, buf, ctypes.byref(bi), 0)

    from PIL import Image
    img = Image.frombuffer("RGBA", (w, hgt), buf.raw, "raw", "BGRA", 0, 1)
    img.convert("RGB").save(dst)
    print(f"SHOT {dst} PrintWindow={bool(ok)} DIBits={got} size={w}x{hgt}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
