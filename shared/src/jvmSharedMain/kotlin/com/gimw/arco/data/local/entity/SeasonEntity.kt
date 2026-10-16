package com.gimw.arco.data.local.entity

import androidx.room.Entity
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "seasons", primaryKeys = ["seasonKey"])
data class SeasonEntity(
    val seasonKey: String,
    val name: String,
    val versionLabel: String?,
    val prepStart: Long?,
    val prepEnd: Long?,
    val playStart: Long?,
    val playEnd: Long?,
    val showStart: Long?,
    val showEnd: Long?,
    val wholeStart: Long?,
    val wholeEnd: Long?,
    val annId: Long?,
    val source: String,
    val parsedBy: Int,
    val capturedAt: Long,
)
