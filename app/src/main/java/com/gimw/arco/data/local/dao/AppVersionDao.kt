package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.AppVersionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AppVersionDao {
    @Query("SELECT * FROM app_version WHERE id = 1")
    fun observe(): Flow<AppVersionEntity?>

    @Query("SELECT * FROM app_version WHERE id = 1")
    suspend fun get(): AppVersionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(row: AppVersionEntity)
}
