package com.gimw.arco.data.update

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F5 两条闸的接线回归（host 白名单 + 版本交叉约束）。
 *
 * 🔴 与 `UpdateManifestSignatureTest` 同源的做法：清单**必须验签**才能走到镜像成功分支，
 *    故这里现生成 EC 测试密钥对并注入 [UpdateChecker]（生产私钥拿不到，也不该拿）。
 *    releases API 与镜像都由同一个 MockWebServer 按路径应答，全程不联网。
 */
class UpdateCheckerGateTest {

    private val json = Json { ignoreUnknownKeys = true }
    private val keyPair = newKeyPair()

    private fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    private fun sign(payload: ByteArray): String {
        val signer = Signature.getInstance(UpdateApi.SIGNATURE_ALGORITHM)
        signer.initSign(keyPair.private)
        signer.update(payload)
        return Base64.getEncoder().encodeToString(signer.sign())
    }

    private fun clientFor(server: MockWebServer): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                val redirected = original.newBuilder()
                    .url(original.url.newBuilder()
                        .scheme("http")
                        .host(server.hostName)
                        .port(server.port)
                        .build())
                    .build()
                chain.proceed(redirected)
            }
            .build()

    private fun linksOf(vararg urls: String): String = urls.joinToString(",") { """{"platform":"android","label":"安卓","url":"$it"}""" }

    /** 镜像（清单 + `.sig`）恒可用；releases API 按参数应答。 */
    private fun dispatcher(manifest: String, releaseJson: String?, releaseCode: Int): Dispatcher {
        val signature = sign(manifest.toByteArray(Charsets.UTF_8))
        return object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith(UpdateApi.SIGNATURE_SUFFIX) -> MockResponse().setResponseCode(200).setBody(signature)
                    path.contains(UpdateApi.UPDATE_JSON_PATH) -> MockResponse().setResponseCode(200).setBody(manifest)
                    path.contains("releases/latest") ->
                        if (releaseJson == null) MockResponse().setResponseCode(releaseCode)
                        else MockResponse().setResponseCode(200).setBody(releaseJson)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    private fun releasePayload(tag: String, htmlUrl: String? = "https://github.com/Depolarization/Arco/releases/tag/v$tag"): String =
        """{"tag_name":"$tag","name":"$tag","body":"note","html_url":"$htmlUrl","draft":false}"""

    /** 跑一次检查并断言结果是 Available（两条闸都只作用于 Available，其它态说明用例前提没成立）。 */
    private suspend fun availableOf(manifest: String, releaseJson: String?, releaseCode: Int = 404): UpdateResult.Available {
        val server = MockWebServer()
        server.dispatcher = dispatcher(manifest, releaseJson, releaseCode)
        server.start()
        try {
            val checker = UpdateChecker(
                clientFor(server),
                json,
                currentVersionName = "1.0.0",
                currentVersionCode = 10,
                pubKeys = mapOf("tk1" to Base64.getEncoder().encodeToString(keyPair.public.encoded)),
            )
            val result = checker.check()
            assertTrue("期望 Available，实测=$result", result is UpdateResult.Available)
            return result as UpdateResult.Available
        } finally {
            server.shutdown()
        }
    }

    // ── 闸二：版本交叉约束 ─────────────────────────────────────────────

    @Test
    fun `manifest version above the release tag cannot offer a download`() = runTest {
        // 🔴 本工单的核心断言：清单声称 2.0.0、GitHub 上最新只到 1.5.0 ⇒ 不可信 ⇒ 链接清空（下载无从发起）。
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[${linksOf("https://github.com/a.apk")}]}"""
        val available = availableOf(manifest, releaseJson = releasePayload("1.5.0"))
        assertEquals(UpdateUntrustedReason.VersionNotCorroborated, available.untrusted)
        assertTrue("不可信时必须一条可点外链都不给", available.info.links.isEmpty())
    }

    @Test
    fun `manifest version equal to the tag keeps the whitelisted download`() = runTest {
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[{"platform":"android","label":"安卓","url":"https://github.com/Depolarization/Arco/releases/download/v2.0.0/Arco-2.0.0.apk"}]}"""
        val available = availableOf(manifest, releaseJson = releasePayload("2.0.0"))
        assertNull("版本有 tag 佐证 ⇒ 不该降级", available.untrusted)
        assertEquals(1, available.info.links.size)
        assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl(available.info.links[0].url))
    }

    @Test
    fun `v prefixed tag still corroborates the manifest version`() = runTest {
        // tag 常带 v 前缀，parseVersion 会剥掉 ⇒ 不得误判成「清单高于 tag」。
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[{"platform":"android","label":"安卓","url":"https://codeload.github.com/Depolarization/Arco/zip/v2.0.0"}]}"""
        val available = availableOf(
            manifest,
            """{"tag_name":"v2.0.0","name":"2.0.0","html_url":"https://github.com/Depolarization/Arco/releases/tag/v2.0.0","draft":false}""",
        )
        assertNull(available.untrusted)
        assertEquals("https://codeload.github.com/Depolarization/Arco/zip/v2.0.0", available.info.links[0].url)
    }

    @Test
    fun `release responding 200 without a usable tag is treated as uncorroborated`() = runTest {
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[{"platform":"android","label":"安卓","url":"https://github.com/a.apk"}]}"""
        val available = availableOf(manifest, """{"tag_name":"","name":"x","draft":false}""")
        assertEquals(UpdateUntrustedReason.VersionNotCorroborated, available.untrusted)
        assertTrue(available.info.links.isEmpty())
    }

    @Test
    fun `versionCode-only manifest needs a genuinely newer tag`() = runTest {
        // 老清单没有 versionName ⇒ 交叉约束退一步：GitHub 上必须真有一个比本机新的发布。
        val manifest = """{"versionName":"","versionCode":20,"links":[{"platform":"android","label":"安卓","url":"https://github.com/a.apk"}]}"""
        val available = availableOf(manifest, releasePayload("1.0.0"))
        assertEquals(UpdateUntrustedReason.VersionNotCorroborated, available.untrusted)
        assertTrue(available.info.links.isEmpty())
    }

    @Test
    fun `unreachable releases api does not block the verified manifest`() = runTest {
        // 可用性口径（见 evaluateMirrorResult 注释）：API 不可达 =「无从比对」，不是「比对不过」；
        // 清单已经过验签，不因 api.github.com 被墙就把正常更新判死。
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[{"platform":"android","label":"安卓","url":"https://github.com/a.apk"}]}"""
        val available = availableOf(manifest, releaseJson = null, releaseCode = 503)
        assertNull(available.untrusted)
        assertEquals("https://github.com/a.apk", available.info.links[0].url)
    }

    // ── 闸一：host 白名单 ───────────────────────────────────────────────

    @Test
    fun `only mirrored proxy links downgrade to text-only`() = runTest {
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[${linksOf("https://ghproxy.net/https://github.com/a.apk")}]}"""
        val available = availableOf(manifest, releasePayload("2.0.0"))
        assertEquals(UpdateUntrustedReason.OffWhitelistHost, available.untrusted)
        assertTrue("白名单外不得留任何可点链接", available.info.links.isEmpty())
    }

    @Test
    fun `suffix-spoofed link downgrades to text-only`() = runTest {
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[${linksOf("https://github.com.evil.com/Arco.apk")}]}"""
        val available = availableOf(manifest, releasePayload("2.0.0"))
        assertEquals(UpdateUntrustedReason.OffWhitelistHost, available.untrusted)
        assertTrue(available.info.links.isEmpty())
    }

    @Test
    fun `untrusted link is dropped while the trusted one survives`() = runTest {
        // 口径：逐条剔除白名单外的 URL（绝不外发下载），但只要还剩可信链接就不整体降级。
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[${
            linksOf("https://evil.example/Arco.apk", "https://objects.githubusercontent.com/assets/1")
        }]}"""
        val available = availableOf(manifest, releasePayload("2.0.0"))
        assertNull(available.untrusted)
        assertEquals(1, available.info.links.size)
        assertEquals("https://objects.githubusercontent.com/assets/1", available.info.links[0].url)
    }

    @Test
    fun `version gate wins over the host gate when both fail`() = runTest {
        val manifest = """{"versionName":"3.0.0","versionCode":30,"links":[${linksOf("https://github.com/a.apk")}]}"""
        val available = availableOf(manifest, releasePayload("2.0.0"))
        assertEquals(UpdateUntrustedReason.VersionNotCorroborated, available.untrusted)
        assertTrue(available.info.links.isEmpty())
    }

    @Test
    fun `fallback release path never trusts a foreign html_url`() = runTest {
        // 兜底分支（四个镜像全挂）也不能被 API 响应里的 html_url 带走下载入口。
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.path.orEmpty().contains("releases/latest")) {
                    MockResponse().setResponseCode(200)
                        .setBody("""{"tag_name":"2.0.0","html_url":"https://github.com.evil.com/x","draft":false}""")
                } else {
                    MockResponse().setResponseCode(404)
                }
        }
        server.start()
        try {
            val checker = UpdateChecker(clientFor(server), json, "1.0.0", 10)
            val result = checker.check()
            assertTrue("实测=$result", result is UpdateResult.Available)
            val available = result as UpdateResult.Available
            assertNull("写死的本站发布页不该被降级", available.untrusted)
            for (link in available.info.links) {
                assertEquals(UpdateMirror.RELEASES_URL, link.url)
                assertTrue(UpdateUrlPolicy.isTrustedDownloadUrl(link.url))
            }
        } finally {
            server.shutdown()
        }
    }
}
