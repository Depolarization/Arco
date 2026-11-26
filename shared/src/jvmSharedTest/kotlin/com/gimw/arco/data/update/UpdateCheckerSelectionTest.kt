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
import org.junit.Test

/**
 * T36 §5.2/§5.3：四镜像并行竞速后的「谁说了算」。
 *
 * 权威序 = `publishedAt` 新者 > `versionCode` 大 > 镜像候选顺序（stable sort）。
 * 覆盖两个实测场景：
 * - 首镜像「成功但过期」（2026-11-15 1.0.5 发布实测主坑）⇒ 陈旧清单必须输给新鲜镜像；
 * - 运维回滚（新时间戳 + 旧版本号）⇒ 不得被按「陈旧缓存」打回。
 *
 * 🔴 用测试现生成密钥对 + Dispatcher 按镜像路径分流：客户端拦截器只改写 host、**保留原路径**，
 *    jsDelivr 候选 URL 的路径是 `/gh/...`，其余三镜像是 `/https://raw.githubusercontent.com/...`。
 */
class UpdateCheckerSelectionTest {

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

    private fun manifest(versionName: String, versionCode: Int, publishedAt: String? = null): String =
        buildString {
            append("{\"versionName\":\"").append(versionName).append("\",\"versionCode\":").append(versionCode)
            if (publishedAt != null) append(",\"publishedAt\":\"").append(publishedAt).append("\"")
            append(",\"links\":[{\"platform\":\"android\",\"label\":\"官方\",\"url\":\"https://github.com/Depolarization/Arco/releases/download/v")
            append(versionName).append("/Arco-").append(versionName).append(".apk\"}]}")
        }

    /** jsDelivr 与其余镜像各供一份清单；releases/latest 返回给定 tag（闸二佐证用）。 */
    private fun splitDispatcher(
        jsDelivrManifest: String,
        otherManifest: String,
        releaseTag: String,
        keyPair: KeyPair,
    ): Dispatcher {
        val jsSig = sign(jsDelivrManifest.toByteArray(Charsets.UTF_8), keyPair)
        val otherSig = sign(otherManifest.toByteArray(Charsets.UTF_8), keyPair)
        return object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.endsWith(UpdateApi.SIGNATURE_SUFFIX) ->
                        if (path.startsWith("/gh/")) MockResponse().setResponseCode(200).setBody(jsSig)
                        else MockResponse().setResponseCode(200).setBody(otherSig)
                    path.contains(UpdateApi.UPDATE_JSON_PATH) ->
                        if (path.startsWith("/gh/")) MockResponse().setResponseCode(200).setBody(jsDelivrManifest)
                        else MockResponse().setResponseCode(200).setBody(otherManifest)
                    path.contains("releases/latest") ->
                        MockResponse().setResponseCode(200)
                            .setBody("""{"tag_name":"$releaseTag","name":"$releaseTag","html_url":"https://github.com/x/y/releases/tag/$releaseTag"}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
    }

    @Test
    fun `stale first mirror loses to fresh mirrors by versionCode (no publishedAt)`() = runTest {
        // 现行清单形态（无 publishedAt）：jsDelivr 缓存陈旧 1.0.5/62，其余镜像新鲜 1.0.6/63
        // ⇒ 择优必须选 63（旧实现「顺序首个成功」会停在 62 —— 1.0.5 发布实测主坑）。
        val keyPair = newKeyPair()
        val pub = mapOf("tk1" to publicKeyBase64(keyPair))
        val server = MockWebServer()
        server.dispatcher = splitDispatcher(
            jsDelivrManifest = manifest("1.0.5", 62),
            otherManifest = manifest("1.0.6", 63),
            releaseTag = "v1.0.6",
            keyPair = keyPair,
        )
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.4", 59, pub)
        val result = checker.check()

        assertTrue("实测=$result", result is UpdateResult.Available)
        assertEquals("1.0.6", (result as UpdateResult.Available).info.versionName)
        server.shutdown()
    }

    @Test
    fun `publishedAt authority lets ops rollback win over cached higher version`() = runTest {
        // 运维回滚 = 新时间戳 + 旧版本号：jsDelivr 供回滚版（59 @ 11-16），其余镜像缓存旧高版（63 @ 11-15）
        // ⇒ publishedAt 权威序必须选回滚版；对 1.0.5 客户端 = UpToDate（绝不因版本号高而选缓存）。
        val keyPair = newKeyPair()
        val pub = mapOf("tk1" to publicKeyBase64(keyPair))
        val server = MockWebServer()
        server.dispatcher = splitDispatcher(
            jsDelivrManifest = manifest("1.0.4", 59, publishedAt = "2026-11-16T12:00:00Z"),
            otherManifest = manifest("1.0.6", 63, publishedAt = "2026-11-15T00:00:00Z"),
            releaseTag = "v1.0.4",
            keyPair = keyPair,
        )
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.5", 63, pub)
        val result = checker.check()

        assertTrue("回滚版对 1.0.5 客户端应 UpToDate，实测=$result", result is UpdateResult.UpToDate)
        server.shutdown()
    }

    @Test
    fun `claimed update must still be corroborated by release tag after refactor`() = runTest {
        // 竞速重构不得削弱 F5 闸二：清单声称 2.0.0 但 release/latest 只有 v1.0.4
        // ⇒ VersionNotCorroborated ⇒ links 整体清空（纯文本提示，无可点链接）。
        val keyPair = newKeyPair()
        val pub = mapOf("tk1" to publicKeyBase64(keyPair))
        val server = MockWebServer()
        server.dispatcher = splitDispatcher(
            jsDelivrManifest = manifest("2.0.0", 200),
            otherManifest = manifest("2.0.0", 200),
            releaseTag = "v1.0.4",
            keyPair = keyPair,
        )
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.4", 59, pub)
        val result = checker.check()

        assertTrue("实测=$result", result is UpdateResult.Available)
        val available = result as UpdateResult.Available
        assertEquals(UpdateUntrustedReason.VersionNotCorroborated, available.untrusted)
        assertTrue("不可信清单的 links 必须被清空", available.info.links.isEmpty())
        server.shutdown()
    }
}
