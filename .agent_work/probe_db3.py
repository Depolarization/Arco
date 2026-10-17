import sqlite3, os

p = os.path.join(os.environ['APPDATA'], 'Arco', 'arco.db')
con = sqlite3.connect('file:///' + p.replace('\\', '/') + '?mode=ro', uri=True)
c = con.cursor()


def q(sql, label):
    print('---', label)
    try:
        rows = c.execute(sql).fetchall()
        for r in rows:
            print('  ', r)
    except Exception as e:
        print('   ERR', e)


q("select count(*), avg(length(rawKv)), max(length(rawKv)), sum(length(rawKv)) from matches where gameUid='261958214'", "own rows: count/avgRaw/maxRaw/sumRaw")
q("select count(*), avg(length(rawKv)) from matches", "all rows avg rawKv")
q("select count(*) from matches where cloudSynced=0", "unsynced rows (pending upload)")
q("select gameUid, count(*) from matches where cloudSynced=0 group by gameUid", "unsynced per uid")
q("select count(*), sum(pgsize) from dbstat where name='matches'", "matches page bytes")
con.close()
