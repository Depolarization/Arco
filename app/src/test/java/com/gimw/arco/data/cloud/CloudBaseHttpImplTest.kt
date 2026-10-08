package com.gimw.arco.data.cloud

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CloudBaseHttpImplTest {

    private lateinit var server: MockWebServer
    private lateinit var http: CloudBaseHttpImpl

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        http = CloudBaseHttpImpl(baseUrl = server.url("").toString().trimEnd('/'))
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    // ------------------------------------------------------------------ signin

    @Test
    fun signin_uidFromSub() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody("""{"access_token":"tok-abc","sub":"2108002008697171969"}"""))

        val session = http.signin("user", "pass")
        assertEquals("tok-abc", session.accessToken)
        assertEquals("2108002008697171969", session.uid)

        val recorded = server.takeRequest()
        assertEquals("POST", recorded.method)
        assertTrue(recorded.path!!.endsWith("/auth/v1/signin"))
    }

    @Test
    fun signin_uidMissing_isNull() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""{"access_token":"tok"}"""))
        val session = http.signin("u", "p")
        assertEquals("tok", session.accessToken)
        assertEquals(null, session.uid)
    }

    // ------------------------------------------------------------------ pgInsert

    @Test
    fun pgInsert_sendsCorrectPathAndHeaders() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(201)
            .setHeader("Content-Range", "*-*/3"))

        val rows = listOf(
            buildJsonObject { put("game_uid", "123"); put("play_at", 100L) },
            buildJsonObject { put("game_uid", "456"); put("play_at", 200L) },
            buildJsonObject { put("game_uid", "789"); put("play_at", 300L) },
        )
        val count = http.pgInsert("my-token", "arco_matches", rows)
        assertEquals(3, count)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.path!!.endsWith("/v1/rdb/rest/arco_matches"))
        assertEquals("Bearer my-token", req.getHeader("Authorization"))
        assertEquals("resolution=ignore-duplicates,return=minimal", req.getHeader("Prefer"))
        assertTrue("body must be JSON array", req.body.readUtf8().trimStart().startsWith("["))
    }

    @Test
    fun pgInsert_contentRangeReturnsAffectedCount() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(201)
            .setHeader("Content-Range", "*-*/5"))
        val rows = List(7) { buildJsonObject { put("game_uid", "$it") } }
        assertEquals(5, http.pgInsert("tok", "arco_matches", rows))
    }

    @Test
    fun pgInsert_missingContentRange_fallsBackToRowCount() = runTest {
        server.enqueue(MockResponse().setResponseCode(201))
        val rows = List(4) { buildJsonObject { put("game_uid", "$it") } }
        assertEquals(4, http.pgInsert("tok", "arco_matches", rows))
    }

    @Test
    fun pgInsert_403_throwsUnauthorized() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"code":40300}"""))
        val rows = listOf(buildJsonObject { put("game_uid", "1") })
        try {
            http.pgInsert("tok", "arco_matches", rows)
            assertTrue("should have thrown", false)
        } catch (e: CloudException.Unauthorized) {
            // expected
        }
    }

    @Test
    fun pgInsert_disallowedTable_throws() = runTest {
        try {
            http.pgInsert("tok", "evil_table", emptyList())
            assertTrue("should have thrown", false)
        } catch (e: IllegalStateException) {
            // expected
        }
    }

    // ------------------------------------------------------------------ pgSelect

    @Test
    fun pgSelect_parsesJsonArray() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""[{"game_uid":"1","play_at":100},{"game_uid":"2","play_at":200}]"""))
        val rows = http.pgSelect("tok", "arco_matches", "order=play_at.asc&limit=200")
        assertEquals(2, rows.size)
        assertEquals("1", rows[0]["game_uid"]?.toString()?.trim('"'))

        val req = server.takeRequest()
        assertEquals("GET", req.method)
        assertTrue(req.path!!.contains("/v1/rdb/rest/arco_matches?"))
        assertTrue(req.path!!.contains("order=play_at.asc"))
        assertEquals("Bearer tok", req.getHeader("Authorization"))
    }

    @Test
    fun pgSelect_nonArray_throwsProtocolChanged() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setBody("""{"error":"unexpected"}"""))
        try {
            http.pgSelect("tok", "arco_matches", "")
            assertTrue("should have thrown", false)
        } catch (e: CloudException.ProtocolChanged) {
            assertEquals("pg_select_body", e.missing)
        }
    }
}
