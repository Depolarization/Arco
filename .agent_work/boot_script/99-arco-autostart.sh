#!/system/bin/sh
# Arco M7: re-assert MIUI autostart grant (AppOps 10008 via MIUI permmgr provider)
# for com.gimw.arco after every boot. Idempotent, best effort, silent on failure.
# Requires root (Magisk service.d).

LOG=/data/adb/arco/grant.log
PKG=com.gimw.arco
DEX=/data/adb/arco/grant.zip

i=0
while [ "$(getprop sys.boot_completed)" != "1" ] && [ $i -lt 180 ]; do
    sleep 2
    i=$((i + 1))
done
sleep 30

echo "$(date) boot grant start" >> "$LOG"
app_process -Djava.class.path="$DEX" / g.GrantAutoStart "$PKG" 3 >> "$LOG" 2>&1
