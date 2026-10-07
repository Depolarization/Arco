package com.gimw.arco.data.sync

sealed interface SyncOutcome {
    data object Throttled : SyncOutcome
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
