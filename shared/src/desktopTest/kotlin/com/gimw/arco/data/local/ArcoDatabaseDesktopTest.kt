package com.gimw.arco.data.local

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.MatchSource
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * W3a 验收：desktop actual 的 builder 必须真能在 JVM 上建库读写
 * （KSP 为 desktop 目标生成的 ArcoDatabase_Impl + sqlite-bundled 原生驱动）。
 */
class ArcoDatabaseDesktopTest {
    @Test
    fun buildsDatabaseOnJvmAndRoundTripsMatchRow() = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-w3a-${System.nanoTime()}")
        check(dir.mkdirs())
        val db = arcoDatabaseBuilderAt(File(dir, "arco.db").absolutePath).build()
        try {
            val row = MatchEntity(
                gameUid = "u1",
                playAt = 1_700_000_000L,
                kill = 9,
                death = 3,
                assist = 2,
                result = "win",
                resultRaw = 1,
                source = MatchSource.OFFICIAL,
                fetchedByUid = "u1",
                schemaVersion = 1,
                syncedAt = 0L,
                cloudSynced = false,
            )
            assertEquals(1, db.matchDao().insertAll(listOf(row)).size)
            assertEquals(1, db.matchDao().count("u1"))
            assertEquals(listOf(row), db.matchDao().listForGame("u1"))
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    /**
     * 「最近战绩」的空值契约（2026-10-29 v4）：`MAX(playAt)` 在无行时返回单行单列 NULL，
     * Room 必须把它映射成 **null** 而不是 0 —— UI 靠 null 让整行不渲染，映射成 0 就显「最近战绩 1970/1/1」。
     * 顺带钉住按 uid 隔离：跨账号泄漏会把别人的局显示成「他的最近战绩」。
     */
    @Test
    fun observeMaxPlayAtEmitsNullWhenNoRowAndMaxPerUid() = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-maxplayat-${System.nanoTime()}")
        check(dir.mkdirs())
        val db = arcoDatabaseBuilderAt(File(dir, "arco.db").absolutePath).build()
        try {
            assertNull("无行必须是 null，不能是 0", db.matchDao().observeMaxPlayAt("u1").first())
            db.matchDao().insertAll(listOf(match("u1", 1_700_000_000L), match("u1", 1_800_000_000L)))
            assertEquals(1_800_000_000L, db.matchDao().observeMaxPlayAt("u1").first())
            assertNull("他人的行不计入", db.matchDao().observeMaxPlayAt("u2").first())
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    /**
     * v7→v8→v9 真实迁移链：
     * - v8：存量 `syncedAt` 秒口径 ×1000；
     * - v9：删除 `rawKv`，按旧占位语义生成 `source`/`fetchedByUid`
     *   （`''` ⇒ peer；`'[]'` ⇒ cloud；其它 ⇒ official + 自身 uid）。
     *
     * 直连 SQLite 造 v8 表后逐条调用迁移，避免 Room 身份哈希把测试绑死在某个 schema 快照。
     */
    @Test
    fun migration7To9ConvertsSyncedAtAndDropsRawKv() {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-v9-migration-${System.nanoTime()}")
        check(dir.mkdirs())
        val path = File(dir, "arco.db").absolutePath
        try {
            val connection = BundledSQLiteDriver().open(path)
            try {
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
                    """INSERT INTO `matches`
                      (`gameUid`, `playAt`, `kill`, `death`, `assist`, `result`, `resultRaw`,
                       `rawKv`, `schemaVersion`, `syncedAt`, `cloudSynced`)
                      VALUES
                      ('sec', 1001, NULL, NULL, NULL, NULL, NULL, '', 1, 1760000000, 0),
                      ('ms', 1002, NULL, NULL, NULL, NULL, NULL, '[]', 1, 1760000000000, 1),
                      ('zero', 1003, 1, 2, 3, 'WIN', 1, '[[\"k\",1]]', 1, 0, 0)"""
                )

                ArcoDatabase.MIGRATION_7_8.migrate(connection)
                ArcoDatabase.MIGRATION_8_9.migrate(connection)

                val rows = queryRows(
                    connection,
                    "SELECT `gameUid`, `source`, `fetchedByUid`, `syncedAt` FROM `matches` ORDER BY `playAt`",
                )
                assertEquals(listOf("sec", MatchSource.PEER, null, "1760000000000"), rows[0])
                assertEquals(listOf("ms", MatchSource.CLOUD, null, "1760000000000"), rows[1])
                assertEquals(listOf("zero", MatchSource.OFFICIAL, "zero", "0"), rows[2])

                val columns = queryRows(connection, "PRAGMA table_info(`matches`)").map { it[1] }
                assertFalse("rawKv 列必须已删除", columns.contains("rawKv"))
                assertTrue(columns.contains("source"))
                assertTrue(columns.contains("fetchedByUid"))
            } finally {
                connection.close()
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    /**
     * D-3 回归（2026-11-19）：云恢复判据只认**本人行**（`source <> 'peer'`）。
     *
     * 事故形态：账号先被别的账号当同玩者浏览过 ⇒ 本机已有较新的 `source='peer'` 占位行；
     * 之后该账号首次登录时，旧的 `count` / `maxPlayAt` 会把占位行当成本机数据
     * ⇒ `localEmpty=false` + 水位被顶到最新 ⇒ 增量恢复，云端更早历史永不回补。
     */
    @Test
    fun ownRowPredicatesIgnorePeerPlaceholdersForCloudRestore() = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "arco-d3-own-${System.nanoTime()}")
        check(dir.mkdirs())
        val db = arcoDatabaseBuilderAt(File(dir, "arco.db").absolutePath).build()
        try {
            db.matchDao().insertAll(
                listOf(
                    match("uid1", 1_700_000_000L, source = MatchSource.CLOUD), // 本人云端行（较旧）
                    match("uid1", 1_800_000_000L, source = MatchSource.PEER), // 同玩占位行（较新）
                ),
            )
            assertEquals("总行数含占位行", 2, db.matchDao().count("uid1"))
            assertEquals("本人行只算 source<>'peer'", 1, db.matchDao().countOwnMatches("uid1"))
            assertEquals(1_700_000_000L, db.matchDao().maxOwnPlayAt("uid1"))
            assertEquals(
                "可见水位仍含占位行（展示语义，不用于恢复）",
                1_800_000_000L,
                db.matchDao().maxPlayAt("uid1"),
            )

            // 只有占位行 ⇒ 本人判空 ⇒ restoreSinceOf(null) = 全量。
            db.matchDao().insertAll(listOf(match("uid2", 1_900_000_000L, source = MatchSource.PEER)))
            assertEquals(0, db.matchDao().countOwnMatches("uid2"))
            assertNull("无本人行必须是 null（触发全量）", db.matchDao().maxOwnPlayAt("uid2"))
            assertEquals(1_900_000_000L, db.matchDao().maxPlayAt("uid2"))
        } finally {
            db.close()
            dir.deleteRecursively()
        }
    }

    private fun queryRows(connection: SQLiteConnection, sql: String): List<List<String?>> {
        val stmt = connection.prepare(sql)
        return try {
            val rows = mutableListOf<List<String?>>()
            while (stmt.step()) {
                rows += (0 until stmt.getColumnCount()).map { i ->
                    if (stmt.isNull(i)) null else stmt.getText(i)
                }
            }
            rows
        } finally {
            stmt.close()
        }
    }

    private fun match(
        gameUid: String,
        playAt: Long,
        syncedAt: Long = 0L,
        source: String = MatchSource.PEER,
        fetchedByUid: String? = null,
    ) = MatchEntity(
        gameUid = gameUid,
        playAt = playAt,
        kill = null,
        death = null,
        assist = null,
        result = null,
        resultRaw = null,
        source = source,
        fetchedByUid = fetchedByUid,
        schemaVersion = 1,
        syncedAt = syncedAt,
        cloudSynced = false,
    )
}
