package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.PlayProbeEntity

@Dao
interface PlayProbeDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: PlayProbeEntity)

    @Query("SELECT * FROM play_probe WHERE gameUid = :gameUid AND levelId = :levelId")
    suspend fun get(gameUid: String, levelId: String): PlayProbeEntity?
}
