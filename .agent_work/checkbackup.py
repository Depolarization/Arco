import json
p = '.agent_work/arco-backup.json'
d = json.load(open(p, encoding='utf-8'))
print('top keys:', list(d.keys()))
print('format/schema:', d.get('format'), d.get('schemaVersion'), 'gameUid:', d.get('gameUid'))
print('matches=%d levelStats=%d seasons=%d profiles=%d' % (
    len(d['matches']), len(d['levelStats']), len(d['seasons']), len(d['profiles'])))
print('sample match keys:', sorted(d['matches'][0].keys()))
print('sample match:', {k: d['matches'][0][k] for k in ('gameUid','levelId','playAt','kill','death','result')})
# 凭据泄漏检查（递归键名）
bad = ('stoken','cookie_token','cookieToken','ltoken','authkey','auth_key','ugc_token','ugcToken','password','ticket')
found = []
def walk(o):
    if isinstance(o, dict):
        for k, v in o.items():
            lk = k.lower()
            if any(b in lk for b in bad): found.append(k)
            walk(v)
    elif isinstance(o, list):
        for v in o: walk(v)
walk(d)
print('credential-key leaks:', found)
print('season:', {k: d['seasons'][0][k] for k in ('seasonKey','name','versionLabel','annId','source')})
