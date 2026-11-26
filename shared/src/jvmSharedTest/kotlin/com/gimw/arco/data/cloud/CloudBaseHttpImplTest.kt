package com.gimw.arco.data.cloud

import com.gimw.arco.domain.ArcoConstants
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

/**
 * Supabase PostgREST 契约（T17 阶段 3 换库）：路径 `/rest/v1/{table}`、`apikey` 公开键 + `Authorization: Bearer <JWT>`、
 * Content-Range 解析、401/403 ⇒ Unauthorized、非白名单表直接拒绝。
 */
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
        assertEquals("${ArcoConstants.SUPABASE_REST_PREFIX}/arco_matches", req.path)
        assertEquals("Bearer my-token", req.getHeader("Authorization"))
        assertEquals(ArcoConstants.SUPABASE_ANON_KEY, req.getHeader("apikey"))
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
    fun pgInsert_401_throwsUnauthorized() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"invalid jwt"}"""))
        assertThrowsUnauthorized { http.pgInsert("tok", "arco_matches", listOf(buildJsonObject { put("game_uid", "1") })) }
    }

    @Test
    fun pgInsert_403_throwsUnauthorized() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"code":40300}"""))
        assertThrowsUnauthorized { http.pgInsert("tok", "arco_matches", listOf(buildJsonObject { put("game_uid", "1") })) }
    }

    @Test
    fun pgInsert_500_throwsTransportWithStatus() = runTest {
        server.enqueue(MockResponse().setResponseCode(500))
        try {
            http.pgInsert("tok", "arco_matches", listOf(buildJsonObject { put("game_uid", "1") }))
            assertTrue("should have thrown", false)
        } catch (e: CloudException.Transport) {
            assertEquals(CloudException.Transport(500).message, e.message)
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
        assertEquals("白名单校验在发请求之前", 0, server.requestCount)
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
        assertTrue(req.path!!.startsWith("${ArcoConstants.SUPABASE_REST_PREFIX}/arco_matches?"))
        assertTrue(req.path!!.contains("order=play_at.asc"))
        assertEquals("Bearer tok", req.getHeader("Authorization"))
        assertEquals(ArcoConstants.SUPABASE_ANON_KEY, req.getHeader("apikey"))
    }

    @Test
    fun pgSelect_emptyQuery_noTrailingQuestionMark() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("[]"))
        http.pgSelect("tok", "arco_accounts", "")
        assertEquals("${ArcoConstants.SUPABASE_REST_PREFIX}/arco_accounts", server.takeRequest().path)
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

    @Test
    fun pgSelect_disallowedTable_throws() = runTest {
        try {
            http.pgSelect("tok", "arco_secrets", "")
            assertTrue("should have thrown", false)
        } catch (e: IllegalStateException) {
            // expected
        }
        assertEquals(0, server.requestCount)
    }

    private inline fun assertThrowsUnauthorized(block: () -> Unit) {
        try {
            block()
            assertTrue("should have thrown", false)
        } catch (e: CloudException.Unauthorized) {
            // expected
        }
    }
}
