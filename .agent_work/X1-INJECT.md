# X1-INJECT · 正式版装机 + Cookie Inject + 冷启动/同步测试 调查方案

> 🔴 只读调查棒产物。所有 `gradle`/`adb` 命令均为**方案（待人工执行）**，本棒未运行任何构建或设备命令。
> 调查日期：2026-10-12。

---

## 1. Release 构建与签名

### 1.1 buildType 现状
`app/build.gradle.kts:67-79`
- `isMinifyEnabled = true`、`isShrinkResources = true`（2026-10-11 起，用户裁决开 R8）。
- proguard：`getDefaultProguardFile("proguard-android-optimize.txt")` + `app/proguard-rules.pro`（`build.gradle.kts:73-76`）。
- `signingConfig = signingConfigs.getByName("release")`（`build.gradle.kts:77`）。
- ⚠️ R8 **不改字符串常量**：Supabase 端点 + publishable key 仍明文（`build.gradle.kts:70` 注释）。
- debug 型 `applicationIdSuffix = ".debug"` / `versionNameSuffix = "-debug"` / 标签 "Arco.debug"（`build.gradle.kts:62-66`）。**正式版 applicationId = `com.gimw.arco`，无 `.debug`。**

### 1.2 signingConfig 口令来源（逐字）
`app/build.gradle.kts:52-59`：
```kotlin
signingConfigs {
    create("release") {
        storeFile = file("../arco_release.keystore")
        storePassword = arcoStorePassword
        keyAlias = System.getenv("ARCO_KEY_ALIAS") ?: "arco_key"
        keyPassword = arcoKeyPassword
    }
}
```
口令变量定义 `build.gradle.kts:23-24`：
```kotlin
val arcoStorePassword = System.getenv("ARCO_STORE_PASSWORD")
val arcoKeyPassword   = System.getenv("ARCO_KEY_PASSWORD")
```
- **来源 = `System.getenv(...)`（环境变量），不是 `findProperty`**。口令不回退默认值。
- `keyAlias` 走 `System.getenv("ARCO_KEY_ALIAS") ?: "arco_key"`（有默认 `arco_key`）。
- `storeFile` = 工程根的 `../arco_release.keystore`（相对 `app/`，即工程根）。

### 1.3 守卫逻辑（为何不无条件抛）
`build.gradle.kts:17-35`：仅当本次请求了 release 产物（task 名含 `Release`/`Bundle` 或 `build`）才校验口令；否则放行 debug/lint（GIGI V39-A1 实测教训，`build.gradle.kts:13-16`）。缺失时抛 `GradleException` 并打印 `setx` 修复提示。

### 1.4 必需环境变量（核实结论）
工程记忆提示的 3 个变量**属实**：
| 变量 | 是否必需 | 说明 |
|---|---|---|
| `ARCO_STORE_PASSWORD` | 🔴 必需（release） | keystore 口令 |
| `ARCO_KEY_PASSWORD` | 🔴 必需（release） | key 口令（本工程两者同值，见提示 `build.gradle.kts:29-30`） |
| `ARCO_KEY_ALIAS` | 可选 | 未设默认 `arco_key`（`build.gradle.kts:56`） |

⚠️ Windows：`setx` 写的是用户级环境变量，**只对之后新启动的进程生效**，改完必须重启终端/Android Studio（`build.gradle.kts:10`）。

### 1.5 构建命令与产物路径（方案，勿在本棒执行）
```bash
# APK
./gradlew assembleRelease
#   → app/build/outputs/apk/release/app-release.apk

# AAB（上架格式）
./gradlew bundleRelease
#   → app/build/outputs/bundle/release/app-release.aab
```
- release **同时可产 apk 与 aab**（两个独立 task）。装机冒烟用 apk。
- 每次发版必须归档 `mapping.txt`（R8 崩溃栈还原）+ release 真机冒烟（`build.gradle.kts:69` 注释）。

### 1.6 keystore 位置（🔴 只报告，未读内容）
工程根存在（`ls` 确认，未打开）：
- `D:\AndroidStudioProjects\Arco\arco_release.keystore`（2556 B，2026-10-07）
- `D:\AndroidStudioProjects\Arco\arco_release.keystore.bak-20261007`（2556 B，同尺寸备份）
口令严禁入库/入日志（`build.gradle.kts:11`，`PITFALLS.md` 亦有铁律）。

---

## 2. 登录态存储位置

登录态**不是** DataStore，也**不是** EncryptedSharedPreferences，而是自研 **AndroidKeyStore AES-256-GCM 密钥 + 普通 SharedPreferences 存密文**。`session` 与 `device_id` **分离存放**。

### 2.1 凭据（session/stoken/ugc_token/cookie）——CredentialStore
`app/src/main/java/com/gimw/arco/data/auth/CredentialStore.kt`
- 存储介质：`getSharedPreferences(PREFS_NAME, MODE_PRIVATE)`（`CredentialStore.kt:48-49`），`PREFS_NAME = "arco_credentials"`（`:39`）。
- 密文键：`iv_<accountKey>` / `ct_<accountKey>`（`:41-42`，写入 `:183-186`）；活跃账户键 `active_account`（`:40`，`setActiveAccount` 用 `commit()` 同步落盘 `:83`）。
- `accountKey` = UID/stoken/cookie 的 SHA-256（`accountKeyFor` `:58-69`），**别名/文件名不含明文身份**。
- 加密：Keystore 别名 `arco_credential_<accountKey>`（`KEY_ALIAS_PREFIX` `:38`，`aliasOf` `:236`），AES-256-GCM，密钥在 Keystore 内生成、**不可导出**（`obtainKey` `:238-255`）。
- 明文字段（`encodePayload` `:282-304`，仅作为 GCM 输入，绝不落明文）：`uid/stoken/ticket(loginToken)/ugc(ugcToken)/ugc_exp/st_exp/upd/upd_el/ck(cookieString)/aid/sck(stokenCookie)/rg(region)`。

**真机绝对路径**：
```
/data/data/com.gimw.arco/shared_prefs/arco_credentials.xml
（等价 /data/user/0/com.gimw.arco/shared_prefs/arco_credentials.xml）
```
⚠️ 该 xml 里只有 `iv_/ct_` 十六进制密文；**解密密钥在系统 AndroidKeyStore，不在 app 数据目录、无法 adb 拷贝**（按 uid+签名隔离）。

### 2.2 device_id——DeviceIdProvider（与凭据分离）
`app/src/main/java/com/gimw/arco/data/auth/DeviceIdProvider.kt`
- 独立 prefs：`PREFS_NAME = "arco_device_identity"`（`:33`），键 `KEY_DEVICE_ID = "device_id"`（`:34`，`deviceId()` `:47-61`，`commit()` 落盘 `:53`）。
- 首次用 `SecureRandom` 生成 32 位十六进制（`RANDOM_HEX_BYTES=16` `:35`，`generateRandomId` `:69-75`），进程级 companion 锁防并发撕裂（`:40-41`）。
- **换取 ugc_token 与调用网关必须复用同一 device_id**（`:15-17`）；与 `session` 分处两个 prefs 文件。

**真机绝对路径**：
```
/data/data/com.gimw.arco/shared_prefs/arco_device_identity.xml
```

### 2.3 写入时机
- 扫码登录成功 / 续期 → `CredentialStore.save()` + `setActiveAccount()`（整条凭据，`:107`/`:76`）。
- 仅作废 ugc_token → `clearUgcToken()`（非破坏性，保留 stoken 家族，`:125-132`）。
- device_id 首次换取时生成（懒写，`:50-60`）。
- 红线：`session` 与 `device_id` 永不入库（不上云、不进 Room）。

---

## 3. Cookie Inject 可行方案（重点）

### 3.0 关键结论：纯文件 push 跨包**无效**
正式版与 debug 包 applicationId 不同（`com.gimw.arco` vs `com.gimw.arco.debug`，`build.gradle.kts:42,63`）⇒ 各自独立 uid + 独立 AndroidKeyStore 密钥。`ct_` 密文由**源包自己的 Keystore** 加密，目标包密钥不同、GCM 校验必失败 → `loadLocked` 降级未登录并 `deleteEntries`（`CredentialStore.kt:203-216`）。
∴ 把 debug 的 `shared_prefs/arco_credentials.xml` 直接 cp 给正式版 **读不出**。`migrate_to_debug.sh` 印证：全文只 `cp /data/local/tmp/arco_cred.json` 进目标 cache「供 import」（`migrate_to_debug.sh:17-18`），**从不用裸密文 xml 迁移**。

⇒ **唯一可行注入 = `DebugCredentialInjector` 的 `export`→`import`**（用目标包自己的 Keystore 重新加密）。

### 3.1 现成先例（工程内已存在）
- 注入器：`app/src/androidTest/java/com/gimw/arco/debug/DebugCredentialInjector.kt`
  - `export`：`store.load(activeKey)` 解密 → 敏感字段 **Base64** 写 JSON 到 `cacheDir/arco_cred.json`（`:73-106`，`CRED_FILE="arco_cred.json"` `:168`，路径 `:96`/`:99`）。
  - `import`：读 `cacheDir/arco_cred.json` → 重建 `StoredCredential` → 调**目标包自己的** `CredentialStore.save()` + `setActiveAccount()`（`:108-158`）。
  - `-e clear 1`：清除凭据（`:55-61`）。runner 注册 `build.gradle.kts:47`。
- 设备侧脚本先例：`migrate_to_debug.sh`（`cp` JSON 入 cache + `chown -R uid:uid` + `restorecon -R`，`:18`/`:21-22`）；`restore_arco.sh:2-3` 对 `com.gimw.arco` 同样 `chown -R 10242:10242` + `restorecon`。
- 抓包登录态服务端样本（仅本机、**不含设备注入**）：`.agent_work/kv_capture/login.py` + `capture.py` 产 `session.json` / `device_id.txt`。
- ⚠️ 未找到 `kv_capture` 里有 adb push/设备写入；注入真机的先例只有 `DebugCredentialInjector` + 上述 shell。

### 3.2 注入到正式版的命令序列（🔴 方案，需 root 设备；勿在本棒执行）
前提：debug 包（`com.gimw.arco.debug`）已扫码登录。Git Bash 下路径易被 MSYS 改写，**push/pull 一律加 `MSYS2_ARG_CONV_EXCL="*"`，且用单斜杠 `/data/...`**（先例坑记 `.task/progress/E2E-A.md:132`、`dispatch/E2E-A.txt:8`）。

```bash
# ① debug 包导出登录态到 debug 的 cacheDir
adb shell am instrument -w \
  -e action export \
  com.gimw.arco.debug.test/com.gimw.arco.debug.DebugCredentialInjector
#   → /data/data/com.gimw.arco.debug/cache/arco_cred.json

# ② root 搬到 /data/local/tmp（中转，便于跨包取放）
adb shell su -c "cp /data/data/com.gimw.arco.debug/cache/arco_cred.json /data/local/tmp/arco_cred.json"
adb shell su -c "chmod 644 /data/local/tmp/arco_cred.json"

# ③ 正式版包 uid（先装好 release apk，目录已存在）
REL_UID=$(adb shell su -c "stat -c %u /data/data/com.gimw.arco")

# ④ 放进正式版 cacheDir + 修属主 + 修 SELinux 上下文
adb shell su -c "mkdir -p /data/data/com.gimw.arco/cache"
adb shell su -c "cp /data/local/tmp/arco_cred.json /data/data/com.gimw.arco/cache/arco_cred.json"
adb shell su -c "chown -R $REL_UID:$REL_UID /data/data/com.gimw.arco"
adb shell su -c "restorecon -R /data/data/com.gimw.arco"

# ⑤ 正式版包 import（用 release 自己的 Keystore 重新加密落盘）
adb shell am instrument -w \
  -e action import \
  com.gimw.arco.test/com.gimw.arco.debug.DebugCredentialInjector
#   期望 status=imported, uid_masked=...

# ⑥ 收尾：清中转明文
adb shell su -c "rm -f /data/local/tmp/arco_cred.json"
```
（Git Bash 亦可先 `export MSYS2_ARG_CONV_EXCL="*"` 再跑上述 `adb shell` 内命令。）

### 3.3 🔴 步骤⑤的前置：正式版能否跑 instrumentation
`am instrument` 要求目标包对应的 **androidTest APK 已安装**，且该 test APK **签名必须与正式版一致**（同 release keystore）才能附着进 `com.gimw.arco` 进程、拿到其 uid 与 Keystore。release 非 debuggable ⇒ `run-as com.gimw.arco` 不可用，instrumentation 是唯一路径。

- **包名实证（2026-10-12 `pm list instrumentation`，替代本文此前的推测值）**：
  - release 侧：`com.gimw.arco.test/com.gimw.arco.debug.DebugCredentialInjector (target=com.gimw.arco)`
  - debug 侧：`com.gimw.arco.debug.test/com.gimw.arco.debug.DebugCredentialInjector (target=com.gimw.arco.debug)`
  - ⇒ `am instrument <pkg>/<class>` 的 `<pkg>` 是 **androidTest APK 的包名 = 目标 applicationId + `.test`**，不是目标包本身（§3.2 命令已按实证修正）。
- **构建任务实证**：`testBuildType = "release"` 下 AGP **只生成 release 变体的 androidTest 任务**（`assembleDebugAndroidTest` 实测 not found）⇒ 唯一构建入口 `./gradlew assembleReleaseAndroidTest`，输出 `app/build/outputs/apk/androidTest/release/app-release-androidTest.apk`，`adb install -r`。
- **口令前提**：assemble 需要 `ARCO_STORE_PASSWORD` / `ARCO_KEY_PASSWORD` 环境变量（build.gradle.kts 顶部条件守卫，禁止回退默认值）。**本会话 shell 无这两个变量 ⇒ assemble 未执行**。
- ✅ **编译已验证（2026-10-12）**：`compileReleaseAndroidTestKotlin`（真实 Kotlin 2.1.20 工具链 + kapt）对路径 B 直写版新代码 **BUILD SUCCESSFUL**；不产签名产物、无需真实口令。
- 📦 **端到端脚本已备好**：`.agent_work/cookie_inject_e2e.sh`（[0] 前置检查 → [1] 构建 → [2] 装机 → [3] 文件就位 → [4] 注入 → [5] prefs 验证 → [6] 冷启动验证），用户在**有口令变量的终端**里 `bash .agent_work/cookie_inject_e2e.sh` 一把跑完。
- **替代（更省事、风险最低）**：直接在正式版完成一次真实扫码登录，跳过跨包注入。若小圈子只有 200-300 人且需可控，注入主要价值在 debug↔release 联调，而非生产装机。

### 3.4 生效条件
- `import` 走 Keystore 加密落 `shared_prefs`，**无需清缓存、无需重启设备**。
- 若正式版进程已在前，注入后需 `adb shell am force-stop com.gimw.arco` 再冷启动，让 `AuthManager` 重新 `load()`（凭据读盘发生在冷启，非热更）。
- ⚠️ 只有 **CA 抓包类**改动才必须重启设备（`mem_block12.md:58`，TrustedCertificateStore 开机才扫）；本注入**不涉及**。

### 3.5 风险点
1. 跨包登录态**不可文件级共用**（见 3.0）。共用只走 export/import（`任务清单-main.md:309` 铁律）。
2. `import` 用目标包自己的密钥，一旦卸载重装 Keystore 密钥即销毁（`PITFALLS.md:52` B23），需重导。
3. `device_id` 不随凭据 JSON 迁移（injector 只搬凭据，`:84-95` 无 device_id 字段）——正式版首次换 ugc_token 会**自生成新 device_id**（`DeviceIdProvider.kt:50-53`）。若服务端把 ugc_token 与 device_id 绑定校验，注入来的 `ugc` 可能失效；`ensureFreshToken` 会用注入的 stoken/cookie 重新换取（`CredentialStore.kt:294-302` 注释、`AuthManager` 兼容回退），故 stoken/cookie 齐备即可自愈。
4. R8 开启后 androidTest 反射/JSON 若被裁剪需 keep 规则兜底（`build.gradle.kts:68-76`，`app/proguard-rules.pro`）。

---

## 4. 冷启动与同步的可观测点

### 4.1 冷启动时间
**工程内无任何启动打点**（调查确认：无 `ProfileInstaller`/macrobenchmark/`AppStartupMetrics`；`ArcoApp` 空实现 `ArcoApp.kt:5`，manifest `AndroidManifest.xml:12`）。⇒ 只能靠系统口径 `am start -W`。

启动 Activity 全名：`com.gimw.arco.MainActivity`（`MainActivity.kt:10`，LAUNCHER `AndroidManifest.xml:22-27`）。

字段口径：
- `ThisTime`：本次启动 Activity 自身耗时（可能被中间 Activity 截断）。
- `TotalTime`：该进程/Activity 从头到首帧的总耗时（**冷启动主看这个**）。
- `WaitTime`：含等待其他进程调度的总等待时间（≥TotalTime）。

可执行手段（方案）：
```bash
# 每轮先杀进程再冷启，取 TotalTime
adb shell am force-stop com.gimw.arco
adb shell am start -W -n com.gimw.arco/com.gimw.arco.MainActivity   # 读 TotalTime=…
```
多轮取分位（示例 30 轮，Git Bash）：
```bash
for i in $(seq 30); do
  adb shell am force-stop com.gimw.arco
  adb shell am start -W -n com.gimw.arco/com.gimw.arco.MainActivity \
    | awk -F': *' '/TotalTime/{print $2}'
done | sort -n | awk '{a[NR]=$1} END{
  printf "n=%d P50=%s P95=%s max=%s\n", NR, a[int(NR*0.5+0.5)], a[int(NR*0.95+0.5)], a[NR]}'
```
建议：冷启前先 `pm clear` 与「热盘冷启」各测一组；首次登录态注入后额外测一组（AuthManager 冷启读盘解密有 Keystore 开销）。

### 4.2 一次手动同步对数据库的影响

**本地 Room**（`app/src/main/java/com/gimw/arco/data/local/ArcoDatabase.kt`）：
- `databaseName = "arco.db"`（`ArcoDatabase.kt:222`），version 5、exportSchema（`:40-41`），迁移注册 `addMigrations(1_2,2_3,3_4,4_5)`（`:223`），**无 fallbackToDestructiveMigration**（`:111` 注释明确绝不启用）。
- 真机 db 绝对路径：`/data/data/com.gimw.arco/databases/arco.db`（+ `-wal`/`-shm`）。
- 9 表：`matches/level_stats/seasons/profiles/sync_state/sync_log/app_version/play_probe/tier_scores`（`ArcoDatabase.kt:44-52`）。

**同步入口**（`app/src/main/java/com/gimw/arco/data/sync/SyncOrchestrator.kt`）：
```
suspend fun sync(force: Boolean, forceCloud: Boolean = false, onCloudRestore: ...): SyncOutcome   # :127
  → syncInternal :140  →  核心写库 runOnce :309
```
UI 触发链：`SyncActions.syncCloudNow`（`ui/sync/SyncContract.kt:44`）→ `ui/login/AppGate.kt:249 syncCloudNow`(force=true) → `launchSync:265` → `orchestrator.sync(...)` `AppGate.kt:275`。「立即同步」即 `syncCloudNow`。日志 tag `"ArcoSync"`（`SyncOrchestrator.kt:68`，如 `:218 Log.i`）作观测锚点。

**一次同步预期写哪些表**（🔴 按代码路径**推断**，非实测）：
| 本地表 | 动作 | file:line | 预期行增量（推断） |
|---|---|---|---|
| `profiles` | upsert | `SyncOrchestrator.kt:389` | 本人 1 行 |
| `matches` | append(IGNORE) | `:412` | 本次新增局数 N（重跑 0，IGNORE 去重） |
| `level_stats` | upsert | `:434` | 1（总量闸，见 T17 CHECK） |
| `seasons` | upsert | `:439` | 当期 1 |
| `matches.cloudSynced` | update | `:494` | 0（列翻转） |
| `sync_state` | upsert | `:516` | 1 |
| `sync_log` | append | `:527` | 每次 +1（审计） |
| `tier_scores` | upsert(recomputeRanks) | `:571` | 榜单人数 |
| `play_probe` | upsert（非 force 探测） | `:194` | 0（手动 force 走此旁路） |
| 下行 `restoreFromCloud:579` | matches/level_stats/seasons | `:613/:625/:630` | 视云端差量 |

- `app_version` 一次手动同步**不触碰**。

**云端 Supabase**（PostgREST，非 supabase-kt builder；表名常量 `data/cloud/CloudBaseGateway.kt:34-38`，REST 路径 `/rest/v1/{table}` `CloudBaseHttpImpl.kt:114-115`，上行 `insertRows` `:143`）：
| 云端表 | 方向 | file:line |
|---|---|---|
| `arco_matches` | 上行 `CloudBaseGateway.kt:82` + 下行 `:104` | 一次同步写本账号新增局 |
| `arco_level_stats` | 上行 `:84` + 下行 `:108` | 本人总量（受 T17 CHECK 总量闸 `1c8e096`） |
| `arco_accounts`(profile) | **上行 only** `:85` | 个人信息卡 |
| `arco_seasons` | 上行 `:88` + 下行 `:113` | 赛季 |
| `arco_public_games` | **下行 only** `:128` | 读 peers，非本 runOnce 写 |

上行受云端闸门 `shouldSyncCloud` 控制（`SyncOrchestrator.kt:453`）——若云未开启则只写本地。

**可执行观测手段**（方案）：

本地行数（真机 sqlite3 常缺失，走「root 拷出→本机查」）：
```bash
# 方式A：设备自带 sqlite3（若存在）
adb shell su -c "sqlite3 /data/data/com.gimw.arco/databases/arco.db \
  \"SELECT 'matches',count(*) FROM matches UNION ALL SELECT 'level_stats',count(*) FROM level_stats UNION ALL SELECT 'sync_log',count(*) FROM sync_log\""

# 方式B：拷出 db（含 wal）到本机用桌面 sqlite3 / python 读
adb shell su -c "cp -a /data/data/com.gimw.arco/databases/. /data/local/tmp/arco_snap/ && chmod -R 644 /data/local/tmp/arco_snap"
export MSYS2_ARG_CONV_EXCL="*"
adb pull /data/local/tmp/arco_snap ./arco_snap/    # 本机 sqlite3 -cmd ".open arco_snap/arco.db" "select count(*) from matches;"
```
> 建议：同步前/后各快照一次，比对 `matches`（+N?）、`sync_log`（+1）、`sync_state`（updated）、云端 4 表 count 差。工程 `.agent_work/` 已有历史快照可参考（`arco_v5.db`、`db_before/`、`db_after/`、`cloud_exact_count.py`、`cloud_count_verify.py`）。

云端读取（工程已装 Supabase MCP）：
- `list_tables` 确认表存在；
- `execute_sql`：`select count(*) from arco_matches where uid='<本人UID>';` 等同步前后对比，区分上行落表；
- `query_logs`：抓 REST 4xx/5xx（如 `10627` upsert、`10600` CHECK 违反=总量闸触发）。

---

## 一页速查
- **构建**：`./gradlew assembleRelease`（apk→`app/build/outputs/apk/release/app-release.apk`）/ `bundleRelease`（aab）；环境变量 `ARCO_STORE_PASSWORD`+`ARCO_KEY_PASSWORD`（必需）、`ARCO_KEY_ALIAS`（默认 arco_key），口令全走 `System.getenv`（`build.gradle.kts:23-24,56`）。keystore 在工程根 `arco_release.keystore`（+ `.bak-20261007`）。
- **登录态**：`/data/data/com.gimw.arco/shared_prefs/arco_credentials.xml`（AES-GCM 密文，密钥在 AndroidKeyStore 不可拷）；device_id 分离在 `.../shared_prefs/arco_device_identity.xml`。
- **Inject**：跨包禁用文件拷贝 → 走 `DebugCredentialInjector` export→push JSON→import（命令见 3.2）；正式版跑 import 需 release 签名同态的 androidTest APK（或改真实扫码）。注入后 `force-stop` 冷启即生效，无需重启设备。
- **观测**：冷启 `am start -W com.gimw.arco/com.gimw.arco.MainActivity` 取 TotalTime 多轮分位（无代码打点）；同步 `SyncOrchestrator.kt:127 sync` → `runOnce:309`，本地写 8 表 + 云 4 表，快照 `arco.db` 行数 + Supabase MCP `execute_sql`/`query_logs` 前后对比。
