package com.gimw.arco.sdk

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 消费方内核状态机测试（[ConsumerCore]）：中枢缺席、用户拒绝、兑换成功、缓存命中、撤销清票。
 * 传输层用假实现 —— 真正接 ContentResolver 的那一层在 androidMain，只做类型翻译。
 */
class ConsumerCoreTest {

    /** 可编程假中枢：按方法返回预设响应，并记录调用。 */
    private class FakeTransport : BrokerTransport {
        val calls = mutableListOf<Pair<String, Map<String, String>>>()
        var responses: MutableMap<String, Map<String, String>> = mutableMapOf()
        var unavailableFor: MutableSet<String> = mutableSetOf()

        override suspend fun call(method: String, request: Map<String, String>): Map<String, String>? {
            calls += method to request
            if (method in unavailableFor) return null
            return responses[method]
        }
    }

    /** 内存缓存，记录清票动作。 */
    private class MemoryCache : ConsumerCache {
        val saved = mutableListOf<CredentialBundle>()
        val cleared = mutableListOf<String?>()
        private val byKey = mutableMapOf<Pair<String, Scope>, CredentialBundle>()
        override suspend fun load(uid: String, scope: Scope): CredentialBundle? = byKey[uid to scope]
        override suspend fun save(bundle: CredentialBundle) {
            saved += bundle
            byKey[bundle.gameUid to bundle.scope] = bundle
        }
        override suspend fun clear(uid: String) { cleared += uid; byKey.keys.removeAll { it.first == uid } }
        override suspend fun clearAll() { cleared += null; byKey.clear() }
    }

    /** 假授权页：默认回一张 code；可切换为拒绝。 */
    private class FakeConsent : ConsentLauncher {
        var denied = false
        val launched = mutableListOf<ConsentArgs>()
        data class ConsentArgs(val requestId: String, val nonce: String, val scopes: List<Scope>, val preferredUid: String?)

        override suspend fun launch(requestId: String, nonce: String, scopes: List<Scope>, preferredUid: String?): String? {
            launched += ConsentArgs(requestId, nonce, scopes, preferredUid)
            return if (denied) null else "code-${launched.size}"
        }
    }

    private val UID = "261958214"
    private val NOW = 1_700_000_000_000L

    private fun okResponse(vararg pairs: Pair<String, String>): Map<String, String> =
        mapOf(BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION, BrokerContract.KEY_OK to "1") + pairs

    private fun errResponse(wire: String): Map<String, String> =
        mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_OK to "0",
            BrokerContract.KEY_ERR to wire,
            BrokerContract.KEY_MSG to "test",
        )

    private fun ugcBundleResponse() = CredentialBundle(
        Scope.UGC, UID, TokenKind.UGC_TOKEN, "ugc-token", "cn_gf01", "dev", null,
        NOW + 3_600_000, NOW, "g1",
    ).toBundleMap()

    // ---------------------------------------------------------------- ping / listAccounts

    @Test
    fun `ping-中枢缺席为false`() = runTest {
        val transport = FakeTransport().apply { unavailableFor += BrokerContract.METHOD_PING }
        val core = ConsumerCore(transport, FakeConsent(), MemoryCache())
        assertFalse(core.ping())
    }

    @Test
    fun `listAccounts-缺席与空列表与读不全是三件事`() = runTest {
        val absent: FakeTransport = FakeTransport().apply { unavailableFor += BrokerContract.METHOD_LIST_ACCOUNTS }
        val absentResult: AccountList? = ConsumerCore(absent, FakeConsent(), MemoryCache()).listAccounts()
        assertNull(absentResult)

        val emptyTransport: FakeTransport = FakeTransport().apply {
            responses[BrokerContract.METHOD_LIST_ACCOUNTS] = okResponse(
                BrokerContract.KEY_ACCOUNTS to "",
                BrokerContract.KEY_ACCOUNTS_COMPLETE to "1",
            )
        }
        val emptyAccounts = ConsumerCore(emptyTransport, FakeConsent(), MemoryCache()).listAccounts()!!
        assertEquals(0, emptyAccounts.accounts.size)
        assertTrue(emptyAccounts.complete)

        val partial: FakeTransport = FakeTransport().apply {
            responses[BrokerContract.METHOD_LIST_ACCOUNTS] = okResponse(
                BrokerContract.KEY_ACCOUNTS to "",
                BrokerContract.KEY_ACCOUNTS_COMPLETE to "0",
            )
        }
        val partialList = ConsumerCore(partial, FakeConsent(), MemoryCache()).listAccounts()!!
        // 🔴 complete=false ⇒ 名单不可信，宿主不得渲染成「Arco 未登录」。
        assertFalse(partialList.complete)
    }

    // ---------------------------------------------------------------- authorize

    @Test
    fun `authorize-静默路径一次往返拿到授权`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_AUTHORIZE] = okResponse(BrokerContract.KEY_CODE to "one-time-code")
            responses[BrokerContract.METHOD_EXCHANGE] = okResponse(
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_GRANT_ID to "g1",
                BrokerContract.KEY_SCOPES to "ugc",
            )
        }
        val consent = FakeConsent()
        val core = ConsumerCore(transport, consent, MemoryCache())
        val outcome = core.authorize(UID, listOf(Scope.UGC))
        assertTrue(outcome is AuthorizeOutcome.Granted)
        assertEquals(UID, (outcome as AuthorizeOutcome.Granted).uid)
        assertEquals(listOf(Scope.UGC), outcome.scopes)
        // 静默路径不拉授权页。
        assertEquals(0, consent.launched.size)
        // exchange 只带 code+nonce，且 nonce 与 authorize 一致。
        val exchange = transport.calls.first { it.first == BrokerContract.METHOD_EXCHANGE }
        assertEquals("one-time-code", exchange.second[BrokerContract.KEY_CODE])
        assertEquals(
            transport.calls.first { it.first == BrokerContract.METHOD_AUTHORIZE }.second[BrokerContract.KEY_NONCE],
            exchange.second[BrokerContract.KEY_NONCE],
        )
    }

    @Test
    fun `authorize-交互路径经授权页拿code再兑换`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_AUTHORIZE] = okResponse(
                BrokerContract.KEY_NEEDS_CONSENT to "1",
                BrokerContract.KEY_REQUEST_ID to "req-1",
                BrokerContract.KEY_UID to "",
            )
            responses[BrokerContract.METHOD_EXCHANGE] = okResponse(
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_GRANT_ID to "g1",
                BrokerContract.KEY_SCOPES to "profile",
            )
        }
        val consent = FakeConsent()
        val core = ConsumerCore(transport, consent, MemoryCache())
        val outcome = core.authorize(null, listOf(Scope.PROFILE))
        assertTrue(outcome is AuthorizeOutcome.Granted)
        // 授权页拿到了 requestId + nonce + scopes；preferredUid 兜底消费方传入值。
        val args = consent.launched.single()
        assertEquals("req-1", args.requestId)
        assertEquals(listOf(Scope.PROFILE), args.scopes)
    }

    @Test
    fun `authorize-用户拒绝为Denied不兑换`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_AUTHORIZE] = okResponse(
                BrokerContract.KEY_NEEDS_CONSENT to "1",
                BrokerContract.KEY_REQUEST_ID to "req-1",
                BrokerContract.KEY_UID to "",
            )
        }
        val consent = FakeConsent().apply { denied = true }
        val core = ConsumerCore(transport, consent, MemoryCache())
        assertTrue(core.authorize(null, listOf(Scope.PROFILE)) is AuthorizeOutcome.Denied)
        assertFalse("拒绝后不得再发 exchange", transport.calls.any { it.first == BrokerContract.METHOD_EXCHANGE })
    }

    @Test
    fun `authorize-中枢缺席为Unavailable`() = runTest {
        val transport = FakeTransport().apply { unavailableFor += BrokerContract.METHOD_AUTHORIZE }
        val core = ConsumerCore(transport, FakeConsent(), MemoryCache())
        assertTrue(core.authorize(null, listOf(Scope.PROFILE)) is AuthorizeOutcome.Unavailable)
    }

    @Test
    fun `authorize-creator与空scopes本地拒不发中枢请求`() = runTest {
        val transport = FakeTransport()
        val core = ConsumerCore(transport, FakeConsent(), MemoryCache())
        assertTrue(core.authorize(null, listOf(Scope.CREATOR)) is AuthorizeOutcome.Failed)
        assertTrue(core.authorize(null, emptyList()) is AuthorizeOutcome.Failed)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun `authorize-错误档位如实透传`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_AUTHORIZE] = errResponse(BrokerError.NoCredential.wire)
        }
        val core = ConsumerCore(transport, FakeConsent(), MemoryCache())
        val outcome = core.authorize(null, listOf(Scope.PROFILE))
        assertEquals(BrokerError.NoCredential, (outcome as AuthorizeOutcome.Failed).error)
    }

    // ---------------------------------------------------------------- acquire

    @Test
    fun `acquire-缓存命中零次中枢调用`() = runTest {
        val transport = FakeTransport()
        val cache = MemoryCache()
        val core = ConsumerCore(transport, FakeConsent(), cache, nowMs = { NOW })
        cache.save(
            CredentialBundle(Scope.CLOUD, UID, TokenKind.ARCO_JWT, "jwt", null, null, null, NOW + 600_000, NOW, "g1"),
        )
        val result = core.acquire(UID, Scope.CLOUD)
        assertTrue(result is AcquireResult.Cached)
        assertEquals(0, transport.calls.size)
    }

    @Test
    fun `acquire-缓存过期后向中枢取票并回存`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_ACQUIRE] = okResponse() + ugcBundleResponse()
        }
        val cache = MemoryCache()
        val core = ConsumerCore(transport, FakeConsent(), cache, nowMs = { NOW })
        cache.save(
            CredentialBundle(Scope.UGC, UID, TokenKind.UGC_TOKEN, "stale", "cn_gf01", "dev", null, NOW - 1, NOW - 10_000, "g1"),
        )
        val result = core.acquire(UID, Scope.UGC)
        assertTrue(result is AcquireResult.Issued)
        assertEquals("ugc-token", (result as AcquireResult.Issued).bundle.token)
        assertEquals(1, transport.calls.count { it.first == BrokerContract.METHOD_ACQUIRE })
        // 新票已入缓存。
        assertTrue(cache.saved.any { it.token == "ugc-token" })
    }

    @Test
    fun `acquire-撤销先清缓存再上抛`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_ACQUIRE] = errResponse(BrokerError.Revoked.wire)
        }
        val cache = MemoryCache()
        val core = ConsumerCore(transport, FakeConsent(), cache, nowMs = { NOW })
        cache.save(
            // 缓存里放一张**已过期**旧票：可用票会在传输层之前被 Cached 短路，测试就到不了中枢。
            CredentialBundle(Scope.CLOUD, UID, TokenKind.ARCO_JWT, "stale", null, null, null, NOW - 1, NOW - 10_000, "g1"),
        )
        // 🔴 被撤销的票留在缓存里，宿主会反复拿它撞墙 ⇒ Revoked/NoCredential 必须先清。
        val result = core.acquire(UID, Scope.CLOUD)
        assertEquals(BrokerError.Revoked, (result as AcquireResult.Failed).error)
        assertTrue(cache.cleared.contains(UID))
    }

    @Test
    fun `acquire-刷新失败保留缓存不清`() = runTest {
        val transport = FakeTransport().apply {
            responses[BrokerContract.METHOD_ACQUIRE] = errResponse(BrokerError.RefreshFailed.wire)
        }
        val cache = MemoryCache()
        val core = ConsumerCore(transport, FakeConsent(), cache, nowMs = { NOW })
        cache.save(
            CredentialBundle(Scope.CLOUD, UID, TokenKind.ARCO_JWT, "jwt", null, null, null, NOW + 600_000, NOW, "g1"),
        )
        core.acquire(UID, Scope.CLOUD)
        // RefreshFailed ≠ 撤销：缓存里的旧票不属于「必须立即失效」的类别。
        assertEquals(0, cache.cleared.size)
    }

    // ---------------------------------------------------------------- revoke

    @Test
    fun `revoke-通知中枢并清自己缓存`() = runTest {
        val transport = FakeTransport()
        val cache = MemoryCache()
        val core = ConsumerCore(transport, FakeConsent(), cache)
        cache.save(
            CredentialBundle(Scope.CLOUD, UID, TokenKind.ARCO_JWT, "jwt", null, null, null, NOW + 600_000, NOW, "g1"),
        )
        core.revoke(UID)
        assertEquals(BrokerContract.METHOD_REVOKE, transport.calls.single().first)
        assertEquals(UID, transport.calls.single().second[BrokerContract.KEY_UID])
        assertTrue(cache.cleared.contains(UID))
    }

    @Test
    fun `revoke-不带uid即全撤`() = runTest {
        val transport = FakeTransport()
        val core = ConsumerCore(transport, FakeConsent(), MemoryCache())
        core.revoke(null)
        assertNull(transport.calls.single().second[BrokerContract.KEY_UID])
    }
}
