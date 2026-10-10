#!/system/bin/sh
chown -R 10242:10242 /data/data/com.gimw.arco
restorecon -R /data/data/com.gimw.arco
stat -c '%u:%g %n' /data/data/com.gimw.arco
ls -l /data/data/com.gimw.arco/databases/
