package com.gimw.arco.data.keepalive

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException

class KeepAliveWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        try {
            KeepAliveRunner.run {
                SyncOrchestrator.get(applicationContext).sync(force = false, onCloudRestore = null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            ArcoLog.w("ArcoKeepAlive", "keepalive failed")
        }
        return Result.success()
    }
}
