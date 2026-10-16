package com.gimw.arco.platform

/** desktop actual：stdout 占位（W7 视需要换 JUL/文件日志）。 */
actual object ArcoLog {
    actual fun d(tag: String, msg: String) { println("D/$tag: $msg") }
    actual fun i(tag: String, msg: String) { println("I/$tag: $msg") }
    actual fun w(tag: String, msg: String) { println("W/$tag: $msg") }
    actual fun e(tag: String, msg: String) { println("E/$tag: $msg") }
    actual fun w(tag: String, msg: String, throwable: Throwable?) {
        println("W/$tag: $msg${throwable?.let { " | $it" } ?: ""}")
    }
}
