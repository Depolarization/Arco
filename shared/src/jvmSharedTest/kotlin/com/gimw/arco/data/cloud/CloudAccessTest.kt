package com.gimw.arco.data.cloud

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        var lastEvidence: AttestEvidence? = null

        override suspend fun fetchJwt(credential: ScanCredential, evidence: AttestEvidence?): CloudToken {
            calls++
            lastCredential = credential
            lastEvidence = evidence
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
        override suspend fun fetchJwt(credential: ScanCredential, evidence: AttestEvidence?): CloudToken {
            calls++
            release.await()
            throw failure
        }
    }

    private class Clock(var millis: Long = 1_730_000_000_000L) {
        fun now(): Long = millis
        fun advanceMs(delta: Long) { millis += delta }
    }

    /** v9 预检 fake：默认恒 Ok（既有用例语义零变化）；按用例注入 Dead/NetworkError 断言门槛行为。 */
    private class FakePreflight(private val result: PreflightResult = PreflightResult.Ok(EVIDENCE)) : CloudPreflight {
        var calls = 0
        override suspend fun check(credential: ScanCredential): PreflightResult {
            calls++
            return result
        }
    }

    private fun access(
        auth: ArcoAuthHttp,
        clock: Clock,
        credential: ScanCredential? = CRED,
        preflight: CloudPreflight = FakePreflight(),
    ): CloudAccess = CloudAccess(auth, preflight, clock::now).apply {
        if (credential != null) useCredentialSource { uid -> credential.copy(gameUid = uid) }
    }

    @Test
    fun credentialSource_failure_preservesCategory_andEntersCooldown() = runTest {
        val auth = FakeAuth()
        val clock = Clock()
        val cloud = CloudAccess(auth, FakePreflight(), clock::now).apply {
            useCredentialSource { throw CloudException.GameLoginDead }
        }
        assertTrue(runCatching { cloud.token(GAME_UID) }.exceptionOrNull() is CloudException.GameLoginDead)
        assertEquals(0, auth.calls)
        assertTrue(cloud.isCoolingDown(GAME_UID))
        assertFalse(cloud.cachedAvailable())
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

    // ------------------------------------------------------------------ 通道校验（陈旧失败自愈）

    /**
     * 🔴 2026-10-26 切号幽灵失败回归：负缓存会让校验重放旧失败；
     * `ignoreCooldown = true` 必须先清掉它再真取一次票，否则“网络已恢复”也永远清不掉回执。
     */
    @Test
    fun verifyChannel_ignoreCooldown_reallyRetries_andClearsNegativeCache() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.Transport(503)))
        val cloud = access(auth, Clock())

        assertFalse(cloud.verifyChannel(GAME_UID))
        assertEquals(1, auth.calls)
        assertTrue(cloud.isCoolingDown(GAME_UID))

        assertFalse("冷却期内普通校验只重放旧失败", cloud.verifyChannel(GAME_UID))
        assertEquals(1, auth.calls)

        auth.result = Result.success(CloudToken("jwt-2", "u$GAME_UID", EXPIRES_AT_SEC))
        assertTrue(cloud.verifyChannel(GAME_UID, ignoreCooldown = true))
        assertEquals("忽略冷却必须真的再换一次票", 2, auth.calls)
        assertFalse(cloud.isCoolingDown(GAME_UID))
    }

    @Test
    fun verifyChannel_blankUid_isFalseWithoutNetwork() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        assertFalse(cloud.verifyChannel(""))
        assertEquals(0, auth.calls)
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
        val cloud = CloudAccess(auth, FakePreflight(), Clock()::now)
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

    /**
     * 🔴 2026-10-20 多账号事故回归：失败冷却必须**按账号**隔离。
     *
     * 旧实现是一条全局 `negative`：B 账号换票失败后 60s 内，A 账号 `token()` 在锁外就被
     * 那道冷却直接挡回，抛的是 **B 的**异常 ⇒ 服务端日志里 A 一张请求都没有（全 200），
     * 客户端却显示「云登录凭据无效」/「云请求失败」。用户据此判定「切号全部登录失效」。
     */
    @Test
    fun failureCooldown_isPartitionedPerGameUid_otherAccountsStayUsable() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.InvalidCredentials(401)))
        val cloud = access(auth, Clock())

        val firstFailure = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
        assertTrue(firstFailure.toString(), firstFailure is CloudException.InvalidCredentials)
        assertEquals(1, auth.calls)

        // B 账号：必须真的发一次请求并拿到自己的票，绝不能被 A 的冷却挡住
        auth.result = Result.success(CloudToken("jwt-ok", "u261958215", EXPIRES_AT_SEC))
        val other = cloud.token("261958215")
        assertEquals("B 的影子请求必须真的打到 Edge Function", 2, auth.calls)
        assertEquals("u261958215", other.uid)

        // A 自己的冷却依旧有效：一次都不许再打
        val again = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
        assertTrue(again.toString(), again is CloudException.InvalidCredentials)
        assertEquals(2, auth.calls)
    }

    /** 别的账号在后台失败，不得把当前账号的「通道可用」绿灯打灭（否则 UI 显示死通道）。 */
    @Test
    fun availability_isNotClobberedByAnotherAccountsFailure() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        assertTrue(cloud.probe(GAME_UID))
        assertTrue(cloud.cachedAvailable())

        auth.result = Result.failure(CloudException.Transport(503))
        runCatching { cloud.token("261958215") }
        assertTrue("别的账号失败不得改写当前账号的判定", cloud.cachedAvailable())
    }

    @Test
    fun credentialSource_firstOneWins() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        cloud.useCredentialSource { null } // 后来的不该覆盖首个
        assertTrue(cloud.probe(GAME_UID))
        assertEquals(CRED, auth.lastCredential)
    }

    // ------------------------------------------------------------------ v9 换票下放预检

    /** 预检 Dead ⇒ 本地判死抛 GameLoginDead，且**绝不发换票请求**（下放的核心收益）。 */
    @Test
    fun preflight_dead_blocksMint_withoutCallingFetchJwt() = runTest {
        val auth = FakeAuth()
        val preflight = FakePreflight(PreflightResult.Dead)
        val cloud = access(auth, Clock(), preflight = preflight)
        val thrown = runCatching { cloud.token(GAME_UID) }.exceptionOrNull()
        assertTrue(thrown.toString(), thrown is CloudException.GameLoginDead)
        assertEquals("预检判死后不得再打 Edge Function", 0, auth.calls)
        assertEquals(1, preflight.calls)
        assertFalse(cloud.cachedAvailable())
    }

    /** 预检判死也进冷却：60s 内重复取票直接重放，不再重复预检（与凭据类失败同口径）。 */
    @Test
    fun preflight_dead_coolsDown() = runTest {
        val auth = FakeAuth()
        val preflight = FakePreflight(PreflightResult.Dead)
        val cloud = access(auth, Clock(), preflight = preflight)
        repeat(3) { runCatching { cloud.token(GAME_UID) } }
        assertEquals(1, preflight.calls)
        assertEquals(0, auth.calls)
    }

    /** 预检 NetworkError（预检自身连不上米哈游）⇒ 不拦换票：绑定命中时换票可成功。 */
    @Test
    fun preflight_networkError_doesNotBlockMint() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock(), preflight = FakePreflight(PreflightResult.NetworkError))
        val token = cloud.token(GAME_UID)
        assertEquals(1, auth.calls)
        assertEquals("u$GAME_UID", token.uid)
    }

    /** v10：预检 Ok 的证据必须**原样随票上报**（服务端未绑定凭据据此零上游签发 attested 票）。 */
    @Test
    fun preflight_ok_attachesEvidenceToMint() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock())
        cloud.token(GAME_UID)
        assertEquals(1, auth.calls)
        assertEquals(EVIDENCE, auth.lastEvidence)
    }

    /** v10：预检 NetworkError ⇒ 换票不带证据（服务端对未绑定凭据回 verify_unavailable）。 */
    @Test
    fun preflight_networkError_mintCarriesNoEvidence() = runTest {
        val auth = FakeAuth()
        val cloud = access(auth, Clock(), preflight = FakePreflight(PreflightResult.NetworkError))
        cloud.token(GAME_UID)
        assertNull("无证据时绝不编造空摘要随票上报", auth.lastEvidence)
    }

    // ------------------------------------------------------------------ v9 瞬时短退避

    /** Transport（503 瞬时）冷却 = 15s：16s 后即可重试，而凭据类仍要等满 60s。 */
    @Test
    fun transportCooldown_isShorterThanCredentialsCooldown() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.Transport(503)))
        val clock = Clock()
        val cloud = access(auth, clock)
        runCatching { cloud.token(GAME_UID) }
        assertEquals(1, auth.calls)

        clock.advanceMs(16_000L)
        runCatching { cloud.token(GAME_UID) }
        assertEquals("瞬时失败 15s 后就该允许重试", 2, auth.calls)

        // 凭据类对照：60s 内绝不放行（既有口径不回归）
        val credAuth = FakeAuth(Result.failure(CloudException.InvalidCredentials(401)))
        val credCloud = access(credAuth, clock)
        runCatching { credCloud.token(GAME_UID) }
        clock.advanceMs(16_000L)
        runCatching { credCloud.token(GAME_UID) }
        assertEquals("凭据类失败必须仍按 60s 冷却", 1, credAuth.calls)
    }

    /**
     * Transport 失败 ⇒ 冷却到期后自动重试一次（「云端繁忙，将自动重试」的机制本体）。
     * 🔴 断言只用「调用次数单调不减」：Unconfined 启动 + 手动时钟 + 虚拟 delay 的交织下，
     *    精确次数不确定（重试若再失败会续排），机制存在性才是本测的本体。
     */
    @Test
    fun transportFailure_retriesAutomaticallyAfterCooldown() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.Transport(503)))
        val clock = Clock()
        val cloud = access(auth, clock)
        cloud.useRetryScope(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        runCatching { cloud.token(GAME_UID) }
        assertEquals(1, auth.calls)

        clock.advanceMs(16_000L)
        testScheduler.advanceUntilIdle()
        assertTrue("短退避到期必须自动重试（调用次数必须增长）", auth.calls >= 2)
    }

    /** 凭据类失败不自动重试（重试无意义；只有用户重扫/时钟推移才可能恢复）。 */
    @Test
    fun credentialsFailure_doesNotAutoRetry() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.InvalidCredentials(401)))
        val cloud = access(auth, Clock())
        cloud.useRetryScope(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        runCatching { cloud.token(GAME_UID) }
        testScheduler.advanceUntilIdle()
        assertEquals(1, auth.calls)
    }

    /** Transport 失败 + 自动重试成功 ⇒ 通道恢复（短退避闭环的正路径）。 */
    @Test
    fun transportRetry_recoversChannelWhenAuthRecovers() = runTest {
        val auth = FakeAuth(Result.failure(CloudException.Transport(503)))
        val clock = Clock()
        val cloud = access(auth, clock)
        cloud.useRetryScope(CoroutineScope(UnconfinedTestDispatcher(testScheduler)))
        runCatching { cloud.token(GAME_UID) }

        auth.result = Result.success(CloudToken("jwt-retry", "u$GAME_UID", EXPIRES_AT_SEC))
        clock.advanceMs(16_000L)
        testScheduler.advanceUntilIdle()
        assertTrue("重试拿到新票后必须恢复取票", cloud.cachedAvailable())
        assertTrue("恢复后必须能真正取到票", runCatching { cloud.token(GAME_UID) }.isSuccess)
    }

    private companion object {
        const val GAME_UID = "261958214"
        val CRED = ScanCredential("cookie-token-value-0123456789", "100878814", GAME_UID)

        /** v10 预检证据（FakePreflight 默认 Ok 携带）：retcode=0 + 本 uid 角色。 */
        val EVIDENCE = AttestEvidence(0, listOf(AttestEvidence.RoleRef(GAME_UID, "hk4e_cn")))

        /** 假票到期时刻：起点墙钟之后 12h（与函数默认 TTL 同量级）。 */
        val EXPIRES_AT_SEC = 1_730_000_000L + 12 * 60 * 60
    }
}
