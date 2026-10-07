package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity

class NoopCloudGateway : CloudGateway {
    override suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
    ): CloudUploadResult = CloudUploadResult(ok = true, uploadedMatches = 0)

    override suspend fun downloadCloudData(gameUid: String): CloudSnapshot = CloudSnapshot.DISABLED
}
