package com.gimw.arco.data.local.entity

import androidx.room.Entity

/**
 * 每账号每赛季一行的段位派生分（数据文档 §5.4）：
 * startScore（赛季初分，§4.4 递推）、delta（赛季内逐局累计）、endScore（= start + delta）。
 * 🔴 段位是派生数据：由全量 seasons + matches 经 domain/rank simulate 重算覆盖，不做云端上行。
 */
@Entity(tableName = "tier_scores", primaryKeys = ["gameUid", "seasonKey"])
data class TierScoreEntity(
    val gameUid: String,
    val seasonKey: String,
    val startScore: Long,
    val delta: Long,
    val endScore: Long,
    val computedAtMs: Long,
)
