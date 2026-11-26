package com.gimw.arco.data.keepalive

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.platform.ArcoLog
import kotlinx.coroutines.CancellationException

/**
 * 每日保活：对**执行时刻的活跃账号**跑一轮轻同步。
 *
 * ⚠️ 已知取舍（2026-10-25 审计 B2，用户裁决接受）：只保活活跃账号——非活跃账号在停留期间
 * 无官方拉取、无上行，其凭据无人使用也**无人验证**，直到切回才发现是否过期；
 * 云 JWT 不落盘、按需从盘上凭据现换 ⇒ 不存在「票过期无人续」问题，切回该号即自动补拉。
 * 多账号轮转保活不在本期范围。
 */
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
