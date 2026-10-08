import glob, xml.etree.ElementTree as ET
files = glob.glob('app/build/test-results/testDebugUnitTest/*.xml')
T = F = E = 0
for fp in files:
    r = ET.parse(fp).getroot()
    T += int(r.get('tests', 0)); F += int(r.get('failures', 0)); E += int(r.get('errors', 0))
print('files=%d TESTS=%d FAIL=%d ERR=%d' % (len(files), T, F, E))
