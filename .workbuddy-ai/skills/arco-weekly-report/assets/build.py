#!/usr/bin/env python
"""Arco 周报生成器：读 week.json → 写 report.html（版式已定稿，勿改）。"""
import base64, json, sys, datetime

COVER = "C:/Users/oscur/Downloads/3.0封面.jpg"
MEDAL = ["#D4A643", "#B9C0CC", "#C08457"]


def rows3(items, fmt):
    out = []
    for i, it in enumerate(items):
        out.append(
            f'<div class="row"><div class="rk" style="background:{MEDAL[i]}">{i+1}</div>'
            f'<div class="nm">{it["nick"]}</div><div class="vl">{fmt(it)}</div></div>'
        )
    return "".join(out)


def main(week_json, out_html):
    d = json.load(open(week_json, encoding="utf-8"))
    img = base64.b64encode(open(COVER, "rb").read()).decode()
    # 2026-10-25 用户裁决：顶部时间按北京时间（+08）显示，自然周窗口的起点才不会差一天
    CST = datetime.timezone(datetime.timedelta(hours=8))
    ws = datetime.datetime.fromtimestamp(d["week_start"], CST)
    en = datetime.datetime.fromtimestamp(d["now"], CST)
    rng = f'{ws.strftime("%Y.%m.%d")} - {en.strftime("%Y.%m.%d")} · {d["season_name"]} · {d["season_key"]}'

    kill = rows3(d["top_kill"], lambda it: f'K {it["k"]} / D{it["d"]} / A{it["a"]}')
    cnt = rows3(d["top_count"], lambda it: f'{it["n"]} 局')
    kd = rows3(d["top_kd"], lambda it: f'{it["kd"]:.2f}')
    lad = "".join(
        f'<div class="row"><div class="rk" style="background:{MEDAL[i]}">{i+1}</div>'
        f'<div class="nm">{it["nick"]}</div>'
        f'<div class="vl">{it["tier"]} {it["star"]} 星<span class="sub"> · {it["score"]}</span></div></div>'
        for i, it in enumerate(d["ladder"])
    )

    html = f'''<!doctype html><html><head><meta charset="utf-8"><style>
*{{margin:0;padding:0;box-sizing:border-box}}
body{{width:1080px;font-family:"Microsoft YaHei","PingFang SC",sans-serif;background:#FEF7FF;color:#1D1B20}}
.hero{{position:relative;height:470px;overflow:hidden;border-radius:0 0 44px 44px}}
.hero img{{width:100%;height:100%;object-fit:cover;object-position:50% 34%;filter:saturate(1.05)}}
.hero .shade{{position:absolute;inset:0;background:linear-gradient(180deg,rgba(33,0,93,.02) 0%,rgba(103,80,164,.52) 58%,#FEF7FF 100%)}}
.hero .ttl{{position:absolute;left:56px;bottom:56px;color:#fff}}
.hero .ttl h1{{font-size:66px;letter-spacing:3px;text-shadow:0 3px 16px rgba(0,0,0,.6)}}
.hero .ttl p{{font-size:25px;font-weight:500;opacity:1;margin-top:12px;letter-spacing:1px;
  color:#fff;text-shadow:0 2px 10px rgba(0,0,0,.85),0 0 3px rgba(0,0,0,.9)}}
.wrap{{padding:36px 52px 40px}}
.kpis{{display:flex;gap:22px;margin-bottom:32px}}
.kpi{{flex:1;background:#fff;border:2px solid #EADDFF;border-radius:28px;padding:26px 28px}}
.kpi .n{{font-size:52px;font-weight:800;color:#6750A4;line-height:1}}
.kpi .l{{font-size:23px;color:#49454F;margin-top:8px}}
.card{{background:#fff;border-radius:28px;padding:26px 34px 20px;margin-bottom:26px;
  box-shadow:0 3px 16px rgba(103,80,164,.08)}}
.card h2{{font-size:31px;color:#21005D;margin-bottom:14px;display:flex;align-items:center;gap:12px}}
.card h2::before{{content:"";width:9px;height:31px;background:#6750A4;border-radius:5px}}
.row{{display:flex;align-items:center;gap:20px;padding:14px 0;border-bottom:2px dashed #F0E9FB}}
.row:last-child{{border-bottom:none}}
.rk{{width:52px;height:52px;border-radius:16px;color:#fff;font-size:27px;font-weight:800;
  display:flex;align-items:center;justify-content:center;flex:none}}
.nm{{flex:1;font-size:28px;font-weight:600;color:#1D1B20}}
.vl{{font-size:28px;font-weight:700;color:#6750A4;text-align:right}}
.sub{{font-size:22px;color:#79747E;font-weight:400}}
</style></head><body>
<div class="hero"><img src="data:image/jpeg;base64,{img}"><div class="shade"></div>
  <div class="ttl"><h1>第 {d["week_index"]} 周战报</h1><p>{rng}</p></div></div>
<div class="wrap">
  <div class="kpis">
    <div class="kpi"><div class="n">{d["matches"]}</div><div class="l">本周对局总数</div></div>
    <div class="kpi"><div class="n">{d["top_count"][0]["n"]}</div><div class="l">最多对局数</div></div>
    <div class="kpi"><div class="n">{d["top_kd"][0]["kd"]:.2f}</div><div class="l">最高 KD</div></div>
  </div>
  <div class="card"><h2>单局击杀</h2>{kill}</div>
  <div class="card"><h2>对局数量</h2>{cnt}</div>
  <div class="card"><h2>KD</h2>{kd}</div>
  <div class="card"><h2>段位天梯</h2>{lad}</div>
</div></body></html>'''
    open(out_html, "w", encoding="utf-8").write(html)
    print("html:", out_html, len(html))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
