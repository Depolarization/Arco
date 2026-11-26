package com.gimw.arco.data.update

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 🔴 2026-10-19 起更新清单**必须验签**（`WIN-SECURITY` §6.1）：`fetchVerifiedManifests` 要发「清单 + `.sig`」
 *    两次请求且验签失败即抛异常 ⇒ 这两个用例无法再用「单条 enqueue」假装镜像可用（队列耗尽还会
 *    阻塞），改用 `Dispatcher` 按路径应答。生产私钥只在校验单测里现生成，本文件拿不到可签的
 *    镜像清单，故**镜像路径的验签用例在 `UpdateManifestSignatureTest`**。
 *    这里保留 `UpdateChecker` 自身的降级契约：镜像不可用 ⇒ 走 releases API。
 */
class UpdateCheckerTest {

    private val json = Json { ignoreUnknownKeys = true }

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

    /** 清单可读但**无签名**⇒ 镜像路径必须被拒；releases API 返回给定 JSON。 */
    private fun dispatcherWithoutSignature(releaseJson: String): Dispatcher =
        object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("releases/latest") ->
                        MockResponse().setResponseCode(200).setBody(releaseJson)
                    path.contains(UpdateApi.UPDATE_JSON_PATH) ->
                        MockResponse().setResponseCode(200)
                            .setBody("""{"versionName":"2.0.0","versionCode":20,"links":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

    @Test
    fun `unsigned mirror manifest must NOT fall back to the unverified api`() = runTest {
        // 🔴 安全口径（2026-10-19）：清单在、签名缺失/不对 ⇒ 强攻击信号 ⇒ 直接 SignatureFailure。
        //    否则「把四个镜像的 .sig 删掉」就能把客户端推到未签名的 GitHub Releases 路径，验签形同虚设。
        //    T3-b：这一态从此不再与「网络不通」共用 NoSource——上层据此换文案，降级逻辑不变。
        val server = MockWebServer()
        server.dispatcher = dispatcherWithoutSignature(
            """{"tag_name":"2.0.0","name":"2.0.0","body":"note","html_url":"https://github.com/x/y/releases/tag/2.0.0"}""",
        )
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.0", 10)
        val result = checker.check()

        assertTrue("验签失败必须 SignatureFailure，实测=$result", result is UpdateResult.SignatureFailure)
        server.shutdown()
    }

    @Test
    fun `mirror unreachable still falls back to api release (availability kept)`() = runTest {
        // 与上一条互补：**纯网络故障**（清单本身 404）仍允许回落 API，避免更新提示长期不可用。
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("releases/latest") ->
                        MockResponse().setResponseCode(200).setBody(
                            """{"tag_name":"1.0.0","name":"1.0.0","html_url":"https://github.com/x/y/releases/tag/1.0.0"}""",
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.0", 10)
        val result = checker.check()

        assertTrue("纯网络故障应回落 API 并判 UpToDate，实测=$result", result is UpdateResult.UpToDate)
        assertEquals("1.0.0", (result as UpdateResult.UpToDate).versionName)
        server.shutdown()
    }

    @Test
    fun `all mirrors 404 and api 404 gives NetworkFailure`() = runTest {
        // T3-b：镜像与发布页 API **都**因 IO 类异常失败（404 被 UpdateApi 抛成 IOException）
        // ⇒ 如实报「网络类失败」，而不是含糊成「没有更新源」。
        val server = MockWebServer()
        for (i in 0 until 5) {
            server.enqueue(MockResponse().setResponseCode(404))
        }
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.0", 10)
        val result = checker.check()

        assertTrue("实测=$result", result is UpdateResult.NetworkFailure)
        assertNotNull((result as UpdateResult.NetworkFailure).cause)
        server.shutdown()
    }

    @Test
    fun `latest release is a draft gives NoSource, not NetworkFailure`() = runTest {
        // 请求本身成功（200）、只是没有可用条目（草稿）⇒ 这是「没有可用源」，不是「网络不通」。
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path.contains("releases/latest") -> MockResponse().setResponseCode(200)
                        .setBody("""{"tag_name":"2.0.0","draft":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()

        val checker = UpdateChecker(clientFor(server), json, "1.0.0", 10)
        val result = checker.check()

        assertTrue("草稿发布应 NoSource，实测=$result", result is UpdateResult.NoSource)
        server.shutdown()
    }
}