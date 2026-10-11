package com.gimw.arco.data.cloud

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 全 fake：假 Edge Function + 假时钟，不碰外网也不看墙钟。 */
class CloudAccessTest {

    private class FakeAuth(
        var result: Result<CloudToken> =
            Result.success(CloudToken("jwt-1", "u261958214", EXPIRES_AT_SEC)),
    ) : ArcoAuthHttp {
        var calls = 0
        var lastCredential: ScanCredential? = null

        override suspend fun fetchJwt(credential: ScanCredential): CloudToken {
            calls++
            lastCredential = credential
            val signed = result.fold({ it }, { throw it })
            // sub 由凭据归属决定（真函数就是这么签的），否则按 uid 分区的用例测不出东西
            return signed.copy(jwt = "${signed.jwt}#$calls", uid = cloudUsername(credential.gameUid))
        }
    }

    /** 请求发出后挂住，由测试决定何时失败：用于制造「多个调用方同时在 token() 里」的真机并发形态。 */
    private class HangingFailingAuth(
        private val release: CompletableDeferred<Unit>,
        private val failure: CloudException = CloudException.InvalidCredentials(401),
    ) : ArcoAuthHttp {
        var calls = 0
        override suspend fun fetchJwt(credential: ScanCredential): CloudToken {
            calls++
            release.await()
            throw failure
        }
    }

    private class Clock(var millis: Long = 1_730_000_000_000L) {
        fun now(): Long = millis
        fun advanceMs(delta: Long) { millis += delta }
    }

    private fun access(
        auth: ArcoAuthHttp,
        clock: Clock,
        credential: ScanCredential? = CRED,
    ): CloudAccess = CloudAccess(auth, clock::now).apply {
        if (credential != null) useCredentialSource { uid -> credential.copy(gameUid = uid) }
    }

    // ------------------------------------------------------------------ 复用

    @Test
    fun token_secondCallWithinExpiryWindow_reusesCache_andProbesOnce() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        val first = cloud.token(GAME_UID)
        val second = cloud.token(GAME_UID)
        assertEquals(1, auth.calls)
        assertEquals(first.jwt, second.jwt)
        assertTrue(cloud.cachedAvailable())
    }

    @Test
    fun token_afterExpiryMinusSkew_refetches() = runTest {
        val auth = FakeAuth()
        val clock = Clock()
        val cloud = access(auth, clock)
        cloud.token(GAME_UID)
        // 距 expiresAt 只剩 299s（< 300s 提前量）⇒ 视为过期，重取
        clock.advanceMs((EXPIRES_AT_SEC - 299 - clock.now() / 1000L) * 1000L)
        cloud.token(GAME_UID)
        assertEquals(2, auth.calls)
    }

    @Test
    fun invalidate_forcesRefetch_usedByThe401RetryPath() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        cloud.token(GAME_UID)
        cloud.invalidate(GAME_UID)
        assertFalse("作废后判定立刻转负", cloud.cachedAvailable())
        val refreshed = cloud.token(GAME_UID)
        assertEquals(2, auth.calls)
        assertTrue(refreshed.jwt, refreshed.jwt.contains("#2"))
    }

    // ------------------------------------------------------------------ 不重试风暴

    @Test
    fun failure_isCoolededDown_andRepeatedCallsMakeOnlyOneRequest() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.InvalidCredentials(401)))
        val clock = Clock()
        val cloud = access(auth, clock)
        repeat(3) {
            val thrown = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
            assertTrue(thrown.toString(), thrown is CloudException.InvalidCredentials)
        }
        assertEquals("冷却期内绝不重复打 Edge Function", 1, auth.calls)
        assertFalse(cloud.cachedAvailable())

        // 冷却结束（与函数侧 60s 防重放同口径）才允许再试一次
        clock.advanceMs(61_000L)
        runCatching { cloud.token(GAME_UID) }
        assertEquals(2, auth.calls)
    }

    @Test
    fun concurrentCallers_oneFailureCoolsDownEveryWaiter() = runTest {
        val release = CompletableDeferred<Unit>()
        val auth = HangingFailingAuth(release)
        val cloud = access(auth, Clock())

        // 真机形态：判定探测 / 云下行 / 云上行三个调用方同时进 token()，
        // 第一个真的在发换票请求，后两个只能排在单飞 mutex 上。
        val outcomes = List(3) { async { runCatching { cloud.token(GAME_UID) } } }
        testScheduler.advanceUntilIdle()
        assertEquals(1, auth.calls)

        release.complete(Unit) // 那次换票返回 401
        testScheduler.advanceUntilIdle()
        assertEquals("拿到锁之后必须复查冷却，否则排队者各打一次", 1, auth.calls)
        outcomes.forEach {
            assertTrue(it.await().exceptionOrNull().toString(), it.await().exceptionOrNull() is CloudException.InvalidCredentials)
        }
    }

    @Test
    fun failure_coolsDownAllCallerPaths_probeAndTokenInterleaved() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.InvalidCredentials(401)))
        val cloud = access(auth, Clock())
        // 三轮同步：每轮「读开关判据（probe）→ 取票（下行/上行）」，60s 墙钟内都不该再发请求。
        repeat(3) {
            assertFalse(cloud.probe(GAME_UID))
            val thrown = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
            assertTrue(thrown.toString(), thrown is CloudException.InvalidCredentials)
        }
        assertEquals(1, auth.calls)
    }

    @Test
    fun missingCredential_isDisabled_neverHitsNetwork_andNeverEntersCooldown() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock(), credential = null)
        repeat(3) {
            val thrown = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
            assertEquals(CloudException.Disabled, thrown)
        }
        assertEquals(0, auth.calls)
        assertFalse(cloud.cachedAvailable())
    }

    @Test
    fun credentialSourceAbsent_isDisabled() = runTest {
        val auth = FakeAuth()
        val cloud = CloudAccess(auth, Clock()::now)
        val thrown = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
        assertEquals(CloudException.Disabled, thrown)
        assertEquals(0, auth.calls)
    }

    @Test
    fun probe_nullGameUid_isFalseWithoutNetwork() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        assertFalse(cloud.probe(null))
        assertFalse(cloud.probe(""))
        assertEquals(0, auth.calls)
    }

    @Test
    fun probe_trueAfterChannelWorks_andFalseAfterAuthFailure() = runTest {
        val auth = FakeAuth()
        val clock = Clock()
        val cloud = access(auth, clock)
        assertTrue(cloud.probe(GAME_UID))
        assertEquals(1, auth.calls)
        assertTrue("判定命中缓存：探测不再发请求", cloud.probe(GAME_UID))
        assertEquals(1, auth.calls)

        cloud.invalidate(GAME_UID)
        auth.result = Result.failure(CloudException.Transport(503))
        assertFalse(cloud.probe(GAME_UID))
        assertFalse(cloud.availability.value)
    }

    @Test
    fun probe_afterAccountSwitch_clearsStaleTrue() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        assertTrue(cloud.probe(GAME_UID))
        assertTrue(cloud.cachedAvailable())

        // 切到另一个账号且它拿不到票 ⇒ 判定必须转负，不能留着上一个账号的 true
        auth.result = Result.failure(CloudException.Transport(503))
        assertFalse(cloud.probe("261958215"))
        assertFalse("UI 不得显示一条死通道", cloud.cachedAvailable())
    }

    @Test
    fun tokens_arePartitionedPerGameUid() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        val mine = cloud.token(GAME_UID)
        val other = cloud.token("261958215")
        assertEquals(2, auth.calls)
        assertEquals(GAME_UID, mine.uid.removePrefix("u"))
        assertEquals("u261958215", other.uid)
    }

    @Test
    fun credentialSource_firstOneWins() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        cloud.useCredentialSource { null } // 后来的不该覆盖首个
        assertTrue(cloud.probe(GAME_UID))
        assertEquals(CRED, auth.lastCredential)
    }

    private companion object {
        const val GAME_UID = "261958214"
        val CRED = ScanCredential("cookie-token-value-0123456789", "100878814", GAME_UID)

        /** 假票到期时刻：起点墙钟之后 12h（与函数默认 TTL 同量级）。 */
        val EXPIRES_AT_SEC = 1_730_000_000L + 12 * 60 * 60
    }
}
