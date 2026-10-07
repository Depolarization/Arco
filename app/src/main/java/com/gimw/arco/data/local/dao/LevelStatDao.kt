package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.LevelStatEntity

@Dao
interface LevelStatDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(stat: LevelStatEntity)

    @Query("SELECT * FROM level_stats WHERE gameUid = :gameUid AND levelId = :levelId ORDER BY capturedAt DESC LIMIT 1")
    suspend fun latest(gameUid: String, levelId: String): LevelStatEntity?
}
