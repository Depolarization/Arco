import hmac, hashlib, base64, json, os, urllib.request, urllib.error

salt = os.environ['ARCO_CLOUD_SALT']
gid = '261958214'
digest = hmac.new(salt.encode(), gid.encode(), hashlib.sha256).digest()
pw = "Aa1" + base64.b32encode(digest).decode().rstrip('=')[:29]
base = "https://mw-mb1-d0g66zqrs01c46114.api.tcloudbasegateway.com"

def post(path, body, token=None):
    h = {"Content-Type": "application/json"}
    if token:
        h["Authorization"] = "Bearer " + token
    req = urllib.request.Request(base + path, data=json.dumps(body).encode(), headers=h, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()[:400]

st, data = post("/auth/v1/signin", {"username": "u" + gid, "password": pw})
token = json.loads(data)["access_token"]

cmd_path = "/v1/database/instances/(default)/databases/(default)/commands"
variants = [
    [{"sql": "SELECT 1 AS n"}],
    [{"ExecutePGSql": "SELECT 1 AS n"}],
    [{"executePGSql": {"Sql": "SELECT 1 AS n"}}],
    [{"pg": {"sql": "SELECT 1 AS n"}}],
    [{"query": "SELECT 1 AS n"}],
]
for v in variants:
    st, data = post(cmd_path, {"commands": v}, token)
    print(json.dumps(v), "->", st, data[:200].replace("\n", " "))
    print()
