#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
把两份数据库报告渲染成一个自包含 HTML（内联 CSS、无外部依赖、可打印）。
输出：D:\\AndroidStudioProjects\\Arco\\ARCO-数据库报告-2026-10-12.html
"""
import os
import markdown

ROOT = r"D:\AndroidStudioProjects\Arco"
OUT = os.path.join(ROOT, "ARCO-数据库报告-2026-10-12.html")

SOURCES = [
    ("report-a", "报告 A · 两个数据库问题（含问题 2 优化评估）",
     "ARCO-数据库问题报告-2026-10-12.md"),
    ("report-b", "报告 B · 数据库长期运营评估",
     "ARCO-数据库长期运营评估-2026-10-12.md"),
]

CSS = """
:root{--ink:#1a2230;--muted:#5b6675;--line:#d9e0ea;--bg:#f6f8fb;--card:#ffffff;
--accent:#0b5fff;--ok:#0f7b3d;--warn:#9a6700;--bad:#b42318;--code:#f0f3f8;}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);
font:15px/1.75 -apple-system,"Segoe UI","Microsoft YaHei",Roboto,"Helvetica Neue",Arial,sans-serif;}
.topbar{position:sticky;top:0;z-index:9;background:var(--card);border-bottom:1px solid var(--line);
padding:10px 20px;display:flex;gap:14px;align-items:center;flex-wrap:wrap}
.topbar b{font-size:15px}
.topbar .meta{color:var(--muted);font-size:12.5px}
.topbar a{color:var(--accent);text-decoration:none;font-size:13px;padding:3px 10px;
border:1px solid var(--line);border-radius:999px}
.topbar a:hover{background:var(--code)}
.wrap{max-width:980px;margin:0 auto;padding:28px 20px 80px}
section{background:var(--card);border:1px solid var(--line);border-radius:12px;
padding:30px 38px;margin:26px 0;box-shadow:0 1px 3px rgba(16,24,40,.05)}
h1{font-size:23px;line-height:1.4;margin:0 0 6px}
h2{font-size:19px;margin:34px 0 10px;padding-bottom:6px;border-bottom:1px solid var(--line)}
h3{font-size:16px;margin:24px 0 8px}
h4{font-size:14.5px;margin:18px 0 6px;color:#33405a}
p{margin:9px 0}
table{border-collapse:collapse;width:100%;margin:12px 0;font-size:13.5px}
th,td{border:1px solid var(--line);padding:7px 10px;text-align:left;vertical-align:top}
th{background:var(--code);font-weight:600}
tr:nth-child(even) td{background:#fafcfe}
code{background:var(--code);border-radius:4px;padding:1px 5px;font-size:13px;
font-family:"Cascadia Code",Consolas,"JetBrains Mono",monospace}
pre{background:var(--code);border:1px solid var(--line);border-radius:8px;padding:14px 16px;
overflow:auto;font-size:12.5px;line-height:1.6}
pre code{background:none;padding:0}
blockquote{margin:12px 0;padding:8px 16px;border-left:3px solid var(--accent);
background:#f2f7ff;color:#223;border-radius:0 8px 8px 0}
hr{border:none;border-top:1px solid var(--line);margin:30px 0}
ul,ol{padding-left:26px}
li{margin:3px 0}
.footer{color:var(--muted);font-size:12.5px;text-align:center;margin-top:10px}
@media print{.topbar{display:none}section{box-shadow:none;border:none;padding:0;margin:0}
body{background:#fff}}
"""

md = markdown.Markdown(extensions=["tables", "fenced_code", "toc", "sane_lists"])

parts = []
for anchor, label, fname in SOURCES:
    path = os.path.join(ROOT, fname)
    text = open(path, encoding="utf-8").read()
    md.reset()
    body = md.convert(text)
    parts.append(
        f'<section id="{anchor}"><h1>{label}</h1>'
        f'<p class="footer" style="text-align:left">源文件：<code>{fname}</code></p>'
        f"{body}</section>"
    )

nav = " ".join(f'<a href="#{a}">{lbl}</a>' for a, lbl, _ in SOURCES)
html = f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Arco · 数据库报告（2026-10-12）</title>
<style>{CSS}</style>
</head>
<body>
<div class="topbar"><b>Arco · 数据库报告</b>
<span class="meta">2026-10-12 ｜ 问题 1 已修复上生产（migration 004）｜ 报告 A + 报告 B</span>
{nav}</div>
<div class="wrap">
{''.join(parts)}
<p class="footer">Arco 端外数据平台 · 云侧（Supabase / PG 17.11）· 本页由 build_report_html.py 从 Markdown 生成，可直接打印为 PDF</p>
</div>
</body>
</html>
"""

with open(OUT, "w", encoding="utf-8") as f:
    f.write(html)
print("written:", OUT, len(html), "bytes")
