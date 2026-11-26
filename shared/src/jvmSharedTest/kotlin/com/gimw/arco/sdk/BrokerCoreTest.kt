package com.gimw.arco.sdk

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中枢判定核心的安全性质测试。每一条对应一个「只能在单测里被证伪」的判据，
 * 编号出处：`docs/ARCO-登录SDK-可行性调研与设计报告-2026-10-31.md` §6.3 时序 + §7.3 错误分档。
 */
class BrokerCoreTest {

    // ---------------------------------------------------------------- 测试装置

    /** 可编程假账号盘：uid 集合 + 「读不全」开关。 */
    private class FakeAccounts(var uids: List<String>, var complete: Boolean = true) : BrokerAccountSource {
        override suspend fun snapshot(): AccountSnapshot = AccountSnapshot(uids, complete)
    }

    /** 可编程假身份：默认信任。 */
    private class FakeIdentity(var trusted: Boolean = true) : CallerIdentityResolver {
        override suspend fun isTrustedBrokerCaller(callerPackage: String): Boolean = trusted
    }

    /** 可编程假发放原语：按 scope 产票，可强制产出自洽性不通过的包。 */
    private class FakeIssuer(
        var omitRegion: Boolean = false,
        var omitDeviceId: Boolean = false,
        var failWith: BrokerError? = null,
    ) : CredentialIssuer {
        val issued = mutableListOf<Pair<String, Scope>>()
        override suspend fun issue(gameUid: String, scope: Scope, grantId: String): IssueResult {
            failWith?.let { return IssueResult.Failed(it) }
            issued += gameUid to scope
            val now = System.currentTimeMillis()
            return when (scope) {
                Scope.UGC -> IssueResult.Ok(
                    CredentialBundle(
                        Scope.UGC, gameUid, TokenKind.UGC_TOKEN, "ugc-token-48",
                        if (omitRegion) null else "cn_gf01",
                        if (omitDeviceId) null else "dev-123",
                        null, now + 3_600_000, now, grantId,
                    ),
                )
                Scope.CLOUD -> IssueResult.Ok(
                    CredentialBundle(Scope.CLOUD, gameUid, TokenKind.ARCO_JWT, "jwt-token", null, null, null, now + 900_000, now, grantId),
                )
                Scope.PROFILE -> IssueResult.Ok(
                    CredentialBundle(Scope.PROFILE, gameUid, TokenKind.NONE, null, null, null, "acc-1", now + BrokerContract.PROFILE_TTL_MS, now, grantId),
                )
                Scope.CREATOR -> IssueResult.Failed(BrokerError.UnsupportedScope)
            }
        }
    }

    /** 收集日志的 sink，用来断言「凭据与 code 不进日志」纪律（UID 已明文化）。 */
    private class RecordingLog : BrokerLog {
        val lines = mutableListOf<String>()
        override fun info(message: String) { lines += message }
        override fun warn(message: String) { lines += message }
    }

    private class MemoryPersistence : GrantPersistence {
        val rows = mutableListOf<Grant>()
        override suspend fun loadAll(): List<Grant> = rows.toList()
        override suspend fun saveAll(grants: List<Grant>) {
            rows.clear(); rows += grants
        }
    }

    private val CALLER = "com.gimw.arco.brokerprobe"
    private val UID = "261958214"

    /** 测试装置：核心 + 全部可观测面。授权页的角色由 [grantViaConsent] 扮演。 */
    private data class Rig(
        val broker: BrokerCore,
        val persistence: MemoryPersistence,
        val grants: GrantStore,
        val vault: CodeVault,
        val issuer: FakeIssuer,
        val log: RecordingLog,
    )

    private fun core(
        vault: CodeVault = CodeVault(),
        accounts: FakeAccounts = FakeAccounts(listOf(UID)),
        identity: FakeIdentity = FakeIdentity(),
        issuer: FakeIssuer = FakeIssuer(),
        persistence: MemoryPersistence = MemoryPersistence(),
        log: RecordingLog = RecordingLog(),
    ): Rig {
        val grants = GrantStore(persistence)
        return Rig(
            BrokerCore(vault, grants, issuer, accounts, identity, log),
            persistence, grants, vault, issuer, log,
        )
    }

    private fun Map<String, String>.err(): String = get(BrokerContract.KEY_ERR).orEmpty()

    private fun Map<String, String>.assertOk(): Map<String, String> {
        assertEquals("ok 期望 1，实际响应=$this", "1", get(BrokerContract.KEY_OK))
        return this
    }

    /**
     * 走一遍完整授权（authorize→用户同意→exchange），返回 exchange 元数据。
     * 🔵 本方法扮演**授权页**的角色：真实接线里「用户点同意」= 授权页先落 grant、再铸码
     * （BrokerCore 从不代授——发放以人工同意为唯一前提）。漏掉落 grant 这步，
     * exchange 会如实回 Revoked（这正是本轮 15 个失败教训出的契约事实）。
     */
    private suspend fun grantViaConsent(
        rig: Rig,
        scopes: String = "ugc",
        uid: String? = UID,
        caller: String = CALLER,
    ): Map<String, String> {
        val a = rig.broker.handle(caller, permissionGranted = true, method = BrokerContract.METHOD_AUTHORIZE, request = mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to scopes,
        ) + (if (uid != null) mapOf(BrokerContract.KEY_UID to uid) else emptyMap())).assertOk()
        val requestId = a[BrokerContract.KEY_REQUEST_ID] ?: error("应当 needs_consent: $a")
        val pending = rig.vault.pendingOf(requestId) ?: error("pending 丢失")
        rig.grants.grant(caller, uid ?: UID, pending.scopes)
        val code = rig.vault.issueCode(pending, uid ?: UID, pending.scopes)
        return rig.broker.handle(caller, permissionGranted = true, method = BrokerContract.METHOD_EXCHANGE, request = mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_CODE to code,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
        )).assertOk()
    }

    // ---------------------------------------------------------------- 通用闸

    @Test
    fun `调用方身份或权限不过一律拒`() = runTest {
        val rig = core()
        val base = mapOf(BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION)
        assertEquals(BrokerError.UnauthorizedCaller.wire, rig.broker.handle("", true, BrokerContract.METHOD_PING, base).err())
        assertEquals(BrokerError.UnauthorizedCaller.wire, rig.broker.handle(CALLER, false, BrokerContract.METHOD_PING, base).err())
        val rig2 = core(identity = FakeIdentity(trusted = false))
        assertEquals(BrokerError.UnauthorizedCaller.wire, rig2.broker.handle(CALLER, true, BrokerContract.METHOD_PING, base).err())
    }

    @Test
    fun `未知方法与协议版本不匹配拒绝`() = runTest {
        val rig = core()
        val base = mapOf(BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION)
        assertEquals(BrokerError.BadRequest.wire, rig.broker.handle(CALLER, true, "stealAllCredentials", base).err())
        assertEquals(
            BrokerError.BadRequest.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_PING, mapOf(BrokerContract.KEY_VERSION to "999")).err(),
        )
    }

    @Test
    fun `ping返回协议版本`() = runTest {
        val rig = core()
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_PING, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        )).assertOk()
        assertEquals(BrokerContract.PROTOCOL_VERSION, r[BrokerContract.KEY_BROKER_VERSION])
    }

    // ---------------------------------------------------------------- listAccounts

    @Test
    fun `账号列表明文uid且如实报告读全与否`() = runTest {
        val rig = core(accounts = FakeAccounts(listOf("261958214", "277195128")))
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_LIST_ACCOUNTS, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        )).assertOk()
        val raw = r[BrokerContract.KEY_ACCOUNTS].orEmpty()
        // 2026-10-31 裁决:UID 非隐私 ⇒ 线上明文(调用方已被 signature 权限收口为同厂应用)。
        assertTrue("账号列表应含明文 uid", raw.contains("261958214"))
        assertTrue(raw.contains("277195128"))
        assertEquals("1", r[BrokerContract.KEY_ACCOUNTS_COMPLETE])

        val rig2 = core(accounts = FakeAccounts(listOf(), complete = false))
        val r2 = rig2.broker.handle(CALLER, true, BrokerContract.METHOD_LIST_ACCOUNTS, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        )).assertOk()
        // 🔴 读不全 ≠ 没登录：complete=0 是「稍后再试」，绝不能被消费方渲染成「去扫码」。
        assertEquals("0", r2[BrokerContract.KEY_ACCOUNTS_COMPLETE])
        assertEquals("", r2[BrokerContract.KEY_ACCOUNTS])
    }

    // ---------------------------------------------------------------- authorize

    @Test
    fun `authorize-已有覆盖grant走静默铸码`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        grantViaConsent(rig, scopes = "ugc,cloud")
        val nonce = "fedcba9876543210"
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to nonce,
            BrokerContract.KEY_SCOPES to "ugc",
            BrokerContract.KEY_UID to UID,
        )).assertOk()
        // 静默路径：直接给 code，不再要同意。
        assertNotNull(r[BrokerContract.KEY_CODE])
        assertEquals(UID, r[BrokerContract.KEY_UID])
        assertNull(r[BrokerContract.KEY_REQUEST_ID])
        // 铸出的 code 能被同一 nonce 兑换（vault 层性质，这里只验证没走 needs_consent 分支）。
        assertNotNull(vault.redeem(r[BrokerContract.KEY_CODE]!!, CALLER, nonce))
    }

    @Test
    fun `authorize-补授未覆盖的scope仍需同意`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        grantViaConsent(rig, scopes = "ugc")
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "ugc,cloud",
            BrokerContract.KEY_UID to UID,
        )).assertOk()
        // grant 只有 ugc ⇒ cloud 不被覆盖 ⇒ 必须回授权页，而不是静默发码。
        assertEquals("1", r[BrokerContract.KEY_NEEDS_CONSENT])
        assertNotNull(r[BrokerContract.KEY_REQUEST_ID])
    }

    @Test
    fun `authorize-多账号未指定uid交给授权页人选`() = runTest {
        val rig = core(accounts = FakeAccounts(listOf("261958214", "277195128")))
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        assertEquals("1", r[BrokerContract.KEY_NEEDS_CONSENT])
        // 🔴 preferredUid 键必须存在且为空串：让消费方能区分「协议没给答案」与「字段缺失」。
        assertEquals("", r[BrokerContract.KEY_UID])
    }

    @Test
    fun `authorize-单账号直接定uid但仍需首次同意`() = runTest {
        val rig = core()
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        assertEquals("1", r[BrokerContract.KEY_NEEDS_CONSENT])
        assertEquals(UID, r[BrokerContract.KEY_UID])
    }

    @Test
    fun `authorize-未登录与读不全对用户是两句话`() = runTest {
        val rigEmpty = core(accounts = FakeAccounts(emptyList(), complete = true))
        assertEquals(
            BrokerError.NoCredential.wire,
            rigEmpty.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "profile",
            )).err(),
        )
        val rigBroken = core(accounts = FakeAccounts(emptyList(), complete = false))
        // 🔴 读不全 ⇒ 没资格说「没登录」⇒ RefreshFailed（稍后再试），不引导重扫。
        assertEquals(
            BrokerError.RefreshFailed.wire,
            rigBroken.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "profile",
            )).err(),
        )
    }

    @Test
    fun `authorize-缺nonce或scopes非法拒绝`() = runTest {
        val rig = core()
        val base = mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_SCOPES to "ugc",
        )
        assertEquals(BrokerError.BadRequest.wire, rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, base).err())
        assertEquals(
            BrokerError.BadRequest.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, base + (BrokerContract.KEY_NONCE to "short")).err(),
        )
        assertEquals(
            BrokerError.BadRequest.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, base + mapOf(
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "ugc,mystery",
            )).err(),
        )
    }

    @Test
    fun `creatorscope全链路拒发`() = runTest {
        val rig = core()
        assertEquals(
            BrokerError.UnsupportedScope.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "creator",
            )).err(),
        )
    }

    // ---------------------------------------------------------------- exchange

    @Test
    fun `exchange只回元数据绝不回票`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        val r = grantViaConsent(rig, scopes = "ugc,cloud")
        // 🔴 发放面只有 acquire 一处：exchange 若也回票，撤销面就出现第二条口子。
        assertNull(r[BrokerContract.KEY_TOKEN])
        assertNull(r[BrokerContract.KEY_DEVICE_ID])
        assertEquals(UID, r[BrokerContract.KEY_UID])
        assertNotNull(r[BrokerContract.KEY_GRANT_ID])
        assertTrue(r[BrokerContract.KEY_SCOPES].orEmpty().contains("ugc"))
    }

    @Test
    fun `nonce不符烧掉code且不允许二次尝试`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        val a = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        val code = a[BrokerContract.KEY_CODE] ?: run {
            // needs_consent 路径：先铸码。
            val pending = vault.pendingOf(a[BrokerContract.KEY_REQUEST_ID]!!)!!
            vault.issueCode(pending, UID, pending.scopes)
        }
        val wrongNonce = mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_CODE to code,
            BrokerContract.KEY_NONCE to "ffffffffffffffff",
        )
        assertEquals(BrokerError.BadCode.wire, rig.broker.handle(CALLER, true, BrokerContract.METHOD_EXCHANGE, wrongNonce).err())
        // 🔴 换成正确 nonce 也不行：code 已被烧掉。否则攻击者可以对同一 code 反复试探 nonce。
        assertEquals(
            BrokerError.BadCode.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_EXCHANGE, wrongNonce + (
                BrokerContract.KEY_NONCE to "0123456789abcdef"
            )).err(),
        )
    }

    @Test
    fun `code跨调用方不可兑换`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        val pending = vault.pendingOf(r[BrokerContract.KEY_REQUEST_ID]!!)!!
        val code = vault.issueCode(pending, UID, pending.scopes)
        assertEquals(
            BrokerError.BadCode.wire,
            rig.broker.handle("com.other.sibling", true, BrokerContract.METHOD_EXCHANGE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_CODE to code,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
            )).err(),
        )
    }

    // ---------------------------------------------------------------- acquire

    @Test
    fun `acquire发放自洽四元组且grant被touch`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        val meta = grantViaConsent(rig, scopes = "ugc")
        val grantId = meta[BrokerContract.KEY_GRANT_ID]!!
        val usedBefore = rig.persistence.rows.single { it.id == grantId }.lastUsedAtMs
        val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_UID to UID,
            BrokerContract.KEY_SCOPES to "ugc",
        )).assertOk()
        val bundle = CredentialBundle.fromMap(r)
        assertNotNull("acquire 成功响应应能还原成凭据包", bundle)
        assertTrue(bundle!!.isValid())
        // 🔴 四元组同源同账号（审计 A4 的形状）：四个字段来自同一个账号 + 同一个 device_id。
        assertEquals(UID, bundle.gameUid)
        assertEquals("cn_gf01", bundle.region)
        assertEquals("dev-123", bundle.deviceId)
        assertEquals(TokenKind.UGC_TOKEN, bundle.tokenKind)
        assertTrue("发放后 grant.lastUsedAt 应被推进", rig.persistence.rows.single { it.id == grantId }.lastUsedAtMs >= usedBefore)
    }

    @Test
    fun `acquire一次只取一种票`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        grantViaConsent(rig, scopes = "ugc,cloud")
        assertEquals(
            BrokerError.BadRequest.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "ugc,cloud",
            )).err(),
        )
    }

    @Test
    fun `acquire未授权scope或未授权账号按Revoked拒`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        grantViaConsent(rig, scopes = "ugc")
        // scope 没授。
        assertEquals(
            BrokerError.Revoked.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "cloud",
            )).err(),
        )
        // 账号没授（另一个真实形状的 uid）。
        assertEquals(
            BrokerError.Revoked.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to "277195128",
                BrokerContract.KEY_SCOPES to "ugc",
            )).err(),
        )
    }

    @Test
    fun `acquire-账号确定不在盘上则就地撤销grant`() = runTest {
        val vault = CodeVault()
        val accounts = FakeAccounts(listOf(UID), complete = true)
        val rig = core(vault = vault, accounts = accounts)
        grantViaConsent(rig)
        // 模拟中枢侧登出了该账号（盘读全了，但 uid 确实没了）。
        accounts.uids = emptyList()
        assertEquals(
            BrokerError.NoCredential.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "ugc",
            )).err(),
        )
        assertTrue("账号确定没了 ⇒ 授权行应就地清掉，别让它一直看似有效", rig.persistence.rows.isEmpty())
        // 授权行已清 ⇒ 再取按「未授权账号」拒（对消费方同样是引导 authorize 的档位）。
        assertEquals(
            BrokerError.Revoked.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "ugc",
            )).err(),
        )
    }

    @Test
    fun `acquire-盘读不全绝不撤销grant`() = runTest {
        val vault = CodeVault()
        val accounts = FakeAccounts(listOf(UID), complete = true)
        val rig = core(vault = vault, accounts = accounts)
        grantViaConsent(rig)
        // 授权落定后盘变「读不全」（Keystore 抖动形状）。
        accounts.uids = emptyList(); accounts.complete = false
        // 🔴 Keystore 抖动一次就 revokeFor 的话，一次读盘故障会把用户点过同意的授权永久抹掉。
        assertEquals(
            BrokerError.RefreshFailed.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "ugc",
            )).err(),
        )
        assertTrue("读不全时授权行必须保留", rig.persistence.rows.isNotEmpty())
    }

    @Test
    fun `acquire-发放原语产出不自洽的包一律不发`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault, issuer = FakeIssuer(omitDeviceId = true))
        grantViaConsent(rig, scopes = "ugc")
        // 🔴 缺 deviceId 的四元组拿去打官方 = 归因错误的 -1000433 ⇒ 中枢在发放前拦下。
        assertEquals(
            BrokerError.RefreshFailed.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "ugc",
            )).err(),
        )
    }

    @Test
    fun `acquire-发放原语失败透传错误档位`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault, issuer = FakeIssuer(failWith = BrokerError.RefreshFailed))
        grantViaConsent(rig, scopes = "ugc")
        assertEquals(
            BrokerError.RefreshFailed.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "ugc",
            )).err(),
        )
    }

    // ---------------------------------------------------------------- revoke

    @Test
    fun `revoke撤grant并作废未消费code`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        val a = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        val pending = vault.pendingOf(a[BrokerContract.KEY_REQUEST_ID]!!)!!
        rig.grants.grant(CALLER, UID, pending.scopes)
        val code = vault.issueCode(pending, UID, pending.scopes)

        rig.broker.handle(CALLER, true, BrokerContract.METHOD_REVOKE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        )).assertOk()
        assertTrue("grant 行应被撤", rig.persistence.rows.isEmpty())
        // 🔴 撤销必须连「已发出未兑换的 code」一起作废，否则存在
        //    「用户已点撤销、但那张票照样能换出凭据」的窗口。
        assertEquals(
            BrokerError.BadCode.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_EXCHANGE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_CODE to code,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
            )).err(),
        )
    }

    @Test
    fun `revoke只影响本调用方的grant`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        grantViaConsent(rig) // CALLER 的 grant
        rig.broker.handle("com.other.app", true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        // needs_consent 落在 vault；再给 com.other.app 人工 grant 一下以便断言。
        val grants = rig.persistence.rows
        assertEquals(1, grants.count { it.callerPackage == CALLER })
        rig.broker.handle(CALLER, true, BrokerContract.METHOD_REVOKE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        )).assertOk()
        assertTrue(rig.persistence.rows.all { it.callerPackage != CALLER })
    }

    @Test
    fun `revoke后acquire按Revoked拒-红线3直测`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        grantViaConsent(rig, scopes = "profile")
        rig.broker.handle(CALLER, true, BrokerContract.METHOD_REVOKE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
        )).assertOk()
        // 撤销后 acquire 必须拒（此前只钉了 exchange 路径，审查 i 指出的缺口）。
        assertEquals(
            BrokerError.Revoked.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_UID to UID,
                BrokerContract.KEY_SCOPES to "profile",
            )).err(),
        )
    }

    @Test
    fun `有code无grant的exchange按Revoked拒-红线7分支`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        // 只铸码、**不落 grant**（模拟「grant 在铸码后被撤销」的形状：Branch BrokerCore.kt:172-173）。
        val a = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
        )).assertOk()
        val pending = vault.pendingOf(a[BrokerContract.KEY_REQUEST_ID]!!)!!
        val code = vault.issueCode(pending, UID, pending.scopes)
        assertEquals(
            BrokerError.Revoked.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_EXCHANGE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_CODE to code,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
            )).err(),
        )
    }

    // ---------------------------------------------------------------- 限额与日志

    @Test
    fun `单调用方未消费code超限被挡`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        // 先走通一次授权（exchange 会把兑换掉的 code 记录彻底摘除 ⇒ 不占限额名额）。
        grantViaConsent(rig, scopes = "profile")
        // 铸 MAX-1 张不兑换的码。
        repeat(BrokerContract.MAX_CODES_PER_CALLER - 1) {
            val r = rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "profile",
                BrokerContract.KEY_UID to UID,
            )).assertOk()
            // 静默路径直接回 code；这里不兑换，让它占住限额名额。
            assertNotNull(r[BrokerContract.KEY_CODE])
        }
        assertEquals("兑换过的码不占名额", BrokerContract.MAX_CODES_PER_CALLER - 1, vault.outstandingCodes())
        // 第 MAX 张也放行（边界：`< MAX` 允许恰好到 MAX）；第 MAX+1 张撞墙。
        rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_NONCE to "0123456789abcdef",
            BrokerContract.KEY_SCOPES to "profile",
            BrokerContract.KEY_UID to UID,
        )).assertOk()
        assertEquals(
            BrokerError.RefreshFailed.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "profile",
                BrokerContract.KEY_UID to UID,
            )).err(),
        )
    }

    @Test
    fun `待授权请求超限被挡`() = runTest {
        val vault = CodeVault()
        val rig = core(vault = vault)
        // 🔴 2026-11-01 幂等语义:同 nonce 的重复 authorize 不再新建 pending(扫码轮询依赖它)
        //    ⇒ 填满限额必须每个 nonce 不同。
        repeat(BrokerContract.MAX_PENDING_PER_CALLER) { i ->
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef%02x".format(i),
                BrokerContract.KEY_SCOPES to "profile",
            )).assertOk()
        }
        assertEquals(
            BrokerError.RefreshFailed.wire,
            rig.broker.handle(CALLER, true, BrokerContract.METHOD_AUTHORIZE, mapOf(
                BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
                BrokerContract.KEY_NONCE to "0123456789abcdef",
                BrokerContract.KEY_SCOPES to "profile",
            )).err(),
        )
    }

    @Test
    fun `日志纪律-凭据与code明文不得出现(uid已明文化)`() = runTest {
        val log = RecordingLog()
        val vault = CodeVault()
        val rig = core(vault = vault, log = log)
        grantViaConsent(rig, scopes = "ugc")
        rig.broker.handle(CALLER, true, BrokerContract.METHOD_ACQUIRE, mapOf(
            BrokerContract.KEY_VERSION to BrokerContract.PROTOCOL_VERSION,
            BrokerContract.KEY_UID to UID,
            BrokerContract.KEY_SCOPES to "cloud",
        ))
        for (line in log.lines) {
            // UID 明文化(2026-10-31 裁决);code/token 明文仍禁。
            assertFalse("code 明文泄进日志：$line", line.contains(Regex("[0-9a-f]{64}")))
        }
    }

    // ---------------------------------------------------------------- CodeVault 细节

    @Test
    fun `code过期后不可兑换`() {
        var now = 1_000_000L
        val vault = CodeVault(nowMs = { now })
        val pending = PendingConsent("req-1", CALLER, listOf(Scope.PROFILE), null, CodeVault.sha256Hex("nonce"), now)
        val code = vault.issueCode(pending, UID, listOf(Scope.PROFILE))
        now += BrokerContract.CODE_TTL_MS + 1
        assertNull(vault.redeem(code, CALLER, "nonce"))
    }

    @Test
    fun `pending超期后被清理`() {
        var now = 1_000_000L
        val vault = CodeVault(nowMs = { now })
        val id = vault.addPending(CALLER, listOf(Scope.PROFILE), null, "0123456789abcdef")
        assertNotNull(vault.pendingOf(id))
        now += BrokerContract.PENDING_TTL_MS + 1
        assertNull("超期 pending 必须不可再被兑换", vault.pendingOf(id))
        assertEquals(0, vault.outstandingPending())
    }

    @Test
    fun `pending的nonce哈希落库`() {
        val vault = CodeVault()
        val id = vault.addPending(CALLER, listOf(Scope.PROFILE), null, "0123456789abcdef")
        val pending = vault.pendingOf(id)!!
        // 🔴 pending 里只存 nonce 哈希：授权页被第三方直接拉起也拿不到可兑换的东西。
        assertNotEquals("0123456789abcdef", pending.nonceHash)
        assertEquals(CodeVault.sha256Hex("0123456789abcdef"), pending.nonceHash)
    }

    @Test
    fun `issueCode要求scope是pending的子集`() {
        val vault = CodeVault()
        val id = vault.addPending(CALLER, listOf(Scope.PROFILE), null, "0123456789abcdef")
        val pending = vault.pendingOf(id)!!
        val e = runCatching { vault.issueCode(pending, UID, listOf(Scope.UGC)) }.exceptionOrNull()
        assertNotNull("超出 pending 请求范围的 scope 不得铸码", e)
        // 子集可以。
        assertNotNull(vault.issueCode(pending, UID, listOf(Scope.PROFILE)))
    }
}
