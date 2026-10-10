#!/system/bin/sh
D=/data/local/tmp/sj
cd $D
echo "=== content:// uris with perm/security/auto/start ==="
grep -a -o 'content://[a-zA-Z0-9_/.]*' classes.dex classes2.dex | sort -u | grep -i 'perm\|security\|auto\|start'
echo "=== settings keys with auto/start ==="
grep -a -o '[a-zA-Z0-9_]*auto_start[a-zA-Z0-9_]*' classes.dex classes2.dex | sort -u
echo "=== grep arco in settings xml ==="
grep -n 'gimw' /data/system/users/0/settings_global.xml /data/system/users/0/settings_secure.xml /data/system/users/0/settings_system.xml
echo "=== grep autostart-ish keys in settings ==="
grep -n -i 'autostart\|auto_start' /data/system/users/0/settings_global.xml /data/system/users/0/settings_secure.xml /data/system/users/0/settings_system.xml
