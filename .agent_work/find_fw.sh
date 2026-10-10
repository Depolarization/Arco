#!/system/bin/sh
D=/data/local/tmp/fw
mkdir -p $D
cp /system/framework/framework.jar $D/ 2>/dev/null
cd $D
unzip -o framework.jar >/dev/null 2>&1
echo "=== dex files ==="
ls classes*.dex
echo "=== AppOpsManagerInjector location ==="
for f in classes*.dex; do
  if grep -a -q 'AppOpsManagerInjector' $f; then echo "$f"; fi
done
echo "=== autostart storage-like strings ==="
for f in classes*.dex; do
  grep -a -o '[a-zA-Z0-9_/.-]*auto_start[a-zA-Z0-9_/.-]*' $f
done | sort -u
