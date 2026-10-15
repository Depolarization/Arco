# -*- coding: utf-8 -*-
"""Arco 使用统计看板（双击 .bat 即可看）。

设计要点
  · 只读 `arco_usage_report` RPC（聚合值：day/kind/version/platform/users/events，绝不含 uid_hash）。
  · 🔴 服务端密钥**只从环境变量** `ARCO_SUPABASE_SERVICE_KEY` 读取——与本工程 keystore 口令同一纪律：
    绝不写入本文件、绝不写入产出的 HTML、绝不入 git。
  · 产出：① 控制台表格 ② 同目录 `arco-stats-<日期>.html` 并自动用默认浏览器打开（HTML 里**不含密钥**）。

用法
  1) 一次性：setx ARCO_SUPABASE_SERVICE_KEY "<service_role key>"（设完重开终端）
  2) 双击桌面的 `Arco统计看板.bat`
"""
import json
import os
import sys
import urllib.error
import urllib.request
import webbrowser
from collections import defaultdict
from datetime import datetime

SUPABASE_URL = "https://auvlvmmvelfdovwbhlvv.supabase.co"
RPC_PATH = "/rest/v1/rpc/arco_usage_report"
KEY_ENV = "ARCO_SUPABASE_SERVICE_KEY"
DAYS = int(os.environ.get("ARCO_STATS_DAYS", "30"))


def fetch(days: int):
    key = os.environ.get(KEY_ENV, "").strip()
    if not key:
        print(f"[×] 缺少环境变量 {KEY_ENV}。\n"
              f"    一次性设置（cmd）：setx {KEY_ENV} \"<service_role key>\"\n"
              f"    设完请重开终端/双击本脚本。")
        return None
    body = json.dumps({"p_days": days}).encode("utf-8")
    req = urllib.request.Request(
        SUPABASE_URL + RPC_PATH, data=body, method="POST",
        headers={"Content-Type": "application/json", "apikey": key,
                 "Authorization": f"Bearer {key}", "Accept": "application/json"},
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return json.loads(r.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        print(f"[×] 查询失败 HTTP {e.code}: {e.read().decode('utf-8', 'replace')[:200]}")
    except Exception as e:  # noqa: BLE001
        print(f"[×] 查询失败：{type(e).__name__}: {e}")
    return None


def aggregate(rows):
    """→ (days, ok_by_day, fail_by_day, users_by_day, version_events)

    服务端 `arco_usage_report` 返回两路：
      scope='d'  按天、跨版本按 uid_hash 去重（DAU 口径 → 登录人数/每日序列）
      scope='v'  按版本/平台明细（→ 版本分布）
    旧版函数无 scope 列时按 'd' 处理（版本分布为空，可接受）。
    """
    ok_by_day, fail_by_day = defaultdict(int), defaultdict(int)
    users_by_day, version_events = defaultdict(int), defaultdict(int)
    for r in rows:
        d, kind, n = r["day"], r["kind"], int(r["events"])
        if r.get("scope") == "v":
            if kind == "auth_ok":
                version_events[(r.get("version") or "(未知)")] += n
            continue
        if kind == "auth_ok":
            ok_by_day[d] += n
            users_by_day[d] += int(r["users"])          # 服务端已跨版本去重（DAU 口径）
        else:
            fail_by_day[d] += n
    return sorted(set(list(ok_by_day) + list(fail_by_day))), ok_by_day, fail_by_day, users_by_day, version_events


def print_table(days, ok, fail, users):
    print(f"\n{'日期':<12}{'登录人数':>10}{'登录次数':>10}{'失败次数':>10}")
    print("-" * 44)
    for d in days:
        print(f"{d:<12}{users.get(d, 0):>10}{ok.get(d, 0):>10}{fail.get(d, 0):>10}")
    print("-" * 44)
    print(f"{'合计':<12}{sum(users.values()):>10}{sum(ok.values()):>10}{sum(fail.values()):>10}")


def render_html(days, ok, fail, users, version_events, out_path):
    def bars(series, color):
        # 🔴 series 是 [(day, value)] 元组列表：最大值必须取「值」那一列
        #    （写成 max(series) 会拿到元组本身 ⇒ v / tuple 报 TypeError）
        mx = max((v for _, v in series), default=0) or 1
        return "".join(
            f'<div class="bar" style="height:{max(2, int(v / mx * 100))}%;background:{color}" '
            f'title="{d}：{v}"></div>' for d, v in series
        )

    ok_series = [(d, ok.get(d, 0)) for d in days]
    fail_series = [(d, fail.get(d, 0)) for d in days]
    ver_total = sum(version_events.values()) or 1
    ver_rows = "".join(
        f'<tr><td>{v}</td><td>{n}</td><td>{n / ver_total * 100:.1f}%</td></tr>'
        for v, n in sorted(version_events.items(), key=lambda kv: -kv[1])
    )
    html = f"""<!DOCTYPE html><html lang="zh-CN"><head><meta charset="utf-8">
<title>Arco 使用统计</title><style>
:root{{color-scheme:dark}}
body{{background:#121216;color:#e8e8ee;font:14px/1.6 "Microsoft YaHei",system-ui;margin:0;padding:24px}}
h1{{font-size:20px;margin:0 0 4px}} .sub{{color:#9a9aa8;font-size:12px;margin-bottom:20px}}
.cards{{display:flex;gap:12px;flex-wrap:wrap;margin-bottom:20px}}
.card{{background:#1c1c22;border:1px solid #2c2c34;border-radius:10px;padding:14px 18px;min-width:120px}}
.card .k{{color:#9a9aa8;font-size:12px}} .card .v{{font-size:26px;font-weight:600}}
.chart{{background:#1c1c22;border:1px solid #2c2c34;border-radius:10px;padding:16px;margin-bottom:16px}}
.chart h2{{font-size:14px;margin:0 0 12px;color:#c9c9d6;font-weight:500}}
.plot{{display:flex;align-items:flex-end;gap:3px;height:120px}}
.bar{{flex:1;min-width:4px;border-radius:3px 3px 0 0}}
table{{border-collapse:collapse;width:100%}} th,td{{text-align:left;padding:6px 10px;border-bottom:1px solid #2c2c34}}
th{{color:#9a9aa8;font-weight:500}} .note{{color:#8a8a98;font-size:12px;margin-top:16px}}
</style></head><body>
<h1>Arco 使用统计</h1>
<div class="sub">数据源：Supabase 聚合 RPC（无身份信息） · 生成于 {datetime.now():%Y-%m-%d %H:%M}</div>
<div class="cards">
  <div class="card"><div class="k">登录次数（{len(days)} 天）</div><div class="v">{sum(ok.values())}</div></div>
  <div class="card"><div class="k">验证失败次数</div><div class="v">{sum(fail.values())}</div></div>
  <div class="card"><div class="k">活跃日数</div><div class="v">{len([d for d in days if ok.get(d, 0) or fail.get(d, 0)])}</div></div>
  <div class="card"><div class="k">单日峰值</div><div class="v">{max(list(ok.values()) + [0])}</div></div>
</div>
<div class="chart"><h2>每日登录次数（绿）与验证失败（红）</h2>
  <div class="plot">{bars(ok_series, '#4ade80')}</div>
  <div class="plot" style="height:40px;margin-top:6px">{bars(fail_series, '#f87171')}</div>
  <div class="sub" style="margin:8px 0 0">{days[0] if days else '-'} → {days[-1] if days else '-'}</div>
</div>
<div class="chart"><h2>版本分布（按登录次数）</h2>
  <table><tr><th>版本</th><th>次数</th><th>占比</th></tr>{ver_rows or '<tr><td colspan="3">暂无数据</td></tr>'}</table>
</div>
<div class="note">说明：登录人数按 uid_hash 去重（跨版本同日可能重复计，属近似值）；未配置 ARCO_USAGE_SALT 时人数为 0，仅次数与版本可用。</div>
</body></html>"""
    with open(out_path, "w", encoding="utf-8") as f:
        f.write(html)


def main():
    rows = fetch(DAYS)
    if rows is None:
        return 1
    if not rows:
        print("[i] 该区间暂无统计（表为空或 ARCO_USAGE_SALT 尚未生效）。")
        return 0
    days, ok, fail, users, ver = aggregate(rows)
    print_table(days, ok, fail, users)
    print("\n版本分布：")
    for v, n in sorted(ver.items(), key=lambda kv: -kv[1]):
        print(f"  {v:<12}{n}")
    out = os.path.join(_output_dir(), f"arco-stats-{datetime.now():%Y%m%d}.html")
    try:
        render_html(days, ok, fail, users, ver, out)
        print(f"\n[√] 已生成 HTML：{out}")
        try:
            webbrowser.open("file:///" + out.replace("\\", "/"))
        except Exception:  # noqa: BLE001
            pass
    except Exception as e:  # noqa: BLE001
        # 🔴 控制台表格是主产出，HTML 渲染失败不得让它看起来「整个脚本挂了」
        print(f"\n[!] HTML 生成失败（控制台数据仍有效）：{type(e).__name__}: {e}")
    return 0


def _output_dir() -> str:
    """HTML 落在桌面（找不到就退回脚本目录）。"""
    desktop = os.path.join(os.path.expanduser("~"), "Desktop")
    return desktop if os.path.isdir(desktop) else os.path.dirname(os.path.abspath(__file__))


if __name__ == "__main__":
    sys.exit(main())
