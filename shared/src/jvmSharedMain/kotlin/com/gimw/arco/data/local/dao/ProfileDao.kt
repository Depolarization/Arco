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

    /**
     * 🔴 逐局记录页同玩资料**必须走 Flow**,不能只靠一次性 [getAll]。
     * peer 资料是**异步补源**的(`PeerRepository.fetchAndStore`:先落 matches 云视图行,
     * 再逐个补 `creator/home_info` 落 profiles)。一次性快照有两处致命:
     *  1. 快照在补源完成前取的 ⇒ 该帧拿不到昵称;
     *  2. profiles 表不进 UI 订阅依赖 ⇒ 补源落库后界面**不重算** ⇒ 昵称永久停在 uid 兜底。
     * 用户实测「总有一些玩家的信息不显示」= 正是此机制。
     */
    @Query("SELECT * FROM profiles")
    fun observeAll(): Flow<List<ProfileEntity>>

    // peer 资料补源的判据：只要主键集合，别把整表资料读进内存。
    @Query("SELECT gameUid FROM profiles")
    suspend fun uidList(): List<String>

    /**
     * 「有可用资料」的 uid：nickname 非空。补源判据必须用这个而不是 [uidList]——
     * home_info 无 f4 时会产出 nickname=null 的残行（见 CreatorHomeInfo 兜底分支），
     * 用全量 uid 集合判「已补过」会把残行当已补 ⇒ 该 uid 永远不再问 home_info。
     */
    @Query("SELECT gameUid FROM profiles WHERE nickname IS NOT NULL")
    suspend fun uidsWithData(): List<String>

    // 首页个人信息卡：与 level_stats 同一口径，返回单行 List 而非可空 Flow（Room 的可空 Flow 支持不作依赖假设）。
    @Query("SELECT * FROM profiles WHERE gameUid = :gameUid LIMIT 1")
    fun observeOne(gameUid: String): Flow<List<ProfileEntity>>
}
