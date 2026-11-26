package com.gimw.arco.data.gateway

import com.gimw.arco.data.auth.UgcCallCredential
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class GatewayClientIdentityTest {

    @Test
    fun mismatchedCredentialIsRejectedBeforeDeviceIdOrRequest() = runBlocking {
        var credentialCalls = 0
        var deviceIdCalls = 0
        val client = GatewayClient(
            credentialProvider = {
                credentialCalls++
                UgcCallCredential(token = "test-token", uid = "other", region = "cn_gf01")
            },
            deviceIdProvider = {
                deviceIdCalls++
                "test-device"
            },
        )

        val error = try {
            client.postProto("levels/friend_rate", ByteArray(0), expectedUid = "target")
            null
        } catch (e: GatewayClient.GatewayException) {
            e
        }

        assertNotNull("凭据 UID 不匹配时必须拒绝请求", error)
        assertEquals("账号已切换，本次请求已取消", error?.message)
        assertEquals(1, credentialCalls)
        assertEquals(0, deviceIdCalls)
    }
}
