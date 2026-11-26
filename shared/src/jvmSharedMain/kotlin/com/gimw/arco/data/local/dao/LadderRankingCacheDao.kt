package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.gimw.arco.data.local.entity.LadderRankingCacheEntity

@Dao
interface LadderRankingCacheDao {

    @Query("DELETE FROM ladder_ranking_cache")
    suspend fun deleteAll()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rows: List<LadderRankingCacheEntity>)

    /** 只保留最近一次成功拉榜；空榜也清空全部旧快照。 */
    @Transaction
    suspend fun replaceSnapshot(rows: List<LadderRankingCacheEntity>) {
        deleteAll()
        insertAll(rows)
    }

    @Query("SELECT score FROM ladder_ranking_cache WHERE gameUid = :gameUid LIMIT 1")
    suspend fun scoreOf(gameUid: String): Long?
}
