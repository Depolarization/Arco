import json
import os
import sys
import urllib.error
import urllib.request

REF = "auvlvmmvelfdovwbhlvv"
TOKEN_FILE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "jwt_keys", "access_token.txt")
token = open(TOKEN_FILE, encoding="utf-8").read().strip()

sql = sys.stdin.read()
if not sql.strip():
    print("empty sql")
    sys.exit(2)

req = urllib.request.Request(
    f"https://api.supabase.com/v1/projects/{REF}/database/query",
    data=json.dumps({"query": sql}).encode("utf-8"),
    headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
    method="POST",
)
try:
    with urllib.request.urlopen(req, timeout=180) as r:
        print("HTTP", r.status)
        print(r.read().decode("utf-8", "replace"))
except urllib.error.HTTPError as e:
    print("HTTP", e.code)
    print(e.read().decode("utf-8", "replace"))
    sys.exit(1)
