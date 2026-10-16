package com.gimw.arco.platform

import android.util.Log

/** android actual：🔴 走 `android.util.Log`（真机冒烟靠 logcat 取证）。 */
actual object ArcoLog {
    actual fun d(tag: String, msg: String) { Log.d(tag, msg) }
    actual fun i(tag: String, msg: String) { Log.i(tag, msg) }
    actual fun w(tag: String, msg: String) { Log.w(tag, msg) }
    actual fun e(tag: String, msg: String) { Log.e(tag, msg) }
    actual fun w(tag: String, msg: String, throwable: Throwable?) { Log.w(tag, msg, throwable) }
}
