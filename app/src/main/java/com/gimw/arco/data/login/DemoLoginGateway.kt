// 🔴 M0 演示实现：不联网，定时推进扫码状态；M1 由真实 AuthManager 替换。
// 本类只负责「造一个身份 + 演一段扫码时序」，不代表任何协议事实：真实二维码时效 /
// ticket 语义 / 凭据交换全在 M1（规格 §8.2 的登录墙交互在此只做 UI 与状态机）。

package com.gimw.arco.data.login

import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

data class DemoIdentity(
    val gameUid: String,
    val nickname: String,
    val avatarType: Int,   // 900001/900002/900003
)

enum class DemoStage { Checking, Qr, Scanned, Finalizing }

class DemoLoginGateway {
    private var counter = 0

    /**
     * 递增发号：UID 必须是 9 位纯数字（落库按 gameUid 分区，规格 §8.4.0），
     * 所以格式化显式钉 Locale.US —— 默认 locale 在阿语系设备会把十进制输出成东阿拉伯数字。
     */
    fun nextIdentity(): DemoIdentity {
        counter++
        return DemoIdentity(
            gameUid = String.format(Locale.US, "990000%03d", counter),
            nickname = "演示账号$counter",
            avatarType = listOf(900001, 900002, 900003)[(counter - 1) % 3],
        )
    }

    /**
     * 一次性扫码流程流：Checking(0.6s) → Qr(2.5s) → Scanned(2s) → Finalizing(1s)，正常结束即登录成功。
     * 不支持取消（取消由 ViewModel 丢弃 Job）；url 每次 begin 生成不同 ticket（UUID）。
     */
    fun begin(identity: DemoIdentity): Flow<Pair<DemoStage, String>> = flow {
        emit(DemoStage.Checking to "")
        delay(600L)
        val url = "https://www.miyoushe.com/arco-demo?ticket=${UUID.randomUUID()}"
        emit(DemoStage.Qr to url)
        delay(2500L)
        emit(DemoStage.Scanned to url)
        delay(2000L)
        emit(DemoStage.Finalizing to url)
        delay(1000L)
    }
}
