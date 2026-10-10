import sqlite3
import sys

arco_path = sys.argv[1]
work_path = sys.argv[2]

con = sqlite3.connect(arco_path)
cur = con.cursor()
for r in cur.execute(
        "select gameUid,levelId,lastSuccessAt from sync_state").fetchall():
    print("sync_state before:", r)
cur.execute("update sync_state set lastSuccessAt=0")
con.commit()
for r in cur.execute(
        "select gameUid,levelId,lastSuccessAt from sync_state").fetchall():
    print("sync_state after:", r)
con.close()

con = sqlite3.connect(work_path)
cur = con.cursor()
cur.execute(
    "update WorkSpec set next_schedule_time_override=0, "
    "next_schedule_time_override_generation="
    "next_schedule_time_override_generation+1")
con.commit()
for r in cur.execute(
        "select next_schedule_time_override,"
        "next_schedule_time_override_generation from WorkSpec").fetchall():
    print("workdb after:", r)
con.close()
