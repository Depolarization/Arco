package com.gimw.arco.ui.sync

import com.gimw.arco.data.cloud.CloudResultStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 云端失败 Snackbar 的**纯决策**单测。
 *
 * 为什么要单测而不是靠真机跑：用户 2026-10-17 实测「两个账号手动同步均成功，无法复验错误码」——
 * 失败路径在正常情况下根本走不到。判定逻辑抽成 [cloudFailureBanner] 后，这些分支就能被钉死。
 *
 * 🔴 最容易错的一条：`MSG_SKIPPED_*` 的 `ok` 也是 false，但它们**不是失败**（按设置没走云端），
 *    弹成「同步失败」就是误报。
 */
class CloudFailureBannerTest {

    private fun up(
        ok: Boolean = false,
        message: String? = null,
        code: Long? = null,
    ) = CloudLastUpload(ok = ok, atMs = 1_700_000_000_000L, uploadedMatches = 0, message = message, code = code)

    @Test
    fun nullLastUploadShowsNothing() {
        assertEquals(CloudFailureBanner.None, cloudFailureBanner(null))
    }

    @Test
    fun successShowsNothing() {
        assertEquals(CloudFailureBanner.None, cloudFailureBanner(up(ok = true, message = null)))
    }

    @Test
    fun skippedNeverIsNotAFailure() {
        assertEquals(
            CloudFailureBanner.None,
            cloudFailureBanner(up(message = CloudResultStore.MSG_SKIPPED_NEVER)),
        )
    }

    @Test
    fun skippedNotDueIsNotAFailure() {
        assertEquals(
            CloudFailureBanner.None,
            cloudFailureBanner(up(message = CloudResultStore.MSG_SKIPPED_NOT_DUE)),
        )
    }

    @Test
    fun failureWithCodeCarriesTheCode() {
        val banner = cloudFailureBanner(up(message = "云登录凭据无效（需重新扫码登录）", code = 401L))
        assertTrue(banner is CloudFailureBanner.Show)
        banner as CloudFailureBanner.Show
        assertEquals("云登录凭据无效（需重新扫码登录）", banner.message)
        assertEquals(401L, banner.code)
    }

    @Test
    fun failureWithoutCodeStillShows() {
        // InvalidCredentials(null) 是最常见的一支（本地凭据格式不符，根本没发请求）⇒ code 为 null 但必须提示
        val banner = cloudFailureBanner(up(message = "云登录凭据无效（需重新扫码登录）", code = null))
        assertTrue(banner is CloudFailureBanner.Show)
        banner as CloudFailureBanner.Show
        assertEquals(null, banner.code)
        assertEquals("云登录凭据无效（需重新扫码登录）", banner.message)
    }

    @Test
    fun failureWithNullMessageFallsBackToEmptyString() {
        val banner = cloudFailureBanner(up(message = null))
        assertTrue(banner is CloudFailureBanner.Show)
        assertEquals("", (banner as CloudFailureBanner.Show).message)
    }

    @Test
    fun uploadFailureWithZeroUploadedIsStillReported() {
        // 实测现场：ok=false / uploaded=0 / msg=云登录凭据无效 —— 必须弹
        val banner = cloudFailureBanner(up(ok = false, message = "云登录凭据无效（需重新扫码登录）", code = null))
        assertTrue(banner is CloudFailureBanner.Show)
    }
}
