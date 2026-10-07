package com.gimw.arco.data.local.entity

import androidx.room.Entity

@Entity(tableName = "sync_log", primaryKeys = ["id"])
data class SyncLogEntity(
    val id: String,
    val gameUid: String,
    val levelId: String,
    val startedAt: Long,
    val durationMs: Long,
    val rowsFetched: Int,
    val rowsInserted: Int,
    val oldestAgeDays: Double?,
    val retcode: Long?,
    val ok: Boolean,
    val schemaVersion: Int,
)
