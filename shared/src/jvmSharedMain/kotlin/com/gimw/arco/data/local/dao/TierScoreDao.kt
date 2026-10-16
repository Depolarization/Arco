package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.TierScoreEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TierScoreDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<TierScoreEntity>)

    @Query("SELECT * FROM tier_scores WHERE gameUid = :gameUid ORDER BY computedAtMs DESC")
    fun observeForGame(gameUid: String): Flow<List<TierScoreEntity>>

    @Query("SELECT * FROM tier_scores WHERE gameUid = :gameUid AND seasonKey = :seasonKey")
    suspend fun get(gameUid: String, seasonKey: String): TierScoreEntity?
}
