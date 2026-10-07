package com.gimw.arco.data.local.entity

import androidx.room.Entity

@Entity(tableName = "sync_state", primaryKeys = ["gameUid", "levelId"])
data class SyncStateEntity(
    val gameUid: String,
    val levelId: String,
    val lastSuccessAt: Long?,
    val lastAttemptAt: Long?,
    val lastRetcode: Long?,
    val lastErrorMsg: String?,
    val oldestAgeDays: Double?,
    val rowsLastSync: Int?,
)
