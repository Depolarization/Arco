#!/system/bin/sh
D=/data/local/tmp/sj
mkdir -p $D
cp /system/framework/services.jar $D/ 2>/dev/null
cd $D
unzip -o services.jar >/dev/null 2>&1
echo "=== files ==="
ls
echo "=== strings in dex ==="
for f in classes*.dex; do
  grep -a -o '[a-zA-Z0-9_/.-]*[Aa]uto_*[Ss]tart[a-zA-Z0-9_/.-]*' $f
done | sort -u
