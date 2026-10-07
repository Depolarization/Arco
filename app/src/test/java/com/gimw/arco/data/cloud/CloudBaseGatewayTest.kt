package com.gimw.arco.data.cloud

import com.gimw.arco.data.local.entity.LevelStatEntity
import com.gimw.arco.data.local.entity.MatchEntity
import com.gimw.arco.data.local.entity.ProfileEntity
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * §四 / §五.5 网关行为：**全部走 fake http，离线**（🔴 不碰外网、不碰真实账号）。
 * 覆盖：disabled 零请求、注入 cloudUid、分批 ≤200、白名单是唯一出口、认不出 uid 拒写、下行只取数据不合并。
 */
class CloudBaseGatewayTest {

    private class FakeHttp(
        var session: SigninSession? = SigninSession(accessToken = "tok-1", uid = "cloud-uid-9"),
        private vararg val responses: JsonObject,
    ) : CloudBaseHttp {
        var signinCalls = 0
        var lastSigninUsername: String? = null
        var lastSigninPassword: String? = null
        val commandBatches = ArrayList<List<JsonObject>>()
        private var responseIndex = 0

        override suspend fun signin(username: String, password: String): SigninSession {
            signinCalls++
            lastSigninUsername = username
            lastSigninPassword = password
            return session ?: throw CloudException.InvalidCredentials(4043)
        }

        override suspend fun database(accessToken: String, commands: List<JsonObject>): JsonElement {
            commandBatches.add(commands)
            return responses.getOrNull(responseIndex++) ?: emptyData()
        }

        private fun emptyData(): JsonObject = buildJsonObject { put("data", buildJsonArray { }) }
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

    private fun insertCommands(fake: FakeHttp) = fake.commandBatches.flatten().filter { it["insert"] != null }

    // ------------------------------------------------------------------ disabled：一个请求都不发

    @Test
    fun emptySalt_uploadIsDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val result = CloudBaseGateway(fake, FixedSalt("")).uploadNew(listOf(match()), levelStat, profile)
        assertFalse(result.ok)
        assertEquals(CloudBaseGateway.MESSAGE_DISABLED, result.message)
        assertEquals(0, fake.signinCalls)
        assertTrue(fake.commandBatches.isEmpty())
    }

    @Test
    fun emptySalt_downloadIsDisabled_andNoRequestAtAll() = runTest {
        val fake = FakeHttp()
        val snapshot = CloudBaseGateway(fake, FixedSalt("")).downloadCloudData(GAME_UID)
        assertFalse(snapshot.ok)
        assertEquals(CloudBaseGateway.MESSAGE_DISABLED, snapshot.message)
        assertEquals(0, fake.signinCalls)
        assertTrue(fake.commandBatches.isEmpty())
    }

    // ------------------------------------------------------------------ 成功上行

    @Test
    fun upload_signsInDerivedAccount_andInjectsCloudUidIntoEveryDoc() = runTest {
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

        val inserts = insertCommands(fake)
        assertEquals("matches / level_stats / accounts", 3, inserts.size)
        inserts.forEach { cmd ->
            cmd["documents"]!!.jsonArray.forEach { doc ->
                assertEquals("cloud-uid-9", (doc as JsonObject)["cloudUid"]?.jsonPrimitive?.content)
            }
        }
        val matchDoc = inserts[0]["documents"]!!.jsonArray[0] as JsonObject
        assertEquals(GAME_UID, matchDoc["gameUid"]?.jsonPrimitive?.content)
        assertEquals("1730000001", matchDoc["playAt"]?.jsonObject?.get("\$numberLong")?.jsonPrimitive?.content)
        assertFalse("凭据类字段绝不能上云", matchDoc.keys.any { isForbiddenKey(it) })
    }

    @Test
    fun upload_batchesAtMost200DocsPerInsert() = runTest {
        val fake = FakeHttp()
        val many = (0 until 250).map { match(1_730_000_000L + it) }
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).uploadNew(many, null, null)
        assertTrue(result.message.orEmpty(), result.ok)
        assertEquals(250, result.uploadedMatches)
        assertEquals(listOf(200, 50), insertCommands(fake).map { it["documents"]!!.jsonArray.size })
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
        assertTrue(fake.commandBatches.isEmpty())
    }

    @Test
    fun upload_withoutCloudUid_refusesToWrite() = runTest {
        val fake = FakeHttp(session = SigninSession(accessToken = "tok", uid = null))
        val result = CloudBaseGateway(fake, FixedSalt(SALT)).uploadNew(listOf(match()), levelStat, profile)
        assertFalse(result.ok)
        assertEquals(CloudBaseGateway.MESSAGE_NO_CLOUD_UID, result.message)
        assertTrue("认不出归属就不许写库", fake.commandBatches.isEmpty())
    }

    // ------------------------------------------------------------------ 白名单是唯一出口

    @Test
    fun writeGate_forbiddenDoc_throwsAndSendsNothing() = runTest {
        val fake = FakeHttp()
        val gateway = CloudBaseGateway(fake, FixedSalt(SALT))
        val bad = buildJsonObject {
            put("cloudUid", "cloud-uid-9")
            put("gameUid", GAME_UID)
            put("password", "leak-me-not")
        }
        val thrown: Throwable? = try {
            gateway.write("tok-1", CloudBaseGateway.COLLECTION_MATCHES, listOf(bad))
            null
        } catch (t: Throwable) {
            t
        }
        assertTrue("白名单必须拦下：${thrown?.let { it::class.simpleName }}", thrown is IllegalStateException)
        assertTrue("拦下时一个命令都不能发出去", fake.commandBatches.isEmpty())
    }

    // ------------------------------------------------------------------ 下行

    @Test
    fun download_pagesByPlayAtAsc_andOnlyReturnsData() = runTest {
        val page1 = buildJsonObject {
            put("data", buildJsonArray {
                repeat(CloudCommands.PAGE_SIZE) { add(docRow(1_730_000_000L + it)) }
            })
        }
        val page2 = buildJsonObject { put("data", buildJsonArray { add(docRow(1_730_009_900L)) }) }
        val empty = buildJsonObject { put("data", buildJsonArray { }) }
        val fake = FakeHttp(responses = *arrayOf(page1, page2, empty, empty))
        val snapshot = CloudBaseGateway(fake, FixedSalt(SALT)).downloadCloudData(GAME_UID)

        assertTrue(snapshot.message.orEmpty(), snapshot.ok)
        assertEquals(CloudCommands.PAGE_SIZE + 1, snapshot.matches.size)
        // 🔴 只返回数据：本任务不做 Room 合并（T5c 的活）
        assertTrue(snapshot.levelStats.isEmpty() && snapshot.seasons.isEmpty())

        val commands = fake.commandBatches.flatten()
        val first = commands[0]
        assertEquals("arco_matches", first["find"]?.jsonPrimitive?.content)
        assertEquals("cloud-uid-9", first["filter"]!!.jsonObject["cloudUid"]?.jsonPrimitive?.content)
        assertEquals(GAME_UID, first["filter"]!!.jsonObject["gameUid"]?.jsonPrimitive?.content)
        assertEquals("1", first["sort"]!!.jsonObject["playAt"]?.jsonPrimitive?.content)
        assertEquals("100", first["limit"]?.jsonPrimitive?.content)
        assertEquals("100", commands[1]["offset"]?.jsonPrimitive?.content)

        val row = snapshot.matches.first()
        assertEquals(1_730_000_000L, row["playAt"])
        assertEquals("WIN", row["result"])
        assertEquals(3, row["kill"])
    }

    @Test
    fun download_emptyResponse_yieldsEmptySnapshot() = runTest {
        val fake = FakeHttp()
        val snapshot = CloudBaseGateway(fake, FixedSalt(SALT)).downloadCloudData(GAME_UID)
        assertTrue(snapshot.ok)
        assertTrue(snapshot.matches.isEmpty())
    }

    @Test
    fun download_databaseFails_doesNotThrow() = runTest {
        val fake = object : CloudBaseHttp {
            override suspend fun signin(username: String, password: String) = SigninSession("tok", "uid-1")
            override suspend fun database(accessToken: String, commands: List<JsonObject>): JsonElement =
                throw CloudException.Transport(500)
        }
        val snapshot = CloudBaseGateway(fake, FixedSalt(SALT)).downloadCloudData(GAME_UID)
        assertFalse("下行失败不阻塞（§5.6 铁律 3）", snapshot.ok)
    }

    // ------------------------------------------------------------------ 辅助

    /** 下行文档：playAt 用 EJSON 形态，验证读侧容错（§12.5.3 未定 shape 时两种都要能吃）。 */
    private fun docRow(playAt: Long) = buildJsonObject {
        put("gameUid", GAME_UID)
        put("levelId", "7027512957")
        put("playAt", with(CloudCommands) { buildJsonObject { longField("v", playAt) } }["v"]!!)
        put("kill", 3)
        put("death", 1)
        put("assist", 2)
        put("result", "WIN")
        put("resultRaw", 1)
        put("rawKv", "[]")
        put("schemaVersion", 2)
    }

    private companion object {
        const val GAME_UID = "261958214"
        const val SALT = "unit-test-salt-not-a-real-credential"
    }
}
