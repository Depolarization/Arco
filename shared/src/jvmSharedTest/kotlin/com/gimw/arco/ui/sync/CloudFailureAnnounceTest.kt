package com.gimw.arco.ui.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「旧失败重放」守卫的纯决策单测（用户 2026-10-19 真机复测问题 ①）。
 *
 * 现场：网络正常，但每次切到「我的」页都弹「云端同步失败：云同步失败」。
 * 根因：`LocalCloudStatus.lastUpload` 来自 `CloudResultStore.snapshot(uid)`——**持久化的上一次结果**。
 * 设备 DNS 故障时段写下的失败记录会跨会话重放，与「本次同步是否成功」无关。
 *
 * 契约：
 *  • banner 必须带上**产生时刻** atMs（不是"现在"）；
 *  • 同一 atMs 只提示一次，新 atMs（新的失败 / 换账号）仍提示。
 */
class CloudFailureAnnounceTest {

    private fun up(
        ok: Boolean = false,
        atMs: Long = 1_700_000_000_000L,
        message: String? = "云请求失败（HTTP 500）",
        code: Long? = null,
    ) = CloudLastUpload(
        ok = ok,
        atMs = atMs,
        uploadedMatches = 0,
        message = message,
        code = code,
    )

    @Test
    fun a_nullLastUploadIsNone() {
        assertEquals(CloudFailureBanner.None, cloudFailureBanner(null))
    }

    @Test
    fun b_successIsNone() {
        assertEquals(CloudFailureBanner.None, cloudFailureBanner(up(ok = true, message = null)))
    }

    @Test
    fun c_failureShowsAndCarriesAtMs() {
        val banner = cloudFailureBanner(up(atMs = 1_700_000_123_456L, message = "云请求失败（HTTP 500）", code = 500L))
        assertTrue(banner is CloudFailureBanner.Show)
        banner as CloudFailureBanner.Show
        assertEquals(1_700_000_123_456L, banner.atMs)
        assertEquals("云请求失败（HTTP 500）", banner.message)
        assertEquals(500L, banner.code)
    }

    /** 本「进程」启动时刻：晚于它的失败才算本次运行新发生的。 */
    private val session = 1_700_000_100_000L

    @Test
    fun d_sameAtMsIsNotANewFailure() {
        val banner = cloudFailureBanner(up(atMs = 1_700_000_123_456L))
        // 首次：lastAnnouncedAtMs 为 null ⇒ 新失败，必须提示
        assertTrue(shouldAnnounceCloudFailure(banner, lastAnnouncedAtMs = null, sessionStartedAtMs = session))
        // 提示过后记住 atMs ⇒ 同一条失败再进页面不再提示（跨会话重放被挡住）
        assertFalse(
            shouldAnnounceCloudFailure(banner, lastAnnouncedAtMs = 1_700_000_123_456L, sessionStartedAtMs = session),
        )
    }

    @Test
    fun newAtMsIsAlwaysANewFailure() {
        val old = cloudFailureBanner(up(atMs = 1_700_000_000_000L))
        val fresh = cloudFailureBanner(up(atMs = 1_700_000_999_999L))
        assertTrue(
            shouldAnnounceCloudFailure(fresh, lastAnnouncedAtMs = old.atMs(), sessionStartedAtMs = session),
        )
    }

    /**
     * 🔴 2026-10-22（湖北 IP 事件残留 2）：**早于本进程启动的失败一律不弹**。
     *     切号切到的那个账号的旧失败由卡片内常驻状态行承载，不再闪 Snackbar。
     */
    @Test
    fun historicalFailureIsNeverAnnounced() {
        val historical = cloudFailureBanner(up(atMs = 1_700_000_000_000L))
        assertFalse(
            shouldAnnounceCloudFailure(historical, lastAnnouncedAtMs = null, sessionStartedAtMs = session),
        )
        // 与 lastAnnouncedAtMs 无关：历史失败哪怕从没提示过也不弹
        assertFalse(
            shouldAnnounceCloudFailure(historical, lastAnnouncedAtMs = 1L, sessionStartedAtMs = session),
        )
    }

    @Test
    fun noneBannerIsNeverAnnounced() {
        assertFalse(
            shouldAnnounceCloudFailure(CloudFailureBanner.None, lastAnnouncedAtMs = null, sessionStartedAtMs = session),
        )
    }

    private fun CloudFailureBanner.atMs(): Long = (this as CloudFailureBanner.Show).atMs
}