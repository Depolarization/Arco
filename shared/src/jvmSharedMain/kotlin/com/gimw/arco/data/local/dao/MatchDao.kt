package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.MatchEntity
import kotlinx.coroutines.flow.Flow

/** 同玩统计结果行（Room 按列名映射；无共局行时 SUM 为 null 由 SQL COALESCE 兜 0）。 */
data class CoPlayStat(
    val played: Int,
    val teammate: Int,
)

@Dao
interface MatchDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(matches: List<MatchEntity>): List<Long>

    /**
     * 同玩统计（端外天梯玩家详情对话框，2026-10-28）：指定玩家与自己的同局数 + 其中同队数。
     * 纯本地库计算（play_at 精确对齐 join），**零服务器压力**；覆盖范围 = 本地已同步的历史
     * （peer 行来自 arco_public_games：记录页进入时全史补拉一次 + 按浏览天增量，2026-10-28 起）⇒ 对话框按此口径呈现。
     * 同队判定沿用可行性报告 §2：双方 result 同为 WIN/LOSE 且相等；FINISHED/UNFINISHED 不算同队。
     */
    @Query(
        "SELECT COUNT(*) AS played, " +
            "COALESCE(SUM(CASE WHEN p.result = s.result AND p.result IN ('WIN','LOSE') THEN 1 ELSE 0 END), 0) AS teammate " +
            "FROM matches p " +
            "JOIN matches s ON s.playAt = p.playAt AND s.gameUid = :selfUid " +
            "WHERE p.gameUid = :playerUid AND p.gameUid <> :selfUid"
    )
    suspend fun coPlayStat(playerUid: String, selfUid: String): CoPlayStat?

    /**
     * [coPlayStat] 的 Flow 版（2026-10-28）：peer 行由账号级补拉异步落库，
     * 对话框必须随 `matches` 写入自动重算，而不是打开时取一次快照。
     */
    @Query(
        "SELECT COUNT(*) AS played, " +
            "COALESCE(SUM(CASE WHEN p.result = s.result AND p.result IN ('WIN','LOSE') THEN 1 ELSE 0 END), 0) AS teammate " +
            "FROM matches p " +
            "JOIN matches s ON s.playAt = p.playAt AND s.gameUid = :selfUid " +
            "WHERE p.gameUid = :playerUid AND p.gameUid <> :selfUid"
    )
    fun observeCoPlayStat(playerUid: String, selfUid: String): Flow<CoPlayStat>

    @Query("SELECT COUNT(*) FROM matches WHERE gameUid = :gameUid")
    suspend fun count(gameUid: String): Int

    /**
     * **本人行**计数（`source <> 'peer'`；official 与 cloud 都算本人）。
     * 🔴 云恢复判据必须用它，不能用 [count]：本机曾被别的账号当作同玩者浏览过时，
     *    会先落一批 `source='peer'` 的占位行；若按 [count] 判「本机已有数据」，
     *    首次登录会退化成增量恢复 ⇒ 更早的云端历史永不回补（D-3）。
     */
    @Query("SELECT COUNT(*) FROM matches WHERE gameUid = :gameUid AND source <> 'peer'")
    suspend fun countOwnMatches(gameUid: String): Int

    /** 该账号本地最早一局时刻（epoch 秒）；无数据 ⇒ null。账号级全史补拉的下界。 */
    @Query("SELECT MIN(playAt) FROM matches WHERE gameUid = :gameUid")
    suspend fun earliestPlayAt(gameUid: String): Long?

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

    /**
     * 该账号本机可见的最新对局时刻(epoch 秒);无数据 ⇒ null。
     * 🔴 **不要用于云恢复水位**：同玩占位行（`source='peer'`）也会参与 MAX，会把水位顶到最新；
     *    云下行请用 [maxOwnPlayAt]。本方法保留给「本机可见」展示语义的调用方。
     */
    @Query("SELECT MAX(playAt) FROM matches WHERE gameUid = :gameUid")
    suspend fun maxPlayAt(gameUid: String): Long?

    /**
     * **本人行**最新对局时刻（epoch 秒）；无本人行 ⇒ null。
     * 🔴 云恢复「全量 vs 增量」与水位快照专用：peer 行不参与，避免首次登录被顶成增量（D-3）。
     */
    @Query("SELECT MAX(playAt) FROM matches WHERE gameUid = :gameUid AND source <> 'peer'")
    suspend fun maxOwnPlayAt(gameUid: String): Long?

    /**
     * [maxPlayAt] 的 Flow 版（2026-10-29 玩家信息对话框「最近战绩」行）。
     * peer 行由账号级补拉异步落库 ⇒ 对话框随 `matches` 写入自动刷新，不取一次性快照。
     * 🔴 口径 = **本机可见**的该玩家最新一局（peer 行来自 `arco_public_games`，受 24h TTL 与浏览范围限制），
     *    它是「对方最后一次同步」的**下界**，不是同步时刻本身 ⇒ 展示层只能说「最近战绩」。
     */
    @Query("SELECT MAX(playAt) FROM matches WHERE gameUid = :gameUid")
    fun observeMaxPlayAt(gameUid: String): Flow<Long?>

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

    // F1 混合集精确剪枝：只删指定 playAt 的行（孪生判据已在上层收敛，见 ReplicaMatchRepairPolicy.isTwin）
    @Query("DELETE FROM matches WHERE gameUid=:gameUid AND playAt IN (:playAts)")
    suspend fun deleteByPlayAts(gameUid: String, playAts: List<Long>): Int

    /**
     * 「永不」档清洗——删**账号池之外**的同玩者行（幂等：无匹配 ⇒ 0）。
     * 🔴 2026-10-28 起白名单 = 账号池（[com.gimw.arco.data.settings.PooledAccount]），不再只认当前凭据：
     *    主动登出的账号仍在池中 ⇒ 其本地战绩**不被**误删（登出只影响多账户系统可见性，不丢数据）。
     * 与 about_cloud_note_body 文案对齐：选「永不」⇒ 同玩者查询一并关闭，历史残留一并清除。
     */
    @Query("DELETE FROM matches WHERE gameUid NOT IN (:selfUids)")
    suspend fun deletePeerRows(selfUids: List<String>): Int

    /**
     * 账号池迁移用：本机**本人行**的 uid 集合。
     * 🔴 判据 `source <> 'peer'`：同玩占位行不得把未登录 uid 带进账号池。
     *    该集合用于升级时补建账号池（先按已登出处理，登录态随后覆盖）。
     */
    @Query("SELECT DISTINCT gameUid FROM matches WHERE source <> 'peer'")
    suspend fun ownLikeUids(): List<String>

    /**
     * 同玩占位行（`source='peer'`）精确清理：只删 `(gameUid, playAt)` 与即将写入的
     * 本人行同键的那些。official/cloud 行永不匹配。
     *
     * 用途：selfUids 曾漏掉某账号时，该账号的对局被误当 peer 先落成占位行；
     * 主键冲突会让随后到达的本人行被 IGNORE 掉。落库前先清占位，真实行才能写进去。
     */
    @Query("DELETE FROM matches WHERE gameUid=:gameUid AND source='peer' AND playAt IN (:playAts)")
    suspend fun deletePeerPlaceholders(gameUid: String, playAts: List<Long>): Int
}
