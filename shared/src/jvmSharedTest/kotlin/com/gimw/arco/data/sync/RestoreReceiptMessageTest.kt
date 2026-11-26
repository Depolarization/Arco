package com.gimw.arco.data.sync

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 恢复失败回执文案（2026-11-18）：分级原因透传、裸哨兵码不上 UI。
 * 背景：真机「切任意账号恒报云端恢复失败」——固定短文案把 build 闸的「版本过低」与
 * 上游故障/网络断糊成一句零信息量文案（服务端 usage 定性当天 40 次上游超时全败）。
 */
class RestoreReceiptMessageTest {

    @Test
    fun `分级原因拼接到固定前缀后`() {
        val msg = SyncOrchestrator.restoreReceiptMessage(
            CloudRestoreOutcome.Failed("云端暂时不可用，数据已保留在本机，稍后自动重试"),
        )
        assertEquals("云端恢复失败：云端暂时不可用，数据已保留在本机，稍后自动重试", msg)
    }

    @Test
    fun `已是完整文案则原样返回`() {
        val full = "云端恢复失败：当前网络无法连接云端，请检查网络后重试"
        assertEquals(full, SyncOrchestrator.restoreReceiptMessage(CloudRestoreOutcome.Failed(full)))
    }

    @Test
    fun `裸哨兵码收敛为固定文案`() {
        for (sentinel in listOf("unknown", "download_failed", "relogin_required", "", "  ")) {
            assertEquals(
                "sentinel=$sentinel",
                "云端恢复失败",
                SyncOrchestrator.restoreReceiptMessage(CloudRestoreOutcome.Failed(sentinel)),
            )
        }
    }
}
