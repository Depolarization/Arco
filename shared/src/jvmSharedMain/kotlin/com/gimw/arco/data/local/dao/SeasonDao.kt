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
