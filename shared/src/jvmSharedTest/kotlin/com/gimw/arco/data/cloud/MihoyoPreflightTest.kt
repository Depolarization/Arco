package com.gimw.arco.data.cloud

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * v9 换票下放预检（加固报告 §9.2-①）：客户端直连米哈游自查登录态。
 * MockWebServer 扮演「假米哈游」，不打真实上游。
 */
class MihoyoPreflightTest {

    private lateinit var server: MockWebServer
    private lateinit var preflight: MihoyoPreflight

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val rolesPath = "/binding/api/getUserGameRolesByCookie?game_biz=hk4e_cn"
        preflight = MihoyoPreflight(
            rolesUrl = server.url(rolesPath).toString(),
            client = OkHttpClient(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun cred() = ScanCredential("cookie-token-value-0123456789", "100878814", "261958214")

    private fun enqueueBody(json: String) {
        server.enqueue(MockResponse().setResponseCode(200).setBody(json))
    }

    @Test
    fun check_retcodeZeroWithOwnedUid_isOk() = runTest {
        enqueueBody("""{"retcode":0,"message":"OK","data":{"list":[{"game_uid":"261958214","game_biz":"hk4e_cn"}]}}""")
        val result = preflight.check(cred())
        assertTrue("retcode=0 ∧ uid 在列表 ⇒ Ok", result is PreflightResult.Ok)
        result as PreflightResult.Ok
        // v10：证据 = 响应精简摘要（retcode + 角色两列），随票上报供服务端零上游签发
        assertEquals(0, result.evidence.retcode)
        assertEquals(1, result.evidence.roles.size)
        assertEquals("261958214", result.evidence.roles.single().gameUid)
        assertEquals("hk4e_cn", result.evidence.roles.single().gameBiz)
    }

    @Test
    fun check_evidence_coversAllRoles_andKeepsNullBiz() = runTest {
        // 多角色账号：证据必须完整覆盖（服务端按 uid 命中判定归属）；game_biz 缺省 ⇒ null
        enqueueBody(
            """{"retcode":0,"data":{"list":[""" +
                """{"game_uid":"261958214","game_biz":"hk4e_cn","nick":"不该被带走的字段"},""" +
                """{"game_uid":"277195128"}]}}""",
        )
        val result = preflight.check(cred())
        assertTrue(result is PreflightResult.Ok)
        result as PreflightResult.Ok
        assertEquals(listOf(
            AttestEvidence.RoleRef("261958214", "hk4e_cn"),
            AttestEvidence.RoleRef("277195128", null),
        ), result.evidence.roles)
    }

    @Test
    fun check_retcodeZero_butUidMissing_isDead() = runTest {
        // 凭据活着但角色列表里没有本 UID（归属异常）⇒ 与凭据被拒同判：重扫才有解。
        enqueueBody("""{"retcode":0,"message":"OK","data":{"list":[{"game_uid":"277195128","game_biz":"hk4e_cn"}]}}""")
        assertEquals(PreflightResult.Dead, preflight.check(cred()))
    }

    @Test
    fun check_retcodeNonZero_isDead_neverOk() = runTest {
        // 上游明确拒绝凭据（登录态失效 / -100 等）⇒ 本地判死。
        listOf("""{"retcode":-100,"message":"not logged in"}""", """{"retcode":1000,"message":"err"}""").forEach { body ->
            enqueueBody(body)
            assertEquals(body, PreflightResult.Dead, preflight.check(cred()))
        }
    }

    @Test
    fun check_httpNon200_isNetworkError_notDead() = runTest {
        // 上游 5xx / 网关层失败 ≠ 登录态死——绝不能引导用户无效重扫（v6 教训）。
        listOf(500, 502, 503).forEach { code ->
            server.enqueue(MockResponse().setResponseCode(code))
            assertEquals("$code", PreflightResult.NetworkError, preflight.check(cred()))
        }
    }

    @Test
    fun check_malformedBody_isNetworkError() = runTest {
        enqueueBody("this is not json")
        assertEquals(PreflightResult.NetworkError, preflight.check(cred()))
    }

    @Test
    fun check_sendsCookieHeaders_andRolesEndpointPath() = runTest {
        enqueueBody("""{"retcode":0,"data":{"list":[{"game_uid":"261958214"}]}}""")
        preflight.check(cred())
        val req = server.takeRequest()
        assertTrue(req.path!!, req.path!!.contains("game_biz=hk4e_cn"))
        val cookie = req.getHeader("Cookie").orEmpty()
        // Cookie 头必须携带三元组前两件（凭据本体不出现在断言之外——这里只验形态）。
        assertTrue(cookie, cookie.contains("account_id=100878814"))
        assertTrue(cookie, cookie.contains("cookie_token=cookie-token-value-0123456789"))
    }
}
