# -*- coding: utf-8 -*-
"""结构对账（实操手册 §5）：SVG 元素计数 + PNG 尺寸验收。

用法：topo_verify.py <节点数> <边数> <上报者数> <社区规模CSV，如 63,52,...>
口径注意：circle = 节点 + 描边圈 + 1（defs 里 clipPath 自带一个 circle）。
"""
import re
import struct
import sys
from collections import Counter
from pathlib import Path

OUT = Path(r"D:\Agent\tmp\topo")
nodes, edges, reps = map(int, sys.argv[1:4])
comm_sizes = sorted((int(x) for x in sys.argv[4].split(",")), reverse=True)
png_expect = sys.argv[5] if len(sys.argv) > 5 else "4200x3200"

html = (OUT / "topo.html").read_text(encoding="utf-8")
PALETTE = ["#79c0ff", "#ffa657", "#d2a8ff", "#f2cc60", "#ff7b72", "#a5d6ff", "#e2a8b8", "#b8e2c9"]

imgs = len(re.findall(r"<image ", html))
lines = len(re.findall(r"<line ", html))
circles = len(re.findall(r"<circle cx=", html))
texts = len(re.findall(r"<text ", html))
rep_rings = len(re.findall(r'fill="none" stroke="(?:#[0-9a-f]{6})" stroke-width="2\.6"', html))

fill = Counter(re.findall(r'fill="(#[0-9a-f]{6})"', html))
node_fills = sorted((fill[c] for c in PALETTE if fill[c]), reverse=True)

png = OUT / "topo.png"
raw = png.read_bytes()[:33]
w, h = struct.unpack(">II", raw[16:24])

print(f"<image>  头像        = {imgs}   （≤ {reps}）")
print(f"<line>   边          = {lines}   （期望 {edges}）")
print(f"<circle> 节点+描边圈 = {circles} （期望 {nodes} + {rep_rings} + 1 clipPath = {nodes + rep_rings + 1}）")
print(f"<text>   标签        = {texts}   （≤ {reps} + 10）")
print(f"社区色 fill          = {node_fills}（期望 {comm_sizes}）")
print(f"PNG 尺寸             = {w}x{h} （期望 {png_expect}），{png.stat().st_size / 1024:.0f} KB")
ok = (lines == edges and circles == nodes + rep_rings + 1 and imgs <= reps
      and texts <= reps + 10 and f"{w}x{h}" == png_expect and node_fills == comm_sizes)
print("判定:", "[OK] 全部对上" if ok else "[!!] 有出入，逐项复查")
sys.exit(0 if ok else 1)
