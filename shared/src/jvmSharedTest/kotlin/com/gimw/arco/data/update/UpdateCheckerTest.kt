package com.gimw.arco.data.update

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `mirror returns newer version gives Available`() = runTest {
        val server = MockWebServer()
        val updateJson = """{"versionName":"2.0.0","versionCode":20,"links":[]}"""
        server.enqueue(MockResponse().setBody(updateJson).setResponseCode(200))
        server.start()

        val client = OkHttpClient.Builder()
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

        val checker = UpdateChecker(client, json, "1.0.0", 10)
        val result = checker.check()

        assertTrue(result is UpdateResult.Available)
        assertEquals("2.0.0", (result as UpdateResult.Available).info.versionName)
        server.shutdown()
    }

    @Test
    fun `mirror returns same version gives UpToDate`() = runTest {
        val server = MockWebServer()
        val updateJson = """{"versionName":"1.0.0","versionCode":10,"links":[]}"""
        server.enqueue(MockResponse().setBody(updateJson).setResponseCode(200))
        server.start()

        val client = OkHttpClient.Builder()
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

        val checker = UpdateChecker(client, json, "1.0.0", 10)
        val result = checker.check()

        assertTrue(result is UpdateResult.UpToDate)
        assertEquals("1.0.0", (result as UpdateResult.UpToDate).versionName)
        server.shutdown()
    }

    @Test
    fun `all mirrors 404 and api 404 gives NoSource`() = runTest {
        val server = MockWebServer()
        for (i in 0 until 5) {
            server.enqueue(MockResponse().setResponseCode(404))
        }
        server.start()

        val client = OkHttpClient.Builder()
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

        val checker = UpdateChecker(client, json, "1.0.0", 10)
        val result = checker.check()

        assertTrue(result is UpdateResult.NoSource)
        server.shutdown()
    }
}
