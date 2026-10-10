#!/system/bin/sh
D=/data/local/tmp/sj
cd $D
echo "=== class location ==="
for f in classes.dex classes2.dex; do
  if grep -a -q 'AutoStartManagerService' $f; then echo "$f has class"; fi
done
echo "=== all /data/system file-name-like strings ==="
for f in classes.dex classes2.dex; do
  grep -a -o '/data/[a-zA-Z0-9_/.-]*' $f
done | sort -u | grep -v '^/data/data$'
echo "=== write/readFile-ish method strings ==="
for f in classes.dex classes2.dex; do
  grep -a -o '[a-zA-Z0-9_/.-]*\.xml' $f
done | sort -u
