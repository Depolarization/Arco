#!/system/bin/sh
dumpsys jobscheduler > /data/local/tmp/jp.txt
grep -A22 'JOB #u0a193/1' /data/local/tmp/jp.txt
