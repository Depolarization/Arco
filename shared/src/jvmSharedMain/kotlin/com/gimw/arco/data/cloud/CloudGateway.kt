package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity

data class CloudUploadResult(
    val ok: Boolean,
    val uploadedMatches: Int = 0,
    val message: String? = null,
    val code: Long? = null,
)

/** 云端公开对局视图（arco_public_games）的一行：只有胜负与昵称/头像，无 K/D/A。 */
data class PublicGameRow(
    val playAt: Long,
    val gameUid: String,
    val resultRaw: Int?,
    val nickname: String?,
    val avatarType: Int?,
    val avatarThumbKey: String?,
)

data class PublicGamesResult(
    val ok: Boolean,
    val message: String? = null,
    val rows: List<PublicGameRow> = emptyList(),
) {
    companion object {
        val DISABLED = PublicGamesResult(false, CloudBaseGateway.MESSAGE_DISABLED)
    }
}

interface CloudGateway {
    suspend fun uploadNew(
        matches: List<MatchEntity>,
        levelStat: LevelStatEntity?,
        profile: ProfileEntity?,
        seasons: List<SeasonEntity> = emptyList(),
    ): CloudUploadResult

    suspend fun downloadCloudData(gameUid: String): CloudSnapshot

    /**
     * 增量下行：只拉 `play_at >= sincePlayAtSec` 的行；[sincePlayAtSec]=null ⇒ 全量。
     * 默认委托全量实现（换机/新账号本机无数据时上层传 null）；[CloudBaseGateway] 覆写为带水位过滤的真实现。
     */
    suspend fun downloadCloudData(gameUid: String, sincePlayAtSec: Long?): CloudSnapshot =
        downloadCloudData(gameUid)

    /** 用「自己的」gameUid 登录，拉 [fromSec, toSec] 内所有人的对局（闭区间，秒）。 */
    suspend fun fetchPublicGames(gameUid: String, fromSec: Long, toSec: Long): PublicGamesResult
}
