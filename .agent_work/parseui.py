import re
x = open('.agent_work/ui.xml', encoding='utf-8').read()
for m in re.finditer(r'<node[^>]*text="([^"]*)"[^>]*bounds="([^"]+)"', x):
    t = m.group(1)
    if t and ('导出' in t or '导入' in t or '备份' in t or '赛季' in t):
        print(t, m.group(2))
