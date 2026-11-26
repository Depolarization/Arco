package com.gimw.arco.data.local

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.gimw.arco.data.local.entity.LadderRankingCacheEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 天梯缓存只保留最近一次成功拉榜的全局快照。 */
class LadderRankingCacheDaoTest {

    private fun withDb(block: suspend (ArcoDatabase) -> Unit) = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-ladder-cache-${System.nanoTime()}")
        check(dir.mkdirs())
        val db = arcoDatabaseBuilderAt(File(dir, "arco.db").absolutePath).build()
        try {
            block(db)
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    private fun row(seasonKey: String, uid: String, score: Long) = LadderRankingCacheEntity(
        seasonKey = seasonKey,
        gameUid = uid,
        score = score,
        fetchedAt = 1_700_000_000_000L,
    )

    @Test
    fun replaceSnapshotOverwritesOldRowsAndQueriesScore() = withDb { db ->
        val local = LocalRepository(database = db)
        local.replaceLadderRankingCache(listOf(row("7.1", "u1", 100), row("7.1", "u2", 200)))
        assertEquals(100L, local.cachedLadderScore("u1"))
        assertEquals(200L, local.cachedLadderScore("u2"))

        local.replaceLadderRankingCache(listOf(row("7.1", "u1", 300)))
        assertEquals(300L, local.cachedLadderScore("u1"))
        assertNull(local.cachedLadderScore("u2"))
        assertNull(local.cachedLadderScore("missing"))
    }

    @Test
    fun latestSnapshotReplacesOldSeasonAndEmptyRankingClearsEverything() = withDb { db ->
        val local = LocalRepository(database = db)
        local.replaceLadderRankingCache(listOf(row("7.0", "old", 100), row("7.0", "shared", 150)))
        local.replaceLadderRankingCache(listOf(row("7.1", "new", 200), row("7.1", "shared", 250)))
        assertNull(local.cachedLadderScore("old"))
        assertEquals(200L, local.cachedLadderScore("new"))
        assertEquals(250L, local.cachedLadderScore("shared"))

        local.replaceLadderRankingCache(emptyList())
        assertNull(local.cachedLadderScore("new"))
        assertNull(local.cachedLadderScore("shared"))
    }

    @Test
    fun migration67OpensExistingV6DatabaseAndPreservesRows() = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-ladder-migration-${System.nanoTime()}")
        check(dir.mkdirs())
        val path = File(dir, "arco.db").absolutePath
        try {
            val initialDb = arcoDatabaseBuilderAt(path).build()
            try {
                LocalRepository(initialDb).upsertProfile(
                    ProfileEntity(
                        gameUid = "legacy",
                        nickname = "旧数据",
                        avatarType = null,
                        avatarFullKey = null,
                        avatarThumbKey = null,
                        fetchedAt = null,
                    ),
                )
            } finally {
                initialDb.close()
            }

            // 由当前完整库回造 v6：删掉 v7 新表，其余表与数据保持原样，再让 Room 走真实迁移打开。
            val connection = BundledSQLiteDriver().open(path)
            try {
                // v9 已删除 rawKv；先把 matches 还原成 v8 DDL（本用例没有 matches 数据），
                // 否则 8→9 迁移找不到旧列。
                connection.execSQL("DROP TABLE `matches`")
                connection.execSQL(
                    """CREATE TABLE IF NOT EXISTS `matches` (
                      `gameUid` TEXT NOT NULL,
                      `playAt` INTEGER NOT NULL,
                      `kill` INTEGER,
                      `death` INTEGER,
                      `assist` INTEGER,
                      `result` TEXT,
                      `resultRaw` INTEGER,
                      `rawKv` TEXT NOT NULL,
                      `schemaVersion` INTEGER NOT NULL,
                      `syncedAt` INTEGER NOT NULL,
                      `cloudSynced` INTEGER NOT NULL,
                      PRIMARY KEY(`gameUid`, `playAt`))"""
                )
                connection.execSQL(
                    """CREATE INDEX IF NOT EXISTS `index_matches_gameUid_playAt` ON `matches` (`gameUid`, `playAt`)"""
                )
                connection.execSQL("DROP TABLE `ladder_ranking_cache`")
                connection.execSQL(
                    "UPDATE `room_master_table` SET `identity_hash` = " +
                        "'b1ca0bba4dc172dc4a30e51eb8cf4b3a' WHERE `id` = 42",
                )
                connection.execSQL("PRAGMA user_version = 6")
            } finally {
                connection.close()
            }

            val migratedDb = arcoDatabaseBuilderAt(path).build()
            try {
                val local = LocalRepository(migratedDb)
                assertEquals("旧数据", local.getProfile("legacy")?.nickname)
                assertNull(local.cachedLadderScore("u1"))
                local.replaceLadderRankingCache(listOf(row("7.1", "u1", 100)))
                assertEquals(100L, local.cachedLadderScore("u1"))
            } finally {
                migratedDb.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }
}
