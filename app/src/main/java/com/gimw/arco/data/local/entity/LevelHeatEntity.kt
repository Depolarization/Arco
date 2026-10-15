package com.gimw.arco.data.local.entity

import androidx.room.Entity
import com.gimw.arco.domain.ArcoConstants

/**
 * 热度/推荐率的本地缓存（每日一行，复合主键 levelId + sampledDay）。
 *
 * 🔴 hotScore / goodRatePct 可空 ⇒ 官方当日返回 "--" 时存 null，趋势图据此断点，
 * 绝不写 0 冒充「热度为 0」。
 */
@Entity(tableName = "level_heat", primaryKeys = ["levelId", "sampledDay"])
data class LevelHeatEntity(
    val levelId: String = ArcoConstants.LEVEL_ID,
    val sampledDay: String,
    val hotScore: Int?,
    val goodRatePct: Double?,
    val updatedAt: Long,
)
