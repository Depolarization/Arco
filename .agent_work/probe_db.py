import sqlite3, os, glob

base = os.path.join(os.environ['APPDATA'], 'Arco')
p = os.path.join(base, 'arco.db')
print('db:', p, 'exists:', os.path.exists(p))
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


q("select name from sqlite_master where type='table' order by name", "tables")
q("select gameUid, lastSuccessAt, lastCloudSyncAtMs from sync_state", "sync_state")
q("select gameUid, count(*), min(playAt), max(playAt) from matches group by gameUid", "matches per uid")
q("select gameUid, startedAt, ok, retcode, rowsFetched, rowsInserted from sync_log order by startedAt desc limit 10", "sync_log latest")
con.close()
