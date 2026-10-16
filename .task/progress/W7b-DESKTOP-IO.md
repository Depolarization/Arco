# W7b-DESKTOP-IO ｜ 状态：done

## 结论
`desktopMain` 三处 `NotImplementedError` 全部实装 ⇒ **剩余 0 处**。容器格式仍是 jvmSharedMain 单一 `BackupCodec`；Android 侧唯一改动是 `readAllLevelStatsRows` 加 `suspend` 修饰符（游标代码逐字未动）。

## Commits
- `6bd685f` level_stats 全表读（Room KMP `useReaderConnection` + `usePrepared`）
- `2fc8c9d` 备份导出/导入（AWT FileDialog）+ 容器格式举证单测
- `cbe0447` 远程头像真加载（OkHttp+skia）+ 边界单测 + desktopTest skiko 原生栈
- （本 commit）探针

## 门槛①–⑧
| # | 实测 |
|---|---|
| ① | `:shared:compileKotlinDesktop` + `:shared:compileDebugKotlinAndroid` ✅ |
| ② | `:desktop:compileKotlin` ✅ |
| ③ | `:app:assembleDebug` ✅ |
| ④ | app **51/0/0/0** + shared(android) **306/0/0/0** ⇒ **357 守恒**；shared(desktop) **329/0/0/0**（316→329，+13 新测）全 skipped=0 |
| ⑤ | `grep NotImplementedError shared/src/desktopMain` = **0** |
| ⑥ | 见下「容器举证」 |
| ⑦ | `jvmSharedMain`+`commonMain` `import android.` = **0** |
| ⑧ | 头像 6 条单测：不可达/500/空体/peek-miss/负结果不入缓存 ⇒ null 不抛；**成功解码也真跑通**（8×6 PNG → ImageBitmap + 二次命中缓存） |

## 容器格式举证（⑥）
- grep：`BackupCodec` 的**代码**引用全项目只有两处 ⇒ `jvmSharedMain/BackupRepository.kt:78`（encode）与 `:87`（decode）；`androidMain` 与 `desktopMain` 的 transfer actual 均**零代码引用**（desktopMain 只有注释提及）⇒ 两端共用同一份格式实现，没有第二套。桌面 `writeBackupBytes`/`readBackupBytes` 只做 `File.writeBytes/readBytes` 字节搬运，`grep Cipher|Base64|kotlinx.serialization|Json|MessageDigest|SecureRandom` desktop transfer actual = 0 命中。
- 桌面单测 `exportedContainerHeaderAndSchemaMatchAndroidCodec`：产物前 8 字节 == `"ARCOBK01"` == `BackupCodec.MAGIC`、`schema == SCHEMA_CURRENT(1)`、`decode` 回原 payload；`codecRoundTripIsLossless` 断言编→解无损。
- 桌面全链单测 `exportInspectMergeRunsThroughDesktopSeams`：导出→读回→事务合并（同机 IGNORE 0 新增、外来 uid 3 行新增、二次归 0）。

## 取消/失败语义
`FileDialog` 取消 ⇒ `directory/file` 为 null ⇒ `backupHandleOf` 返回 null ⇒ **不调 onPicked**（既不报错也不静默成功，与 Android `uri==null` 同）；选择器本身不可用（无 AWT）记 `ArcoLog.w` 后同样返回 null。规则半边有单测（`cancelledDialogYieldsNullHandleNotError`）。

## 新增依赖举证
`desktopTest` 加 `compose.desktop.currentOs`（**测试源集 only，不进产物**）：原先 `:shared:desktopTest` 只有 `skiko-awt`（Java 层）、缺 `skiko-awt-runtime-windows-x64` ⇒ 任何 `Image.makeFromEncoded` 抛 `ExceptionInInitializerError`（W7a 二维码出图因此只能人工复测）。同一 artifact 已在本机 `:desktop` 运行时 classpath 上（`--offline` 实测可解析，版本由 CMP 插件管 ⇒ 不新增版本轴）。**收益**：解码成功路径从「无法验证」变成「单测真跑」。

## 剩余桌面占位（非 NotImplementedError，本单范围外，请主代理裁定归属）
1. `copyBackupForShare` = null、`rememberBackupShare` = no-op：桌面「分享」无对等语义（Android = FileProvider+ACTION_SEND）。导出文件本身已在用户所选路径 ⇒ 建议 W7c 桌面壳决定「打开所在目录/另存」呈现方式。
2. `QrAlbum.desktop` 的 `saveQrImageToAlbum`/`deleteSavedQrImage` 仍静默 no-op：W7a 文件注释写「归 W7b」，但本单派单只列 3 项 ⇒ **归属冲突待裁定**（登录落盘在桌面是否必要，建议 W7c 与二维码显示一并处理）。

## 人工复测清单（本机不可自动化）
1. **真点对话框**：`:desktop` 里点导出/导入，确认 Windows 原生保存框弹出、默认名 `arco-backup-*.arco`、**取消后什么都没发生**（无错误提示、无成功 Snackbar）。无头/CI 无法点窗口 ⇒ 只验了取消规则的纯函数半边。
2. **TR-7.3 互导**：桌面导出 → Android 导入、Android 导出 → 桌面导入各真跑一次（本单只给了「同一份 codec + 头/版本字段断言」的代码级举证，端到端双端各导一次仍需人工）。
3. **头像出图目视**：桌面壳接上 ArcoAvatar 后（W7c）确认缩略图真的显示、断网时回落占位图不崩。当前 `:desktop` 只有 scaffold 文本，头像组件在桌面运行时**尚不可达**；skia 解码本身已用同一运行时 classpath 单独验过（`SKIA_DECODE_OK 1x1`）+ desktopTest 真跑。
4. 头像磁盘缓存落在 `%APPDATA%\Arco\avatar_http_cache`（单测也会写这里，属预期）。
5. 未跑 `:app:minifyReleaseWithR8`（本单门槛未要求；Android 侧仅改了一个修饰符，无新引用）。

## 语义备注
- `readAllLevelStatsRows` 桌面实现逐字照抄 Android：同一条 `SELECT * FROM level_stats`、按**列名**取值（缺列抛 `IllegalStateException` ≈ `getColumnIndexOrThrow`）、`isNull` 判空、`isFavorited` 按「整数非 0 ⇒ true」。用 `useReaderConnection`（对应 Android `readableDatabase`）。
- 头像超时：connect 5s / read 10s；协程取消 ⇒ `call.cancel()`。缓存键 = `cacheKey`（= thumbKey，与 Android `diskCacheKey` 同源）。

---

## ✅ 主代理独立终验（2026-10-16 23:1x）

**复跑**：`:shared:compileKotlinDesktop :shared:compileDebugKotlinAndroid :desktop:compileKotlin :app:assembleDebug :app:testDebugUnitTest :shared:desktopTest :shared:testDebugUnitTest`

| 门槛 | 主代理实测 |
|---|---|
| ①②③ 编译 | ✅ 全 BUILD SUCCESSFUL |
| ④ 三套测试 | ✅ app **51/0/0**、shared desktop **329/0/0**（316→329，**+13 桌�面新测**）、shared android **306/0/0**；**守恒 51+306 = 357** |
| ⑤ `NotImplementedError` in desktopMain | ✅ **0**（三处占位全清空） |
| ⑦ 平台泄漏 | ✅ `jvmSharedMain`+`commonMain` `import android.` = **0** |
| 附加 Android 侧回归 | ✅ `git diff app/src/main` = **空**（Android 零改动） |

**🔴 头像成功解码真跑举证**：`DesktopAvatarLoadTest` 6 条全跑，含 **`validPngDecodesToBitmapAndIsCached`**（成功解码 + 二次命中缓存）与 `failureIsNotCached`。
⇒ 子代理给 `:shared:desktopTest` 补 `compose.desktop.currentOs`（测试源集 only）拿到 skiko 原生库，**把 W7a 只能人工复测的「QR 出图/图片解码」变成了可单测**——这是实打实的进步。

**主代理对两处 no-op 的归属裁定（已写入 W7c 派单）**：
1. **备份「分享」**（`copyBackupForShare`=null / `rememberBackupShare`=no-op）⇒ 桌面**没有** FileProvider+ACTION_SEND 对等物，且导出文件已在用户所选路径 ⇒ **桌面以「打开所在文件夹」替代**（`Desktop.getDesktop().open(父目录)`，失败给可读提示）。**Android 侧不动。**
2. **二维码存相册**（`QrAlbum.desktop` no-op）⇒ **手机相册语义，桌面无对等物** ⇒ **桌面隐藏「保存二维码到相册」动作**；`no-op` 实现保留（契约要能编译）。**Android 侧不动。**

**W7b 状态：done（主代理已终验）**

**📋 W7b 的人工复测项（并入人工复测清单）**：真点保存/导入对话框（含取消无反应）· **TR-7.3 双端互导**（本单只给到「同一份 codec + 头/版本字段断言」的**代码级**举证）· W7c 接壳后头像目视。
