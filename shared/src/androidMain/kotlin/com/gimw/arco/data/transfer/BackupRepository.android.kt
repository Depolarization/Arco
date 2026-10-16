// BackupRepository 两处 Room 平台接缝的 Android actual（W5e）：
// 事务与 level_stats 游标读均为迁移前 BackupRepository.kt 的逐字代码，仅从类体内挪到本文件。
package com.gimw.arco.data.transfer

import androidx.room.withTransaction
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.platform.appContextOf

internal actual suspend fun <R> ArcoDatabase.inBackupTransaction(block: suspend () -> R): R =
    withTransaction { block() }

// 走 openHelper 只读游标兜底（列名与 ArcoDatabase v5 DDL 逐字一致），迁移前原样。
// 🔴 W7b：只加 `suspend` 修饰符以对齐 expect（桌面连接 API 是挂起函数），游标代码逐字未动。
internal actual suspend fun ArcoDatabase.readAllLevelStatsRows(): List<LevelStatEntity> =
    openHelper.readableDatabase.query("SELECT * FROM level_stats").use { c ->
        val iUid = c.getColumnIndexOrThrow("gameUid")
        val iCap = c.getColumnIndexOrThrow("capturedAt")
        val iTps = c.getColumnIndexOrThrow("totalPlaySeconds")
        val iLpa = c.getColumnIndexOrThrow("lastPlayAt")
        val iOtm = c.getColumnIndexOrThrow("officialTotalMatches")
        val iFav = c.getColumnIndexOrThrow("isFavorited")
        val iOpc = c.getColumnIndexOrThrow("officialPlayedCnt")
        val iSl = c.getColumnIndexOrThrow("seasonLeftSeconds")
        buildList {
            while (c.moveToNext()) {
                add(
                    LevelStatEntity(
                        gameUid = c.getString(iUid),
                        capturedAt = c.getLong(iCap),
                        totalPlaySeconds = if (c.isNull(iTps)) null else c.getLong(iTps),
                        lastPlayAt = if (c.isNull(iLpa)) null else c.getLong(iLpa),
                        officialTotalMatches = if (c.isNull(iOtm)) null else c.getLong(iOtm),
                        isFavorited = if (c.isNull(iFav)) null else c.getInt(iFav) != 0,
                        officialPlayedCnt = if (c.isNull(iOpc)) null else c.getLong(iOpc),
                        seasonLeftSeconds = if (c.isNull(iSl)) null else c.getLong(iSl),
                    ),
                )
            }
        }
    }

/** 原 MyScreen 的 `BackupRepository(ArcoDatabase.getInstance(context))` 口径；Context 经 appContextOf 容错。 */
actual fun BackupRepository(context: Any?): BackupRepository =
    BackupRepository(ArcoDatabase.getInstance(appContextOf(context)))
