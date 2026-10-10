#!/system/bin/sh
D=/data/local/tmp/lbe
mkdir -p $D
pm path com.lbe.security.miui | sed 's/package://' > /data/local/tmp/lbepath.txt
cat /data/local/tmp/lbepath.txt
for P in $(cat /data/local/tmp/lbepath.txt); do
  cp "$P" $D/lbe.apk
done
cd $D
unzip -o lbe.apk >/dev/null 2>&1
ls -la classes*.dex
echo "=== provider class location ==="
for f in classes*.dex; do
  grep -a -l 'PermissionManagerProvider' $f && echo "  in $f"
done
