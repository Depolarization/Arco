#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Arco 启动图标生成器（满弓 · 深色克制 · 单源管线，做法同 GIGI）。

母题「满弓」
------------
正面视角、拉至满月的弓：
  · 弓臂：约 256° 的近圆金弧（满弓成环 = 瞄准环）
  · 弓弦：自上下弓梢拉回中心的单根细线（"<" 形）
  · 箭：横贯中心，箭头是唯一的金色实心「元素火花」，略微探出弓梢
克制原则：只有 弓臂 / 弓弦 / 箭 三个元素，无文字、无多余装饰。

颜色：深墨夜蓝近实底（对齐应用深色基调），金 = 应用 GoldColor #D4A643，
弓弦/箭杆用低强调浅灰紫。主体外缘约 39dp（可见区 67dp 的 ~58%），大小适中。

单源
----
同一份几何既栅格化成 5 档密度 ×（方/圆）PNG，也采样成 108dp 矢量层
（foreground/monochrome），栅格与矢量严格同源。
栅格只渲染 108dp 图层里启动器实际露出的中央 67dp（真机实测值），
故「预览所见 = 真机所见」。

用法
----
  python tools/gen_launcher_icon.py --preview   # 预览到 .agent_work/icon_preview
  python tools/gen_launcher_icon.py --export    # 写入 app/src/main/res
  python tools/gen_launcher_icon.py --all
"""
from __future__ import annotations

import argparse
import math
import os

from PIL import Image, ImageDraw

# ------------------------------------------------------------------ 路径
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
PREVIEW_DIR = os.path.join(ROOT, ".agent_work", "icon_preview")

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
SS = 4                       # 超采样倍率（简单线条 + 近实底，LANCZOS 不会振铃）

# ------------------------------------------------------------------ 画布/取景
VP = 108.0
VISIBLE_DP = 67.0            # 启动器实际露出的中央区（真机实测，同 GIGI）
PAD_DP = (VP - VISIBLE_DP) / 2.0

# ------------------------------------------------------------------ 母题几何（108dp 坐标）
# 整体向右平移 DX，让「弓臂 + 略探出头的箭」在可见区内视觉居中。
DX = 2.5
CY0 = VP / 2.0               # 圆心 y
CX0 = VP / 2.0 + DX          # 弓臂圆心 x
R_LIMB = 21.0                # 弓臂圆半径
TIP_DEG = 50.0               # 弓梢角（相对 +x 轴）；弓臂自上梢绕左侧到下梢 ≈260°
DRAW_DEPTH = 14.0            # 弓弦自弓梢弦位拉回的深度（浅 chevron，避免与箭头反向打架）

_TIP_CHORD_X = CX0 + R_LIMB * math.cos(math.radians(TIP_DEG))
DRAW_X = _TIP_CHORD_X - DRAW_DEPTH

# 箭：箭头尖略探过弓梢（约 2.5dp）
SHAFT_X0 = DRAW_X
HEAD_APEX_X = _TIP_CHORD_X + 2.5
HEAD_HALF = 2.8              # 箭头底边半高
HEAD_LEN = 5.0
SHAFT_X1 = HEAD_APEX_X - HEAD_LEN   # 箭杆止点 = 箭头底边

# 线宽（dp）
W_LIMB = 4.4
W_STRING = 1.8
W_SHAFT = 2.2

# ------------------------------------------------------------------ 颜色
BG_TOP = (0x17, 0x1C, 0x24)
BG_BOTTOM = (0x10, 0x14, 0x1B)
BG_FLAT = (0x14, 0x18, 0x20)          # splash 平色
GOLD = (0xD4, 0xA6, 0x43)             # 应用 GoldColor
LINE = (0xC8, 0xC2, 0xD4)             # 弓弦/箭杆低强调浅色


def _tip(deg):
    """弓梢坐标（屏幕 y 向下）。deg 为角度，上正下负。"""
    t = math.radians(deg)
    return CX0 + R_LIMB * math.cos(t), CY0 - R_LIMB * math.sin(t)


TIP_TOP = _tip(TIP_DEG)
TIP_BOTTOM = _tip(-TIP_DEG)
DRAW_PT = (DRAW_X, CY0)


def limb_points(n=96):
    """弓臂采样点：自上梢沿圆绕左侧（θ 递增到 360−TIP_DEG）。"""
    a0, a1 = TIP_DEG, 360.0 - TIP_DEG
    ts = [math.radians(a0 + (a1 - a0) * i / (n - 1)) for i in range(n)]
    return [(CX0 + R_LIMB * math.cos(t), CY0 - R_LIMB * math.sin(t)) for t in ts]


# ================================================================== 栅格渲染
def _bg(size):
    """近实深色竖向渐变，覆盖可见区（dp 20.5→87.5）。"""
    img = Image.new("RGB", (size, size))
    px = img.load()
    for y in range(size):
        yd = PAD_DP + (y + 0.5) / size * VISIBLE_DP
        t = yd / VP
        c = tuple(round(BG_TOP[i] + (BG_BOTTOM[i] - BG_TOP[i]) * t) for i in range(3))
        for x in range(size):
            px[x, y] = c
    return img


def _dp_to_px(dp, n):
    """dp（108 坐标）→ 超采样画布像素。"""
    return (dp - PAD_DP) / VISIBLE_DP * n


def _stroke(d, pts, n, w_dp, color):
    """粗折线（曲线连接）+ 圆头端点。"""
    p = [(_dp_to_px(x, n), _dp_to_px(y, n)) for x, y in pts]
    w = max(1.0, w_dp / VISIBLE_DP * n)
    d.line(p, fill=color, width=int(round(w)), joint="curve")
    r = w / 2.0
    for x, y in (p[0], p[-1]):
        d.ellipse([x - r, y - r, x + r, y + r], fill=color)


def _smooth_chain(d, pts, n, w_dp, color):
    """等宽平滑弧：逐段粗线 + 每个折点圆头（胶囊链），消除折线接缝缺口。"""
    p = [(_dp_to_px(x, n), _dp_to_px(y, n)) for x, y in pts]
    w = max(1.0, w_dp / VISIBLE_DP * n)
    wi = max(1, int(round(w)))
    r = w / 2.0
    for (x0, y0), (x1, y1) in zip(p, p[1:]):
        d.line([x0, y0, x1, y1], fill=color, width=wi)
    for x, y in p:
        d.ellipse([x - r, y - r, x + r, y + r], fill=color)


def render(size, round_mask=False):
    n = size * SS
    # 背景在超采样尺度铺好
    bg_big = _bg(n)
    d = ImageDraw.Draw(bg_big)

    _smooth_chain(d, limb_points(), n, W_LIMB, GOLD)
    _stroke(d, [TIP_TOP, DRAW_PT, TIP_BOTTOM], n, W_STRING, LINE)
    _stroke(d, [(SHAFT_X0, CY0), (SHAFT_X1, CY0)], n, W_SHAFT, LINE)

    # 箭头：金色实心三角
    head = [
        (_dp_to_px(HEAD_APEX_X, n), _dp_to_px(CY0, n)),
        (_dp_to_px(SHAFT_X1, n), _dp_to_px(CY0 - HEAD_HALF, n)),
        (_dp_to_px(SHAFT_X1, n), _dp_to_px(CY0 + HEAD_HALF, n)),
    ]
    d.polygon(head, fill=GOLD)

    rgb = bg_big.resize((size, size), Image.LANCZOS)
    if not round_mask:
        return rgb

    mask_big = Image.new("L", (n, n), 0)
    md = ImageDraw.Draw(mask_big)
    md.ellipse([0, 0, n - 1, n - 1], fill=255)
    mask = mask_big.resize((size, size), Image.LANCZOS)
    return Image.merge("RGBA", (*rgb.split(), mask))


# ================================================================== 矢量层
def _f(v):
    s = f"{v:.2f}".rstrip("0").rstrip(".")
    return s if s not in ("-0",) else "0"


def _polyline_path(pts, closed=False):
    out = []
    for i, (x, y) in enumerate(pts):
        out.append(("M" if i == 0 else "L") + f"{_f(x)},{_f(y)}")
    if closed:
        out.append("Z")
    return "".join(out)


def _stroke_path(pts, color, w, cap="round"):
    return (
        '<path\n'
        f'        android:pathData="{_polyline_path(pts)}"\n'
        f'        android:strokeColor="{color}"\n'
        f'        android:strokeWidth="{w}"\n'
        f'        android:strokeLineCap="{cap}"\n'
        f'        android:strokeLineJoin="round" />'
    )


def _fill_path(pts, color):
    return (
        '<path\n'
        f'        android:pathData="{_polyline_path(pts, closed=True)}"\n'
        f'        android:fillColor="{color}" />'
    )


HEAD_PTS = [
    (HEAD_APEX_X, CY0),
    (SHAFT_X1, CY0 - HEAD_HALF),
    (SHAFT_X1, CY0 + HEAD_HALF),
]


VEC_HEAD = """<?xml version="1.0" encoding="utf-8"?>
<!-- 由 tools/gen_launcher_icon.py 自动生成，请勿手改 —— 改形状请改脚本后重跑。
     {desc}
     108dp 图层；弓臂为近 256° 金弧（满弓成环），弓弦/箭杆低强调浅色，
     箭头为唯一金色实心元素火花。主体外缘约 39dp，居中于可见 67dp 区。-->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
"""
VEC_TAIL = "\n</vector>\n"


def foreground_xml():
    parts = [
        _stroke_path(limb_points(), "@color/ic_launcher_gold", W_LIMB),
        _stroke_path([TIP_TOP, DRAW_PT, TIP_BOTTOM], "@color/ic_launcher_line", W_STRING),
        _stroke_path([(SHAFT_X0, CY0), (SHAFT_X1, CY0)], "@color/ic_launcher_line", W_SHAFT),
        _fill_path(HEAD_PTS, "@color/ic_launcher_gold"),
    ]
    return VEC_HEAD.format(desc="自适应前景：满弓（金弓臂 + 浅弓弦/箭 + 金箭头火花）。") + \
        "\n".join(parts) + VEC_TAIL


def monochrome_xml():
    black = "#FF000000"
    parts = [
        _stroke_path(limb_points(), black, W_LIMB),
        _stroke_path([TIP_TOP, DRAW_PT, TIP_BOTTOM], black, W_STRING),
        _stroke_path([(SHAFT_X0, CY0), (SHAFT_X1, CY0)], black, W_SHAFT),
        _fill_path(HEAD_PTS, black),
    ]
    return VEC_HEAD.format(desc="单色（Themed icon）：满弓纯剪影，系统跟随壁纸取色。") + \
        "\n".join(parts) + VEC_TAIL


BACKGROUND_XML = """<?xml version="1.0" encoding="utf-8"?>
<!-- 由 tools/gen_launcher_icon.py 自动生成，请勿手改。深墨夜蓝近实竖向渐变。 -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:type="linear"
                android:startX="0" android:startY="0"
                android:endX="0" android:endY="108">
                <item android:offset="0" android:color="@color/ic_launcher_bg_top" />
                <item android:offset="1" android:color="@color/ic_launcher_bg_bottom" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
"""


def _hex(c):
    return "#FF%02X%02X%02X" % c


COLORS_XML = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <!-- 启动图标调色板（由 tools/gen_launcher_icon.py 生成；改色请改脚本重跑）。
         ic_launcher_bg 为 splash/冷启窗平色。 -->
    <color name="ic_launcher_bg_top">%s</color>
    <color name="ic_launcher_bg_bottom">%s</color>
    <color name="ic_launcher_bg">%s</color>
    <color name="ic_launcher_gold">%s</color>
    <color name="ic_launcher_line">%s</color>
</resources>
""" % (_hex(BG_TOP), _hex(BG_BOTTOM), _hex(BG_FLAT), _hex(GOLD), _hex(LINE))


# ================================================================== 预览
def preview():
    os.makedirs(PREVIEW_DIR, exist_ok=True)
    big = 360
    square = render(big)
    circle = render(big, True)
    square.save(os.path.join(PREVIEW_DIR, "icon-square.png"))
    on_dark = Image.new("RGB", (big, big), (0x10, 0x12, 0x16))
    on_dark.paste(circle, (0, 0), circle)
    on_dark.save(os.path.join(PREVIEW_DIR, "icon-circle.png"))

    # 多尺寸条（圆）
    sizes = [192, 144, 96, 72, 48, 36]
    strip = Image.new("RGB", (sum(sizes) + 16 * (len(sizes) + 1), 230), (0x14, 0x16, 0x1C))
    x = 16
    for s in sizes:
        ic = render(s, True)
        bgc = Image.new("RGB", (s, s), (0x14, 0x16, 0x1C))
        bgc.paste(ic, (0, 0), ic)
        strip.paste(bgc, (x, (230 - s) // 2))
        x += s + 16
    strip.save(os.path.join(PREVIEW_DIR, "icon-sizes.png"))
    print("预览已写入", os.path.relpath(PREVIEW_DIR, ROOT))


# ================================================================== 导出
def export():
    for density, px in DENSITIES.items():
        folder = os.path.join(RES, f"mipmap-{density}")
        os.makedirs(folder, exist_ok=True)
        render(px).save(os.path.join(folder, "ic_launcher.png"), "PNG", optimize=True)
        render(px, True).save(os.path.join(folder, "ic_launcher_round.png"), "PNG", optimize=True)
        print(f"  mipmap-{density} ({px}x{px})")

    def write(path, content):
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8", newline="\n") as f:
            f.write(content)
        print("  " + os.path.relpath(path, ROOT))

    write(os.path.join(RES, "drawable", "ic_launcher_foreground.xml"), foreground_xml())
    write(os.path.join(RES, "drawable", "ic_launcher_monochrome.xml"), monochrome_xml())
    write(os.path.join(RES, "drawable", "ic_launcher_background.xml"), BACKGROUND_XML)
    write(os.path.join(RES, "values", "ic_launcher_colors.xml"), COLORS_XML)


def main():
    ap = argparse.ArgumentParser(description="Arco 启动图标生成器（满弓 · 深色克制）")
    ap.add_argument("--preview", action="store_true")
    ap.add_argument("--export", action="store_true")
    ap.add_argument("--all", action="store_true")
    a = ap.parse_args()
    if a.export or a.all:
        export()
    if a.preview or a.all or not a.export:
        preview()


if __name__ == "__main__":
    main()
