package com.gimw.arco.sdk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 线协议契约的不变量测试。设计出处：`docs/ARCO-登录SDK-可行性调研与设计报告-2026-10-31.md` §5.2/§6.3。
 *
 * 🔴 这组测试钉的是「协议层」而不是「流程层」——流程见 [BrokerCoreTest] / [ConsumerCoreTest]。
 * 最要紧的一条：**根凭据字段永远不进协议**（[noRootCredentialKeysInContract]）。
 */
class BrokerProtocolTest {

    // -------------------------------------------------------------- 根凭据红线

    @Test
    fun `根凭据家族的字段名永不进契约常量`() {
        // BrokerContract 全部常量值收集起来，任何出现「根凭据家族」字样的都是事故。
        val literals = BrokerContract::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(BrokerContract) as String }
        for (forbidden in listOf("stoken", "stokenCookie", "cookieString", "loginToken")) {
            assertTrue(
                "契约常量里不得出现根凭据字段名：$forbidden",
                literals.none { it.contains(forbidden, ignoreCase = true) },
            )
        }
    }

    @Test
    fun `凭据包白名单覆盖 toBundleMap 的全部键`() {
        val now = 1_000_000L
        val bundles = listOf(
            CredentialBundle(Scope.UGC, "261958214", TokenKind.UGC_TOKEN, "t".repeat(48), "cn_gf01", "dev", null, now + 1, now, "g1"),
            CredentialBundle(Scope.CLOUD, "261958214", TokenKind.ARCO_JWT, "jwt", null, null, null, now + 1, now, "g1"),
            CredentialBundle(Scope.PROFILE, "261958214", TokenKind.NONE, null, "cn_gf01", null, "acc", now + 1, now, "g1"),
        )
        for (bundle in bundles) {
            val keys = bundle.toBundleMap().keys
            assertTrue(
                "scope=${bundle.scope} 出现了白名单外的键：${keys - BrokerContract.ALLOWED_BUNDLE_KEYS}",
                keys.all { it in BrokerContract.ALLOWED_BUNDLE_KEYS },
            )
        }
    }

    @Test
    fun `凭据包toString不泄露token与deviceId`() {
        val bundle = CredentialBundle(
            Scope.UGC, "261958214", TokenKind.UGC_TOKEN, "SECRET_TOKEN_48CHARS", "cn_gf01", "SECRET_DEVICE", null,
            2_000_000L, 1_000_000L, "g1",
        )
        val s = bundle.toString()
        assertFalse("token 明文进了 toString", s.contains("SECRET_TOKEN_48CHARS"))
        assertFalse("deviceId 明文进了 toString", s.contains("SECRET_DEVICE"))
        // 2026-10-31 裁决:UID 非隐私 ⇒ toString 明文;token/deviceId 仍长度化。
        assertTrue("uid 应明文出现在 toString", s.contains("261958214"))
    }

    // -------------------------------------------------------------- Scope 解析

    @Test
    fun `scope解析-未知项拒绝而不忽略`() {
        // 🔴 忽略未知项 = 静默降权：消费方要了 ugc+cloud，中枢只认出 ugc 就发 ugc，
        //    消费方还以为两张票都拿到了。所以 parseList 遇到未知项必须整体拒绝。
        assertNull(Scope.parseList("ugc,mystery"))
    }

    @Test
    fun `scope解析-重复项与空串拒绝`() {
        assertNull(Scope.parseList("ugc,ugc"))
        assertNull(Scope.parseList(""))
        assertNull(Scope.parseList(null))
        assertNull(Scope.parseList("  "))
    }

    @Test
    fun `scope解析-合法列表按序还原`() {
        assertEquals(listOf(Scope.UGC, Scope.CLOUD), Scope.parseList("ugc,cloud"))
        assertEquals(listOf(Scope.PROFILE), Scope.parseList("profile"))
    }

    // -------------------------------------------------------------- 凭据包按 scope 自洽

    @Test
    fun `ugc包缺四元组任一字段即不自洽`() {
        val base = { token: String?, region: String?, device: String? ->
            CredentialBundle(Scope.UGC, "261958214", TokenKind.UGC_TOKEN, token, region, device, null, 9_000L, 1_000L, "g1")
        }
        // 🔴 四元组必须原子：缺 region 或 deviceId 的包拿去打官方得到的是误导性 -1000433，
        //    归因会被排成「用户登录有问题」；所以中枢在发放前就必须拦（isValid=false）。
        assertFalse(base("t48", null, "dev").isValid())
        assertFalse(base("t48", "cn_gf01", null).isValid())
        assertFalse(base(null, "cn_gf01", "dev").isValid())
        assertFalse(base("", "cn_gf01", "dev").isValid())
        assertTrue(base("t48", "cn_gf01", "dev").isValid())
    }

    @Test
    fun `cloud包不得携带region与deviceId`() {
        // JWT 自包含；多出的字段不是「冗余」而是「凭证混装」——消费方会把 JWT 当四元组用。
        assertFalse(
            CredentialBundle(Scope.CLOUD, "261958214", TokenKind.ARCO_JWT, "jwt", "cn_gf01", null, null, 9_000L, 1_000L, "g1").isValid(),
        )
        assertTrue(
            CredentialBundle(Scope.CLOUD, "261958214", TokenKind.ARCO_JWT, "jwt", null, null, null, 9_000L, 1_000L, "g1").isValid(),
        )
    }

    @Test
    fun `profile包不得带票`() {
        assertFalse(
            CredentialBundle(Scope.PROFILE, "261958214", TokenKind.UGC_TOKEN, "t", null, null, "acc", 9_000L, 1_000L, "g1").isValid(),
        )
        assertTrue(
            CredentialBundle(Scope.PROFILE, "261958214", TokenKind.NONE, null, null, null, "acc", 9_000L, 1_000L, "g1").isValid(),
        )
    }

    @Test
    fun `creator包永不自洽`() {
        // P3 声明不发放：即便有人手工构造，isValid 恒 false ⇒ 发不出去、也进不了消费方缓存。
        assertFalse(
            CredentialBundle(Scope.CREATOR, "261958214", TokenKind.NONE, null, null, null, null, 9_000L, 1_000L, "g1").isValid(),
        )
    }

    // -------------------------------------------------------------- Map 往返

    @Test
    fun `toBundleMap与fromMap往返无损`() {
        val original = CredentialBundle(
            Scope.UGC, "261958214", TokenKind.UGC_TOKEN, "t".repeat(48), "cn_gf01", "dev123", null,
            9_000L, 1_000L, "g1",
        )
        val restored = CredentialBundle.fromMap(original.toBundleMap())
        assertEquals(original, restored)
    }

    @Test
    fun `fromMap-任何关键字段缺失或非法返回null`() {
        val good = CredentialBundle(
            Scope.CLOUD, "261958214", TokenKind.ARCO_JWT, "jwt", null, null, null, 9_000L, 1_000L, "g1",
        ).toBundleMap()

        assertNull(CredentialBundle.fromMap(good - BrokerContract.KEY_SCOPE))
        assertNull(CredentialBundle.fromMap(good + (BrokerContract.KEY_SCOPE to "mystery")))
        assertNull(CredentialBundle.fromMap(good - BrokerContract.KEY_TOKEN))
        assertNull(CredentialBundle.fromMap(good + (BrokerContract.KEY_EXPIRES_AT_MS to "not-a-number")))
        assertNull(CredentialBundle.fromMap(good + (BrokerContract.KEY_OK to "0")))
        assertNull(CredentialBundle.fromMap(good + (BrokerContract.KEY_TOKEN_KIND to "unknown_kind")))
        assertNotNull(CredentialBundle.fromMap(good))
    }

    // -------------------------------------------------------------- 可用性判定

    @Test
    fun `到期未知与已进入skew窗口都不可用`() {
        fun bundle(expiresAt: Long) =
            CredentialBundle(Scope.CLOUD, "261958214", TokenKind.ARCO_JWT, "jwt", null, null, null, expiresAt, 0L, "g1")
        assertFalse("expiresAt=0 是「未知」，按已过期处理", bundle(0L).isUsableAt(100L))
        assertFalse("剩余时间 ≤ SKEW ⇒ 不可用", bundle(100L + BrokerContract.TOKEN_SKEW_MS).isUsableAt(100L))
        assertTrue("剩余时间 > SKEW ⇒ 可用", bundle(101L + BrokerContract.TOKEN_SKEW_MS).isUsableAt(100L))
    }

    @Test
    fun `SharedAccount线格式往返(明文uid)`() {
        val account = SharedAccount("261958214", hasGrant = true, scopes = listOf(Scope.UGC, Scope.CLOUD))
        assertEquals(account, SharedAccount.parseWire(account.toWire()))
        // scopes 为空是合法状态（没授权过的账号行）。
        val bare = SharedAccount("277195128", hasGrant = false, scopes = emptyList())
        assertEquals(bare, SharedAccount.parseWire(bare.toWire()))
        assertNull(SharedAccount.parseWire("bad-line"))
        assertNull(SharedAccount.parseWire("a;1;mystery"))
    }
}


/** grant 行持久化编解码（2026-11-01 D11 应用名快照）：往返无损、旧格式兼容、label 消毒。 */
class GrantRowCodecTest {

    private val grant = Grant(
        id = "g1a2b3", callerPackage = "com.gimw.arco.brokerprobe", gameUid = "261958214",
        scopes = listOf(Scope.UGC, Scope.CLOUD), issuedAtMs = 1_000L, lastUsedAtMs = 2_000L,
        labelSnapshot = "Arco Probe",
    )

    @Test
    fun `新格式往返无损(含label)`() {
        val line = GrantRowCodec.encode(grant)
        assertEquals(grant, GrantRowCodec.decode(line))
    }

    @Test
    fun `label为null的行往返无损`() {
        val bare = grant.copy(labelSnapshot = null)
        val line = GrantRowCodec.encode(bare)
        // null 编码为空段 ⇒ 仍是 7 段(新格式),decode 还原为 null
        assertEquals(7, line.split(GrantRowCodec.SEP).size)
        assertEquals(bare, GrantRowCodec.decode(line))
    }

    @Test
    fun `旧格式6段行兼容解码-label为null`() {
        val legacy = listOf(grant.id, grant.callerPackage, grant.gameUid, "ugc+cloud", "1000", "2000")
            .joinToString(GrantRowCodec.SEP)
        val decoded = GrantRowCodec.decode(legacy)
        assertEquals(grant.copy(labelSnapshot = null, scopes = listOf(Scope.UGC, Scope.CLOUD)), decoded)
        assertNull(decoded!!.labelSnapshot)
    }

    @Test
    fun `label中的控制符与分隔符被消毒`() {
        val dirty = grant.copy(labelSnapshot = "Arco\u001FProbe\nSecond")
        val decoded = GrantRowCodec.decode(GrantRowCodec.encode(dirty))!!
        assertEquals("Arco Probe Second", decoded.labelSnapshot)
    }

    @Test
    fun `段数不对的行返回null`() {
        assertNull(GrantRowCodec.decode("too;few;parts"))
        assertNull(GrantRowCodec.decode(GrantRowCodec.encode(grant) + GrantRowCodec.SEP + "extra" + GrantRowCodec.SEP + "x"))
    }

    @Test
    fun `scopes或时间戳非法返回null`() {
        val bad1 = GrantRowCodec.encode(grant).replace("ugc+cloud", "mystery")
        assertNull(GrantRowCodec.decode(bad1))
        val bad2 = GrantRowCodec.encode(grant).replace("1000", "nan")
        assertNull(GrantRowCodec.decode(bad2))
    }
}