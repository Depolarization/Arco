# 登录SDK P1 真机冒烟操作单（2026-10-31）

> 红线:**严禁丢失真机登录态**——只做覆盖安装(`pm install -r`),禁止 `pm clear`/`uninstall com.gimw.arco`。
> 恢复路径(仅当出事):已登录账号的 Windows 版 `%APPDATA%` 下凭据。
> 双态:probe(`com.gimw.arco.brokerprobe`,未登录独立应用) ↔ 中枢(`com.gimw.arco`,已登录)。

## 0. 前置检查（只读）
```bash
ADB="D:/AndroidSDK/platform-tools/adb.exe"
"$ADB" devices                                # 必须有一台设备
"$ADB" shell su -c "dumpsys package com.gimw.arco | grep versionName"   # 装机前版本(预期 1.0.2/1.0.3 内测)
"$ADB" shell su -c "dumpsys package com.gimw.arco | grep versionCode"   # 装机前 code
```

## 1. 推包(root 三步法)
```bash
"$ADB" push app/build/outputs/apk/release/app-release.apk /data/local/tmp/arco-45.apk
"$ADB" push brokerprobe/build/outputs/apk/release/brokerprobe-release.apk /data/local/tmp/probe.apk
"$ADB" shell su -c "pm install -r /data/local/tmp/arco-45.apk"    # 覆盖安装,数据保留
"$ADB" shell su -c "pm install -r /data/local/tmp/probe.apk"
```
装机后核对:`versionCode=45`、`com.gimw.arco.brokerprobe` 在列。

## 2. 中枢侧就绪确认
```bash
"$ADB" shell su -c "dumpsys package com.gimw.arco | grep -A2 'com.gimw.arco.broker'"   # provider 已注册
"$ADB" logcat -c
```
启动主包一次(可选,provider 连接会自动唤起进程):
```bash
"$ADB" shell su -c "am start -n com.gimw.arco/com.gimw.arco.MainActivity"
sleep 8; "$ADB" shell "dumpsys activity processes | grep gimw"   # 进程存活,无 FATAL
```
**登录态核验①**:主包启动后 logcat 不应出现 ReloginRequired/扫码墙;UI dump 应见已登录四 tab。

## 3. probe 侧全链路
```bash
"$ADB" shell su -c "am start -n com.gimw.arco.brokerprobe/com.gimw.arco.probe.MainActivity"
"$ADB" logcat -s ArcoProbe:I ArcoBroker:I AndroidRuntime:E > /tmp/probe-smoke.log &
```
用 `uiautomator dump` 取按钮 bounds 后逐个 tap(普通 View 有 bounds):
1. ① Ping 中枢 → 期望「✓ ping ok, 协议版本=1」
2. ② 账号列表 → 期望掩码行(断言无 6 位以上明文 uid)
3. ③ 授权 → 期望拉起中枢授权页(BrokerConsentActivity) → **tap「同意授权」**(多账号时选择器可见) → 回 probe 期望「✓ 兑换成功」
4. ④ 取票 ugc → 期望四元组齐全(token 已设/region/device 已设);**无 stoken 键**
5. ⑤ 取票 cloud → 期望 arco_jwt
6. ⑥ 取票 profile → 期望 none + accountId
7. ⑦ 撤销 → 再点④ → 期望 revoked(链路闭环)

授权页侧取证:`logcat -s ArcoBroker:I` 应见「同意」路径;授权页 UI dump 应见标题「请求使用您的 Arco 登录态」。

## 4. 收尾核验
- **登录态核验②(最终)**:切回主包,四 tab 正常、账号仍在(logcat 无 ReloginRequired)。
- 「我的」页 → 「已授权应用」卡应列出 `com.gimw.arco.brokerprobe` + 掩码 uid + scopes;点撤销后 probe 侧取票应被拒。
- logcat 无 FATAL/ANR;`adb shell "dumpsys activity processes | grep gimw"` 进程存活。

## 5. 回执要点(写进总报告 §5.2)
装机前/后 versionCode、probe 全链路每步的 logcat 行、登录态两次核验结果、管理卡截图文本、异常(如有)。
