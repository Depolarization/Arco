import sqlite3, os

os.chdir(os.path.join(os.path.dirname(__file__)))
c = sqlite3.connect('arco.db')
tables = [r[0] for r in c.execute("select name from sqlite_master where type='table'")]
print('tables:', tables)
print('matches before:', c.execute('select count(*) from matches').fetchone()[0])
print('cloudSynced=0:', c.execute('select count(*) from matches where cloudSynced=0').fetchone()[0])
# 模拟换机/数据灾难：清空战绩与关卡统计（保留登录态）
c.execute('DELETE FROM matches')
c.execute('DELETE FROM level_stats')
c.commit()
c.close()
c = sqlite3.connect('arco.db')
for _ in range(3):
    try:
        c.execute('PRAGMA wal_checkpoint(TRUNCATE)')
        break
    except sqlite3.OperationalError:
        pass
c.commit()
print('matches after:', c.execute('select count(*) from matches').fetchone()[0])
c.close()
