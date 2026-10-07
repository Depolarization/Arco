package com.gimw.arco.data.backup

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import kotlinx.serialization.Serializable

/**
 * 一次备份文件的全部内容（规格 §8.5.2 导出 JSON）。4 张业务表的快照按当前 `gameUid` 分区收集，
 * 赛季无 uid 维度 ⇒ 全量。`format` / `schemaVersion` 让导入侧认出这是什么、能不能读。
 */
@Serializable
data class BackupFile(
    val format: String = "arco-backup",
    val schemaVersion: Int = 1,
    val exportedAt: Long,
    val gameUid: String,
    val matches: List<MatchEntity>,
    val levelStats: List<LevelStatEntity>,
    val seasons: List<SeasonEntity>,
    val profiles: List<ProfileEntity>,
)
