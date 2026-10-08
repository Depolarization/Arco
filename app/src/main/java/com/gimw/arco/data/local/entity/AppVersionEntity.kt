package com.gimw.arco.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "app_version")
data class AppVersionEntity(
    @PrimaryKey val id: Int = 1,
    val currentVersionName: String,
    val currentVersionCode: Int,
    val latestVersionName: String?,
    val latestVersionCode: Int?,
    val releaseNotes: String?,
    val linksJson: String?,
    val checkedAtMs: Long,
)
