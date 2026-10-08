import hmac, hashlib, base64, json, os, urllib.request, urllib.error, urllib.parse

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

uid = '2108002008697171969'
def q(table, query='', headers=None):
    u = host + "/v1/rdb/rest/" + table + ("?" + query if query else "")
    h = {"Authorization": "Bearer " + token, "Accept": "application/json"}
    if headers: h.update(headers)
    rq = urllib.request.Request(u, headers=h)
    try:
        with urllib.request.urlopen(rq, timeout=30) as r:
            return r.status, r.read().decode(), dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:200], dict(e.headers)

# counts via exact count header
for t, qry in [
    ("arco_matches", "cloud_uid=eq.%s" % uid),
    ("arco_level_stats", "cloud_uid=eq.%s" % uid),
    ("arco_accounts", "cloud_uid=eq.%s" % uid),
    ("arco_seasons", ""),
]:
    st, body, hdr = q(t, qry, {"Prefer": "count=exact", "Range": "0-0"})
    print(t, "HTTP", st, "Content-Range:", hdr.get("Content-Range"), "body:", body[:120])

# sample one match for shape verification
st, body, _ = q("arco_matches", "cloud_uid=eq.%s&order=play_at.asc&limit=1" % uid)
print("sample match:", body[:400])
# check no credentials columns
st, body, _ = q("arco_seasons", "select=season_key,name,ann_id&limit=5")
print("seasons:", body[:300])
