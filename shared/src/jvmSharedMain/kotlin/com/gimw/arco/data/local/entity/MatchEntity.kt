package com.gimw.arco.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import kotlinx.serialization.Serializable

@Serializable
@Entity(
    tableName = "matches",
    primaryKeys = ["gameUid", "playAt"],
    indices = [Index("gameUid", "playAt")]
)
data class MatchEntity(
    val gameUid: String,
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
