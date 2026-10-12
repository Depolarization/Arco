#!/usr/bin/env bash
# ============================================================================
# Cookie Inject 端到端（路径 B 直写版注入器 · 2026-10-12）
# 构建 release 变体 androidTest → 装机 → am instrument import → 验证
#
# 前置（用户侧一次性）：
#   cmd: setx ARCO_STORE_PASSWORD "<keystore 口令>"
#        setx ARCO_KEY_PASSWORD   "<keystore 口令>"
#        setx ARCO_KEY_ALIAS      arco_key
#   ⚠️ setx 只对之后新启动的进程生效 ⇒ 设完必须重启终端/会话再跑本脚本。
#   （口令只从环境变量读、不进任何文件——见 build.gradle.kts 顶部条件守卫。）
#
# 用法：bash .agent_work/cookie_inject_e2e.sh
# 断点续跑：各步骤前有 [n/N] 标记；已成功的步骤重跑无害（install -r / 重传文件均幂等）。
# ============================================================================
set -euo pipefail
cd "$(dirname "$0")/.."                      # 工程根 D:\AndroidStudioProjects\Arco

export JAVA_HOME="${JAVA_HOME:-/c/Users/oscur/.jdks/ms-21.0.12.1}"
ADB="${HOME}/AppData/Local/Android/Sdk/platform-tools/adb.exe"
TARGET_PKG="com.gimw.arco"                    # 正式版
TEST_PKG="com.gimw.arco.test"                 # release 变体 androidTest 包名（pm list 实证）
INJECTOR="com.gimw.arco.debug.DebugCredentialInjector"
CRED_REL="/data/data/${TARGET_PKG}/cache/arco_cred.json"
CRED_DBG="/data/data/com.gimw.arco.debug/cache/arco_cred.json"
STAGE="/data/local/tmp/arco_cred.json"

say() { printf '\n=== %s ===\n' "$*"; }

# ---------------------------------------------------------------- [0] 前置检查
say "[0/6] 前置检查"
for v in ARCO_STORE_PASSWORD ARCO_KEY_PASSWORD; do
  if [ -z "${!v:-}" ]; then
    echo "❌ 缺环境变量 $v（release 签名口令）。cmd 执行：setx $v \"<keystore 口令>\"，然后重启终端再跑本脚本。"
    exit 1
  fi
done
export ARCO_KEY_ALIAS="${ARCO_KEY_ALIAS:-arco_key}"
[ -x "$ADB" ] || ADB="$(command -v adb)"
"$ADB" get-state >/dev/null 2>&1 || { echo "❌ 真机不在线（adb devices）"; exit 1; }
"$ADB" shell pm list packages | grep -q "package:${TARGET_PKG}" || { echo "❌ 正式版未安装"; exit 1; }
echo "✅ 口令变量在位（不回显）、真机在线、正式版已安装"

# ---------------------------------------------------------------- [1] 构建
say "[1/6] 构建 release 变体 androidTest APK（新注入器代码）"
./gradlew assembleReleaseAndroidTest --console=plain
APK="app/build/outputs/apk/androidTest/release/app-release-androidTest.apk"
[ -f "$APK" ] || { echo "❌ 找不到 $APK"; exit 1; }
echo "✅ 产物：$APK ($(du -h "$APK" | cut -f1))"

# ---------------------------------------------------------------- [2] 装机
say "[2/6] 安装 androidTest APK"
# 🔴 MIUI 拦 adb install：INSTALL_FAILED_USER_RESTRICTED（USB 安装限制，锁屏系统对话框
#    shell 身份还注入不了）⇒ 已 root，走 push + pm install（2026-10-12 实测 Success）。
MSYS2_ARG_CONV_EXCL="*" "$ADB" push "$APK" /data/local/tmp/arco_release_at.apk >/dev/null
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'pm install -r --user 0 /data/local/tmp/arco_release_at.apk'"
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell pm list instrumentation | grep "${TEST_PKG}" \
  && echo "✅ instrumentation 在役" || { echo "❌ instrumentation 未注册"; exit 1; }

# ---------------------------------------------------------------- [3] 凭据文件就位
say "[3/6] 凭据文件就位（debug 包导出 → /data/local/tmp → 正式版 cacheDir）"
if ! MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'test -f ${CRED_REL}'" 2>/dev/null; then
  echo "正式版 cacheDir 无导出文件，从 debug 包重新导出/搬运："
  MSYS2_ARG_CONV_EXCL="*" "$ADB" shell am instrument -w -e action export \
    "com.gimw.arco.debug.test/${INJECTOR}"
  MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'cp ${CRED_DBG} ${STAGE}; chmod 644 ${STAGE}'"
  REL_UID=$(MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'stat -c %u /data/data/${TARGET_PKG}'" | tr -d '\r')
  MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'mkdir -p /data/data/${TARGET_PKG}/cache'"
  MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'cp ${STAGE} ${CRED_REL}'"
  MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'chown -R ${REL_UID}:${REL_UID} /data/data/${TARGET_PKG}'"
  MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'restorecon -R /data/data/${TARGET_PKG}'"
else
  echo "✅ 正式版 cacheDir 已有 arco_cred.json（跳过搬运）"
fi

# ---------------------------------------------------------------- [4] 注入
say "[4/6] am instrument import（直写版：自加密 + prefs + active + 自校验）"
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell am instrument -w -e action import \
  "${TEST_PKG}/${INJECTOR}"

# ---------------------------------------------------------------- [5] 验证 A：落盘
say "[5/6] 验证 A：正式版 prefs 落地（新 ct_/iv_ + active_account）"
echo "期望 active_account = 6b7e0a32def69f346fa8b0a7a012d156da5172dd8e6e8687f8a8d8d8401813e6"
echo "    （= 导出文件 uid 277195128 的 SHA-256 派生键，主代理 2026-10-12 离线复算）"
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'grep -o \"name=.active_account. value=.[0-9a-f]*.\" /data/data/${TARGET_PKG}/shared_prefs/arco_credentials.xml'" || true
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'grep -c \"string name\" /data/data/${TARGET_PKG}/shared_prefs/arco_credentials.xml'" || true

# ---------------------------------------------------------------- [6] 验证 B：冷启动
say "[6/6] 验证 B：冷启动保持登录"
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'am force-stop ${TARGET_PKG}'"
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'am start -n ${TARGET_PKG}/.MainActivity'" >/dev/null
echo "已拉起正式版。人工确认：首页为已登录态（总览/段位/逐局记录有数据，无需扫码）。"
# 收尾：清掉明文凭据中转与临时 APK（cacheDir 里的 arco_cred.json 已被 import 消费，同样删）
MSYS2_ARG_CONV_EXCL="*" "$ADB" shell "su -c 'rm -f ${STAGE} ${CRED_REL} /data/local/tmp/arco_release_at.apk'"
echo "完成。若 status 非 imported，把上面的 error 详情发回主代理定位。"
