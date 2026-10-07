package com.gimw.arco.data.local

import android.content.Context
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.data.local.entity.SyncLogEntity
import com.gimw.arco.data.local.entity.SyncStateEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class LocalRepository(context: Context) {

    private val database = ArcoDatabase.getInstance(context)

    suspend fun appendMatches(matches: List<MatchEntity>): List<Long> = withContext(Dispatchers.IO) {
        database.matchDao().insertAll(matches)
    }

    suspend fun countMatches(gameUid: String, levelId: String): Int = withContext(Dispatchers.IO) {
        database.matchDao().count(gameUid, levelId)
    }

    suspend fun latestLevelStat(gameUid: String, levelId: String): LevelStatEntity? =
        withContext(Dispatchers.IO) {
            database.levelStatDao().latest(gameUid, levelId)
        }

    suspend fun upsertLevelStat(stat: LevelStatEntity) = withContext(Dispatchers.IO) {
        database.levelStatDao().insert(stat)
    }

    suspend fun upsertSeason(season: SeasonEntity) = withContext(Dispatchers.IO) {
        database.seasonDao().upsertSeason(season)
    }

    suspend fun upsertProfile(profile: ProfileEntity) = withContext(Dispatchers.IO) {
        database.profileDao().upsert(profile)
    }

    suspend fun getProfile(gameUid: String): ProfileEntity? = withContext(Dispatchers.IO) {
        database.profileDao().get(gameUid)
    }

    suspend fun listProfiles(): List<ProfileEntity> = withContext(Dispatchers.IO) {
        database.profileDao().getAll()
    }

    suspend fun upsertSyncState(state: SyncStateEntity) = withContext(Dispatchers.IO) {
        database.syncStateDao().upsert(state)
    }

    suspend fun getSyncState(gameUid: String, levelId: String): SyncStateEntity? =
        withContext(Dispatchers.IO) {
            database.syncStateDao().get(gameUid, levelId)
        }

    suspend fun appendSyncLog(log: SyncLogEntity) = withContext(Dispatchers.IO) {
        database.syncLogDao().insert(log)
        database.syncLogDao().trim(500)
    }
}
