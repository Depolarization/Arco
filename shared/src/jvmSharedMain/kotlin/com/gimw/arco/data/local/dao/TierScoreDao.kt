package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.TierScoreEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TierScoreDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rows: List<TierScoreEntity>)

    @Query("SELECT * FROM tier_scores WHERE gameUid = :gameUid ORDER BY computedAtMs DESC")
    fun observeForGame(gameUid: String): Flow<List<TierScoreEntity>>

    @Query("SELECT * FROM tier_scores WHERE gameUid = :gameUid")
    suspend fun listForGame(gameUid: String): List<TierScoreEntity>

    @Query("SELECT * FROM tier_scores WHERE gameUid = :gameUid AND seasonKey = :seasonKey")
    suspend fun get(gameUid: String, seasonKey: String): TierScoreEntity?

    /**
     * 🔴 一次性清理：删掉**旧格式**赛季键（含 `-`）的段位分。
     *
     * `season_key` 从 `7.1-霄练赛季` 改成 `7.1` 后，本表若留着旧键，**当前赛季会查不到段位**
     * （表现为：游玩页顶部卡片段位显示「—」、段位页当前赛季空白）。删掉即可由
     * `SyncOrchestrator.recomputeRanks` 在下一轮同步按新键重新生成。
     * 新键约束 `^[0-9]+\.[0-9]{1,3}$` 不含 `-`，所以这条删除是安全的。
     */
    @Query("DELETE FROM tier_scores WHERE seasonKey LIKE '%-%'")
    suspend fun deleteLegacyKeyed(): Int
}
