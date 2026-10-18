import json, os, urllib.request, urllib.parse, urllib.error
from collections import Counter

BASE = "https://auvlvmmvelfdovwbhlvv.supabase.co/rest/v1"
KEY = os.environ['ARCO_SUPABASE_SERVICE_KEY']
H = {"apikey": KEY, "Authorization": "Bearer " + KEY}


def q(path, params):
    url = BASE + path + "?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers=H)
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        return {"__err": e.code, "body": json.loads(e.read().decode()).get("message", "")[:200]}


print("-- column existence probes (arc_matches) --")
for c in ["result", "synced_at", "level_id", "raw_kv", "result_raw", "arco_added_at"]:
    print(c, "->", q("/arco_matches", {"select": c, "limit": 1}))

print("-- column existence probes (ladder_scores) --")
for c in ["visible", "updated_at", "score"]:
    print(c, "->", q("/arco_ladder_scores", {"select": c, "limit": 1}))

print("-- result_raw distribution --")
rows = q("/arco_matches", {"select": "result_raw", "limit": 20000})
if isinstance(rows, dict):
    print(rows)
else:
    c = Counter(str(r["result_raw"]) for r in rows)
    print("rows:", len(rows))
    for k, v in sorted(c.items(), key=lambda x: -x[1]):
        print("  result_raw", k, v)

print("-- play_at range / uid count --")
rows = q("/arco_matches", {"select": "play_at,game_uid,cloud_uid,arco_added_at", "limit": 20000})
if isinstance(rows, dict):
    print(rows)
else:
    print("rows:", len(rows))
    ps = [r["play_at"] for r in rows if r["play_at"] is not None]
    print("play_at min/max:", min(ps), max(ps))
    import datetime
    print("min", datetime.datetime.utcfromtimestamp(min(ps)), "max", datetime.datetime.utcfromtimestamp(max(ps)))
    uids = Counter(r["game_uid"] for r in rows)
    print("distinct game_uid:", len(uids))
    for k, v in sorted(uids.items()):
        print("   ", k, v)

print("-- accounts --")
rows = q("/arco_accounts", {"select": "game_uid,cloud_uid,fetched_at", "limit": 200})
print(json.dumps(rows, ensure_ascii=False))
