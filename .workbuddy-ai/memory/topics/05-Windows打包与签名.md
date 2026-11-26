# 05 · Windows 打包与签名

> 什么时候读我：打 Windows 包、改版本、发版交付、动更新检查时。

## 打包链路

- 架构：`:app`（壳）· `:shared`（commonMain / jvmSharedMain / androidMain / desktopMain）· `:desktop`。
- **打包命令**：`./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix`
- 🔴 **必须带 `_JAVA_OPTIONS='-Dfile.encoding=UTF-8'`**（2026-11-04 实测）：JDK 17 的 `jpackage` 用平台默认编码
  （GBK）读 Gradle 以 UTF-8 写的 `createDistributable.args.txt`，撞上 `description` 里的中文就抛
  `Input length = 1`（`MalformedInputException`），`createDistributable` 直接失败。
  JDK 25（Android Studio JBR）能绕过，但 **Gradle 8.14.5 拒绝 JDK 25**（只报一行 `25.0.2`）。
  ⇒ 正解只有「JDK 17 + `_JAVA_OPTIONS=-Dfile.encoding=UTF-8`」：
  ```bash
  _JAVA_OPTIONS='-Dfile.encoding=UTF-8' JAVA_HOME='<jdk17>' \
    ./gradlew --offline :desktop:packageGreenZip -x :downloadWix -x :unzipWix
  ```
- 🔴 **jlink 运行时 ≠ 完整 JDK** ⇒ 改 runtime 模块集必须用 **ZIP/exe 复验**，不许用 `gradlew run` 代替。
- 双回归闸双绿才准发布：`verify_runtime_modules.py`、`verify_no_stub_bindings.py`。
- 🔴 **androidx `*-jvmstubs`** 同签名顶级函数会静默遮蔽 CMP 真实现（编译零告警、运行期崩）⇒ 已排除 `ui-graphics-jvmstubs` + `navigation-compose-jvmstubs`。
- 🔴 **CMP 窗口 dp == AWT 单位 1:1**；尺寸必须在 `rememberWindowState` **之前**定死。

## 改版本要动 4 处（漏一处就红）

1. `app/build.gradle.kts` 的 `versionCode` / `versionName`（**权威**）
2. `shared/src/desktopMain/.../PlatformEnv.desktop.kt` 的 `DESKTOP_VERSION_NAME` / `DESKTOP_VERSION_CODE`
3. `desktop/build.gradle.kts` 的 `arcoVersionName`
4. **断言**：`shared/src/desktopTest/.../DesktopPlatformEnvTest.kt`（漏改这里测试必红）

当前基线：**1.0.4 / versionCode 58**（2026-11-04 强制更新基线；桌面与 Android 同号）。

## 交付

- 🔴 交付落点（用户 2026-10-25 口径，取代旧「各拷到 Arco-Windows\」）：
  日期化 zip（`greenZip/*.zip`）→ **`C:\Users\oscur\Desktop\`（桌面根）**；
  解包目录内容（`compose/binaries/main/app/Arco/` 的 Arco.exe/app/runtime）→ **`C:\Users\oscur\Desktop\Arco-Windows\Arco\`**（固定一份，替换前先停该目录下运行中的进程）；
  APK → **`C:\Users\oscur\Desktop\Arco-Windows\`**。
- 🔴 **启动**用 `Start-Process -FilePath <exe> -WorkingDirectory <dir>`（`cmd //c start` 静默无效）；**判新版看进程 Path，不看窗口标题**。
- 数据目录 `%APPDATA%\Arco`；凭据 DPAPI fail-fast；`device_id` 与 Android 逐字一致。

## 签名现状

- **Android**：已签名（apk）。
- **Windows**：**无代码签名** ⇒ SmartScreen 首跑弹「未知发布者」，且无法防篡改 ⇒ **每次发版必附 SHA-256**。
  未签名的 20 个可执行文件全部可溯（本工程 + JetBrains skiko + 本机 JDK jlink 提取，上游历来不签），**不是可疑二进制**。OV 签名 = 待办，流程见 `ARCO-发版与分发标准流程.md`。

## 更新清单签名（2026-10-19 落地）

- 算法 **ECDSA P-256 / SHA-256（DER）**。**不用 Ed25519**：minSdk 24 平台 JCA 没有该算法（API 29–32 也不可靠），验签失败会退化成「永远查不到更新」。
- 清单 + **分离的 `.sig`** 文件（四镜像对同一 JSON 的空白/字段序不保证一致，签名塞进 JSON 必然验不过）。
- 内置公钥 `ArcoConstants.UPDATE_PUBKEYS`（keyId → DER SPKI base64），`keyId` 与命中公钥**交叉校验**。
- 🔴 **验签失败禁止降级**：清单在但签名缺失/不对 ⇒ 直接 `NoSource`，不回落到未签名的 GitHub Releases 路径（否则「打挂四个镜像即可绕过验签」）。纯网络故障才允许回落。
- 发版侧签名工具：`.agent_work/SignUpdateManifest.java`（JDK 单文件启动，零依赖）。
  🔴 私钥必须是 **PKCS#8**（`BEGIN PRIVATE KEY`）；SEC1（`BEGIN EC PRIVATE KEY`）Java 解不开，需先 `openssl pkcs8 -topk8 -nocrypt` 转换。
