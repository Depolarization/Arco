import sqlite3
import sys

path = sys.argv[1]
con = sqlite3.connect(path)
cur = con.cursor()
rows = cur.execute(
    "select id,state,last_enqueue_time,schedule_requested_at,"
    "next_schedule_time_override,next_schedule_time_override_generation,"
    "generation,period_count from WorkSpec").fetchall()
for r in rows:
    print("before:", r)

cur.execute("update WorkSpec set next_schedule_time_override=0, "
            "next_schedule_time_override_generation="
            "next_schedule_time_override_generation+1")
con.commit()

for r in cur.execute(
        "select next_schedule_time_override,"
        "next_schedule_time_override_generation from WorkSpec").fetchall():
    print("after:", r)
con.close()
