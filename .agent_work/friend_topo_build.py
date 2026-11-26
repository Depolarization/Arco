# -*- coding: utf-8 -*-
"""
好友关系拓扑图生成器 v2（信息密度增强版）

依据：docs/ARCO-好友关系拓扑-可行性报告-2026-10-26.md §4.5 定稿口径
     + 2026-11-03《拓扑图信息密度优化调研》获批的 P0/P1 方案。

视觉编码（v2）：
  · 节点颜色 = Louvain 社区（车队显形）；上报者 = 头像 + 加粗描边（身份不丢）
  · 节点大小 = **总度数**（邻居数）—— v1 按出度编码导致 92% 节点全一样大，已废弃
  · 边 = 「A 上报 B 为好友」，去重无向；**互报边（互为好友）加粗提亮**
  · 标签 = 仅显示昵称（无昵称绝不显示占位 UID）
  · 免责声明烙进图片

用法：SRK=<service_role key> python build_topo.py
输出：topo.html + topo.png（同目录）

v2.1（2026-11-16）：UID 归一化修复 —— cloud_uid(u前缀)/friend_uid(裸数字) 统一到裸
gameUid 空间再建图；自报行不计边。修复前 17 个玩家裂成双节点、互报对恒 0（伪像）。
"""
import json
import math
import os
import sqlite3
import subprocess
import urllib.request
from datetime import date
from pathlib import Path

import networkx as nx
import numpy as np

BASE = "https://auvlvmmvelfdovwbhlvv.supabase.co/rest/v1/"
DB = Path(r"C:\Users\oscur\AppData\Roaming\Arco\arco.db")
PHONE_DB = Path(r"D:\Agent\tmp\topo\m_arco.db")
OUT = Path(r"D:\Agent\tmp\topo")
CHROME = r"C:\Program Files\Google\Chrome\Application\chrome.exe"

W, H = 2400, 1850  # 11-16 密度调优：2100×1600 下中心上报者重叠严重（用户目视反馈），扩画布
PAD = 70
SEED = 42

# 社区调色板：避开绿色（#7ee787 留给上报者身份），深色背景上区分度高
PALETTE = ["#79c0ff", "#ffa657", "#d2a8ff", "#f2cc60", "#ff7b72", "#a5d6ff", "#e2a8b8", "#b8e2c9"]


def fetch(path):
    """Supabase REST 分页拉全量。11-03 时 716 行低于单页上限无需分页；
    复跑（11-16）实测已达服务端单页 1000 行上限，不加分页会静默截断。"""
    key = os.environ["SRK"]
    out, page, step = [], 0, 1000
    while True:
        req = urllib.request.Request(
            f"{BASE}{path}&limit={step}&offset={page * step}",
            headers={"apikey": key, "Authorization": "Bearer " + key},
        )
        with urllib.request.urlopen(req, timeout=60) as r:
            batch = json.load(r)
        out.extend(batch)
        if len(batch) < step:
            break
        page += 1
    return out


def profiles_all():
    """合并桌面 + 手机两库的 profiles（手机覆盖更全）：gameUid → (nickname, thumbKey)。"""
    out = {}
    for db in (DB, PHONE_DB):
        if not db.exists():
            continue
        c = sqlite3.connect(str(db))
        try:
            for uid, nick, thumb in c.execute(
                "select gameUid, nickname, avatarThumbKey from profiles"
            ):
                out[str(uid)] = ((nick or "").strip(), thumb)
        finally:
            c.close()
    return out


def label_for(uid, prof):
    """有昵称返回昵称；无昵称返回 None —— 🔴 绝不显示 u1234 之类的占位 UID。"""
    bare = uid[1:] if uid.startswith("u") else uid
    nick = prof.get(bare, ("",))[0]
    return nick if nick else None


def avatar_map():
    """OkHttp 缓存目录 → {thumbKey: 图片文件路径}（.0=头 .1=体，URL 首行反查 thumbKey）。"""
    d = Path(r"C:\Users\oscur\AppData\Roaming\Arco\avatar_http_cache")
    m = {}
    if not d.exists():
        return m
    prefix = "https://cngf01-picture-download.yuanshen.com/"
    for f in sorted(d.glob("*.0")):
        try:
            head = f.read_bytes()[:300].decode("utf-8", "replace")
        except OSError:
            continue
        line = head.split("\n", 1)[0].strip()
        if line.startswith(prefix):
            key = line[len(prefix):]
            body = f.with_suffix(".1")
            if body.exists() and body.stat().st_size > 1000:
                m[key] = body
    return m


def load_avatar_b64(thumb, amap):
    """thumbKey → base64 data URI。缓存 miss 时走公开 CDN 兜底；仍失败返回 None。"""
    if not thumb:
        return None
    src = amap.get(thumb)
    data = None
    if src:
        data = src.read_bytes()
    else:
        url = "https://cngf01-picture-download.yuanshen.com/" + thumb
        for _ in range(2):  # CDN 偶发超时（11-16 实测单轮 4/23 失败），重试一次
            try:
                req = urllib.request.Request(url, headers={"User-Agent": "okhttp/4.12.0"})
                with urllib.request.urlopen(req, timeout=20) as r:
                    data = r.read()
                break
            except OSError:
                data = None
    if not data or len(data) < 1000:
        return None
    if data.startswith(b"\x89PNG"):
        mime = "image/png"
    elif data.startswith(b"\xff\xd8"):
        mime = "image/jpeg"
    else:
        return None
    import base64
    return f"data:{mime};base64," + base64.b64encode(data).decode()


def norm_uid(uid):
    """cloud_uid 恒带 u 前缀、friend_uid 恒为裸数字（11-16 审计 1165/1165 vs 0/1165）。
    建图前必须统一到裸 gameUid 空间，否则同一玩家裂成 uX/X 两个节点（实测 17 个裂像），
    且互报对恒为 0 —— (uA,B) 的反向 (B,uA) 归一化前永不相等，§4.3 的"互报=0"即此伪像。"""
    return uid[1:] if uid.startswith("u") else uid


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    rows = fetch("arco_friend_level_reports?select=cloud_uid,friend_uid")
    prof = profiles_all()
    amap = avatar_map()

    # ── 图与统计量 ─────────────────────────────────────────
    directed = {(norm_uid(r["cloud_uid"]), norm_uid(r["friend_uid"])) for r in rows}
    directed = {(a, b) for a, b in directed if a != b}  # 自报不计边（当前数据 0 条，防御性保留）
    reporters = {norm_uid(r["cloud_uid"]) for r in rows}
    mutual = {frozenset(e) for e in directed if (e[1], e[0]) in directed}

    g = nx.Graph()
    g.add_edges_from(sorted(directed))  # 排序固定节点插入顺序：set 迭代受哈希随机化影响，
    # 不排序则 Louvain 每轮遍历顺序漂移，seed=42 也锁不住社区分组（11-16 实测两轮两种分法）

    comms = sorted(nx.community.louvain_communities(g, seed=SEED), key=len, reverse=True)
    comm_of = {n: i for i, c in enumerate(comms) for n in c}
    modularity = nx.community.modularity(g, comms)
    deg = dict(g.degree())
    max_deg = max(deg.values())
    avg_deg = 2 * g.number_of_edges() / g.number_of_nodes()

    print(f"节点 {g.number_of_nodes()} / 边 {g.number_of_edges()} / 互报对 {len(mutual)} / "
          f"社区 {len(comms)} / 模块度 {modularity:.3f} / 平均度 {avg_deg:.1f} / 最大度 {max_deg}")
    for i, c in enumerate(comms):
        reps_in = sum(1 for n in c if n in reporters)
        print(f"  社区{i}: {len(c)} 节点（含上报者 {reps_in}）")

    # ── 布局 ───────────────────────────────────────────────
    try:
        pos = nx.kamada_kawai_layout(g)
        print("布局: kamada_kawai")
    except Exception as e:
        print(f"kamada_kawai 失败({e})，回退 spring")
        pos = nx.spring_layout(g, seed=SEED, k=0.6, iterations=500)

    xs = sorted(p[0] for p in pos.values())
    ys = sorted(p[1] for p in pos.values())
    q = lambda arr, f: arr[min(len(arr) - 1, max(0, int(len(arr) * f)))]
    x0, x1 = q(xs, 0.02), q(xs, 0.98)
    y0, y1 = q(ys, 0.02), q(ys, 0.98)
    if x1 <= x0: x0, x1 = min(xs), max(xs)
    if y1 <= y0: y0, y1 = min(ys), max(ys)
    s = min((W - 2 * PAD) / (x1 - x0 or 1), (H - 2 * PAD) / (y1 - y0 or 1))
    px = {n: (PAD + (x - x0) * s + (W - 2 * PAD - (x1 - x0) * s) / 2,
              PAD + (y - y0) * s + (H - 2 * PAD - (y1 - y0) * s) / 2) for n, (x, y) in pos.items()}

    # ── 半径：总度数 → 4.5~21.5px（11-16 由 5~27 压缩：扩距后大节点仍互相叠）──
    def radius(n):
        return 4.5 + 17 * (deg[n] / max_deg) ** 0.6

    # ── 密度调优：半径感知 declump（像素空间局部松弛，布局仍是 kamada，坑 4 结论不变）──
    # 23 个上报者互报 + 共享叶子，kamada 把它们全收在质心附近；迭代推开过近节点对。
    names = list(px)
    P = np.array([px[n] for n in names])
    R = np.array([radius(n) for n in names])
    GAP = 7.0
    used = 0
    for used in range(1, 301):
        diff = P[:, None, :] - P[None, :, :]
        dist = np.sqrt((diff ** 2).sum(-1))
        np.fill_diagonal(dist, np.inf)
        need = np.where(R[:, None] + R[None, :] + GAP - dist > 0,
                        R[:, None] + R[None, :] + GAP - dist, 0.0)
        if not need.any():
            used -= 1
            break
        unit = diff / np.maximum(dist, 1e-9)[..., None]  # 指向"逃离"方向
        disp = (need[..., None] * unit).sum(1) * 0.5
        P += np.clip(disp, -10, 10)
        P[:, 0] = np.clip(P[:, 0], PAD + R + 2, W - PAD - R - 2)
        P[:, 1] = np.clip(P[:, 1], PAD + R + 2, H - PAD - R - 2)
    px = {n: (P[i, 0], P[i, 1]) for i, n in enumerate(names)}
    print(f"declump: {used} 轮收敛（间距 = 半径和 + {GAP:.0f}px）")

    # ── 边：互报（双向确认）粗亮，单报细淡（11-16 降透明度：1075 条边中心叠成实墙）──
    edge_svg = []
    for a, b in g.edges():
        (ax, ay), (bx, by) = px[a], px[b]
        if frozenset((a, b)) in mutual:
            op, w = 0.38, 2.2
        else:
            op, w = 0.075, 0.8
        edge_svg.append(
            f'<line x1="{ax:.1f}" y1="{ay:.1f}" x2="{bx:.1f}" y2="{by:.1f}" '
            f'stroke="#7aa2f7" stroke-opacity="{op}" stroke-width="{w}"/>'
        )

    # ── 节点：社区色填充；上报者 = 头像（圆形剪裁）+ 加粗描边 ──
    node_svg = []
    for n, (x, y) in px.items():
        r = radius(n)
        is_rep = n in reporters
        bare = n[1:] if n.startswith("u") else n
        color = PALETTE[comm_of[n] % len(PALETTE)]
        if is_rep:
            b64 = load_avatar_b64(prof.get(bare, ("", None))[1], amap)
            if b64:
                node_svg.append(f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="{color}"/>')
                node_svg.append(
                    f'<image href="{b64}" x="{x - r + 1.4:.1f}" y="{y - r + 1.4:.1f}" '
                    f'width="{2 * r - 2.8:.1f}" height="{2 * r - 2.8:.1f}" '
                    f'clip-path="url(#cc)" preserveAspectRatio="xMidYMid slice"/>'
                )
                node_svg.append(
                    f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="none" '
                    f'stroke="{color}" stroke-width="2.6"/>'
                )
            else:
                node_svg.append(
                    f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="{color}" '
                    f'fill-opacity="0.9" stroke="#7ee787" stroke-width="2.6"/>'
                )
        else:
            node_svg.append(
                f'<circle cx="{x:.1f}" cy="{y:.1f}" r="{r:.1f}" fill="{color}" '
                f'fill-opacity="0.85" stroke="#0d1117" stroke-width="0.8"/>'
            )

    # ── 标签：上报者全标 + 总度数 top10 的未上报节点（仅限有昵称者）──
    top_others = sorted((n for n in px if n not in reporters), key=lambda n: deg[n], reverse=True)[:10]

    def est_w(txt, size):
        return sum(size if ord(c) > 127 else size * 0.56 for c in txt)

    label_svg = []
    placed = []
    for n in sorted((k for k in px if k in reporters or k in top_others), key=lambda k: px[k][1]):
        txt = label_for(n, prof)
        if not txt:
            continue
        x, y = px[n]
        is_rep = n in reporters
        r = radius(n)
        size = 13 if is_rep else 11
        w = est_w(txt, size)
        ly = y + r + size + 3
        for (qx, qy, qw, qh) in placed:
            if abs(x - qx) < (w + qw) / 2 and abs(ly - qy) < (size + qh) / 2 + 1:
                ly = qy + qh + 3
        placed.append((x, ly, w, size))
        label_svg.append(
            f'<text x="{x:.1f}" y="{ly:.1f}" text-anchor="middle" '
            f'font-size="{size}" font-weight="{"700" if is_rep else "500"}" '
            f'fill="{"#e6edf3" if is_rep else "#a9b4c2"}" '
            f'stroke="#0d1117" stroke-width="3.5" paint-order="stroke" '
            f'stroke-linejoin="round">{txt}</text>'
        )

    # ── 图例（社区色样）──
    legend_rows = []
    for i, c in enumerate(comms[:len(PALETTE)]):
        color = PALETTE[i % len(PALETTE)]
        reps_in = sum(1 for n in c if n in reporters)
        tag = f" · 含 {reps_in} 位上报者" if reps_in else ""
        legend_rows.append(
            f'<div class="row"><span class="dot" style="background:{color}"></span>'
            f'社区 {i + 1}（{len(c)} 人{tag}）</div>'
        )
    legend_rows.append('<div class="row" style="margin-top:6px">'
                       '<span class="dot" style="background:transparent;border:2px solid #7ee787"></span>'
                       f'头像 + 描边 = 已上报（{len(reporters)} 位 · 数据来源方）</div>')
    legend_rows.append('<div class="row" style="color:#8b949e">节点越大 = 连接越多（被提及 + 自己上报）</div>')

    today = date.today().isoformat()
    html = f"""<!DOCTYPE html>
<html><head><meta charset="utf-8"><style>
  html,body{{margin:0;padding:0;background:#0d1117;}}
  #wrap{{width:{W}px;height:{H}px;position:relative;overflow:hidden;
         font-family:"Microsoft YaHei","PingFang SC",system-ui,sans-serif;}}
  svg{{position:absolute;inset:0;}}
  #title{{position:absolute;left:56px;top:40px;color:#e6edf3;font-size:32px;font-weight:700;letter-spacing:.5px;}}
  #sub{{position:absolute;left:58px;top:88px;color:#8b949e;font-size:14px;}}
  #legend{{position:absolute;right:52px;top:40px;background:#161b22cc;border:1px solid #30363d;
           border-radius:12px;padding:14px 20px;color:#c9d1d9;font-size:13.5px;line-height:1.85;}}
  #legend .row{{display:flex;align-items:center;gap:9px;}}
  #disc{{position:absolute;left:58px;bottom:34px;color:#f0883e;font-size:14px;font-weight:600;}}
  #stat{{position:absolute;right:52px;bottom:34px;color:#8b949e;font-size:13px;}}
  .dot{{width:13px;height:13px;border-radius:50%;display:inline-block;}}
</style></head><body><div id="wrap">
<svg width="{W}" height="{H}" viewBox="0 0 {W} {H}">
  <defs>
    <radialGradient id="bg" cx="50%" cy="45%" r="75%">
      <stop offset="0%" stop-color="#141b26"/><stop offset="100%" stop-color="#0d1117"/>
    </radialGradient>
    <clipPath id="cc" clipPathUnits="objectBoundingBox"><circle cx="0.5" cy="0.5" r="0.49"/></clipPath>
  </defs>
  <rect width="{W}" height="{H}" fill="url(#bg)"/>
  {''.join(edge_svg)}
  {''.join(node_svg)}
  {''.join(label_svg)}
</svg>
<div id="title">好友关系拓扑</div>
<div id="sub">节点 = 玩家 · 边 = 「A 上报 B 为该关卡好友」· 无向去重 · 粗亮边 = 互为好友（双向确认）</div>
<div id="legend">{''.join(legend_rows)}</div>
<div id="disc">⚠ 基于部分用户上报的估计，非权威快照 · {today}</div>
<div id="stat">{g.number_of_nodes()} 节点 · {g.number_of_edges()} 边 · 互报 {len(mutual)} 对 · 社区 {len(comms)}（Q={modularity:.2f}）</div>
</div></body></html>"""

    html_path = OUT / "topo.html"
    html_path.write_text(html, encoding="utf-8")
    print(f"HTML: {html_path}")

    png = OUT / "topo.png"
    subprocess.run([
        CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars",
        "--force-device-scale-factor=2",
        f"--window-size={W},{H}",
        f"--screenshot={png}",
        html_path.as_uri(),
    ], check=True, capture_output=True)
    print(f"PNG: {png} ({png.stat().st_size / 1024:.0f} KB)")


if __name__ == "__main__":
    main()
