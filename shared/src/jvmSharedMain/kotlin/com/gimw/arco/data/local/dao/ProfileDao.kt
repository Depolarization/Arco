package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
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
     *
     * 🔴 **2026-10-19 起追加 TTL**：只有「新鲜」的资料才算「已补过」，
     *    超过 [LocalRepository.PROFILE_METADATA_TTL_MS]（24 小时）的会重新进补拉目标
     *    ⇒ 别人改了昵称/头像，本机不会永远停在旧值（用户真机反馈的病根之一）。
     *
     * 🔴 **阈值在 SQL 里算**（`strftime('%s','now')` = 库内当前 epoch 秒 ×1000 转毫秒）：
     *    本方法的两个调用点（`PeerRepository.android` / `PeerRepository.desktop` 的 RoomPeerStore）
     *    是**无参**调用，属既有接线不可改；而 Room `@Query` 只吃编译期常量字符串、无法插值常量。
     *    ⇒ 字面量 **86400000** 必须与 `LocalRepository.PROFILE_METADATA_TTL_MS` 恒等，
     *    该不变量由 `ProfileDaoTtlTest` 断言兜底（改了常量忘了改 SQL 会红）。
     *    `fetchedAt` 口径 = **毫秒**（2026-10-19 统一；此前 PeerRepository 写秒、其余写毫秒 ⇒ 混用）。
     */
    @Query(
        "SELECT gameUid FROM profiles WHERE nickname IS NOT NULL " +
            "AND fetchedAt IS NOT NULL " +
            "AND fetchedAt >= (CAST(strftime('%s','now') AS INTEGER) * 1000 - 86400000)"
    )
    suspend fun uidsWithData(): List<String>

    /**
     * [uidsWithData] 的**显式阈值形态：返回「已过期」集合**（`fetchedAt < staleBeforeMs`），
     * 供调用方自己算得出「当前时刻」的场合用（见 [staleUids] 的对比）。
     *
     * 🔴 名字里的 Before 指「抓取时刻在阈值之前」= 过期，**不是**「新鲜集合」。
     *    要新鲜集合用 [uidsWithDataAfter]。
     */
    @Query(
        "SELECT gameUid FROM profiles WHERE nickname IS NOT NULL " +
            "AND (fetchedAt IS NULL OR fetchedAt < :staleBeforeMs)"
    )
    suspend fun uidsWithDataBefore(staleBeforeMs: Long): List<String>

    /**
     * [uidsWithData] 的显式阈值形态：返回「有昵称**且仍在 TTL 内**」的 uid = 算「已经补过」的。
     * 判据与 [uidsWithData] 同义，只是阈值由调用方给（毫秒），便于补源层按注入的时钟计算。
     */
    @Query(
        "SELECT gameUid FROM profiles WHERE nickname IS NOT NULL " +
            "AND fetchedAt IS NOT NULL AND fetchedAt >= :freshAfterMs"
    )
    suspend fun uidsWithDataAfter(freshAfterMs: Long): List<String>

    /**
     * 「该刷新的人」：天梯页 stale-while-revalidate 的目标集合。
     *
     * 🔴 三个条件是**或**关系：`nickname IS NULL`（从来没拿到过）/ `fetchedAt IS NULL`（残行，没有抓取时刻）
     *    / `fetchedAt < :staleBeforeMs`（抓到过但已过 TTL）。三种都得重问 home_info。
     */
    @Query(
        "SELECT gameUid FROM profiles WHERE nickname IS NULL " +
            "OR fetchedAt IS NULL OR fetchedAt < :staleBeforeMs"
    )
    suspend fun staleUids(staleBeforeMs: Long): List<String>

    /**
     * 🔴 peer 刷新**只覆盖这四个字段**，绝不碰 avatarFullKey（本人的完整资料要用它）。
     *
     * 起因：`insertIgnore` + 「补过一次就不再问」两个机制叠加 ⇒ 别人改了昵称/头像，本机**永远**旧值。
     * 修法不能是把 insert 改成 REPLACE/upsert——那会连本机自己的 `avatar_full_key` 一起抹掉
     * （首页大图就靠它）。所以拆成「IGNORE 建行 + 逐条 UPDATE 可变字段」。
     */
    @Query(
        "UPDATE profiles SET nickname = :nickname, avatarType = :avatarType, " +
            "avatarThumbKey = :avatarThumbKey, fetchedAt = :fetchedAt WHERE gameUid = :gameUid"
    )
    suspend fun refreshPeerFields(
        gameUid: String,
        nickname: String?,
        avatarType: Int?,
        avatarThumbKey: String?,
        fetchedAt: Long?,
    )

    /**
     * 先 IGNORE 插（没有就建行、且不破坏本机已有行的 full_key），再逐条刷新可变字段。
     *
     * 🔴 调用方保证传入行的 `nickname` 非空（LadderViewModel 侧 `nick.isBlank()` 已 continue，
     *    `homeInfoToProfile` 无昵称直接返回 null）⇒ `refreshPeerFields` 不会把已有昵称抹成 null。
     */
    @Transaction
    suspend fun upsertPeerProfiles(profiles: List<ProfileEntity>) {
        insertIgnore(profiles)
        profiles.forEach {
            refreshPeerFields(it.gameUid, it.nickname, it.avatarType, it.avatarThumbKey, it.fetchedAt)
        }
    }

    // 首页个人信息卡：与 level_stats 同一口径，返回单行 List 而非可空 Flow（Room 的可空 Flow 支持不作依赖假设）。
    @Query("SELECT * FROM profiles WHERE gameUid = :gameUid LIMIT 1")
    fun observeOne(gameUid: String): Flow<List<ProfileEntity>>

    /**
     * 「永不」档清洗：删**账号池之外**的资料行（幂等）。
     * 🔴 池内账号（含已主动登出）的资料是私人数据，永不清洗；调用方保证 [keepUids] 非空。
     */
    @Query("DELETE FROM profiles WHERE gameUid NOT IN (:keepUids)")
    suspend fun deleteOutside(keepUids: List<String>): Int
}
