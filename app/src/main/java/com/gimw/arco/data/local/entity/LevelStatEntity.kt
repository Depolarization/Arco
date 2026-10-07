package com.gimw.arco.data.local.entity

import androidx.room.Entity
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "level_stats", primaryKeys = ["gameUid", "levelId", "capturedAt"])
data class LevelStatEntity(
    val gameUid: String,
    val levelId: String,
    val capturedAt: Long,
    val totalPlaySeconds: Long?,
    val lastPlayAt: Long?,
    val officialTotalMatches: Long?,
    val isFavorited: Boolean?,
)
