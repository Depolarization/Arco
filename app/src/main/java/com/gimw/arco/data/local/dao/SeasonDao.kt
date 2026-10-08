package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.SeasonEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SeasonDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSeason(season: SeasonEntity)

    @Query("SELECT * FROM seasons WHERE seasonKey = :seasonKey")
    suspend fun getByKey(seasonKey: String): SeasonEntity?

    @Query("SELECT * FROM seasons ORDER BY capturedAt DESC")
    fun observeAll(): Flow<List<SeasonEntity>>

    @Query("SELECT * FROM seasons")
    suspend fun listAll(): List<SeasonEntity>
}
