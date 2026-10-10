import sqlite3, sys

for p in ['.agent_work/parse.db', '.agent_work/cnk.db']:
    print('===', p)
    c = sqlite3.connect(p)
    tables = [r[0] for r in c.execute("select name from sqlite_master where type='table'")]
    print('tables:', tables)
    for t in tables:
        try:
            cols = [d[1] for d in c.execute(f"PRAGMA table_info({t})")]
            n = c.execute(f"select count(*) from {t}").fetchone()[0]
            print(f' {t} ({n} rows): {cols}')
            if n and n < 50:
                for row in c.execute(f"select * from {t} limit 20"):
                    print('   ', row)
        except Exception as e:
            print('  err', e)
