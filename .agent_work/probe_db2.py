import sqlite3, os

base = os.path.join(os.environ['APPDATA'], 'Arco')
p = os.path.join(base, 'arco.db')
con = sqlite3.connect('file:///' + p.replace('\\', '/') + '?mode=ro', uri=True)
c = con.cursor()


def q(sql, label):
    print('---', label)
    try:
        rows = c.execute(sql).fetchall()
        if not rows:
            print('   (empty)')
        for r in rows:
            print('  ', r)
    except Exception as e:
        print('   ERR', e)


q("pragma table_info(sync_state)", "sync_state schema")
q("select * from sync_state", "sync_state rows")
q("pragma table_info(play_probe)", "play_probe schema")
q("select * from play_probe", "play_probe rows")
q("pragma table_info(sync_log)", "sync_log schema")
con.close()
