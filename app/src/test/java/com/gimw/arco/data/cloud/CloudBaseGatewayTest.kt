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

class CloudBaseGatewayTest {

    private class FakeHttp(
        var session: SigninSession? = SigninSession(accessToken = "tok-1", uid = "cloud-uid-9"),
    ) : CloudBaseHttp {
        var signinCalls = 0
        var lastSigninUsername: String? = null
        var lastSigninPassword: String? = null

        data class InsertCall(val table: String, val rows: List<JsonObject>)
        val inserts = ArrayList<InsertCall>()

        private val selectResponses = LinkedHashMap<String, List<JsonObject>>()
        val selectQueries = ArrayList<String>()

        fun enqueueSelect(table: String, rows: List<JsonObject>) {
            selectResponses[table] = rows
        }

        override suspend fun signin(username: String, password: String): SigninSession {
            signinCalls++
            lastSigninUsername = username
            lastSigninPassword = password
            return session ?: throw CloudException.InvalidCredentials(4043)
        }

        override suspend fun pgInsert(accessToken: String, table: String, rows: List<JsonObject>): Int {
            inserts.add(InsertCall(table, rows))
            return rows.size
        }

        override suspend fun pgSelect(accessToken: String, table: String, encodedQuery: String): List<JsonObject> {
            selectQueries.add("$table?$encodedQuery")
            val allRows = selectResponses[table] ?: return emptyList()
            val offsetMatch = Regex("offset=(\\d+)").find(encodedQuery)
            val offset = offsetMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val limitMatch = Regex("limit=(\\d+)").find(encodedQuery)
            val limit = limitMatch?.groupValues?.get(1)?.toIntOrNull() ?: allRows.size
            return allRows.drop(offset).take(limit)
        }
    }

    private class FixedSalt(private val value: String) : SaltProvider {
        override fun salt(): String = value
    }

    private fun match(playAt: Long = 1_730_000_000L) = MatchEntity(
        gameUid = GAME_UID,
        levelId = "7027512957",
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
        levelId = "7027512957",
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

    // ------------------------------------------------------------------ disabled

    @Test
    fun emptySalt_uploadIsDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val result = CloudBaseGateway(fake, FixedSalt("")).uploadNew(listOf(match()), levelStat, profile)
        assertFalse(result.ok)
        assertEquals(CloudBaseGateway.MESSAGE_DISABLED, result.message)
        assertEquals(0, fake.signinCalls)
        assertTrue(fake.inserts.isEmpty())
    }

    @Test
    fun emptySalt_downloadIsDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val snapshot = CloudBaseGateway(fake, FixedSalt("")).downloadCloudData(GAME_UID)
        assertFalse(snapshot.ok)
        assertEquals(CloudBaseGateway.MESSAGE_DISABLED, snapshot.message)
        assertEquals(0, fake.signinCalls)
        assertTrue(fake.inserts.isEmpty())
    }

    // ------------------------------------------------------------------ upload

    @Test
    fun upload_signsInDerivedAccount_andInjectsCloudUidIntoEveryRow() = runTest {
        val fake = FakeHttp()
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).uploadNew(
            matches = listOf(match(1_730_000_001L), match(1_730_000_002L)),
            levelStat = levelStat,
            profile = profile,
        )
        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(2, result.uploadedMatches)

        assertEquals(1, fake.signinCalls)
        assertEquals(cloudUsername(GAME_UID), fake.lastSigninUsername)
        assertEquals(cloudPassword(SALT, GAME_UID), fake.lastSigninPassword)

        assertEquals(3, fake.inserts.size)
        fake.inserts.forEach { call ->
            call.rows.forEach { row ->
                assertEquals("cloud-uid-9", row["cloud_uid"]?.jsonPrimitive?.content)
            }
        }
        val matchRow = fake.inserts[0].rows[0]
        assertEquals(GAME_UID, matchRow["game_uid"]?.jsonPrimitive?.content)
        assertEquals("1730000001", matchRow["play_at"]?.jsonPrimitive?.content)
        assertFalse("凭据类字段绝不能上云", matchRow.keys.any { isForbiddenKey(it) })
    }

    @Test
    fun upload_batchesAtMost200PerInsert() = runTest {
        val fake = FakeHttp()
        val many = (0 until 250).map { match(1_730_000_000L + it) }
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).uploadNew(many, null, null)
        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(250, result.uploadedMatches)
        assertEquals(listOf(200, 50), fake.inserts.map { it.rows.size })
    }

    @Test
    fun upload_secondCall_reusesCachedSession() = runTest {
        val fake = FakeHttp()
        val gateway = CloudBaseGateway(fake, FixedSalt(SALT))
        gateway.uploadNew(listOf(match()), null, null)
        gateway.uploadNew(listOf(match(1_730_000_009L)), null, null)
        assertEquals(1, fake.signinCalls)
    }

    @Test
    fun upload_signinFails_returnsNotOk_andNeverWrites() = runTest {
        val fake = FakeHttp(session = null)
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).uploadNew(listOf(match()), null, null)
        assertFalse(result.ok)
        assertTrue(fake.inserts.isEmpty())
    }

    @Test
    fun upload_withoutCloudUid_refusesToWrite() = runTest {
        val fake = FakeHttp(session = SigninSession(accessToken = "tok", uid = null))
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).uploadNew(listOf(match()), levelStat, profile)
        assertFalse(result.ok)
        assertEquals(CloudBaseGateway.MESSAGE_NO_CLOUD_UID, result.message)
        assertTrue(fake.inserts.isEmpty())
    }

    // ------------------------------------------------------------------ whitelist

    @Test
    fun writeGate_forbiddenRow_throwsAndSendsNothing() = runTest {
        val fake = FakeHttp()
        val gateway = CloudBaseGateway(fake, FixedSalt(SALT))
        val bad = buildJsonObject {
            put("cloud_uid", "cloud-uid-9")
            put("game_uid", GAME_UID)
            put("password", "leak-me-not")
        }
        val thrown: Throwable? = try {
            gateway.insertRows("tok-1", CloudBaseGateway.TABLE_MATCHES, listOf(bad))
            null
        } catch (t: Throwable) {
            t
        }
        assertTrue("白名单必须拦下", thrown is IllegalStateException)
        assertTrue(fake.inserts.isEmpty())
    }

    // ------------------------------------------------------------------ download

    @Test
    fun download_pagesMatches_andFetchesLevelStatsAndSeasons() = runTest {
        val fake = FakeHttp()
        val page1 = (0 until 200).map { pgMatchRow(1_730_000_000L + it) }
        val page2 = listOf(pgMatchRow(1_730_009_900L))
        fake.enqueueSelect(CloudBaseGateway.TABLE_MATCHES, page1 + page2)
        fake.enqueueSelect(CloudBaseGateway.TABLE_LEVEL_STATS, listOf(pgLevelStatRow()))
        fake.enqueueSelect(CloudBaseGateway.TABLE_SEASONS, listOf(pgSeasonRow()))

        val snapshot = CloudBaseGateway(fake, FixedSalt(SALT)).downloadCloudData(GAME_UID)

        assertTrue(snapshot.message.orEmpty(), snapshot.ok)
        assertEquals(201, snapshot.matches.size)
        assertEquals(1, snapshot.levelStats.size)
        assertEquals(1, snapshot.seasons.size)

        val matchQuery = fake.selectQueries.first { it.startsWith("arco_matches?") }
        assertTrue(matchQuery.contains("cloud_uid=eq.cloud-uid-9"))
        assertTrue(matchQuery.contains("game_uid=eq.$GAME_UID"))
        assertTrue(matchQuery.contains("order=play_at.asc"))
        assertTrue(matchQuery.contains("limit=200"))

        val lsQuery = fake.selectQueries.first { it.startsWith("arco_level_stats?") }
        assertTrue(lsQuery.contains("order=captured_at.desc"))
        assertTrue(lsQuery.contains("limit=180"))

        val seasonQuery = fake.selectQueries.first { it.startsWith("arco_seasons?") }
        assertFalse("seasons 查询不含 cloud_uid", seasonQuery.contains("cloud_uid"))
        assertTrue(seasonQuery.contains("order=season_key.asc"))
    }

    @Test
    fun download_emptyResponse_yieldsEmptySnapshot() = runTest {
        val fake = FakeHttp()
        val snapshot = CloudBaseGateway(fake, FixedSalt(SALT)).downloadCloudData(GAME_UID)
        assertTrue(snapshot.ok)
        assertTrue(snapshot.matches.isEmpty())
    }

    @Test
    fun download_pgSelectFails_doesNotThrow() = runTest {
        val fake = object : CloudBaseHttp {
            override suspend fun signin(username: String, password: String) = SigninSession("tok", "uid-1")
            override suspend fun pgInsert(accessToken: String, table: String, rows: List<JsonObject>): Int = 0
            override suspend fun pgSelect(accessToken: String, table: String, encodedQuery: String): List<JsonObject> =
                throw CloudException.Transport(500)
        }
        val snapshot = CloudBaseGateway(fake, FixedSalt(SALT)).downloadCloudData(GAME_UID)
        assertFalse(snapshot.ok)
    }

    // ------------------------------------------------------------------ public games

    @Test
    fun publicGames_queryIsPlayAtRangeAscendingWithPageSize() = runTest {
        val fake = FakeHttp()
        fake.enqueueSelect(CloudBaseGateway.TABLE_PUBLIC_GAMES, listOf(pgPublicRow(1_730_000_000L, "888")))
        val result = CloudBaseGateway(fake, FixedSalt(SALT))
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

        val result = CloudBaseGateway(fake, FixedSalt(SALT))
            .fetchPublicGames(GAME_UID, 1_730_000_000L, 1_730_999_999L)

        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(201, result.rows.size)
        assertEquals(1_730_000_000L, result.rows.first().playAt)
        assertEquals(1_730_000_200L, result.rows.last().playAt)
        assertEquals(2, fake.selectQueries.count { it.startsWith("arco_public_games?") })
    }

    @Test
    fun emptySalt_publicGamesAreDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val result = CloudBaseGateway(fake, FixedSalt("")).fetchPublicGames(GAME_UID, 0L, 10L)
        assertFalse(result.ok)
        assertEquals(PublicGamesResult.DISABLED, result)
        assertEquals(0, fake.signinCalls)
        assertTrue(fake.selectQueries.isEmpty())
    }

    @Test
    fun publicGames_signinFails_returnsNotOk_andNoSelect() = runTest {
        val fake = FakeHttp(session = null)
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).fetchPublicGames(GAME_UID, 0L, 10L)
        assertFalse(result.ok)
        assertTrue(result.rows.isEmpty())
        assertTrue(fake.selectQueries.isEmpty())
    }

    @Test
    fun publicGames_pgSelectFails_doesNotThrow() = runTest {
        val fake = object : CloudBaseHttp {
            override suspend fun signin(username: String, password: String) = SigninSession("tok", "uid-1")
            override suspend fun pgInsert(accessToken: String, table: String, rows: List<JsonObject>): Int = 0
            override suspend fun pgSelect(accessToken: String, table: String, encodedQuery: String): List<JsonObject> =
                throw CloudException.Transport(500)
        }
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).fetchPublicGames(GAME_UID, 0L, 10L)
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
        put("level_id", "7027512957")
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
        put("level_id", "7027512957")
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
        const val SALT = "unit-test-salt-not-a-real-credential"
    }
}
