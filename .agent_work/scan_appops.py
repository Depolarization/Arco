import re

xml = open('.agent_work/appops_live.xml', encoding='utf-8').read()

# split into packages
pkgs = re.findall(r'<pkg n="([^"]+)">(.*?)</pkg>', xml, re.S)
print('total pkgs:', len(pkgs))
for name, body in pkgs:
    # find uid blocks
    for um in re.finditer(r'<uid n="(\d+)"[^>]*>(.*?)</uid>', body, re.S):
        uid, ubody = um.group(1), um.group(2)
        if int(uid) < 10000:
            continue
        for om in re.finditer(r'<op n="10008"(?: m="(-?\d+)")?[^>]*(?:/>|>(.*?)</op>)', ubody, re.S):
            m = om.group(1)
            inner = om.group(2) or ''
            if m == '0':
                print(f'USER APP ALLOWED: {name} uid={uid} inner={inner.strip()!r}')
