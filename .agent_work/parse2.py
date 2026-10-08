import re
x = open('.agent_work/ui2.xml', encoding='utf-8').read()
for m in re.finditer(r'<node\b[^>]*>', x):
    node = m.group(0)
    tm = re.search(r'\btext="([^"]*)"', node)
    dm = re.search(r'\bcontent-desc="([^"]*)"', node)
    bm = re.search(r'\bbounds="([^"]+)"', node)
    t = (tm.group(1) if tm else '') or (dm.group(1) if dm else '')
    if t.strip() and bm:
        print(t[:30], bm.group(1))
