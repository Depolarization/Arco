// BackupRepository 两处 Room 平台接缝的 desktop actual（W5e）：
// 事务走 Room KMP 的写连接 + Transactor（与 Android 侧 withTransaction 同为单写事务，原子性一致）；
// 游标读用 KMP 连接 API 复刻同一份 SQL 与列映射。
package com.gimw.arco.data.transfer

import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.arcoDatabaseInstance
import com.gimw.arco.data.local.entity.LevelStatEntity

// Android 侧 RoomDatabase.withTransaction 底层是 BEGIN IMMEDIATE（SupportSQLite 默认）⇒ 桌面取 KMP 对等 API。
internal actual suspend fun <R> ArcoDatabase.inBackupTransaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }

internal actual fun ArcoDatabase.readAllLevelStatsRows(): List<LevelStatEntity> =
    throw NotImplementedError("W7: 桌面备份链路尚未接线（导出选择器为 no-op，本调用当前不可达）")

/** 桌面端取库不需要平台上下文（照 LocalRepository.desktop 先例忽略 context）。 */
actual fun BackupRepository(context: Any?): BackupRepository = BackupRepository(arcoDatabaseInstance(context))
