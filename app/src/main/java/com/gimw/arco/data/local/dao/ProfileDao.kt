package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.ProfileEntity

@Dao
interface ProfileDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)

    @Query("SELECT * FROM profiles WHERE gameUid = :gameUid")
    suspend fun get(gameUid: String): ProfileEntity?

    @Query("SELECT * FROM profiles")
    suspend fun getAll(): List<ProfileEntity>
}
