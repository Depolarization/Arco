import hmac, hashlib, base64, json, os, urllib.request, urllib.error

salt = os.environ['ARCO_CLOUD_SALT']
gid = '261958214'
# 与 App 端 CloudCredentials.cloudPassword 完全一致：
# HmacSHA256(key=salt, msg=gameUid) -> RFC4648 Base32 无 padding 大写 -> take(32)
digest = hmac.new(salt.encode('utf-8'), gid.encode('utf-8'), hashlib.sha256).digest()
pw = "Aa1" + base64.b32encode(digest).decode().rstrip('=')[:29]
body = json.dumps({"username": "u" + gid, "password": pw}).encode()
req = urllib.request.Request(
    "https://mw-mb1-d0g66zqrs01c46114.api.tcloudbasegateway.com/auth/v1/signin",
    data=body, headers={"Content-Type": "application/json"}, method="POST")
try:
    with urllib.request.urlopen(req, timeout=20) as r:
        data = json.loads(r.read().decode())
        print("HTTP", r.status)
        def shape(o, p=""):
            if isinstance(o, dict):
                for k, v in o.items():
                    shape(v, p + "." + k)
            else:
                sv = str(o)
                if len(sv) > 12:
                    sv = sv[:4] + "...(" + str(len(sv)) + ")"
                print(p, "=", sv)
        shape(data)
except urllib.error.HTTPError as e:
    print("HTTP", e.code, e.read().decode()[:400])
