package com.gimw.arco.data.local.entity

import androidx.room.Entity
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "profiles", primaryKeys = ["gameUid"])
data class ProfileEntity(
    val gameUid: String,
    val nickname: String?,
    val avatarType: Int?,
    val avatarFullKey: String?,
    val avatarThumbKey: String?,
    val fetchedAt: Long?,
)
