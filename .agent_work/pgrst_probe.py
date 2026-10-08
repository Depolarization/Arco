import hmac, hashlib, base64, json, os, urllib.request, urllib.error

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

# PostgREST 通道探测：访问一张不存在的表
for url in [
    host + "/v1/rdb/rest/arco_matches?select=*&limit=1",
]:
    req = urllib.request.Request(url, headers={"Authorization": "Bearer " + token})
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            print("HTTP", r.status, r.read().decode()[:300])
    except urllib.error.HTTPError as e:
        print("HTTP", e.code, e.read().decode()[:300])
