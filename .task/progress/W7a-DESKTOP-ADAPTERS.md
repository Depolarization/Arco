# W7a-DESKTOP-ADAPTERS ｜ 状态：done

## 结论
`desktopMain` 7 处占位（+ 装配所需的 CloudResultStore）全部换成真实后端实现，业务逻辑零改动，`:desktop`/`:shared`/`:app` 全绿。

## Commit
- `3e01919` PlatformEnv/ArcoLog/DB 路径
- `885d3e9` CredentialStore(DPAPI)/DeviceIdProvider/CloudResultStore + build 依赖
- `acbcfa4` SyncOrchestrator/PeerRepository 装配 + QrAlbum 编码
- （本 commit）桌面单测 + 探针

## 实际版本
`net.java.dev.jna:jna-platform:5.19.1`、`com.google.zxing:core:3.5.3`（与 :app 同版本，无新增版本轴）。

## 版本号取值（裁决③）
DesktopPlatformEnv 用常量 `DESKTOP_VERSION_NAME="1.0.0"` / `DESKTOP_VERSION_CODE=3`，值取自 `:app/build.gradle.kts` 的 defaultConfig。**改版本同步两处**：① :app defaultConfig；② PlatformEnv.desktop.kt 顶部两常量（桌面走 release 基线，不带 Android 的 `-debug` 后缀）。

## 门槛①–⑦
- ① `:shared:compileKotlinDesktop` ✅
- ② `:shared:compileDebugKotlinAndroid` ✅
- ③ `:app:assembleDebug` ✅（零回归）
- ④ `:app:testDebugUnitTest`=51 + `:shared:testDebugUnitTest`=306 = **357 守恒**，0 failures/0 errors
- ⑤ `:desktop:compileKotlin` ✅；`:shared:desktopTest` ✅。新增桌面单测：PlatformEnv 路径拼接/version/openUrl 不抛；DeviceId 生成规则与 Android 逐字一致(纯函数对照)+形态+跨实例持久化；CredentialStore DPAPI **密文往返**(盘上非明文+load 得回原值)+非破坏性 clearUgcToken+损坏密文 fail-fast
- ⑥ `grep NotImplementedError desktopMain` 仅剩 3 项，全部 W7b：`BackupFileIo.desktop`(读/写 2)、`BackupRepository.readAllLevelStatsRows`(1)——桌面备份导出/导入(FileDialog)整链归 W7b
- ⑦ jvmSharedMain + commonMain `import android.` = **0** ✅

## 人工复测项（本机无法自动化）
1. **DPAPI 跨 Windows 用户解密失败**：换账户后读同一 `credential.bin` 应解密抛错、不得假装未登录（需两个 Windows 账户，TR-7.2②）。
2. **openUrl 真跳浏览器** / **toast 窗口内提示**：headless 测试 JVM 无法验证；toast 现为 ArcoLog 最小实现，W7c 接共享 Snackbar。
3. **二维码出图**：ZXing→skia→ImageBitmap 的 skiko 原生库在纯单测 JVM 里加载失败(故未加运行时单测)；由 `:desktop` 真机运行时验证（编码逻辑编译期已过）。

## 语义备注
- 桌面 CredentialStore「密文落盘/绑定当前用户/跨用户解不开」对齐 Android Keystore；刻意与 Android「解密失败静默降级未登录」**不同**：桌面整文件损坏/跨用户一律 fail-fast 抛出。
- 桌面各 Any? 工厂忽略 context，内部先 `ArcoRuntime.install(DesktopPlatformEnv())` 再派生路径；device_id 文件 = `<filesDir>/device_id`。
