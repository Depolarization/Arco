package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.coroutines.flow.Flow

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

    // peer 资料补源的判据：只要主键集合，别把整表资料读进内存。
    @Query("SELECT gameUid FROM profiles")
    suspend fun uidList(): List<String>

    // 首页个人信息卡：与 level_stats 同一口径，返回单行 List 而非可空 Flow（Room 的可空 Flow 支持不作依赖假设）。
    @Query("SELECT * FROM profiles WHERE gameUid = :gameUid LIMIT 1")
    fun observeOne(gameUid: String): Flow<List<ProfileEntity>>
}
