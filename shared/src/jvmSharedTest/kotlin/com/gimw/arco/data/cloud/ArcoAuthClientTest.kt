package com.gimw.arco.data.cloud

import com.gimw.arco.data.auth.AuthManager
import com.gimw.arco.data.auth.CredentialState
import com.gimw.arco.data.auth.CredentialStore
import com.gimw.arco.data.auth.DeviceIdStore
import com.gimw.arco.data.auth.StoredCredential
import com.gimw.arco.domain.ArcoConstants
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 注入固定 version：`ArcoAuthClient.version` 默认 `null` 时走 `ArcoRuntime.platform.versionName`
 * （Android 上即 PackageInfo.versionName，与迁移前的 `BuildConfig.VERSION_NAME` 同源）；
 * 单测在纯 JVM 无 PlatformEnv，显式塞一个常量断言「version 字段被如实透传」，语义不变。
 */
private const val TEST_VERSION = "1.2.3-w3ctest"

/** MockWebServer 只当「假 Edge Function」用：不打真实 Supabase。 */
class ArcoAuthClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: ArcoAuthClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = ArcoAuthClient(baseUrl = server.url("").toString().trimEnd('/'), version = TEST_VERSION, build = 62)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun cred(
        cookieToken: String = "cookie-token-value-0123456789",
        accountId: String = "100878814",
        gameUid: String = "261958214",
    ) = ScanCredential(cookieToken, accountId, gameUid)

    // ------------------------------------------------------------------ 成功路径

    @Test
    fun fetchJwt_postsSixFields_withApikey_returnsTokenAndExpiry() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody("""{"token":"jwt-abc","expiresAt":1893456000}"""))

        val token = client.fetchJwt(cred(), evidence = null)

        assertEquals("jwt-abc", token.jwt)
        assertEquals(1893456000L, token.expiresAtSec)
        assertEquals("u261958214", token.uid)

        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.path!!.endsWith(ArcoConstants.ARCO_AUTH_FN))
        assertEquals(ArcoConstants.SUPABASE_ANON_KEY, req.getHeader("apikey"))
        val body = req.body.readUtf8()
        assertTrue(body, body.contains("\"cookieToken\":\"cookie-token-value-0123456789\""))
        assertTrue(body, body.contains("\"accountId\":\"100878814\""))
        assertTrue(body, body.contains("\"gameUid\":\"261958214\""))
        assertTrue(body, body.contains("\"version\":\"" + TEST_VERSION + "\""))
        assertTrue(body, body.contains("\"platform\":\"android\""))
        // v9：build（versionCode）随票上报——服务端 build 闸的判据；桌面测试环境当前为 62。
        assertTrue(body, body.contains("\"build\":62"))
    }

    @Test
    fun fetchJwt_explicitBuild_overridesRuntime() = runTest {
        server.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"token":"jwt","expiresAt":1893456000}"""))
        val custom = ArcoAuthClient(baseUrl = server.url("").toString().trimEnd('/'), version = TEST_VERSION, build = 99)
        custom.fetchJwt(cred(), evidence = null)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"build\":99"))
    }

    // ------------------------------------------------------------------ v10 换票证据

    @Test
    fun fetchJwt_evidenceAttached_asSlimmedSummary() = runTest {
        // v10：evidence 非空 ⇒ 以精简摘要随票上报（retcode + roles[{game_uid, game_biz?}]），
        // 服务端未绑定凭据据此零上游签发 attested 票。biz 缺省的角色不带 game_biz 键。
        server.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"token":"jwt","expiresAt":1893456000}"""))
        val evidence = AttestEvidence(0, listOf(
            AttestEvidence.RoleRef("261958214", "hk4e_cn"),
            AttestEvidence.RoleRef("277195128", null),
        ))
        client.fetchJwt(cred(), evidence)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, body.contains("\"evidence\":{"))
        assertTrue(body, body.contains("\"retcode\":0"))
        assertTrue(body, body.contains("\"game_uid\":\"261958214\""))
        assertTrue(body, body.contains("\"game_biz\":\"hk4e_cn\""))
        assertTrue(body, body.contains("\"game_uid\":\"277195128\""))
        assertTrue("biz 缺省 ⇒ 不出键", !body.contains("\"game_uid\":\"277195128\",\"game_biz\""))
    }

    @Test
    fun fetchJwt_nullEvidence_omitsEvidenceField() = runTest {
        server.enqueue(MockResponse().setResponseCode(200)
            .setBody("""{"token":"jwt","expiresAt":1893456000}"""))
        client.fetchJwt(cred(), evidence = null)
        val body = server.takeRequest().body.readUtf8()
        assertTrue(body, !body.contains("evidence"))
    }

    // ------------------------------------------------------------------ v9 build 闸

    @Test
    fun fetchJwt_503UpdateRequired_isUpdateRequired_neverTransportOrCredentials() = runTest {
        // 服务端 build 闸拒绝（503 + update_required）：唯一出路是更新版本，
        // 绝不能报成「凭据无效」（会误导重扫）或普通 Transport（会误导稍后重试）。
        server.enqueue(MockResponse()
            .setResponseCode(503)
            .setBody("""{"error":"update_required"}"""))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.UpdateRequired)
    }

    @Test
    fun fetchJwt_platformConstant_isAndroid() {
        assertEquals("android", ArcoAuthClient.PLATFORM_NAME)
    }

    @Test
    fun cloudToken_toString_neverContainsTheJwtItself() {
        val token = CloudToken("super-secret-jwt-material", "u1", 1L)
        assertFalse(token.toString(), token.toString().contains("super-secret-jwt-material"))
        // 2026-10-31 用户裁决：UID 非隐私，toString 明文允许（原 F4 掩码口径随之解除）。
        val realSub = CloudToken("jwt-material", "u261958214", 1L)
        assertTrue(realSub.toString(), realSub.toString().contains("261958214"))
        val credential = ScanCredential("super-secret-cookie", "100878814", "261958214")
        val text = credential.toString()
        // 凭据红线不变：cookieToken 明文仍禁止出现在 toString。
        assertFalse(text, text.contains("super-secret-cookie"))
        // UID / accountId 明文允许（2026-10-31 裁决）。
        assertTrue(text, text.contains("261958214"))
        assertTrue(text, text.contains("100878814"))
    }

    // ------------------------------------------------------------------ 失败分类

    @Test
    fun fetchJwt_401VerifyFailed_isInvalidCredentials_andMessageHasNoCredential() = runTest {
        // 🔴 兼容闸门：老短码 `mihoyo_verify_failed`（v6 已不再发）**必须**仍是 InvalidCredentials，
        //    不给它开任何特殊分支。
        server.enqueue(MockResponse()
            .setResponseCode(401)
            .setBody("""{"error":"mihoyo_verify_failed"}"""))

        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.InvalidCredentials)
        val message = (thrown as CloudException).message.orEmpty()
        assertFalse(message, message.contains("super-secret") || message.contains("cookie"))
    }

    @Test
    fun fetchJwt_403NotOwned_isInvalidCredentials() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(403)
            .setBody("""{"error":"game_uid_not_owned"}"""))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.InvalidCredentials)
    }

    @Test
    fun fetchJwt_500ServerConfigMissing_isTransport_notCredentials() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(500)
            .setBody("""{"error":"server_config_missing"}"""))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.Transport)
    }

    @Test
    fun fetchJwt_500WithoutBody_isTransport() = runTest {
        server.enqueue(MockResponse().setResponseCode(503))
        assertTrue(runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull() is CloudException.Transport)
    }

    // -------------------------------------------------- T3-a：v6 短码分流（上游故障 ≠ 凭据失效）

    @Test
    fun fetchJwt_503UpstreamFault_isTransport_notCredentials() = runTest {
        listOf("mihoyo_upstream_timeout", "mihoyo_upstream_unavailable", "mihoyo_upstream_bad_payload").forEach { code ->
            server.enqueue(MockResponse()
                .setResponseCode(503)
                .setBody("""{"error":"$code"}"""))
            val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
            assertTrue("$code => $thrown", thrown is CloudException.Transport)
            assertEquals(503, (thrown as CloudException.Transport).status)
        }
    }

    @Test
    fun fetchJwt_4xxUpstreamFault_isTransport_neverCredentials() = runTest {
        // 未来中间层把上游故障写成 4xx 时，仍然只报通道问题：报成凭据失效会骗用户重扫码。
        listOf("mihoyo_upstream_timeout", "mihoyo_upstream_unavailable", "mihoyo_upstream_bad_payload").forEach { code ->
            server.enqueue(MockResponse()
                .setResponseCode(400)
                .setBody("""{"error":"$code"}"""))
            val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
            assertTrue("$code => $thrown", thrown is CloudException.Transport)
        }
    }

    @Test
    fun fetchJwt_401CredentialsRejected_isInvalidCredentials() = runTest {
        server.enqueue(MockResponse()
            .setResponseCode(401)
            .setBody("""{"error":"mihoyo_credentials_rejected"}"""))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.InvalidCredentials)
        assertEquals(401L, (thrown as CloudException.InvalidCredentials).code)
    }

    @Test
    fun fetchJwt_4xxWithoutErrorField_isInvalidCredentials() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setBody("{}"))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.InvalidCredentials)
    }

    // ------------------------------------------------------------------ 契约漂移

    @Test
    fun fetchJwt_missingToken_isProtocolChanged() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"expiresAt":1}"""))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertEquals("jwt_token", (thrown as CloudException.ProtocolChanged).missing)
    }

    @Test
    fun fetchJwt_missingExpiry_isProtocolChanged() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"token":"jwt"}"""))
        val thrown = runCatching { client.fetchJwt(cred(), evidence = null) }.exceptionOrNull()
        assertEquals("jwt_expires_at", (thrown as CloudException.ProtocolChanged).missing)
    }

    // ------------------------------------------------------------------ 源头闸：垃圾凭据不发请求

    @Test
    fun fetchJwt_invalidCredential_neverHitsNetwork() = runTest {
        listOf(
            cred(cookieToken = "short"),                      // < 8 字符
            cred(accountId = "abc"),                          // 非数字
            cred(accountId = "12345"),                        // 位数不足
            cred(gameUid = "2619"),                            // 非 6–12 位
        ).forEach { bad ->
            val thrown = runCatching { client.fetchJwt(bad) }.exceptionOrNull()
            assertTrue(bad.toString(), thrown is CloudException.InvalidCredentials)
        }
        assertEquals(0, server.requestCount)
    }

    // ------------------------------------------------------------------ 凭据解析

    @Test
    fun fromCreatorCookie_parsesV1Pair() {
        val parsed = ScanCredential.fromCreatorCookie(
            "cookie_token=abc1234567890; account_id=100878814; ltuid=1; ltoken=xyz",
            "261958214",
        )
        assertEquals("abc1234567890", parsed?.cookieToken)
        assertEquals("100878814", parsed?.accountId)
        assertEquals("261958214", parsed?.gameUid)
    }

    @Test
    fun fromCreatorCookie_missingEitherHalf_isNull() {
        assertNull(ScanCredential.fromCreatorCookie("account_id=100878814", "261958214"))
        assertNull(ScanCredential.fromCreatorCookie("cookie_token=abc1234567890", "261958214"))
        assertNull(ScanCredential.fromCreatorCookie("ltoken_v2=abc; ltuid_v2=1", "261958214"))
        assertNull(ScanCredential.fromCreatorCookie(null, "261958214"))
        assertNull(ScanCredential.fromCreatorCookie("cookie_token=a; account_id=b", ""))
    }

    @Test
    fun fromCreatorCookie_isCaseAndSpaceTolerant() {
        val parsed = ScanCredential.fromCreatorCookie(
            "  COOKIE_TOKEN = abc1234567890 ;Account_Id=100878814",
            "261958214",
        )
        assertEquals("abc1234567890", parsed?.cookieToken)
        assertEquals("100878814", parsed?.accountId)
    }

    @Test
    fun cloudUsername_isPrefixedGameUid() {
        assertEquals("u261958214", cloudUsername("261958214"))
    }

    // -------------------------------------------------- T13：切号竞态下按目标 UID 定向取凭据

    /**
     * 全 fake 凭据盘：不碰 Keystore、**不碰网络**（记录里不放 stoken，`cookie_token` 派生会走
     * 「缺入参 ⇒ Absent」分支，直接返回 null）。
     * `loadedKeys` / `activeKeyReads` 是本组用例的**观察点**：证明读取是「按目标 UID 定向」，
     * 而不是「先问谁是活跃账号」（那正是切号竞态的成因）。
     */
    private class FakeCredentialStore(
        private val records: Map<String, StoredCredential>,
        private val keys: List<String>,
    ) : CredentialStore {
        val loadedKeys = mutableListOf<String>()
        var activeKeyReads = 0

        override fun accountKeyFor(
            gameUid: String?,
            accountId: String?,
            cookieString: String?,
            loginToken: String?,
        ): String = gameUid ?: "unknown"

        override suspend fun activeAccountKey(): String? {
            activeKeyReads++
            return keys.firstOrNull()
        }

        override suspend fun setActiveAccount(accountKey: String) = Unit

        override suspend fun savedAccountKeys(): List<String> = keys

        override suspend fun save(credential: StoredCredential): Boolean = true

        override suspend fun clearUgcToken(accountKey: String?): Boolean = false

        override suspend fun load(accountKey: String?): StoredCredential? {
            val key = accountKey ?: return null
            loadedKeys.add(key)
            return records[key]
        }

        override suspend fun loadState(accountKey: String?): CredentialState =
            load(accountKey)?.let { CredentialState.Ok(it) } ?: CredentialState.Absent

        override suspend fun clear(accountKey: String?) = Unit
    }

    private class FakeDeviceIdStore : DeviceIdStore {
        override suspend fun deviceId(): String = "test-device-id"
        override suspend fun clientType(): String = "2"
    }

    /** 记录刻意**不带 stoken / accountId** ⇒ 派生判为 Absent，绝不发出对官方主机的请求。 */
    private fun savedRecord(key: String, uid: String) = StoredCredential(
        accountKey = key,
        gameUid = uid,
        stoken = null,
        loginToken = null,
        ugcToken = "t-$key",
        ugcTokenExpireAt = Long.MAX_VALUE / 2,
        stokenExpireAt = 0L,
        updatedAt = 0L,
        stokenCookie = "opaque-$key",
        region = "cn_gf01",
    )

    private fun authWith(vararg records: StoredCredential): Pair<AuthManager, FakeCredentialStore> {
        val store = FakeCredentialStore(records.associateBy { it.accountKey }, records.map { it.accountKey })
        return AuthManager(
            deviceIdProvider = FakeDeviceIdStore(),
            credentialStore = store,
        ) to store
    }

    @Test
    fun credentialSourceFromAuth_readsTheTargetUidAccountAndNeverTheActiveAccount() = runTest {
        // 事故形态：本机存着 A、B 两个号，用户刚切到 B，而后台仍在给 A 换票。
        // 🔴 旧实现读「活跃账号」（=B）的凭据去开 A 的票 ⇒ 服务端拒、用户被引导重扫码。
        val (auth, store) = authWith(
            savedRecord("kA", "261958214"),
            savedRecord("kB", "277195128"),
        )
        val source = credentialSourceFromAuth(auth)

        val result = source("261958214")

        assertEquals("定向读取必须只碰命中目标 UID 的那条记录", setOf("kA"), store.loadedKeys.toSet())
        assertEquals("全程不得问「谁是活跃账号」——这正是竞态的入口", 0, store.activeKeyReads)
        // 本机这条记录缺 stoken ⇒ 派生不出来 ⇒ null（保持「null ⇒ Disabled」的既有语义，不抛）。
        assertNull(result)
    }

    @Test
    fun credentialSourceFromAuth_uidNotOnThisDevice_isNull() = runTest {
        val (auth, store) = authWith(
            savedRecord("kA", "261958214"),
            savedRecord("kB", "277195128"),
        )
        val source = credentialSourceFromAuth(auth)

        assertNull(source("999999999"))
        assertEquals(0, store.activeKeyReads)
    }

    @Test
    fun credentialSourceFromAuth_blankUid_touchesNoCredentialStore() = runTest {
        val (auth, store) = authWith(savedRecord("kA", "261958214"))
        val source = credentialSourceFromAuth(auth)

        assertNull(source(""))
        assertEquals(emptyList<String>(), store.loadedKeys)
    }

    @Test
    fun creatorCallCredentialFor_unknownKey_returnsNullWithoutDeriving() = runTest {
        val (auth, _) = authWith(savedRecord("kA", "261958214"))
        assertNull(auth.creatorCallCredentialFor("no-such-key"))
    }
}
