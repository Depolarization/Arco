package com.gimw.arco.platform

/**
 * 平台环境契约（W3b）：共享层需要的少量平台差异集中于此，避免 Context/Activity/桌面路径散落到 jvmSharedMain。
 *
 * 🔴 只用 String/Int 等纯类型表达平台信息（尤其 `dataStorePath` 返回绝对路径字符串而非 `java.io.File`），
 * 因为 commonMain 不可见 JVM 专属类型；真正建 DataStore（`java.io.File`）在 jvmSharedMain 完成。
 *
 * 本单仅 `dataStorePath` / `filesDirPath` 被共享层实际消费（settings/window/autostart 的 DataStore 落点）；
 * `versionName`/`versionCode`/`openUrl`/`toast` 为契约完整项，Android actual 已实现，桌面端在 W5（UI 迁入）
 * /W7（壳）接线，本单桌面 actual 仅需可编译。
 */
interface PlatformEnv {
    /** 平台标识："android" / "desktop"。 */
    val platformName: String

    /** 应用版本名（Android 取 PackageInfo.versionName，含 -debug 后缀）。 */
    val versionName: String

    /** 应用版本号（Android 取 PackageInfo.versionCode）。 */
    val versionCode: Int

    /**
     * 是否调试构建。🔴 只用于「日志是否落盘」这类开发期开关，不得参与任何业务分支。
     * Android 取 ApplicationInfo.FLAG_DEBUGGABLE；桌面取环境变量 ARCO_DEBUG=1
     * （jpackage 打包版从资源管理器启动时没有该变量 ⇒ false，即「正式版不落盘」）。
     */
    val isDebug: Boolean

    /** 应用私有 files 目录绝对路径。 */
    fun filesDirPath(): String

    /**
     * Preferences DataStore 目标文件的绝对路径。
     *
     * 🔴 Android actual 必须与既有 `preferencesDataStore(name=...)` 委托**逐字同路径**
     * （`<filesDir>/datastore/<name>`），否则老用户升级后读不到原设置 = 行为回归。
     */
    fun dataStorePath(name: String): String

    /**
     * 在系统浏览器/默认处理器打开链接（Android 侧 Intent ACTION_VIEW；UI 迁入后消费）。
     *
     * 🔴 返回是否成功拉起（W5c）：About/Update 弹窗的「没有浏览器」Snackbar 依赖这个信号，
     * 吞异常返回 Unit 会让该既有行为静默消失。桌面端 W7 前恒 false。
     */
    fun openUrl(url: String): Boolean

    /** 一次性提示（Android 侧 Toast；UI 迁入后消费）。 */
    fun toast(message: String)
}

/**
 * 平台环境的进程级持有者。由各平台壳在**最早**构造 DataStore 相关对象之前调用 [install]。
 *
 * 装配点：Android = `:app` 的 `ArcoApp.onCreate`（🔴 W5d 起这是唯一入口：AppGate 迁入共享层后 :app 不再向
 * 任何工厂传 Context，androidMain 的 `Any?` 容错工厂全靠这里记下的 applicationContext 兜底）；
 * 各 `Any?` 工厂若真收到 Context 也会顺手 install（幂等：只装首个）。桌面端在 W7 的启动入口安装。
 * 未装即取 [platform] 会 fail-fast，绝不静默走错路径。
 */
object ArcoRuntime {
    private var installed: PlatformEnv? = null

    val platform: PlatformEnv
        get() = installed ?: error(
            "PlatformEnv 未初始化：平台壳需在首次访问共享 DataStore 前调用 ArcoRuntime.install(...)",
        )

    val isInstalled: Boolean get() = installed != null

    fun install(env: PlatformEnv) {
        if (installed == null) installed = env
    }
}

/**
 * 单调时钟毫秒（墙钟回拨检测锚点）。
 *
 * 🔴 android actual **必须**仍用 `SystemClock.elapsedRealtime()`：已装机凭据里
 * `StoredCredential.updatedAtElapsedRealtime` 就是它的读数，换成别的时钟会让
 * [AuthManager.clockWentBackwards] 对历史数据误判（量级不同）= 回归。desktop actual 用进程单调源。
 */
expect fun elapsedRealtimeMillis(): Long
