package com.gimw.arco.platform

/**
 * 平台日志契约（W3b 平台边界）：共享层（jvmSharedMain）通过它打日志，杜绝 `android.util.Log` 泄漏进共享源集。
 *
 * 🔴 android actual **必须**走 `android.util.Log`：真机冒烟测试靠 logcat 取证（AuthManager/QrLoginSession 的
 * 关键路径日志是「换票成功 vs 根本没调用」的唯一区分手段）。desktop actual 用 stdout（W7 可换 JUL）。
 *
 * 签名与 `android.util.Log` 的 (tag, msg) 形态对齐；工程内所有既有用法均为两参调用。
 */
expect object ArcoLog {
    fun d(tag: String, msg: String)
    fun i(tag: String, msg: String)
    fun w(tag: String, msg: String)
    fun e(tag: String, msg: String)

    /** 带异常的重载（SyncOrchestrator 的 `Log.w(TAG, msg, e)` best-effort 信号）。 */
    fun w(tag: String, msg: String, throwable: Throwable?)
}
