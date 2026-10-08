package com.gimw.arco.data.keepalive

import com.gimw.arco.data.sync.SyncOutcome
import kotlinx.coroutines.CancellationException

internal object KeepAliveRunner {

    suspend fun run(sync: suspend () -> SyncOutcome) {
        try {
            sync()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }
}
