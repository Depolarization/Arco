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

    @Query("SELECT COUNT(*) FROM matches WHERE gameUid = :gameUid")
    suspend fun count(gameUid: String): Int

    // 段位重算：该账号全部的局，simulate 内部按赛季窗口过滤（T11c 派单 §4）
    @Query("SELECT * FROM matches WHERE gameUid = :gameUid ORDER BY playAt ASC")
    suspend fun listForGame(gameUid: String): List<MatchEntity>

    // 段位页「最长连胜」：上一条查询的 Flow 版（本地只读，进 tab 不联网）
    @Query("SELECT * FROM matches WHERE gameUid = :gameUid ORDER BY playAt ASC")
    fun observeForGame(gameUid: String): Flow<List<MatchEntity>>

    // 首页窗口条：闭区间 [fromSec, toSec]（TimeWindow 已按 Asia/Shanghai 折算到当日 00:00:00 ~ 23:59:59）
    @Query("SELECT * FROM matches WHERE gameUid=:gameUid AND playAt BETWEEN :fromSec AND :toSec ORDER BY playAt DESC")
    fun observeWindow(gameUid: String, fromSec: Long, toSec: Long): Flow<List<MatchEntity>>

    // 「全部」预设的下界 + 两种空态的判据（MIN 为 null ⇒ 该账号本地 0 条）
    @Query("SELECT MIN(playAt) FROM matches WHERE gameUid=:gameUid")
    fun observeEarliest(gameUid: String): Flow<Long?>

    /** 该账号本机最新的对局时刻(epoch 秒);无数据 ⇒ null。用于云下行水位。 */
    @Query("SELECT MAX(playAt) FROM matches WHERE gameUid = :gameUid")
    suspend fun maxPlayAt(gameUid: String): Long?

    /** 该账号本机最新的对局时刻(epoch 秒);无数据 ⇒ null。用于云下行水位。 */
    @Query("SELECT MAX(playAt) FROM matches WHERE gameUid = :gameUid")
    suspend fun maxPlayAt(gameUid: String): Long?

    // 逐局记录页：所有人的局（自己 + 同玩 peer），倒序
    @Query("SELECT * FROM matches ORDER BY playAt DESC")
    fun observeAll(): Flow<List<MatchEntity>>

    @Query("UPDATE matches SET cloudSynced=1 WHERE gameUid=:g AND playAt IN (:playAts)")
    suspend fun markCloudSynced(g: String, playAts: List<Long>)

    // 云端补推：PG 通道上线前的存量局 cloudSynced=0，需要回填（不能只推本次新增）
    @Query("SELECT * FROM matches WHERE gameUid=:g AND cloudSynced=0 ORDER BY playAt ASC")
    suspend fun pendingCloud(g: String): List<MatchEntity>

    // F1 串号副本自愈：整账号清除后由本轮同步重拉真数据（判据见 ReplicaMatchRepairPolicy）
    @Query("DELETE FROM matches WHERE gameUid=:gameUid")
    suspend fun deleteForGame(gameUid: String): Int

    // R11：「永不」档清洗——删本机全部账号之外的同玩者行（幂等：无匹配 ⇒ 0）。
    // 与 about_cloud_note_body 文案对齐：选「永不」⇒ 同玩者查询一并关闭，历史残留一并清除。
    @Query("DELETE FROM matches WHERE gameUid NOT IN (:selfUids)")
    suspend fun deletePeerRows(selfUids: List<String>): Int
}
