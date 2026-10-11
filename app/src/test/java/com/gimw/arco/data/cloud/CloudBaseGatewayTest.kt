package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 网关 = 「JWT + PostgREST」薄封装。全 fake 票源、全 fake HTTP：不碰外网、不碰 Room。
 *
 * T17 阶段 3 换库：原「派生云口令 + signin」相关用例随那条链路一起作废，
 * 由「Disabled 一票不发」「401 只重取一张票」两类用例替代。
 */
class CloudBaseGatewayTest {

    private class FakeHttp : CloudBaseHttp {
        var unauthorizedTimes = 0
        var selectFailsWith: CloudException? = null

        data class InsertCall(val jwt: String, val table: String, val rows: List<JsonObject>)
        val inserts = ArrayList<InsertCall>()

        private val selectResponses = LinkedHashMap<String, List<JsonObject>>()
        val selectQueries = ArrayList<String>()

        fun enqueueSelect(table: String, rows: List<JsonObject>) {
            selectResponses[table] = rows
        }

        private fun rejectUnauthorized(): Boolean {
            if (unauthorizedTimes <= 0) return false
            unauthorizedTimes--
            return true
        }

        override suspend fun pgInsert(jwt: String, table: String, rows: List<JsonObject>): Int {
            if (rejectUnauthorized()) throw CloudException.Unauthorized
            inserts.add(InsertCall(jwt, table, rows))
            return rows.size
        }

        override suspend fun pgSelect(jwt: String, table: String, encodedQuery: String): List<JsonObject> {
            if (rejectUnauthorized()) throw CloudException.Unauthorized
            selectFailsWith?.let { throw it }
            selectQueries.add("$table?$encodedQuery")
            val allRows = selectResponses[table] ?: return emptyList()
            val offset = Regex("offset=(\\d+)").find(encodedQuery)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val limit = Regex("limit=(\\d+)").find(encodedQuery)?.groupValues?.get(1)?.toIntOrNull()
                ?: allRows.size
            return allRows.drop(offset).take(limit)
        }
    }

    /** 假票源：真缓存策略由 CloudAccessTest 覆盖，这里只管「给不给票」。 */
    private class FakeTokens(
        var token: CloudToken? = CloudToken("jwt-1", cloudUsername(GAME_UID), Long.MAX_VALUE / 4),
    ) : CloudTokens {
        var calls = 0
        var invalidations = 0

        override suspend fun token(gameUid: String): CloudToken {
            calls++
            return token ?: throw CloudException.Disabled
        }

        override fun invalidate(gameUid: String) {
            invalidations++
        }
    }

    private fun match(playAt: Long = 1_730_000_000L) = MatchEntity(
        gameUid = GAME_UID,
        playAt = playAt,
        kill = 3,
        death = 1,
        assist = 2,
        result = "WIN",
        resultRaw = 1,
        rawKv = "[]",
        schemaVersion = 2,
        syncedAt = 1_730_000_500L,
        cloudSynced = false,
    )

    private val levelStat = LevelStatEntity(
        gameUid = GAME_UID,
        capturedAt = 1_730_000_600L,
        totalPlaySeconds = 3600L,
        lastPlayAt = 1_730_000_000L,
        officialTotalMatches = 76L,
        isFavorited = true,
    )

    private val profile = ProfileEntity(
        gameUid = GAME_UID,
        nickname = "测试昵称",
        avatarType = 1,
        avatarFullKey = "full-key",
        avatarThumbKey = "thumb-key",
        fetchedAt = 1_730_000_700L,
    )

    // ------------------------------------------------------------------ 一票不发（拿不到 JWT）

    @Test
    fun noJwt_uploadIsDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val tokens = FakeTokens(token = null)
        val result = CloudBaseGateway(fake, tokens).uploadNew(listOf(match()), levelStat, profile)
        assertFalse(result.ok)
        assertEquals(CloudBaseGateway.MESSAGE_DISABLED, result.message)
        assertEquals(1, tokens.calls)
        assertTrue(fake.inserts.isEmpty())
    }

    @Test
    fun noJwt_downloadIsDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val snapshot = CloudBaseGateway(fake, FakeTokens(token = null)).downloadCloudData(GAME_UID)
        assertFalse(snapshot.ok)
        assertEquals(CloudBaseGateway.MESSAGE_DISABLED, snapshot.message)
        assertTrue(fake.selectQueries.isEmpty())
    }

    @Test
    fun noJwt_publicGamesAreDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val result = CloudBaseGateway(fake, FakeTokens(token = null)).fetchPublicGames(GAME_UID, 0L, 10L)
        assertFalse(result.ok)
        assertEquals(PublicGamesResult.DISABLED, result)
        assertTrue(fake.selectQueries.isEmpty())
    }

    @Test
    fun authFailure_uploadReportsFailure_notDisabled() = runTest {
        val fake = FakeHttp()
        val thrown = CloudException.InvalidCredentials(401)
        // Edge Function 明确拒了扫码凭据 ⇒ 必须按失败上报（UI 显云失败），不能当「未启用」静默
        val failing = object : CloudTokens {
            override suspend fun token(gameUid: String): CloudToken = throw thrown
            override fun invalidate(gameUid: String) = Unit
        }
        val result = CloudBaseGateway(fake, failing).uploadNew(listOf(match()), null, null)
        assertFalse(result.ok)
        assertEquals(thrown.message, result.message)
        assertTrue(fake.inserts.isEmpty())
    }

    // ------------------------------------------------------------------ 上行

    @Test
    fun upload_injectsJwtSubjectAsCloudUidIntoEveryRow() = runTest {
        val fake = FakeHttp()
        val tokens = FakeTokens()
        val result = CloudBaseGateway(fake, tokens).uploadNew(
            matches = listOf(match(1_730_000_001L), match(1_730_000_002L)),
            levelStat = levelStat,
            profile = profile,
        )
        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(2, result.uploadedMatches)

        assertEquals(3, fake.inserts.size)
        fake.inserts.forEach { call ->
            assertEquals("jwt-1", call.jwt)
            call.rows.forEach { row ->
                assertEquals("sub 即 cloud_uid", "u$GAME_UID", row["cloud_uid"]?.jsonPrimitive?.content)
            }
        }
        val matchRow = fake.inserts[0].rows[0]
        assertEquals(GAME_UID, matchRow["game_uid"]?.jsonPrimitive?.content)
        assertEquals("1730000001", matchRow["play_at"]?.jsonPrimitive?.content)
        assertFalse("凭据类字段绝不能上云", matchRow.keys.any { isForbiddenKey(it) })
    }

    /**
     * 上行列集 = 与云端新列集一一对死的契约（云侧 migration 由主代理执行）：
     * level_id 全库恒定 ⇒ 纯冗余，删；arco_accounts 只留 uid + 时间戳，
     * 昵称/头像不落云（展示按 UID 现拉 creator/home_info，占位头像已内置）。
     */
    @Test
    fun upload_payloadColumnSets_areTheCloudColumnSets() = runTest {
        val fake = FakeHttp()
        CloudBaseGateway(fake, FakeTokens()).uploadNew(listOf(match()), levelStat, profile)

        val columns = fake.inserts.associate { it.table to it.rows.first().keys }
        assertEquals(
            setOf(
                "cloud_uid", "game_uid", "play_at", "kill", "death", "assist",
                "result", "result_raw", "raw_kv", "schema_version", "synced_at",
            ),
            columns[CloudBaseGateway.TABLE_MATCHES],
        )
        assertEquals(
            setOf(
                "cloud_uid", "game_uid", "captured_at", "total_play_seconds",
                "last_play_at", "official_total_matches", "is_favorited",
            ),
            columns[CloudBaseGateway.TABLE_LEVEL_STATS],
        )
        assertEquals(
            setOf("cloud_uid", "game_uid", "fetched_at"),
            columns[CloudBaseGateway.TABLE_ACCOUNTS],
        )
        columns.values.forEach { row ->
            assertFalse("level_id 不得再上行", row.contains("level_id"))
        }
    }

    @Test
    fun upload_batchesAtMost200PerInsert() = runTest {
        val fake = FakeHttp()
        val many = (0 until 250).map { match(1_730_000_000L + it) }
        val result = CloudBaseGateway(fake, FakeTokens()).uploadNew(many, null, null)
        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(250, result.uploadedMatches)
        assertEquals(listOf(200, 50), fake.inserts.map { it.rows.size })
    }

    @Test
    fun upload_emptyInput_neverTouchesTokenSource() = runTest {
        val fake = FakeHttp()
        val tokens = FakeTokens()
        val result = CloudBaseGateway(fake, tokens).uploadNew(emptyList(), null, null)
        assertTrue(result.ok)
        assertEquals(CloudBaseGateway.MESSAGE_NOTHING_TO_UPLOAD, result.message)
        assertEquals("没数据就不该去换票", 0, tokens.calls)
    }

    // ------------------------------------------------------------------ 401 只重取一次

    @Test
    fun upload_401_refetchesOneTicket_andReplaysOnce() = runTest {
        val fake = FakeHttp().apply { unauthorizedTimes = 1 }
        val tokens = FakeTokens()
        val result = CloudBaseGateway(fake, tokens).uploadNew(listOf(match()), null, null)
        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals("首张 + 重取一张", 2, tokens.calls)
        assertEquals(1, tokens.invalidations)
        assertEquals(1, fake.inserts.size)
    }

    @Test
    fun upload_still401AfterRefetch_failsAndStopsRetrying() = runTest {
        val fake = FakeHttp().apply { unauthorizedTimes = Int.MAX_VALUE }
        val tokens = FakeTokens()
        val result = CloudBaseGateway(fake, tokens).uploadNew(listOf(match()), null, null)
        assertFalse(result.ok)
        assertEquals("绝不重试风暴：两次封顶", 2, tokens.calls)
        assertEquals(1, tokens.invalidations)
        assertTrue(fake.inserts.isEmpty())
    }

    @Test
    fun download_401_refetchesOneTicket_andSucceeds() = runTest {
        val fake = FakeHttp().apply { unauthorizedTimes = 1 }
        fake.enqueueSelect(CloudBaseGateway.TABLE_MATCHES, listOf(pgMatchRow(1_730_000_000L)))
        val tokens = FakeTokens()
        val snapshot = CloudBaseGateway(fake, tokens).downloadCloudData(GAME_UID)
        assertTrue(snapshot.message.orEmpty(), snapshot.ok)
        assertEquals(1, snapshot.matches.size)
        assertEquals(2, tokens.calls)
    }

    // ------------------------------------------------------------------ 白名单

    @Test
    fun writeGate_forbiddenRow_throwsAndSendsNothing() = runTest {
        val fake = FakeHttp()
        val gateway = CloudBaseGateway(fake, FakeTokens())
        val bad = buildJsonObject {
            put("cloud_uid", "u$GAME_UID")
            put("game_uid", GAME_UID)
            put("password", "leak-me-not")
        }
        val thrown: Throwable? = try {
            gateway.insertRows("jwt-1", CloudBaseGateway.TABLE_MATCHES, listOf(bad))
            null
        } catch (t: Throwable) {
            t
        }
        assertTrue("白名单必须拦下", thrown is IllegalStateException)
        assertTrue(fake.inserts.isEmpty())
    }

    // ------------------------------------------------------------------ 下行

    @Test
    fun download_pagesMatches_andFetchesLevelStatsAndSeasons() = runTest {
        val fake = FakeHttp()
        val page1 = (0 until 200).map { pgMatchRow(1_730_000_000L + it) }
        val page2 = listOf(pgMatchRow(1_730_009_900L))
        fake.enqueueSelect(CloudBaseGateway.TABLE_MATCHES, page1 + page2)
        fake.enqueueSelect(CloudBaseGateway.TABLE_LEVEL_STATS, listOf(pgLevelStatRow()))
        fake.enqueueSelect(CloudBaseGateway.TABLE_SEASONS, listOf(pgSeasonRow()))

        val snapshot = CloudBaseGateway(fake, FakeTokens()).downloadCloudData(GAME_UID)

        assertTrue(snapshot.message.orEmpty(), snapshot.ok)
        assertEquals(201, snapshot.matches.size)
        assertEquals(1, snapshot.levelStats.size)
        assertEquals(1, snapshot.seasons.size)

        val matchQuery = fake.selectQueries.first { it.startsWith("arco_matches?") }
        assertTrue(matchQuery, matchQuery.contains("cloud_uid=eq.u$GAME_UID"))
        assertTrue(matchQuery, matchQuery.contains("game_uid=eq.$GAME_UID"))
        assertTrue(matchQuery, matchQuery.contains("order=play_at.asc"))
        assertTrue(matchQuery, matchQuery.contains("limit=200"))

        val lsQuery = fake.selectQueries.first { it.startsWith("arco_level_stats?") }
        assertTrue(lsQuery, lsQuery.contains("order=captured_at.desc"))
        assertTrue(lsQuery, lsQuery.contains("limit=180"))

        val seasonQuery = fake.selectQueries.first { it.startsWith("arco_seasons?") }
        assertFalse("seasons 查询不含 cloud_uid", seasonQuery.contains("cloud_uid"))
        assertTrue(seasonQuery, seasonQuery.contains("order=season_key.asc"))
    }

    @Test
    fun download_emptyResponse_yieldsEmptySnapshot() = runTest {
        val snapshot = CloudBaseGateway(FakeHttp(), FakeTokens()).downloadCloudData(GAME_UID)
        assertTrue(snapshot.ok)
        assertTrue(snapshot.matches.isEmpty())
    }

    @Test
    fun download_pgSelectFails_doesNotThrow() = runTest {
        val fake = FakeHttp().apply { selectFailsWith = CloudException.Transport(500) }
        val snapshot = CloudBaseGateway(fake, FakeTokens()).downloadCloudData(GAME_UID)
        assertFalse(snapshot.ok)
    }

    @Test
    fun download_tokenSourceFailure_reportsFailureNotThrow() = runTest {
        val failing = object : CloudTokens {
            override suspend fun token(gameUid: String): CloudToken = throw CloudException.Transport(null)
            override fun invalidate(gameUid: String) = Unit
        }
        val snapshot = CloudBaseGateway(FakeHttp(), failing).downloadCloudData(GAME_UID)
        assertFalse(snapshot.ok)
    }

    // ------------------------------------------------------------------ 公开对局

    @Test
    fun publicGames_queryIsPlayAtRangeAscendingWithPageSize() = runTest {
        val fake = FakeHttp()
        fake.enqueueSelect(CloudBaseGateway.TABLE_PUBLIC_GAMES, listOf(pgPublicRow(1_730_000_000L, "888")))
        val result = CloudBaseGateway(fake, FakeTokens())
            .fetchPublicGames(GAME_UID, 1_730_000_000L, 1_730_086_399L)

        assertTrue(result.message.orEmpty(), result.ok)
        val query = fake.selectQueries.first { it.startsWith("arco_public_games?") }
        assertTrue(query, query.contains("play_at=gte.1730000000"))
        assertTrue(query, query.contains("play_at=lte.1730086399"))
        assertTrue(query, query.contains("order=play_at.asc"))
        assertTrue(query, query.contains("limit=200"))
    }

    @Test
    fun publicGames_pagesUntilShortPage() = runTest {
        val fake = FakeHttp()
        val rows = (0 until 201).map { pgPublicRow(1_730_000_000L + it, "888") }
        fake.enqueueSelect(CloudBaseGateway.TABLE_PUBLIC_GAMES, rows)

        val result = CloudBaseGateway(fake, FakeTokens())
            .fetchPublicGames(GAME_UID, 1_730_000_000L, 1_730_999_999L)

        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(201, result.rows.size)
        assertEquals(1_730_000_000L, result.rows.first().playAt)
        assertEquals(1_730_000_200L, result.rows.last().playAt)
        assertEquals(2, fake.selectQueries.count { it.startsWith("arco_public_games?") })
    }

    @Test
    fun publicGames_pgSelectFails_doesNotThrow() = runTest {
        val fake = FakeHttp().apply { selectFailsWith = CloudException.Transport(500) }
        val result = CloudBaseGateway(fake, FakeTokens()).fetchPublicGames(GAME_UID, 0L, 10L)
        assertFalse(result.ok)
        assertEquals("云请求失败（HTTP 500）", result.message)
    }

    @Test
    fun mapPublicGameRow_readsNumbersStringsAndNulls() {
        val row = mapOf<String, Any?>(
            "play_at" to 1_730_000_000L,
            "game_uid" to "888",
            "result" to "WIN",
            "nickname" to null,
            "avatar_type" to 3L,
            "avatar_thumb_key" to null,
        )
        val mapped = mapPublicGameRow(row)
        assertNotNull(mapped)
        val gameRow = mapped!!
        assertEquals(1_730_000_000L, gameRow.playAt)
        assertEquals("888", gameRow.gameUid)
        assertEquals("WIN", gameRow.result)
        assertNull(gameRow.nickname)
        assertEquals(3, gameRow.avatarType)
        assertNull(gameRow.avatarThumbKey)

        // pgRowToMap 可能给 Double ⇒ 仍要收成 Long 秒
        val decimal = mapPublicGameRow(mapOf("play_at" to 1_730_000_001.0, "game_uid" to 888L))
        assertNotNull(decimal)
        assertEquals(1_730_000_001L, decimal!!.playAt)
        assertEquals("888", decimal.gameUid)
    }

    @Test
    fun mapPublicGameRow_missingKeyOrNullOrEmpty_isSkipped() {
        val noPlayAt = mapOf<String, Any?>("play_at" to null, "game_uid" to "888")
        assertNull(mapPublicGameRow(noPlayAt))

        val noUid = mapOf<String, Any?>("play_at" to 1_730_000_000L, "game_uid" to null)
        assertNull(mapPublicGameRow(noUid))

        val textPlayAt = mapOf<String, Any?>("play_at" to "1730000000", "game_uid" to "888")
        assertNull("play_at 必须是数字才能进实体", mapPublicGameRow(textPlayAt))

        val empty = emptyMap<String, Any?>()
        assertNull(mapPublicGameRow(empty))
    }

    // ------------------------------------------------------------------ helpers

    private fun pgMatchRow(playAt: Long) = buildJsonObject {
        put("game_uid", GAME_UID)
        put("play_at", playAt)
        put("kill", 3)
        put("death", 1)
        put("assist", 2)
        put("result", "WIN")
        put("result_raw", 1)
        put("raw_kv", "[]")
        put("schema_version", 2)
    }

    private fun pgPublicRow(
        playAt: Long,
        uid: String,
        result: String? = "WIN",
        nickname: String? = null,
    ) = buildJsonObject {
        put("play_at", playAt)
        put("game_uid", uid)
        put("result", result)
        put("nickname", nickname)
        put("avatar_type", 1)
        put("avatar_thumb_key", if (nickname == null) null else "thumb-key")
    }

    private fun pgLevelStatRow() = buildJsonObject {
        put("game_uid", GAME_UID)
        put("captured_at", 1_730_000_600L)
        put("total_play_seconds", 3600L)
        put("last_play_at", 1_730_000_000L)
        put("official_total_matches", 76L)
        put("is_favorited", true)
    }

    private fun pgSeasonRow() = buildJsonObject {
        put("season_key", "4.2")
        put("name", "Version 4.2")
        put("version_label", "v4.2")
        put("prep_start", 10L)
        put("prep_end", 20L)
        put("play_start", 30L)
        put("play_end", 40L)
        put("show_start", 50L)
        put("show_end", 60L)
        put("whole_start", 10L)
        put("whole_end", 60L)
        put("ann_id", 123L)
        put("source", "official")
        put("parsed_by", 2)
        put("captured_at", 70L)
    }

    private companion object {
        const val GAME_UID = "261958214"
    }
}
