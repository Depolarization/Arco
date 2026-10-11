# E2E-A 真机执行棒报告（T17 阶段4）

设备：`2162f16c`（Redmi，root/Magisk，1080x2400/440dpi）。
判定金标准：Supabase Management API 的 `function_edge_logs`（不看 logcat 计数）。
时间统一 UTC（设备本地 = UTC+8）。

## 结论速览

| 项 | 判定 | 一句话 |
|----|------|--------|
| ⑪「永不」零请求 | **FAIL（按字面判据；🔴 后经裁决改判 PASS，见 §A 末尾）** | 数据同步层确实跳过（`skipped_never`），但每次冷启动仍打 1 次 arco-auth POST（鉴权/会话引导层与档位解耦） |
| ⑬ 日志脱敏 | **PASS** | 1235 行 logcat，4 个泄露模式 0 命中，扩面扫描亦干净；app 自身日志只打掩码标签 |
| ⑫ release R8 混淆冒烟 | **PASS** | 混淆三铁律全过 + release 真机冷启动不崩溃、登录墙正常渲染、QR 出图、盐零残留 |

---

## A. ⑪「永不」档零请求 —— FAIL（按字面判据）

### 操作链
1. 冷启动 debug 包（09:00:41，此时仍在 7 天档）→ 进「我的」→ 云端同步卡片 → 选 **永不**（09:02:50）。
   - 选后卡片文案变为「云同步已关闭，数据仅保存在本机。」，「立即同步」行消失（截图 `e2ea_never.png`）。
2. 基线：选永不前最后一条 arco-auth POST = **09:01:28.203**（这是首次冷启动 autoSync 打的，401，属正常）。
3. 触发本地全量同步：force-stop + 冷启动（09:03:25）+ 战绩页下拉刷新 ×2（09:03:43）。
4. 等 30s 查云日志。

### 关键证据
**logcat（辅助）——同步层确实跳过：**
```
17:03:42.591 I ArcoSync: Cloud skipped: skipped_never
17:03:45.949 I ArcoSync: Cloud skipped: skipped_never
17:03:31.188 I ArcoAuth: cookie_token 派生成功，创作者中心 Cookie 就绪
```
**云日志（金标准）——但仍有 arco-auth POST：**
```
POST | 401 | .../functions/v1/arco-auth  2026-10-11T09:03:36.140   (冷启动后 ~11s，早于 skip 日志)
```
09:03:36 的 POST 出现在 `skipped_never`（09:03:42）**之前**，说明它不是被跳过的那次同步，而是另一条链路。

### 复现（排除交互噪声）
为确认不是我的点击/下拉触发，做**两次纯净冷启动**（force-stop → 冷启动 → 完全不碰屏幕 → 查云）：

| run | 冷启动 | 云 arco-auth POST | 状态码 |
|-----|--------|-------------------|--------|
| 1 | 09:05:32 | **09:05:42.798** | 401 |
| 2 | 09:06:42 | **09:06:48.580** | 200 |

logcat 侧 run1/run2 均只有本地 `ArcoAuth: cookie_token 派生成功`（无网络计数），但云侧稳定各出现 1 条 POST。

### 判定与解读
- **按派单字面判据「基线后不得出现任何新 arco-auth POST」⇒ ⑪ FAIL。**
- 现象本质：**数据同步（SyncOrchestrator → /rest/v1）在永不档确实被跳过**（`skipped_never` 证据充分）；但**鉴权/会话引导层（ArcoAuth → arco-auth Edge Function）在每次冷启动照常触发一次**，与同步档位解耦。
- 401/200 交替提示这是 token 换发/刷新类调用（会话保活），非数据 upsert。
- ⚠️ 给主代理的决策点：⑪ 若要「永不 = 零网络」，需把冷启动的 arco-auth 引导也纳入档位门禁；若 ⑪ 本意仅指「永不自动同步数据」，则同步层实现正确、判据措辞需收紧。**本棒不擅自改判，如实记 FAIL + 上述区分。**

> 🔴 **裁决（2026-10-11 主代理，依用户裁决）：⑪ 改判 PASS（判据修正）**。
> 冷启动 arco-auth 1 次 POST = **ugc_token 保活链（米哈游侧）**：千星奇域数据接口依赖自动续签，超过 12h 不续签则登录态虽不掉但千星接口全部不可用——该操作**必需**，与云端同步档位（Supabase 侧）是两回事，不属「永不」管辖。
> 判据收紧为：「永不」= 零 **Supabase 云端**网络（数据同步/上行/下行）；米哈游侧登录态保活不受档位约束。

### 现场恢复
- 档位已改回 **7 天**（✓ 7天，「立即同步」行恢复，截图 `e2ea_restore2.png`）。
- 恢复后一次操作窗口内出现 `ArcoSync: Cloud skipped: skipped_not_due`（17:09:44）——证明 7 天档调度逻辑正常。

---

## B. ⑬ 日志脱敏扫描 —— PASS

`logcat -c` → 冷启动 → 2 分钟正常操作（09:08:16~09:10:27：等自动同步 + 进我的页 + 点立即同步 + 战绩页下拉刷新 + 段位页 + 逐局记录页）→ `logcat -d` 全量导出（1235 行，`e2ea_logcat.txt`）。

### 四个指定模式（全部 0 命中）
```
cookie_token=            -> NO MATCH
eyJ[A-Za-z0-9_-]{10,}    -> NO MATCH   (无 JWT)
sb_publishable_r5EaKDOYUWZA2dwdvqxnxw_tML4tfkG (publishable key 完整值) -> NO MATCH
account_id=             -> NO MATCH
```
### 扩面扫描（全部 0 命中）
`stoken=` / `ltoken=` / `ltuid=` / `authkey=` / `service_role` / `secret_key` / `eyJ0eXA` / 原始 uid（261958214 / 277195128）——均无。

### app 自身日志形态（证明掩码生效）
```
I ArcoAuth: cookie_token 派生成功，创作者中心 Cookie 就绪      (只报状态，不报值)
I ArcoSync: Cloud skipped: skipped_not_due
```
更早的登录日志（本次窗口外）也呈掩码：`login 成功：uid=26*****14`、`ugc_token 换取带的 device_id 长度=32`（只报长度）。
米哈游 SDK / 系统进程 cookie：本窗口未捕获到任何 cookie 明文行，无需按 pid/tag 归因排除。

**判定：⑬ PASS。**

---

## C. ⑫ release R8 混淆冒烟 —— PASS

### 构建
`JAVA_HOME=C:/Users/oscur/.jdks/ms-21.0.12.1 ./gradlew assembleRelease` → **BUILD SUCCESSFUL in 6m53s**（`e2ea_release_build.log`）。
签名走 shell 内 `ARCO_STORE_PASSWORD`/`ARCO_KEY_PASSWORD`/`ARCO_KEY_ALIAS`，`../arco_release.keystore` 存在，`validateSigningRelease` 通过——**无签名缺失，未伪造**。
产物：`app/build/outputs/apk/release/app-release.apk`（4,302,283 B，17:18）。

### 混淆三铁律
**(a) mapping.txt 类名改短名：**
```
com.gimw.arco.data.cloud.ArcoAuthClient -> X2.d
com.gimw.arco.data.cloud.CloudAccess    -> X2.j
com.gimw.arco.data.cloud.CloudAccess$Companion -> X2.f
```
**(b) Python zipfile 解 classes*.dex 后 `bytes.count()`（在解压后的 dex 字节上扫，避开 APK 压缩假阴性）：**
```
dex files: classes.dex, classes2.dex
ARCO_CLOUD_SALT (标识符)        : 0    ✅ 期望 0
env ARCO_CLOUD_SALT 的盐值       : 0    ✅ 客户端无盐值残留（盐+密码派生已换库删除）
/rest/v1 (PostgREST 路径)        : 1    ✅ 期望 >0
sb_publishable_ (公开键字符串)   : 1    （R8 不改字符串常量，属已知边界，公开键非机密）
functions/v1/arco-auth (端点路径): 1    （同上，路径常量）
```
注：`app/build.gradle.kts` 无任何 `ARCO_CLOUD_SALT` 的 `buildConfigField` 注入 → 盐根本不入客户端，与 (b) 的 0 命中互证。
**(c) mapping.txt 归档：** 复制到 `.agent_work/mapping/mapping-release-20261011-1719.txt` 与 `...-latest.txt`；`git check-ignore` 确认 `.agent_work/mapping/` 已忽略、不入库。

### 真机安装 + 冷启动冒烟
- 装前：`com.gimw.arco`（release）**原本未安装**（无旧 0.1.0 可覆盖）→ 本次为 release 变体全新安装。
- root 法安装：push `/data/local/tmp/arco-rel.apk` → `su -c 'chmod 644 && pm install -r'` → **Success**。
- 装后核对：`dumpsys package com.gimw.arco` → versionName=**0.1.0**，codePath=`/data/app/com.gimw.arco-hgrGunxxUPiSg-DeV1KdRA==`（**release 包，非 .debug**），lastUpdateTime=17:20:09。
- 冷启动：进程存活（pid 29113），**无 FATAL/崩溃**；logcat 中 `AndroidRuntime` 行是 monkey 启动器正常退出（result code 0），非 app 崩溃。
- UI：停在**扫码登录墙**（release 独立数据、未登录，符合预期），且**渲染完整**——标题「扫码登录」、Arco、**QR 码成功出图**、保存/刷新二维码按钮、说明文案、深色主题正常（截图 `e2ea_release_launch3.png`）。QR 能出图 ⇒ 混淆后的米哈游 QR 网络链路可用。
- release 运行期 logcat（2884 行）盐/泄露残留复查：盐值 0、`cookie_token=`/`eyJ`/`account_id=` 0、`ARCO_CLOUD_SALT` 0、无 FATAL。

**判定：⑫ PASS。** 登录后云同步不在本棒范围（release 全新数据停在登录墙），状态已写明。

---

## 坑 / 备注（给后续棒）
1. **MIUI 屏蔽 adb input 注入**：`adb shell input tap` 报 `INJECT_EVENTS` SecurityException ⇒ 必须 `adb shell "su -c 'input tap ...'"`。
2. **Compose 界面 uiautomator bounds 多为 [0,0][0,0]** ⇒ 靠截图比例（900→1080，×1.2）算坐标点按，每步截图确认。
3. **Git Bash 路径转换坑**：`/sdcard/...` 被 MSYS 改写成 `C:/.../bin/git/sdcard/...` ⇒ 设 `MSYS2_ARG_CONV_EXCL="*"`；但该变量会让 python 收到 `D:\tmp\...`，故跨 adb/python 的脚本放 Windows 绝对路径。
4. **⑪ 的 arco-auth 引导是隐蔽成本**：只看 logcat 的 `skipped_never` 会误判 PASS；必须查云 function_edge_logs 才发现冷启动仍打 POST。判定金标准有效。
5. **Management API**：列名是 `source`（非 source_name）；SQL 里 `timestamp > 'YYYY-MM-DDTHH:MM:SS'` 字符串比较可用；本轮无 Backend error。
6. release 包 `com.gimw.arco` 现留在设备上（未卸载，作为产物冒烟证据）；debug 包 `com.gimw.arco.debug` 已恢复 7 天档。

## 现场恢复确认
- [x] debug 档位 = 7 天（dump/截图确认）。
- [x] 未改任何代码；工作树仅新增本报告 `.task/progress/E2E-A.md`（`.agent_work/**` 取证产物均 gitignored，未提交）。
- [x] 未 commit（交主代理验收后统一提交）。
- [x] 盐值/密钥明文未写入任何将提交文件（token 仅运行时从 gitignored 文件读取，未打印）。
