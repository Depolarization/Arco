import hmac, hashlib, base64, json, os, urllib.request, urllib.error

salt = os.environ['ARCO_CLOUD_SALT']
gid = '261958214'
digest = hmac.new(salt.encode('utf-8'), gid.encode('utf-8'), hashlib.sha256).digest()
pw = "Aa1" + base64.b32encode(digest).decode().rstrip('=')[:29]
base = "https://mw-mb1-d0g66zqrs01c46114.api.tcloudbasegateway.com"

def post(path, body, token=None):
    h = {"Content-Type": "application/json"}
    if token:
        h["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base + path, data=json.dumps(body).encode(), headers=h, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, json.loads(r.read().decode())
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:500]

st, data = post("/auth/v1/signin", {"username": "u" + gid, "password": pw})
token = data["access_token"]
print("signin", st)

cmd_path = "/v1/database/instances/(default)/databases/(default)/commands"
for coll, key in (("arco_matches", "playAt"), ("arco_level_stats", None), ("arco_seasons", "seasonKey")):
    cmd = {"find": coll, "filter": {"gameUid": gid}, "limit": 200}
    st, data = post(cmd_path, {"commands": [cmd]}, token)
    print("==", coll, "HTTP", st)
    if st != 200:
        print(data)
        continue
    if isinstance(data, dict):
        def find_docs(o):
            if isinstance(o, list) and o and isinstance(o[0], dict) and ("_id" in o[0] or coll in str(o[0].get("name",""))):
                return o
            if isinstance(o, dict):
                for v in o.values():
                    r = find_docs(v)
                    if r is not None:
                        return r
            return None
        print(json.dumps(data)[:300])
