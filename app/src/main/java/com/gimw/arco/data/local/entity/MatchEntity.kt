package com.gimw.arco.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "matches",
    primaryKeys = ["gameUid", "levelId", "playAt"],
    indices = [Index("gameUid", "levelId", "playAt")]
)
data class MatchEntity(
    val gameUid: String,
    val levelId: String,
    val playAt: Long,
    val kill: Int?,
    val death: Int?,
    val assist: Int?,
    val result: String?,
    val resultRaw: Int?,
    val rawKv: String,
    val schemaVersion: Int,
    val syncedAt: Long,
    val cloudSynced: Boolean,
)
