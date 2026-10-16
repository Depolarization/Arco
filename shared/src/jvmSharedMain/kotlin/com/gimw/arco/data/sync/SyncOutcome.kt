package com.gimw.arco.data.sync

sealed interface SyncOutcome {
    data object Throttled : SyncOutcome
    // 两段式探测判「无变化」：已是最新，本次跳过全量（数据文档 §10.2）。
    // 与 Throttled 同级的正常空闲结果——🔴 任何调用方都不许把它映射成 Failed。
    data object UpToDate : SyncOutcome
    data class Success(
        val rowsFetched: Int,
        val rowsInserted: Int,
        val oldestAgeDays: Double?,
        val finishedAtMs: Long,
    ) : SyncOutcome
    data class RetryableFailure(val message: String, val retcode: Long?) : SyncOutcome
    data object ReloginRequired : SyncOutcome
    data class DataFormatFailure(val message: String) : SyncOutcome
}
