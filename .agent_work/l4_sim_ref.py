import json, os, urllib.request, urllib.parse, urllib.error, datetime
from collections import Counter

BASE = "https://auvlvmmvelfdovwbhlvv.supabase.co/rest/v1"
KEY = os.environ['ARCO_SUPABASE_SERVICE_KEY']
H = {"apikey": KEY, "Authorization": "Bearer " + KEY}


def q(path, params):
    url = BASE + path + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers=H)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode())


rows = []
off = 0
while True:
    page = q("/arco_matches", {"select": "game_uid,cloud_uid,play_at,result_raw,arco_added_at",
                               "order": "play_at", "limit": 1000, "offset": off})
    rows.extend(page)
    if len(page) < 1000:
        break
    off += 1000
print("total arco_matches rows:", len(rows))
print("distinct result_raw:", Counter(str(r["result_raw"]) for r in rows))
uids = sorted(set(r["game_uid"] for r in rows))
print("distinct game_uid:", len(uids))

seasons = q("/arco_seasons", {"select": "season_key,play_start,play_end"})
seasons.sort(key=lambda s: (s["play_start"] is None, s["play_start"] or 0))
print("seasons order:", [(s["season_key"], s["play_start"], s["play_end"]) for s in seasons])

accounts = {a["game_uid"]: a for a in q("/arco_accounts", {"select": "game_uid,cloud_uid,fetched_at"})}

TIER_BASE = [0, 400, 800, 1300, 1800, 2400, 3000]
TIER_MAX_STAR = [3, 3, 4, 4, 5, 5, 999]


def locate(score):
    s = max(score, 0)
    tier = 0
    for i in range(len(TIER_BASE)):
        if TIER_BASE[i] <= s:
            tier = i
        else:
            break
    star = min((s - TIER_BASE[tier]) // 100, TIER_MAX_STAR[tier])
    return (tier, star)


INHERIT = {
    (0, 0): (0, 0), (0, 1): (0, 0), (0, 2): (0, 0), (0, 3): (0, 1),
    (1, 0): (0, 2), (1, 1): (0, 2), (1, 2): (0, 3), (1, 3): (0, 3),
    (2, 0): (1, 0), (2, 1): (1, 0), (2, 2): (1, 1), (2, 3): (1, 1), (2, 4): (1, 2),
    (3, 0): (1, 2), (3, 1): (1, 3), (3, 2): (1, 3), (3, 3): (2, 0), (3, 4): (2, 0),
    (4, 0): (2, 0), (4, 1): (2, 0), (4, 2): (2, 1), (4, 3): (2, 1), (4, 4): (2, 1), (4, 5): (2, 1),
    (5, 0): (2, 2), (5, 1): (2, 2), (5, 2): (2, 2), (5, 3): (2, 2), (5, 4): (2, 2), (5, 5): (2, 2),
    (6, 0): (2, 3), (6, 50): (2, 3), (6, 100): (2, 3),
}


def lower_bound(tier, star):
    return TIER_BASE[tier] + star * 100


def match_delta(result_raw, cur):
    if result_raw == 1:
        return 80
    if result_raw == 2:
        return 0 if cur < 800 else -20
    if result_raw == 3:
        return -80
    return 0


out = []
for uid in uids:
    ms = sorted([r for r in rows if r["game_uid"] == uid], key=lambda r: r["play_at"])
    prev_end = None
    for s in seasons:
        if prev_end is None:
            start = 1100
        else:
            t, st = locate(prev_end)
            nxt = (2, 3) if t == 6 else INHERIT[(t, st)]
            start = lower_bound(*nxt)
        score = start
        cnt = 0
        if s["play_start"] is not None and s["play_end"] is not None:
            for m in ms:
                if s["play_start"] <= m["play_at"] <= s["play_end"]:
                    score += match_delta(m["result_raw"], score)
                    cnt += 1
        maxadded = max((m["arco_added_at"] for m in ms), default=None)
        out.append({
            "game_uid": uid, "season_key": s["season_key"], "start": start,
            "delta": score - start, "end": score, "matches": cnt,
            "in_accounts": uid in accounts,
            "updated_at": datetime.datetime.utcfromtimestamp(
                (maxadded // 1000) if maxadded else (accounts[uid]["fetched_at"] // 1000)
            ).isoformat() + "Z" if (maxadded or uid in accounts) else "now()",
        })
        prev_end = score

out.sort(key=lambda r: (r["season_key"], -r["end"], r["game_uid"]))
print("\n=== expected ladder-init output (game_uid x season) ===")
print("%-12s %-16s %6s %6s %6s %5s %s" % ("game_uid", "season", "start", "delta", "end", "n", "updated_at"))
for r in out:
    print("%-12s %-16s %6d %6d %6d %5d %s" % (r["game_uid"], r["season_key"], r["start"], r["delta"], r["end"], r["matches"], r["updated_at"]))
print("\nrows to insert:", len(out))
print("uids in matches but NOT in accounts:", [u for u in uids if u not in accounts])
print("accounts with no matches:", [g for g in accounts if g not in uids])
