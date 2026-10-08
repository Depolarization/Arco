import hmac, hashlib, base64, json, os, urllib.request

salt = os.environ['ARCO_CLOUD_SALT']
gid = '261958214'
digest = hmac.new(salt.encode(), gid.encode(), hashlib.sha256).digest()
pw = "Aa1" + base64.b32encode(digest).decode().rstrip('=')[:29]
host = "https://mw-mb1-d0g66zqrs01c46114.api.tcloudbasegateway.com"
req = urllib.request.Request(host + "/auth/v1/signin",
    data=json.dumps({"username": "u" + gid, "password": pw}).encode(),
    headers={"Content-Type": "application/json"}, method="POST")
with urllib.request.urlopen(req, timeout=20) as r:
    token = json.loads(r.read().decode())["access_token"]

def get(path_query):
    rq = urllib.request.Request(host + "/v1/rdb/rest/" + path_query,
        headers={"Authorization": "Bearer " + token, "Accept": "application/json"})
    with urllib.request.urlopen(rq, timeout=60) as r:
        return json.loads(r.read().decode())

m = get("arco_matches?select=play_at&order=play_at.asc")
playats = [x["play_at"] for x in m]
print("matches rows:", len(m), "unique play_at:", len(set(playats)))
print("asc ok:", playats == sorted(playats))
ls = get("arco_level_stats?select=captured_at")
acc = get("arco_accounts?select=game_uid")
seas = get("arco_seasons?select=season_key,ann_id")
print("level_stats:", len(ls), "accounts:", len(acc), acc, "seasons:", seas)
# win/loss tally cross-check
allm = get("arco_matches?select=result")
from collections import Counter
print(Counter(x["result"] for x in allm))
