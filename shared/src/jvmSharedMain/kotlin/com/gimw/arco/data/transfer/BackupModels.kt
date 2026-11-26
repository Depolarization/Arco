package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.serialization.Serializable

/**
 * 导出容器 payload（R4 §6.2）——三实体已 @Serializable，零适配层直嵌。
 *
 * 隔离纪律（R4 §6.3）：本包只允许依赖 entity + kotlinx.serialization + JCA；
 * 禁止 import sync/ / cloud/ 下任何符号。
 */

/**
 * payload 结构版本；只增不改，decode 侧做版本闸。
 * v2（2026-11-19）：matches 移除 rawKv，新增 source / fetchedByUid；
 * 旧 App 读到 v2 会以「版本不支持」干净拒绝；新 App 仍可导入 v1（见 BackupLegacyV1）。
 */
const val SCHEMA_CURRENT = 2

/**
 * @param schema 结构版本，写 [SCHEMA_CURRENT]；跨版本导入按 decode 版本闸拒绝（v1 旧备份例外，走兼容模型）。
 * @param exportedAt 导出时刻（epoch millis），仅用于 UI 摘要展示。
 */
@Serializable
data class BackupPayload(
    val schema: Int = SCHEMA_CURRENT,
    val appVersion: String,
    val exportedAt: Long,
    val accounts: List<AccountBackup>,
)

/** 一个游戏账号的完整本地数据快照（seasons 全局公共表不导出，R4 §6.1）。 */
@Serializable
data class AccountBackup(
    val profile: ProfileEntity,
    val matches: List<MatchEntity>,
    val levelStats: List<LevelStatEntity>,
)
