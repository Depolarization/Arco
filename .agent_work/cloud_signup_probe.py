import json, os, urllib.request, urllib.error

salt = os.environ['ARCO_CLOUD_SALT']
gid = '261958214'
import hmac, hashlib, base64
digest = hmac.new(salt.encode('utf-8'), gid.encode('utf-8'), hashlib.sha256).digest()
pw = base64.b32encode(digest).decode().rstrip('=')[:32]
body = json.dumps({"username": "u" + gid, "password": pw}).encode()
for path in ("/auth/v1/signup",):
    req = urllib.request.Request(
        "https://mw-mb1-d0g66zqrs01c46114.api.tcloudbasegateway.com" + path,
        data=body, headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=20) as r:
            print(path, "HTTP", r.status, r.read().decode()[:500])
    except urllib.error.HTTPError as e:
        print(path, "HTTP", e.code, e.read().decode()[:500])
