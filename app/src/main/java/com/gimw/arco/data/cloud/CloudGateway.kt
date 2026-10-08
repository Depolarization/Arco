package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity

data class CloudUploadResult(
    val ok: Boolean,
    val uploadedMatches: Int = 0,
    val message: String? = null,
)

interface CloudGateway {
    suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
        seasons: List<SeasonEntity> = emptyList(),
    ): CloudUploadResult

    suspend fun downloadCloudData(gameUid: String): CloudSnapshot
}
