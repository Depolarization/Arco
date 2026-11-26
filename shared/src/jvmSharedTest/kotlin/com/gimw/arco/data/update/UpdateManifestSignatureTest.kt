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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 更新清单签名校验（WIN-SECURITY §6.1 补洞）。
 *
 * 🔴 全部用**测试现生成的密钥对**（`ECGenParameterSpec("secp256r1")`），不碰生产公钥、无网络。
 * 🔴 用 `Dispatcher`（按路径应答）而不是 `enqueue` 队列：`fetchVerifiedManifests` 一个镜像要发**两次**
 *   请求（清单 + `.sig`），四个镜像失败时请求次数不定，队列会耗尽并阻塞。
 */
class UpdateManifestSignatureTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun newKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC")
            .apply { initialize(ECGenParameterSpec("secp256r1")) }
            .generateKeyPair()

    private fun publicKeyBase64(keyPair: KeyPair): String =
        Base64.getEncoder().encodeToString(keyPair.public.encoded)

    private fun sign(payload: ByteArray, keyPair: KeyPair): String {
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

    /** `<path>` → 清单，`<path>.sig` → 签名；其余（含 releases API）→ 404。 */
    private fun mirrorDispatcher(manifest: String, signature: String?): Dispatcher =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith(UpdateApi.SIGNATURE_SUFFIX) ->
                        signature?.let { MockResponse().setResponseCode(200).setBody(it) }
                            ?: MockResponse().setResponseCode(404)
                    path.contains(UpdateApi.UPDATE_JSON_PATH) ->
                        MockResponse().setResponseCode(200).setBody(manifest)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

    private fun runFailingFetch(server: MockWebServer, pubKeys: Map<String, String>) {
        try {
            runTest { UpdateApi(clientFor(server), json, pubKeys).fetchVerifiedManifests() }
            fail("验签未通过却返回了清单")
        } catch (expected: Exception) {
            assertTrue(
                "期望因验签/取签名失败抛异常，实际 ${expected.javaClass.name}",
                expected is java.io.IOException,
            )
        }
    }

    @Test
    fun `correct signature parses manifest`() = runTest {
        val keyPair = newKeyPair()
        val manifest = """{"versionName":"2.0.0","versionCode":20,"keyId":"tk1","links":[]}"""
        val server = MockWebServer()
        server.dispatcher = mirrorDispatcher(manifest, sign(manifest.toByteArray(Charsets.UTF_8), keyPair))
        server.start()

        val manifests = UpdateApi(clientFor(server), json, mapOf("tk1" to publicKeyBase64(keyPair)))
            .fetchVerifiedManifests()
        assertEquals("四镜像同源同批应全部验签成功", 4, manifests.size)
        // 竞速结果按候选顺序返回（awaitAll 保序）：jsDelivr 在前，与旧「顺序首个成功」一致。
        val (info, source) = manifests.first()

        assertEquals("2.0.0", info.versionName)
        assertEquals(20, info.versionCode)
        assertEquals("tk1", info.keyId)
        assertEquals("jsDelivr", source)
        server.shutdown()
    }

    @Test
    fun `tampered manifest fails verification`() {
        val keyPair = newKeyPair()
        val signed = """{"versionName":"2.0.0","versionCode":20,"links":[]}"""
        // 只改 versionCode 一个字节
        val tampered = """{"versionName":"2.0.0","versionCode":21,"links":[]}"""
        val server = MockWebServer()
        server.dispatcher = mirrorDispatcher(tampered, sign(signed.toByteArray(Charsets.UTF_8), keyPair))
        server.start()

        runFailingFetch(server, mapOf("tk1" to publicKeyBase64(keyPair)))
        server.shutdown()
    }

    @Test
    fun `missing signature file fails`() {
        val keyPair = newKeyPair()
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[]}"""
        val server = MockWebServer()
        server.dispatcher = mirrorDispatcher(manifest, signature = null)
        server.start()

        runFailingFetch(server, mapOf("tk1" to publicKeyBase64(keyPair)))
        server.shutdown()
    }

    @Test
    fun `public key mismatch fails`() {
        val signing = newKeyPair()
        val other = newKeyPair()
        val manifest = """{"versionName":"2.0.0","versionCode":20,"links":[]}"""
        val server = MockWebServer()
        server.dispatcher = mirrorDispatcher(manifest, sign(manifest.toByteArray(Charsets.UTF_8), signing))
        server.start()

        runFailingFetch(server, mapOf("tk1" to publicKeyBase64(other)))
        server.shutdown()
    }

    @Test
    fun `declared keyId must match the key that actually verified`() = runTest {
        val keyPair = newKeyPair()
        val manifest = """{"versionName":"2.0.0","versionCode":20,"keyId":"k1","links":[]}"""
        val server = MockWebServer()
        server.dispatcher = mirrorDispatcher(manifest, sign(manifest.toByteArray(Charsets.UTF_8), keyPair))
        server.start()

        val api = UpdateApi(clientFor(server), json, mapOf("k9" to publicKeyBase64(keyPair)))
        try {
            api.fetchVerifiedManifests()
            fail("keyId 与实际验签公钥不一致却接受了清单")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message.orEmpty().contains("keyId"))
        }
        server.shutdown()
    }
}