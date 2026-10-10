package com.gimw.arco.data.local.entity

import androidx.room.Entity

// 探测快照（数据文档 §10.5.2 补丁 1）：必须按账号存（gameUid），
// 否则切号后拿 A 账号的累计秒去比 B 账号的值，必然误判。
@Entity(tableName = "play_probe", primaryKeys = ["gameUid", "levelId"])
data class PlayProbeEntity(
    val gameUid: String,
    val levelId: String,
    val lastPlayAtSec: Long?,       // play_time f4 最后游玩时刻（epoch 秒；null=接口未给）
    val totalPlaySeconds: Long?,    // play_time f5 全历史累计秒（时长哨兵）
    val probedAtMs: Long,           // 本次探测的本地墙钟（epoch 毫秒）
)
