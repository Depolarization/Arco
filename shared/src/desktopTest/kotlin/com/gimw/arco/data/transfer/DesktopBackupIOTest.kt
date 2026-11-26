// W7b 桌面备份链路单测：FileDialog 取消规则、字节读写、容器格式（TR-7.3 双向兼容的代码级举证）、
// level_stats 全表读的列/空值映射、桌面事务合并。真·对话框交互需人工复测（无头 JVM 不能点窗口）。
package com.gimw.arco.data.transfer

import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.arcoDatabaseBuilderAt
import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopBackupIOTest {

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "arco-w7b-${System.nanoTime()}").apply { assertTrue(mkdirs()) }

    private fun tempDb(dir: File): ArcoDatabase =
        arcoDatabaseBuilderAt(File(dir, "arco.db").absolutePath).build()

    private fun matchOf(uid: String, playAt: Long) = MatchEntity(
        gameUid = uid,
        playAt = playAt,
        kill = 9,
        death = 3,
        assist = 2,
        result = "win",
        resultRaw = 1,
        schemaVersion = 1,
        syncedAt = 0L,
        cloudSynced = false,
    )

    // ---- 门槛⑥：容器格式 ----

    /** 桌面导出产物头部 = Android 同一份 BackupCodec 的 MAGIC + 随机 nonce + 长度域；schema 写 SCHEMA_CURRENT。 */
    @Test
    fun exportedContainerHeaderAndSchemaMatchAndroidCodec() = runBlocking {
        val dir = tempDir()
        val db = tempDb(dir)
        try {
            db.profileDao().upsert(ProfileEntity("100001", "昵称", 900001, "full", "thumb", 1L))
            db.matchDao().insertAll(listOf(matchOf("100001", 1_700_000_000L)))
            db.levelStatDao().insertAll(listOf(LevelStatEntity("100001", 2L, 10L, 11L, 12L, true, 13L, 14L)))
            val target = File(dir, "out.arco")

            val summary = BackupRepository(db).export(target, "test", emptySet())
            assertEquals(1, summary.accountCount)
            assertEquals(1, summary.matchCount)
            assertEquals(1, summary.levelStatCount)

            val bytes = target.readBytes()
            assertEquals("ARCOBK01", String(bytes.copyOfRange(0, 8), Charsets.US_ASCII))
            assertEquals(BackupCodec.MAGIC.toList(), bytes.take(8).toList())
            assertTrue("容器至少要有 magic+nonce+len+tag", bytes.size >= BackupCodec.MIN_BYTES)

            val decoded = BackupCodec.decode(bytes)
            assertEquals(SCHEMA_CURRENT, decoded.schema)
            assertEquals("test", decoded.appVersion)
            assertEquals(listOf("100001"), decoded.accounts.map { it.profile.gameUid })
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    /** 同一份 codec 编→解往返一致（Android/desktop 共用 jvmSharedMain 的 BackupCodec，非两套实现）。 */
    @Test
    fun codecRoundTripIsLossless() {
        val payload = BackupPayload(
            schema = SCHEMA_CURRENT,
            appVersion = "1.0.0",
            exportedAt = 1_700_000_000_000L,
            accounts = listOf(
                AccountBackup(
                    profile = ProfileEntity("100002", null, null, null, null, null),
                    matches = listOf(matchOf("100002", 1_700_000_000L)),
                    levelStats = listOf(LevelStatEntity("100002", 6L, null, null, null, null, null, null)),
                ),
            ),
        )
        val decoded = BackupCodec.decode(BackupCodec.encode(payload))
        assertEquals(payload, decoded)
    }

    // ---- 句柄读写 ----

    @Test
    fun writeThenReadRoundTripsBytesAndTruncatesLikeAndroidWt() = runBlocking {
        val dir = tempDir()
        try {
            val target = File(dir, "blob.bin")
            writeBackupBytes(target, ByteArray(4096) { it.toByte() })
            assertEquals(4096, readBackupBytes(target).size)
            writeBackupBytes(target, byteArrayOf(1, 2, 3))
            assertTrue(readBackupBytes(target).contentEquals(byteArrayOf(1, 2, 3)))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** 句柄只认桌面 File（Android Uri/字符串传进来 ⇒ 明确报错，不静默）。 */
    @Test
    fun nonFileHandleFailsLoud() {
        runCatching { runBlocking { readBackupBytes("not-a-file") } }.also {
            assertTrue("非 File 句柄必须抛，不能静默", it.isFailure)
        }
        runCatching { runBlocking { writeBackupBytes(null, byteArrayOf(1)) } }.also {
            assertTrue(it.isFailure)
        }
    }

    /**
     * 取消规则（纯函数半边）：AWT 取消后 directory/file 均为 null ⇒ 句柄 null ⇒ 选择器不调 onPicked。
     * 真对话框弹窗+取消点击属人工复测（无头/CI 不能操作窗口）。
     */
    @Test
    fun cancelledDialogYieldsNullHandleNotError() {
        assertNull(backupHandleOf(null, null))
        assertNull(backupHandleOf("C:\\tmp", null))
        assertNull(backupHandleOf(null, "a.arco"))
        assertEquals(File("C:\\tmp\\a.arco"), backupHandleOf("C:\\tmp", "a.arco"))
    }

    // ---- level_stats 全表读（门槛②的等价性举证） ----

    /** 与 Android 游标同 SQL、同按列名取值、同空值判定：含 null 列与 isFavorited 三态都要原样回来。 */
    @Test
    fun readAllLevelStatsRowsPreservesNullsAndBooleanColumn() = runBlocking {
        val dir = tempDir()
        val db = tempDb(dir)
        try {
            val rows = listOf(
                LevelStatEntity("100001", 1L, 100L, 200L, 3L, true, 4L, 5L),
                LevelStatEntity("100001", 2L, null, null, null, false, null, null),
                LevelStatEntity("100002", 3L, 9L, null, null, null, null, 8L),
            )
            db.levelStatDao().insertAll(rows)

            val readBack = db.readAllLevelStatsRows().sortedWith(compareBy({ it.gameUid }, { it.capturedAt }))
            assertEquals(rows, readBack)
            assertNull(readBack[1].officialPlayedCnt)
            assertEquals(false, readBack[1].isFavorited)
            assertNull(readBack[2].isFavorited)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    /**
     * 桌面事务接缝 + 读句柄半边一起验：导出到文件 → inspect 读回 → 同机合并全 IGNORE →
     * 外来 uid 容器真正新增，二次合并归零（immediateTransaction 单事务语义）。
     */
    @Test
    fun exportInspectMergeRunsThroughDesktopSeams() = runBlocking {
        val dir = tempDir()
        val db = tempDb(dir)
        try {
            db.profileDao().upsert(ProfileEntity("100001", "本机昵称", null, null, null, null))
            db.matchDao().insertAll(listOf(matchOf("100001", 1_700_000_000L)))
            db.levelStatDao().insertAll(listOf(LevelStatEntity("100001", 1L, 1L, 1L, 1L, true, 1L, 1L)))

            val container = File(dir, "src.arco")
            assertEquals(1, BackupRepository(db).export(container, "test", emptySet()).accountCount)

            val (payload, summary) = BackupRepository(db).inspect(container)
            assertEquals(1, summary.accountCount)
            assertEquals(1, summary.matchCount)
            assertEquals(1, summary.levelStatCount)

            val sameMachine = BackupRepository(db).merge(payload)
            assertEquals(0, sameMachine.insertedProfiles)
            assertEquals(0, sameMachine.insertedMatches)
            assertEquals(0, sameMachine.insertedLevelStats)

            val foreign = payload.copy(
                accounts = listOf(
                    AccountBackup(
                        profile = ProfileEntity("u9", "外来", null, null, null, null),
                        matches = listOf(matchOf("u9", 7L)),
                        levelStats = listOf(LevelStatEntity("u9", 7L, 7L, 7L, 7L, false, 7L, 7L)),
                    ),
                ),
            )
            val added = BackupRepository(db).merge(foreign)
            assertEquals(1, added.insertedProfiles)
            assertEquals(1, added.insertedMatches)
            assertEquals(1, added.insertedLevelStats)
            assertEquals(0, BackupRepository(db).merge(foreign).insertedMatches)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    /** 2026-10-25 审计 C1（仓库层集成）：非空 ownUids 时 peer 行不进备份，摘要按过滤后计数。 */
    @Test
    fun exportFiltersPeerAccountsByOwnUids() = runBlocking {
        val dir = tempDir()
        val db = tempDb(dir)
        try {
            db.profileDao().upsert(ProfileEntity("100001", "本机", null, null, null, null))
            db.profileDao().upsert(ProfileEntity("200002", "同玩者", null, null, null, null))
            db.matchDao().insertAll(listOf(matchOf("100001", 1_700_000_000L)))
            db.matchDao().insertAll(listOf(matchOf("200002", 1_700_000_100L)))

            val target = File(dir, "own.arco")
            val summary = BackupRepository(db).export(target, "test", ownUids = setOf("100001"))
            assertEquals(1, summary.accountCount)
            assertEquals(1, summary.matchCount)

            val decoded = BackupCodec.decode(target.readBytes())
            assertEquals(listOf("100001"), decoded.accounts.map { it.profile.gameUid })
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }
}
