#!/system/bin/sh
grep -n -B2 -A2 '10008' /data/system/appops.xml > /data/local/tmp/op10008.txt 2>&1
