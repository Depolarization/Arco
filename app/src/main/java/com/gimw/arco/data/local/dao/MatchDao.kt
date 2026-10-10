package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.MatchEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MatchDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(matches: List<MatchEntity>): List<Long>

    @Query("SELECT COUNT(*) FROM matches WHERE gameUid = :gameUid AND levelId = :levelId")
    suspend fun count(gameUid: String, levelId: String): Int

    @Query("SELECT * FROM matches WHERE gameUid = :gameUid AND levelId = :levelId ORDER BY playAt ASC")
    suspend fun getByLevel(gameUid: String, levelId: String): List<MatchEntity>

    // 段位重算：该账号全部关卡的局（不限 levelId），simulate 内部按赛季窗口过滤（T11c 派单 §4）
    @Query("SELECT * FROM matches WHERE gameUid = :gameUid ORDER BY playAt ASC")
    suspend fun listForGame(gameUid: String): List<MatchEntity>

    // 段位页「最长连胜」：上一条查询的 Flow 版（本地只读，进 tab 不联网）
    @Query("SELECT * FROM matches WHERE gameUid = :gameUid ORDER BY playAt ASC")
    fun observeForGame(gameUid: String): Flow<List<MatchEntity>>

    // 首页窗口条：闭区间 [fromSec, toSec]（TimeWindow 已按 Asia/Shanghai 折算到当日 00:00:00 ~ 23:59:59）
    @Query("SELECT * FROM matches WHERE gameUid=:gameUid AND levelId=:levelId AND playAt BETWEEN :fromSec AND :toSec ORDER BY playAt DESC")
    fun observeWindow(gameUid: String, levelId: String, fromSec: Long, toSec: Long): Flow<List<MatchEntity>>

    // 「全部」预设的下界 + 两种空态的判据（MIN 为 null ⇒ 该 uid+关卡本地 0 条）
    @Query("SELECT MIN(playAt) FROM matches WHERE gameUid=:gameUid AND levelId=:levelId")
    fun observeEarliest(gameUid: String, levelId: String): Flow<Long?>

    // 逐局记录页：本关卡所有人的局（自己 + 同玩 peer），倒序
    @Query("SELECT * FROM matches WHERE levelId=:levelId ORDER BY playAt DESC")
    fun observeAllForLevel(levelId: String): Flow<List<MatchEntity>>

    @Query("UPDATE matches SET cloudSynced=1 WHERE gameUid=:g AND levelId=:l AND playAt IN (:playAts)")
    suspend fun markCloudSynced(g: String, l: String, playAts: List<Long>)

    // 云端补推：PG 通道上线前的存量局 cloudSynced=0，需要回填（不能只推本次新增）
    @Query("SELECT * FROM matches WHERE gameUid=:g AND levelId=:l AND cloudSynced=0 ORDER BY playAt ASC")
    suspend fun pendingCloud(g: String, l: String): List<MatchEntity>
}
