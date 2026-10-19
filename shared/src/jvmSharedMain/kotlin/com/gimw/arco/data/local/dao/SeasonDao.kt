package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.SeasonEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SeasonDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSeason(season: SeasonEntity)

    @Query("SELECT * FROM seasons WHERE seasonKey = :seasonKey")
    suspend fun getByKey(seasonKey: String): SeasonEntity?

    @Query("SELECT * FROM seasons ORDER BY capturedAt DESC")
    fun observeAll(): Flow<List<SeasonEntity>>

    @Query("SELECT * FROM seasons")
    suspend fun listAll(): List<SeasonEntity>

    /**
     * 🔴 一次性清理：删掉**旧格式**赛季键（含 `-`）。
     *
     * 2026-10-19 起 `season_key` 只记版本号（`7.1`），旧格式是 `7.1-霄练赛季`。
     * 云恢复只做 upsert、从不删行 ⇒ 不清一次的话老用户本地会同时留着新旧两套键，
     * 赛季选择器里出现重复赛季。新格式约束是 `^[0-9]+\.[0-9]{1,3}$`（不含 `-`），所以这条删除是安全的。
     * 属于一次性收尾，不是迁移框架；下一版可整段删掉。
     */
    @Query("DELETE FROM seasons WHERE seasonKey LIKE '%-%'")
    suspend fun deleteLegacyKeyed(): Int

    // 数据文档 §10.5.2 补丁 3（修法 a）：本地赛季表是否有任一行覆盖给定自然日。
    // 任一端点缺失的行不参与计数；两端点齐全且与 [dayStartSec, dayEndSec] 有交集即覆盖。
    @Query(
        """SELECT COUNT(*) FROM seasons
          WHERE COALESCE(playStart, wholeStart) IS NOT NULL
            AND COALESCE(playEnd, wholeEnd) IS NOT NULL
            AND COALESCE(playStart, wholeStart) <= :dayEndSec
            AND COALESCE(playEnd, wholeEnd) >= :dayStartSec"""
    )
    suspend fun countCoveringDay(dayStartSec: Long, dayEndSec: Long): Int
}
