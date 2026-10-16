package com.gimw.arco.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gimw.arco.data.sync.SyncOrchestrator
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.platform.ArcoRuntime
import com.gimw.arco.platform.DesktopPlatformEnv
import com.gimw.arco.platform.DesktopToastSink
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import com.gimw.arco.ui.components.ArcoSnackbarHostBottom
import com.gimw.arco.ui.login.DesktopAppRoot
import com.gimw.arco.ui.theme.ArcoTheme
import java.awt.Dimension
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.jetbrains.compose.resources.painterResource

// 🔴 W7c 桌面壳：**零 UI/业务代码复制**。窗口之外的一切（登录墙、四 Tab 导航、主题、强制更新对话框、
//    云/本地同步逻辑）都在共享层，桌面壳只做「装配 + 平台调用」——与 :app 的 MainActivity 同一棵组合树
//    （ArcoTheme { … AppGate() }，AppGate 经 DesktopAppRoot 补齐桌面缺失的 ViewModel/Lifecycle owner）。
private const val TAG = "DesktopShell"
private val DEFAULT_SIZE = DpSize(420.dp, 900.dp)
private val MIN_SIZE = DpSize(360.dp, 640.dp)

fun main(args: Array<String>) {
    // 平台环境必须**最早**安装：任何共享 DataStore / SyncOrchestrator 工厂在构造前都要读 ArcoRuntime.platform，
    // 未装即 fail-fast（见 PlatformEnv.install 契约）。幂等：只装首个。
    ArcoRuntime.install(DesktopPlatformEnv())
    // 验证专用离屏截图模式（非运行期行为）：`:desktop:run --args="--screenshot <dir>"` 渲染真实组合树成 PNG 后退出。
    val shotIdx = args.indexOf("--screenshot")
    if (shotIdx >= 0) {
        runScreenshotHarness(args.getOrElse(shotIdx + 1) { "W7c-screens" })
        return
    }
    // 🔴 凭据直写注入（取证/复测专用）：`:desktop:run --args="--inject-credential <session.json>"`
    //    用 stoken 驱动与扫码完全相同的 AuthManager.login()，用来在无法配合扫码时复现/分辨
    //    「登录后 credential.bin 未落盘」这个 P0。不进运行期路径。
    val injIdx = args.indexOf("--inject-credential")
    if (injIdx >= 0) {
        runCredentialInjector(args.getOrElse(injIdx + 1) { ".agent_work/kv_capture/session.json" })
        return
    }
    application {
        Window(
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(position = WindowPosition.PlatformDefault, size = DEFAULT_SIZE),
            title = "Arco",
            icon = painterResource(Res.drawable.application_icon),
        ) {
            // 桌面 WindowState 无 min/max（CMP 1.8.2 工厂仅 placement/position/size）⇒ 最小尺寸落到 AWT 窗口。
            // dp→px 用当前窗口密度换算，保证「360×640dp」在缩放下仍是 dp 语义。
            val density = LocalDensity.current
            val awtWindow = window
            LaunchedEffect(awtWindow, density) {
                val w = with(density) { MIN_SIZE.width.roundToPx() }
                val h = with(density) { MIN_SIZE.height.roundToPx() }
                awtWindow.minimumSize = Dimension(w, h)
            }
            ArcoTheme { DesktopShellRoot() }
        }
    }
}

/**
 * 桌面窗口根：与 MainActivity 同一棵 [AppGate] 树（经 [DesktopAppRoot] 注入 owner），
 * 外加两项**只有桌面壳该管**的东西——窗口级 toast Snackbar 与 30 分钟 [SyncTicker]。
 * 二者都随窗口关闭（离开组合）自动取消。
 */
@Composable
private fun DesktopShellRoot() {
    val toastHost = remember { SnackbarHostState() }

    // toast 接共享层 Snackbar：PlatformEnv.toast（桌面侧）经 DesktopToastSink 投递，这里单点消费成窗口内提示。
    LaunchedEffect(toastHost) {
        DesktopToastSink.flow.collect { message ->
            toastHost.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    SyncTicker()

    Box(Modifier.fillMaxSize()) {
        DesktopAppRoot()
        ArcoSnackbarHostBottom(toastHost)
    }
}

/**
 * 30 分钟定时唤醒（W7c）。
 *
 * 🔴 与云档位（3/7/20 天）**解耦**：本协程只负责「到点唤醒一次检查」，`sync(force = false)` 内部按
 * [SyncOrchestrator] 的节流 + `shouldSyncCloud` 档位到期判定决定是否真正上行；未到档位 ⇒ UpToDate/Throttled，
 * 一个上行请求都不发。所以 30 分钟**不是**同步频率，只是唤醒频率（Non-Goal：桌面不做开机自启/系统级保活）。
 *
 * 🔴 生命周期绑定窗口：LaunchedEffect 的键为 Unit ⇒ 只在首次组合启动；窗口关闭离开组合时本协程被取消，
 * `delay`/`isActive` 处抛 CancellationException，finally 记一条取消日志（用于人工验证「关窗后无后续同步痕迹」）。
 * 单次 sync 失败绝不让定时器停摆（catch 后继续下一轮）。
 */
@Composable
private fun SyncTicker() {
    LaunchedEffect(Unit) {
        val orchestrator = SyncOrchestrator.get()
        ArcoLog.i(TAG, "SyncTicker 启动：唤醒周期=30min（实际是否上行由云档位决定）")
        try {
            while (isActive) {
                delay(SYNC_WAKEUP_INTERVAL_MS)
                val outcome = try {
                    orchestrator.sync(force = false)
                } catch (e: Exception) {
                    ArcoLog.w(TAG, "本轮定时同步失败（不影响后续唤醒）", e)
                    null
                }
                ArcoLog.i(TAG, "定时唤醒一轮检查完成：outcome=${outcome?.javaClass?.simpleName}")
            }
        } finally {
            ArcoLog.i(TAG, "SyncTicker 已随窗口关闭取消")
        }
    }
}

// 30 分钟唤醒检查（毫秒）。与云同步档位无关，见 [SyncTicker]。
private const val SYNC_WAKEUP_INTERVAL_MS = 30L * 60L * 1000L
