package com.gimw.arco.data.keepalive

import com.gimw.arco.data.sync.SyncOutcome
import kotlinx.coroutines.CancellationException

// 🔴 W3c：仅依赖 SyncOutcome，迁 jvmSharedMain 供桌面复用。internal→public：调用者 KeepAliveWorker
//    在 :app（跨模块），internal 不可见；行为不变。
object KeepAliveRunner {

    suspend fun run(sync: suspend () -> SyncOutcome) {
        try {
            sync()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }
}
