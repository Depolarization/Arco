package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.MatchEntity

@Dao
interface MatchDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(matches: List<MatchEntity>): List<Long>

    @Query("SELECT COUNT(*) FROM matches WHERE gameUid = :gameUid AND levelId = :levelId")
    suspend fun count(gameUid: String, levelId: String): Int

    @Query("SELECT * FROM matches WHERE gameUid = :gameUid AND levelId = :levelId ORDER BY playAt ASC")
    suspend fun getByLevel(gameUid: String, levelId: String): List<MatchEntity>
}
