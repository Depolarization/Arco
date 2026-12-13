package com.gimw.arco.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import com.gimw.arco.data.local.entity.LevelHeatEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface LevelHeatDao {

    @Upsert
    suspend fun upsert(rows: List<LevelHeatEntity>)

    /**
     * 本关卡的热度日序列（升序）。
     *
     * 🔴 2026-12-13（新关卡迁移）：**必须带 levelId 过滤**。旧实现是无条件
     * `SELECT * FROM level_heat`，而旧的 55 行物理上仍可能留在库里（后端清空不影响本地）
     * ⇒ 新旧关卡的采样会混在同一条曲线上。这里按 `ArcoConstants.LEVEL_ID` 过滤，
     * 即使旧行还在也**一条都读不到**，是本次迁移在数据层的兜底。
     * schema 未变（`level_heat` 的复合主键本来就是 levelId + sampledDay）⇒ 不需要 Room 迁移。
     */
    @Query("SELECT * FROM level_heat WHERE levelId = :levelId ORDER BY sampledDay ASC")
    fun observeSeries(levelId: String): Flow<List<LevelHeatEntity>>

    /**
     * 清空本地热度缓存（**只**在缓存关卡代际变化时调用，见 `HeatRepository.ensureHeatLevel`）。
     *
     * 🔴 这是「换关卡后本地旧曲线要消失」的唯一落地动作：不改 schema、不 bump Room 版本，
     *    旧版仍能打开同一个 DB。
     */
    @Query("DELETE FROM level_heat")
    suspend fun clearAll()
}
