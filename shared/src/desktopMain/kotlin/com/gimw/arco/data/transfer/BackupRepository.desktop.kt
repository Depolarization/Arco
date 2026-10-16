// BackupRepository 两处 Room 平台接缝的 desktop actual（W5e 占位 → W7b 实装）：
// 事务走 Room KMP 的写连接 + Transactor（与 Android 侧 withTransaction 同为单写事务，原子性一致）；
// 游标读用 KMP 连接 API 复刻同一份 SQL 与列映射。
package com.gimw.arco.data.transfer

import androidx.room.immediateTransaction
import androidx.room.useReaderConnection
import androidx.room.useWriterConnection
import androidx.sqlite.SQLiteStatement
import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.arcoDatabaseInstance
import com.gimw.arco.data.local.entity.LevelStatEntity

// Android 侧 RoomDatabase.withTransaction 底层是 BEGIN IMMEDIATE（SupportSQLite 默认）⇒ 桌面取 KMP 对等 API。
internal actual suspend fun <R> ArcoDatabase.inBackupTransaction(block: suspend () -> R): R =
    useWriterConnection { transactor -> transactor.immediateTransaction { block() } }

/**
 * W7b：与 Android 侧 `openHelper.readableDatabase.query("SELECT * FROM level_stats")` 等价 ——
 * 同一条 SQL、同一套**按列名**取值（缺列即抛，对应 getColumnIndexOrThrow）、同一套空值判定，
 * `isFavorited` 同样按「整数非 0 ⇒ true」解释（Room 的 Boolean 列在库里就是 INTEGER）。
 *
 * 游标形态差异只在 API：Android 的 Cursor 是同步的，KMP 的 `usePrepared` 是挂起的 ⇒ expect 侧加 suspend。
 */
internal actual suspend fun ArcoDatabase.readAllLevelStatsRows(): List<LevelStatEntity> =
    useReaderConnection { transactor ->
        transactor.usePrepared("SELECT * FROM level_stats") { cursor ->
            val iUid = cursor.columnIndexOrThrow("gameUid")
            val iCap = cursor.columnIndexOrThrow("capturedAt")
            val iTps = cursor.columnIndexOrThrow("totalPlaySeconds")
            val iLpa = cursor.columnIndexOrThrow("lastPlayAt")
            val iOtm = cursor.columnIndexOrThrow("officialTotalMatches")
            val iFav = cursor.columnIndexOrThrow("isFavorited")
            val iOpc = cursor.columnIndexOrThrow("officialPlayedCnt")
            val iSl = cursor.columnIndexOrThrow("seasonLeftSeconds")
            buildList {
                while (cursor.step()) {
                    add(
                        LevelStatEntity(
                            gameUid = cursor.getText(iUid),
                            capturedAt = cursor.getLong(iCap),
                            totalPlaySeconds = if (cursor.isNull(iTps)) null else cursor.getLong(iTps),
                            lastPlayAt = if (cursor.isNull(iLpa)) null else cursor.getLong(iLpa),
                            officialTotalMatches = if (cursor.isNull(iOtm)) null else cursor.getLong(iOtm),
                            isFavorited = if (cursor.isNull(iFav)) null else cursor.getInt(iFav) != 0,
                            officialPlayedCnt = if (cursor.isNull(iOpc)) null else cursor.getLong(iOpc),
                            seasonLeftSeconds = if (cursor.isNull(iSl)) null else cursor.getLong(iSl),
                        ),
                    )
                }
            }
        }
    }

/** 对应 Android `Cursor.getColumnIndexOrThrow`：按名找列，找不到即抛（不静默给 null/0）。 */
private fun SQLiteStatement.columnIndexOrThrow(name: String): Int =
    (0 until getColumnCount()).firstOrNull { getColumnName(it) == name }
        ?: throw IllegalStateException("level_stats 缺少列 $name，备份读取拒绝继续")

/** 桌面端取库不需要平台上下文（照 LocalRepository.desktop 先例忽略 context）。 */
actual fun BackupRepository(context: Any?): BackupRepository = BackupRepository(arcoDatabaseInstance(context))
