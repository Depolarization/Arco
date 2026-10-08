#!/system/bin/sh
OLD=/data/data/com.gimw.arco
NEW=/data/data/com.gimw.arco.debug

# 1. 新包 uid（目录尚在）
UIDNEW=$(stat -c %u "$NEW")
echo "new uid=$UIDNEW"

# 2. 用旧包数据整体替换新包数据目录
rm -rf "$NEW"
cp -a "$OLD" "$NEW"

# 3. 清掉新包不需要的运行态（旧 cache / code_cache）
rm -rf "$NEW/cache" "$NEW/code_cache"
mkdir -p "$NEW/cache" "$NEW/code_cache"

# 4. 放入凭据 JSON 供 import
cp /data/local/tmp/arco_cred.json "$NEW/cache/arco_cred.json"

# 5. 属主与 SELinux 上下文
chown -R "$UIDNEW:$UIDNEW" "$NEW"
restorecon -R "$NEW"

echo "--- result ---"
stat -c '%u:%g %n' "$NEW"
ls -l "$NEW/databases/"
