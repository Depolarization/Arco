import xml.etree.ElementTree as ET
r = ET.parse('.agent_work/ui_about.xml').getroot()
for n in r.iter('node'):
    t = n.get('text', '')
    if t and ('关于' in t or '版本' in t):
        print(repr(t), n.get('bounds'))
