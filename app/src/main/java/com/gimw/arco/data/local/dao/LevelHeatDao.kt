package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.gimw.arco.data.local.entity.LevelHeatEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LevelHeatDao {

    @Upsert
    suspend fun upsert(rows: List<LevelHeatEntity>)

    @Query("SELECT * FROM level_heat ORDER BY sampledDay ASC")
    fun observeSeries(): Flow<List<LevelHeatEntity>>
}
