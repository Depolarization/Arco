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

    // 🔴 peer 资料只有昵称/缩略头像：必须 IGNORE，不能用 upsert(REPLACE)——否则覆盖本机自己的 avatar_full_key
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(profiles: List<ProfileEntity>)

    @Query("SELECT * FROM profiles WHERE gameUid = :gameUid")
    suspend fun get(gameUid: String): ProfileEntity?

    @Query("SELECT * FROM profiles")
    suspend fun getAll(): List<ProfileEntity>
}
