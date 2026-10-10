#!/system/bin/sh
content call --uri content://com.lbe.security.miui.permmgr --method 9 \
  --extra extra_code:i:10008 \
  --extra extra_uid:i:10193 \
  --extra extra_pkg:s:com.gimw.arco \
  --extra extra_mode:i:0 \
  --extra extra_flags:i:0 \
  --extra extra_support_runtime:b:false
echo "rc=$?"
