package com.gimw.arco.data.local.entity

import androidx.room.Entity

/** 端外天梯榜单的本地缓存；整赛季覆盖写，供逐局记录零网络查分。 */
@Entity(tableName = "ladder_ranking_cache", primaryKeys = ["seasonKey", "gameUid"])
data class LadderRankingCacheEntity(
    val seasonKey: String,
    val gameUid: String,
    val score: Long,
    val fetchedAt: Long,
)
