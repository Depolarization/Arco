import re
x = open('.agent_work/ui3.xml', encoding='utf-8').read()
for m in re.finditer(r'<node\b[^>]*>', x):
    node = m.group(0)
    tm = re.search(r'\btext="([^"]*)"', node)
    bm = re.search(r'\bbounds="([^"]+)"', node)
    if tm and bm and tm.group(1) in ('取消', '导入'):
        print(tm.group(1), bm.group(1))
