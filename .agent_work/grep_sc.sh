#!/system/bin/sh
D=/data/local/tmp/sc
mkdir -p $D
pm path com.miui.securitycenter | sed 's/package://' > /data/local/tmp/scpath.txt
P=$(cat /data/local/tmp/scpath.txt)
cp "$P" /data/local/tmp/sc/sc.apk
cd $D
unzip -o sc.apk >/dev/null 2>&1
ls classes*.dex
echo "=== autostart strings ==="
for f in classes*.dex; do
  grep -a -o '[a-zA-Z0-9_/.-]*[Aa]uto[Ss]tart[a-zA-Z0-9_/.-]*' $f
done | sort -u | head -60
