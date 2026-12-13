package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import com.gimw.arco.data.local.entity.SeasonEntity
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 网关 = 「JWT + PostgREST」薄封装。全 fake 票源、全 fake HTTP：不碰外网、不碰 Room。
 *
 * T17 阶段 3 换库：原「派生云口令 + signin」相关用例随那条链路一起作废，
 * 由「Disabled 一票不发」「401 只重取一张票」两类用例替代。
 */
class CloudBaseGatewayTest {

    /** 天梯 RPC 走本类自带 OkHttp（`CloudBaseHttp` 无 RPC 路）⇒ 这三段用真 MockWebServer 打桩。 */
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun gateway(tokens: CloudTokens = FakeTokens()): CloudBaseGateway =
        CloudBaseGateway(FakeHttp(), tokens, baseUrl = server.url("").toString().trimEnd('/'))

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
        var coolingDown: Boolean = false,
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

        override fun isCoolingDown(gameUid: String): Boolean = coolingDown
    }

    private fun match(playAt: Long = 1_730_000_000L) = MatchEntity(
        gameUid = GAME_UID,
        playAt = playAt,
        kill = 3,
        death = 1,
        assist = 2,
        result = "WIN",
        resultRaw = 1,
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
            // 🔴 2026-10-14 云侧精简（R10）：result/raw_kv/synced_at 不再上云（migration 008 已删列）
            setOf(
                "cloud_uid", "game_uid", "play_at", "kill", "death", "assist",
                "result_raw", "schema_version",
            ),
            columns[CloudBaseGateway.TABLE_MATCHES],
        )
        assertEquals(
            // 🔴 2026-12-13：`is_favorited` 已停止上行（云端列在旧版写入被硬拒绝后才删；
            //    在此之前列必须保留，否则线上 vc68 的 insert 会因未知键 400）。
            setOf(
                "cloud_uid", "game_uid", "captured_at",
                "last_play_at",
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

    // ------------------------------------------------------------------ 冷却重放语义（Bug 1 回归）

    /**
     * 🔴 2026-10-26：冷却期内 `token()` 直接重抛旧失败、**一个请求都没发**。
     * 这条结果必须标 `replayed`，否则 SyncOrchestrator 会刷新回执时间戳（「切号就出现 1 分钟前」）。
     */
    @Test
    fun upload_failureFromCooldownReplay_isMarkedReplayed() = runTest {
        val thrown = CloudException.Transport(503)
        val failing = object : CloudTokens {
            override suspend fun token(gameUid: String): CloudToken = throw thrown
            override fun invalidate(gameUid: String) = Unit
            override fun isCoolingDown(gameUid: String) = true
        }
        val result = CloudBaseGateway(FakeHttp(), failing).uploadNew(listOf(match()), null, null)
        assertFalse(result.ok)
        assertTrue("负缓存重放不得被当成新失败", result.replayed)
        assertEquals(CloudException.Transport(503).message, result.message)
    }

    /** 真实请求失败（非冷却重放）仍必须如实上报，不能被误标成 replayed 而丢掉 T5 可见性。 */
    @Test
    fun upload_realFailure_isNotMarkedReplayed() = runTest {
        val thrown = CloudException.Transport(503)
        val failing = object : CloudTokens {
            override suspend fun token(gameUid: String): CloudToken = throw thrown
            override fun invalidate(gameUid: String) = Unit
        }
        val result = CloudBaseGateway(FakeHttp(), failing).uploadNew(listOf(match()), null, null)
        assertFalse(result.ok)
        assertFalse(result.replayed)
        assertEquals(CloudException.Transport(503).message, result.message)
    }

    @Test
    fun upload_success_isNeverMarkedReplayed_evenWhenCoolingFlagSet() = runTest {
        val tokens = FakeTokens(coolingDown = true)
        val result = CloudBaseGateway(FakeHttp(), tokens).uploadNew(listOf(match()), null, null)
        assertTrue(result.message.orEmpty(), result.ok)
        assertFalse(result.replayed)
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
        assertEquals(CloudException.Transport(500).message, result.message)
    }

    // ------------------------------------------------------------------ 定向自愈（P0-4，2026-11-14）

    @Test
    fun peerGames_incrementalFiltersByUidAndWatermark_singleRequest() = runTest {
        val fake = FakeHttp()
        fake.enqueueSelect(CloudBaseGateway.TABLE_PUBLIC_GAMES, listOf(pgPublicRow(1_730_090_000L, "277195128")))
        val result = CloudBaseGateway(fake, FakeTokens())
            .fetchPeerGames(GAME_UID, peerUid = "277195128", fromSec = 1_730_000_000L, limit = 200)

        assertTrue(result.message.orEmpty(), result.ok)
        val query = fake.selectQueries.single { it.startsWith("arco_public_games?") }
        // 🔴 服务端下推 game_uid 过滤 + 水位增量；单请求（不翻页）
        assertTrue(query, query.contains("game_uid=eq.277195128"))
        assertTrue(query, query.contains("play_at=gte.1730000000"))
        assertTrue(query, query.contains("order=play_at.asc"))
        assertTrue(query, query.contains("limit=200"))
        assertEquals(1, fake.selectQueries.count { it.startsWith("arco_public_games?") })
        assertEquals(1_730_090_000L, result.rows.single().playAt)
    }

    @Test
    fun peerGames_firstPullRequestsNewestDescending_singleRequest() = runTest {
        val fake = FakeHttp()
        fake.enqueueSelect(CloudBaseGateway.TABLE_PUBLIC_GAMES, listOf(pgPublicRow(1_730_090_000L, "277195128")))
        val result = CloudBaseGateway(fake, FakeTokens())
            .fetchPeerGames(GAME_UID, peerUid = "277195128", fromSec = null, limit = 200)

        assertTrue(result.message.orEmpty(), result.ok)
        val query = fake.selectQueries.single { it.startsWith("arco_public_games?") }
        assertTrue(query, query.contains("game_uid=eq.277195128"))
        assertTrue(query, query.contains("order=play_at.desc"))
        assertTrue(query, query.contains("limit=200"))
        // 🔴 无水位 ⇒ 不带 play_at 下界（对任意不活跃玩家都能给出真实最晚一局）
        assertFalse(query.contains("play_at=gte"))
        assertEquals(1, fake.selectQueries.count { it.startsWith("arco_public_games?") })
    }

    @Test
    fun peerGames_limitClampedToPageSize() = runTest {
        val fake = FakeHttp()
        fake.enqueueSelect(CloudBaseGateway.TABLE_PUBLIC_GAMES, emptyList())
        CloudBaseGateway(fake, FakeTokens())
            .fetchPeerGames(GAME_UID, peerUid = "277195128", fromSec = null, limit = 5_000)
        val query = fake.selectQueries.single { it.startsWith("arco_public_games?") }
        assertTrue(query, query.contains("limit=200"))
    }

    @Test
    fun peerGames_pgSelectFails_doesNotThrow() = runTest {
        val fake = FakeHttp().apply { selectFailsWith = CloudException.Transport(500) }
        val result = CloudBaseGateway(fake, FakeTokens())
            .fetchPeerGames(GAME_UID, peerUid = "277195128", fromSec = null, limit = 200)
        assertFalse(result.ok)
    }

    @Test
    fun mapPublicGameRow_readsNumbersStringsAndNulls() {
        val row = mapOf<String, Any?>(
            "play_at" to 1_730_000_000L,
            "game_uid" to "888",
            "result_raw" to 1,
            "nickname" to null,
            "avatar_type" to 3L,
            "avatar_thumb_key" to null,
        )
        val mapped = mapPublicGameRow(row)
        assertNotNull(mapped)
        val gameRow = mapped!!
        assertEquals(1_730_000_000L, gameRow.playAt)
        assertEquals("888", gameRow.gameUid)
        assertEquals(1, gameRow.resultRaw)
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

    // ------------------------------------------------------------------ 端外天梯 · 上报

    @Test
    fun ladderSubmit_204_isSuccess() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(gateway().submitLadderScore(GAME_UID, "4.2", 12345L))

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("${ArcoConstants.SUPABASE_REST_PREFIX}/rpc/arco_submit_ladder_score", req.path)
        assertEquals("写路必须带用户票", "Bearer jwt-1", req.getHeader("Authorization"))
        assertEquals(ArcoConstants.SUPABASE_ANON_KEY, req.getHeader("apikey"))
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("\"p_season\":\"4.2\""))
        assertTrue(body, body.contains("\"p_score\":12345"))
    }

    /** 🔴 判据回归：void RPC 成功既可能是 204 也可能是 200（热度 workflow 踩过「只认 200」的坑）。 */
    @Test
    fun ladderSubmit_200_isAlsoSuccess() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))
        assertTrue(gateway().submitLadderScore(GAME_UID, "4.2", 7L))
    }

    @Test
    fun ladderSubmit_500_returnsFalse_andNeverThrows() = runTest {
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"message":"boom"}"""))
        assertFalse(gateway().submitLadderScore(GAME_UID, "4.2", 7L))
        assertEquals("失败绝不重试（上报是幂等的，重试交由下一轮合并上行）", 1, server.requestCount)
    }

    @Test
    fun ladderSubmit_401_refetchesOneTicket_andReplaysOnce() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(204))
        val tokens = FakeTokens()
        assertTrue(gateway(tokens).submitLadderScore(GAME_UID, "4.2", 7L))
        assertEquals("首张 + 重取一张", 2, tokens.calls)
        assertEquals(1, tokens.invalidations)
    }

    @Test
    fun ladderSubmit_still401AfterRefetch_returnsFalse() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))
        server.enqueue(MockResponse().setResponseCode(401))
        val tokens = FakeTokens()
        assertFalse(gateway(tokens).submitLadderScore(GAME_UID, "4.2", 7L))
        assertEquals("绝不重试风暴：两次封顶", 2, tokens.calls)
    }

    /** 拿不到票 ⇒ 一个请求都不发（与 uploadNew 同级纪律）。 */
    @Test
    fun ladderSubmit_noTicket_sendsNothing_andReturnsFalse() = runTest {
        val ok = gateway(FakeTokens(token = null)).submitLadderScore(GAME_UID, "4.2", 7L)
        assertFalse(ok)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun ladderVisibility_sendsPVisibleZeroAndAccepts204() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(gateway().setLadderVisibility(GAME_UID, LADDER_VISIBLE_UNLISTED))

        val req = server.takeRequest()
        assertEquals("${ArcoConstants.SUPABASE_REST_PREFIX}/rpc/arco_set_ladder_visibility", req.path)
        assertEquals("Bearer jwt-1", req.getHeader("Authorization"))
        val body = req.body.readUtf8()
        // 🔴 必须是数字 0，不是布尔 false：云侧 p_visible 是 smallint，boolean 兼容重载已删除。
        //    传布尔会被 PostgREST 判「找不到候选函数」（42883/PGRST202）。
        assertTrue(body, body.contains("\"p_visible\":0"))
        assertFalse("不得出现布尔形态：$body", body.contains("\"p_visible\":false"))
    }

    @Test
    fun ladderVisibility_sendsPVisibleOne() = runTest {
        server.enqueue(MockResponse().setResponseCode(204))
        assertTrue(gateway().setLadderVisibility(GAME_UID, LADDER_VISIBLE_LISTED))

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"p_visible\":1"))
        assertFalse("不得出现布尔形态：$body", body.contains("\"p_visible\":true"))
    }

    @Test
    fun ladderVisibility_403_returnsFalse() = runTest {
        server.enqueue(MockResponse().setResponseCode(403))
        assertFalse(gateway().setLadderVisibility(GAME_UID, LADDER_VISIBLE_LISTED))
    }

    // ------------------------------------------------------------------ 端外天梯 · 读榜

    /** 🔴 读榜是公开的（RLS select=true）⇒ 不带用户票，只带 apikey。 */
    @Test
    fun ladderRanking_parsesRows_withoutUserTicket() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """[{"game_uid":"1","score":900,"updated_at":"2026-10-18T10:00:00+00:00"},
                {"game_uid":"2","score":800,"updated_at":"2026-10-18T09:00:00+00:00"}]""",
        ))

        val rows = gateway().fetchLadderRanking("4.2")

        assertEquals(2, rows.size)
        assertEquals("1", rows[0].gameUid)
        assertEquals(900L, rows[0].score)
        assertEquals("2026-10-18T10:00:00+00:00", rows[0].updatedAtIso)
        assertEquals(800L, rows[1].score)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("${ArcoConstants.SUPABASE_REST_PREFIX}/rpc/arco_ladder_ranking", req.path)
        assertEquals(ArcoConstants.SUPABASE_ANON_KEY, req.getHeader("apikey"))
        assertNull("读榜绝不能带用户票", req.getHeader("Authorization"))
    }

    @Test
    fun ladderRanking_clampsLimit_andOmitsNullParams() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        gateway().fetchLadderRanking("4.2", limit = 9999)

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"p_limit\":100"))
        assertFalse(body, body.contains("p_before_score"))
        assertFalse(body, body.contains("p_before_uid"))
        assertFalse(body, body.contains("p_include_uid"))
    }

    @Test
    fun ladderRanking_sendsKeysetCursorAndIncludeUid() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        gateway().fetchLadderRanking("4.2", limit = 20, beforeScore = 300L, beforeUid = "u1", includeUid = "me")

        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"p_limit\":20"))
        assertTrue(body, body.contains("\"p_before_score\":300"))
        assertTrue(body, body.contains("\"p_before_uid\":\"u1\""))
        assertTrue(body, body.contains("\"p_include_uid\":\"me\""))
    }

    /**
     * 🔴 T2：不可解析的响应体（executeRpc 会归一成 `{}`，即非数组）= 协议形状不对 ⇒ 抛出，
     * 不再伪装成「空榜」。
     */
    @Test
    fun ladderRanking_malformedBody_throwsProtocolChanged_andNeverFakeEmpty() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{not json"))
        val thrown: Throwable? = try {
            gateway().fetchLadderRanking("4.2")
            null
        } catch (t: Throwable) {
            t
        }
        assertTrue("非数组体不能被当成空榜：$thrown", thrown is CloudException.ProtocolChanged)
    }

    /** 🔴 T2：状态码失败必须抛出——上层 ViewModel 的 error 态全靠它。 */
    @Test
    fun ladderRanking_500_throwsTransport() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val thrown: Throwable? = try {
            gateway().fetchLadderRanking("4.2")
            null
        } catch (t: Throwable) {
            t
        }
        assertTrue(thrown is CloudException.Transport)
    }

    /** 🔴 T2：服务端回非数组（协议变了）单独成类，与「网络挂了」区分开。 */
    @Test
    fun ladderRanking_nonArrayBody_throwsProtocolChanged() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"error":"pgrst"}"""))
        val thrown: Throwable? = try {
            gateway().fetchLadderRanking("4.2")
            null
        } catch (t: Throwable) {
            t
        }
        assertTrue("非数组体不能被当成空榜：$thrown", thrown is CloudException.ProtocolChanged)
    }

    /** `[]` 仍是「真的没人上榜」：合法空榜不抛。 */
    @Test
    fun ladderRanking_emptyArray_isEmptyNotThrow() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        assertTrue(gateway().fetchLadderRanking("4.2").isEmpty())
    }

    // ------------------------------------------------------------------ 端外天梯 · 赛季状态探针

    /** 🔴 探针与读榜同一条 anon 路：不带用户票；未传 p_season 时 body 里就该是空对象（服务端回 current_season）。 */
    @Test
    fun ladderSeasonStatus_parsesSnakeCaseRow_withoutUserTicket() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """[{"requested_key":null,"season_found":false,"season_name":null,
                "season_is_ongoing":false,"visible_players":0,
                "current_season_key":"7.1","current_season_name":"7.1 赛季"}]""",
        ))

        val status = gateway().fetchLadderSeasonStatus(null)

        assertNotNull(status)
        assertEquals("7.1", status!!.currentSeasonKey)
        assertEquals("7.1 赛季", status.currentSeasonName)
        assertFalse(status.seasonFound)
        assertNull(status.requestedKey)
        assertEquals(0L, status.visiblePlayers)

        val req = server.takeRequest()
        assertEquals("${ArcoConstants.SUPABASE_REST_PREFIX}/rpc/arco_ladder_season_status", req.path)
        assertNull("探针是公开的，绝不能带用户票", req.getHeader("Authorization"))
        assertEquals("{}", req.body.readUtf8())
    }

    @Test
    fun ladderSeasonStatus_sendsPSeason_whenKeyGiven() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """[{"requested_key":"7.2","season_found":true,"season_name":"7.2",
                "season_is_ongoing":true,"visible_players":32,
                "current_season_key":"7.2","current_season_name":"7.2"}]""",
        ))
        val status = gateway().fetchLadderSeasonStatus("7.2")

        val req = server.takeRequest()
        assertTrue(req.body.readUtf8().contains("\"p_season\":\"7.2\""))
        assertEquals(32L, status?.visiblePlayers)
        assertTrue(status!!.seasonFound)
        assertTrue(status.seasonIsOngoing)
        assertEquals("7.2", status.requestedKey)
    }

    /**
     * 🔴 2026-10-22（T11-c）语义修订：探针失败必须**抛**。
     * 原设计「任何失败返回 null、绝不抛」会让「云服务连不上」与「服务端没有这个赛季」
     * 完全不可区分 ⇒ 故障再次伪装成空态（本次客诉的原始症状）。
     */
    @Test
    fun ladderSeasonStatus_500_throwsTransport() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        val thrown = try {
            gateway().fetchLadderSeasonStatus("7.1")
            null
        } catch (e: CloudException.Transport) {
            e
        }
        assertNotNull("500 必须抛 Transport，不许吞成 null", thrown)
    }

    /** `[]` = RPC 成功但没有行 ⇒ null（这是「没有」而不是「失败」）；非数组 = 协议变了 ⇒ 抛。 */
    @Test
    fun ladderSeasonStatus_nonArrayThrowsProtocolChanged_emptyArrayReturnsNull() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        val thrown = try {
            gateway().fetchLadderSeasonStatus("7.1")
            null
        } catch (e: CloudException.ProtocolChanged) {
            e
        }
        assertNotNull("非数组响应必须抛 ProtocolChanged", thrown)

        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        assertNull(gateway().fetchLadderSeasonStatus("7.1"))
    }

    @Test
    fun mapLadderSeasonStatus_readsBooleansNumbersAndNulls() {
        val row = buildJsonObject {
            put("requested_key", "7.1")
            put("season_found", true)
            put("season_name", "Version 7.1")
            put("season_is_ongoing", false)
            put("visible_players", 32)
            put("current_season_key", "7.1")
            put("current_season_name", "Version 7.1")
        }
        val status = mapLadderSeasonStatus(row)
        assertNotNull(status)
        assertEquals("7.1", status!!.requestedKey)
        assertEquals("Version 7.1", status.seasonName)
        assertFalse(status.seasonIsOngoing)
        assertEquals(32L, status.visiblePlayers)

        // JSON null 与缺失列一样收成 null；season_found 缺失 ⇒ 整行不可信
        val withNulls = buildJsonObject {
            put("season_found", true)
            put("season_name", null as String?)
            put("current_season_key", null as String?)
        }
        val partial = mapLadderSeasonStatus(withNulls)
        assertNotNull(partial)
        assertNull(partial!!.seasonName)
        assertNull(partial.currentSeasonKey)
        assertEquals(0L, partial.visiblePlayers)

        assertNull(mapLadderSeasonStatus(buildJsonObject { put("visible_players", 3) }))
        assertNull(mapLadderSeasonStatus(buildJsonObject { put("season_found", "not-a-bool") }))
    }

    @Test
    fun ladderRanking_skipsRowsMissingUidOrScore() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """[{"score":10},{"game_uid":"3"},{"game_uid":"4","score":40,"updated_at":null}]""",
        ))
        val rows = gateway().fetchLadderRanking("4.2")
        assertEquals(1, rows.size)
        assertEquals("4", rows[0].gameUid)
        assertEquals(40L, rows[0].score)
        assertNull(rows[0].updatedAtIso)
    }

    @Test
    fun mapLadderRow_keepsStringUidAndRejectsBadShapes() {
        assertNotNull(mapLadderRow(buildJsonObject {
            put("game_uid", "888"); put("score", 777); put("updated_at", "2026-10-18T00:00:00Z")
        }))
        assertNull(mapLadderRow(buildJsonObject { put("score", 1L) }))
        assertNull(mapLadderRow(buildJsonObject { put("game_uid", "888") }))
        assertNull(mapLadderRow(buildJsonObject { put("game_uid", "888"); put("score", "abc") }))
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
        put("last_play_at", 1_730_000_000L)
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
