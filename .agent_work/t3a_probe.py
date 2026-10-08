import sys, datetime
sys.path.insert(0, r".agent_work")
from pbmini import parse, decode_varints

ZONE = datetime.timezone(datetime.timedelta(hours=8))

def varint(fields, n):
    for f in fields:
        if f["num"] == n and f["wire"] == 0:
            return f["vint"]
    return None

def ld(fields, n):
    for f in fields:
        if f["num"] == n and f["wire"] == 2:
            return f["bytes"]
    return None

def s(fields, n):
    b = ld(fields, n)
    if b is None:
        return None
    try:
        return b.decode("utf-8")
    except Exception:
        return None

data = open(r".document/evidence/kv_capture/P1_game_records_menggong.bin", "rb").read()
top = parse(data)
print("top field numbers:", sorted({f["num"] for f in top}), "f2=", s(top, 2), "f3=", s(top, 3))
cont = ld(top, 4)
print("container present:", cont is not None, "len", len(cont) if cont else 0)
entries = [f for f in parse(cont) if f["num"] == 1 and f["wire"] == 2] if cont else []
print("entry count:", len(entries))

RMAP = {1: "WIN", 2: "LOSE", 3: "UNFINISHED", None: "FINISHED"}
KILL, DEATH, ASSIST = "击杀", "阵亡", "助攻"

def sem(kv, key):
    for k, v in kv:
        if k == key:
            try:
                return int(v.split("/")[0].strip())
            except Exception:
                pass
    return None

recs = []
for e in entries:
    sub = parse(e["bytes"])
    play_at = varint(sub, 1)
    rraw = varint(sub, 2)
    rraw = int(rraw) if rraw is not None else None
    kv = []
    for f3 in [x for x in sub if x["num"] == 3 and x["wire"] == 2]:
        inner = parse(f3["bytes"])
        kv.append((s(inner, 1), s(inner, 2)))
    recs.append(dict(playAt=play_at, resultRaw=rraw, result=RMAP.get(rraw), kv=kv,
                     K=sem(kv, KILL), D=sem(kv, DEATH), A=sem(kv, ASSIST)))

print("record[0]:", recs[0])
print("distinct kv keys:", sorted({k for r in recs for k, _ in r["kv"] if k}))
print("resultRaw dist:", sorted({r["resultRaw"] for r in recs}, key=lambda x: (x is None, x)))
print("rawKv f3 third slot sample:", [k for r in recs for k, v in r["kv"] if v == "3"][:3])

N = len(recs)
cnt = {k: 0 for k in ("WIN", "LOSE", "FINISHED", "UNFINISHED", "UNKNOWN")}
for r in recs:
    cnt[r["result"] if r["result"] else "UNKNOWN"] += 1
print("N=", N, "四态=", cnt)
print("win rate=", cnt["WIN"] / (cnt["WIN"] + cnt["LOSE"]))
print("net=", cnt["WIN"] - cnt["LOSE"])

withk = [r for r in recs if r["result"] in ("WIN", "LOSE")]
print("n(with record)=", len(withk))
print("kv present but not win/lose:", [r for r in recs if r["K"] is not None and r["result"] not in ("WIN", "LOSE")])
print("win/lose missing kv:", [r for r in withk if r["K"] is None or r["D"] is None or r["A"] is None])
SK = sum(r["K"] or 0 for r in withk)
SD = sum(r["D"] or 0 for r in withk)
SA = sum(r["A"] or 0 for r in withk)
print("sumKDA=", SK, SD, SA, "avg=", SK / len(withk), SD / len(withk), SA / len(withk))
print("KDA=", (SK + SA) / max(SD, 1))

asc = sorted(recs, key=lambda r: r["playAt"])
best_w = best_l = cur_w = cur_l = 0
for r in asc:
    if r["result"] == "WIN":
        cur_w += 1; cur_l = 0
    elif r["result"] == "LOSE":
        cur_l += 1; cur_w = 0
    else:
        cur_w = cur_l = 0
    best_w = max(best_w, cur_w); best_l = max(best_l, cur_l)
last = asc[-1]
cur = cur_w if last["result"] == "WIN" else (-cur_l if last["result"] == "LOSE" else None)
print("streak max win/lose=", best_w, best_l, "current=", cur, "last result=", last["result"])

mk = max((r["K"] for r in withk if r["K"] is not None), default=None)
print("max K=", mk)
cands = [(max((r["K"] or 0) + (r["A"] or 0), key=None) if False else ((r["K"] or 0) + (r["A"] or 0)) / max(r["D"] or 0, 1), i, r) for i, r in enumerate(asc) if r["result"] in ("WIN", "LOSE") and r["K"] is not None]
best = max(cands, key=lambda t: t[0])
print("best KDA match=", best[0], best[2])

days = sorted({datetime.datetime.fromtimestamp(r["playAt"], ZONE).date().isoformat() for r in recs})
print("active days=", len(days), days)
buckets = [0] * 24
week = [0] * 7
for r in recs:
    dt = datetime.datetime.fromtimestamp(r["playAt"], ZONE)
    buckets[dt.hour] += 1
    week[dt.weekday()] += 1
print("hour buckets=", ",".join(str(b) for b in buckets))
print("weekday Mon..Sun=", week)
print("span=", datetime.datetime.fromtimestamp(asc[0]["playAt"], ZONE), "~", datetime.datetime.fromtimestamp(asc[-1]["playAt"], ZONE))
gaps = [asc[i + 1]["playAt"] - asc[i]["playAt"] for i in range(len(asc) - 1)]
print("gaps min/max/count=", min(gaps), max(gaps), len(gaps))
for r in recs:
    if r["result"] in ("FINISHED", "UNFINISHED", "UNKNOWN") and (r["K"] is not None or r["D"] is not None or r["A"] is not None):
        print("ODD no-result-with-kv:", r)
