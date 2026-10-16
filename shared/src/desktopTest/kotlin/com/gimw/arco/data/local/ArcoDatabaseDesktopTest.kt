package com.gimw.arco.data.local

import com.gimw.arco.data.local.entity.MatchEntity
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
                rawKv = "[]",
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
}
