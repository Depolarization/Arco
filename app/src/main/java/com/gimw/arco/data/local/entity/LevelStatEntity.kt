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
    // full/info（数据文档 §5.1）：官方全历史累计场次 / 当前赛季剩余秒数；拉取失败保持 null。
    val officialPlayedCnt: Long? = null,
    val seasonLeftSeconds: Long? = null,
)
