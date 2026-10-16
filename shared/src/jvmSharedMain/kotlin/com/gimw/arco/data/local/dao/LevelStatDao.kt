package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.gimw.arco.data.local.entity.LevelStatEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LevelStatDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(stat: LevelStatEntity)

    // F4 导入合并：主键 IGNORE，返回 rowId 列表（-1 = 冲突跳过），供 insertedLevelStats 计数
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(stats: List<LevelStatEntity>): List<Long>

    @Query("SELECT * FROM level_stats WHERE gameUid = :gameUid ORDER BY capturedAt DESC LIMIT 1")
    suspend fun latest(gameUid: String): LevelStatEntity?

    // 段位页英雄区：最新一行的 seasonLeftSeconds 要随同步回流刷新，故给 Flow。
    // 🔴 返回 List（LIMIT 1）而不是可空单行 Flow：可空 Flow 的 Room 支持口径不作依赖假设。
    @Query("SELECT * FROM level_stats WHERE gameUid = :gameUid ORDER BY capturedAt DESC LIMIT 1")
    fun observeLatest(gameUid: String): Flow<List<LevelStatEntity>>
}
