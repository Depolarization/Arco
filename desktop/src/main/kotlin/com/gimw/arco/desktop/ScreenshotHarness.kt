package com.gimw.arco.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.ui.login.ArcoAccount
import com.gimw.arco.ui.login.AccountActions
import com.gimw.arco.ui.login.AutostartActions
import com.gimw.arco.ui.login.DesktopAppRoot
import com.gimw.arco.ui.login.DesktopOwners
import com.gimw.arco.ui.login.LocalAccountActions
import com.gimw.arco.ui.login.LocalAccounts
import com.gimw.arco.ui.login.LocalAutostartActions
import com.gimw.arco.ui.login.LocalAutostartEnabled
import com.gimw.arco.ui.navigation.DesktopNavShell
import com.gimw.arco.ui.sync.CloudStatus
import com.gimw.arco.ui.sync.LocalCloudRestoreAction
import com.gimw.arco.ui.sync.LocalCloudStatus
import com.gimw.arco.ui.sync.LocalSyncActions
import com.gimw.arco.ui.sync.LocalSyncState
import com.gimw.arco.ui.sync.SyncActions
import com.gimw.arco.ui.sync.SyncUiState
import com.gimw.arco.ui.theme.ArcoTheme
import com.gimw.arco.ui.update.LocalUpdateActions
import com.gimw.arco.ui.update.LocalUpdateState
import com.gimw.arco.ui.update.UpdateUiActions
import com.gimw.arco.ui.update.UpdateUiState
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

// 🔴 验证专用离屏截图 harness（**非运行期行为**，仅 `:desktop:run --args="--screenshot <dir>"` 触发）。
// 本机 GDI 屏幕拷贝拿不到 skiko 合成内容（GPU 表面 / 被全屏应用遮挡）⇒ 用 CMP 的 ImageComposeScene 把
// **窗口真实渲染的那棵组合树**离屏渲染成 PNG：不经显示器、尺寸精确到 dp、可稳定复现断点。
// 这里不复制任何 UI/业务实现——被渲染的就是原件（DesktopAppRoot / DesktopNavShell + 共享 Screen）。
//
// 🔴 覆盖范围（W7d 起）= 未登录（登录墙）+ 登录后主界面（桌面导航壳）：
//    · 登录墙：AppGate 无凭据 ⇒ GateState.Login ⇒ LoginScreen，这条路不碰 androidx navigation。
//    · 主界面：W7d 方案 C 后桌面路由层是 desktopMain 的 state 驱动壳（不再依赖 navigation-compose 的
//      jvmstubs 桩）⇒ 可直达取证：≥840dp 出 NavigationRail、<840dp 出 NavigationBar、四个 tab 各一张。
//      AppGate 的「登录墙→Main」判定要读 DPAPI 凭据，本机不可复现，故主界面这组只把 AppGate 的
//      provider 换成桩值（[ProbeProviders]）——验证的是**路由与断点**，页面本体仍是共享 Screen 原件。
// 🔴 W8 走查扩展：二级页 about/seasons 经 [DesktopNavShell] 的 startSecondary 直达取证（默认 null ⇒
//    真窗口路径逐字不变）；暗色主题代表（home/my/about）补 AC-3「亮/暗各一份」。桩值渲染 = 结构可达，
//    有数据态（KPI/趋势/逐局详情）仍需真登录 ⇒ 见探针「待人工」列。
private const val TAG = "DesktopScreenshot"
private const val DENSITY = 1f

// 每个阶段渲多少帧：帧数不够会拍到异步态（登录墙判定、主界面 Room 首查）。
private const val FRAMES_PER_STEP = 4

// 点击后再渲这么多帧：material3 选中指示器/涟漪动画约 100–300ms，按 60fps 折算需要几十帧才收敛。
private const val FRAMES_AFTER_CLICK = 40

// 每帧推进 16ms（≈60fps），让动画时钟往前走。
private const val FRAME_INTERVAL_NANOS = 16_000_000L

@OptIn(ExperimentalComposeUiApi::class)
fun runScreenshotHarness(outDir: String) {
    val dir = File(outDir).apply { mkdirs() }
    // (文件名, 内容宽 dp, 内容高 dp)；窗口默认 420×900、最小 360×640、大屏 1200×900。
    val loginCases = listOf(
        Triple("login-min-360x640", 360, 640),
        Triple("login-default-420x900", 420, 900),
        Triple("login-large-1200x900", 1200, 900),
    )
    // 登录后主界面：断点两侧各一张（rail / bar）+ 四个 tab 各一张（证明四页都可达）。
    // 🔴 rail 那张放最后：Room 首查是异步的，前面的用例顺带把库「跑热」，否则宽窗首帧只能拍到加载骨架。
    // [clickAt] 非空 = 先渲 4 帧、再在桌面坐标点一下、再渲 4 帧 ⇒ 证明**点击真的能换页**（不只是 initialTab）。
    // [secondary] 非空 = 直达二级页（about/seasons）取证；[dark] = 暗色主题（AC-3 亮/暗各一份）。
    // 🔴 W8 走查新增（about/seasons 二级页 + 暗色代表）；W7d 已覆盖的亮色四 tab / rail / bar / 真点击不重跑。
    val mainCases = listOf(
        MainCase("main-bar-420x900", 420, 900, "home"),
        MainCase("tab-home-420x900", 420, 900, "home"),
        MainCase("tab-records-420x900", 420, 900, "records"),
        MainCase("tab-rank-420x900", 420, 900, "rank"),
        MainCase("tab-my-420x900", 420, 900, "my"),
        MainCase("main-bar-click-my-420x900", 420, 900, "home", clickAt = Offset(367f, 862f)),
        MainCase("main-rail-1200x900", 1200, 900, "home"),
        MainCase("main-rail-click-my-1200x900", 1200, 900, "home", clickAt = Offset(40f, 322f)),
        // ── W8 新增 ──
        // 二级页（DesktopNavShell.startSecondary 直达，产品行为零变化，仅取证）。
        MainCase("about-light-420x900", 420, 900, "my", secondary = "about"),
        MainCase("about-dark-420x900", 420, 900, "my", secondary = "about", dark = true),
        MainCase("seasons-light-420x900", 420, 900, "home", secondary = "seasons"),
        // 暗色代表（AC-3「亮/暗各一份」+ AC-7 亮暗主题）：游玩页 + 我的页各一张。
        MainCase("tab-home-dark-420x900", 420, 900, "home", dark = true),
        MainCase("tab-my-dark-420x900", 420, 900, "my", dark = true),
    )
    for ((name, wDp, hDp) in loginCases) {
        shot(dir, name, wDp, hDp) { ArcoTheme { DesktopAppRoot() } }
    }
    for ((name, wDp, hDp, tab, clickAt, secondary, dark) in mainCases) {
        shot(dir, name, wDp, hDp, clickAt) {
            // owner（ViewModelStore/Lifecycle）与窗口共用同一份装配；导航壳 + 共享页全是原件。
            // startSecondary 仅离屏直达（默认 null ⇒ 真窗口路径逐字不变）。
            ArcoTheme(darkTheme = dark) {
                DesktopOwners { ProbeProviders { DesktopNavShell(initialTab = tab, startSecondary = secondary) } }
            }
        }
    }
}

private data class MainCase(
    val name: String,
    val widthDp: Int,
    val heightDp: Int,
    val tab: String,
    val clickAt: Offset? = null,
    val secondary: String? = null,
    val dark: Boolean = false,
)

@OptIn(ExperimentalComposeUiApi::class)
private fun shot(
    dir: File,
    name: String,
    widthDp: Int,
    heightDp: Int,
    clickAt: Offset? = null,
    content: @Composable () -> Unit,
) {
    val out = File(dir, "$name.png")
    try {
        renderToFile(out, widthDp, heightDp, clickAt, content)
        ArcoLog.i(TAG, "截图成功 ${out.absolutePath} (${widthDp}x${heightDp}dp click=$clickAt)")
    } catch (t: Throwable) {
        // 捕获 Throwable：组合期可能抛 Error（含 NotImplementedError），不能让整进程崩掉、其余尺寸还得继续跑。
        ArcoLog.w(TAG, "截图失败 $name：${t.javaClass.name}: ${t.message}")
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun renderToFile(
    out: File,
    widthDp: Int,
    heightDp: Int,
    clickAt: Offset?,
    content: @Composable () -> Unit,
) {
    val scene = ImageComposeScene(
        width = (widthDp * DENSITY).toInt(),
        height = (heightDp * DENSITY).toInt(),
        density = Density(DENSITY),
        coroutineContext = Dispatchers.Unconfined,
    ) {
        content()
    }
    try {
        // 🔴 帧时间必须**单调递增**：ImageComposeScene 的默认 render() 时间恒为 0 ⇒ 动画时钟冻结，
        //    material3 导航项的选中指示器动画永远走不完（实测：点了「我的」，标题/内容都换了，
        //    底部栏的选中胶囊仍停在「游玩」——那不是路由 bug，是指示器动画没推进）。
        var image: Image? = null
        var timeNanos = 0L
        fun frames(count: Int) {
            repeat(count) {
                timeNanos += FRAME_INTERVAL_NANOS
                image?.close()
                image = scene.render(timeNanos)
            }
        }
        // 多渲染几帧，等首帧布局/重组稳定（GateViewModel init 异步把 gateState 定到 Login 后需再组一次；
        // 主界面各页 VM 的 Room 首查也是异步，帧数不够会拍到骨架态）。
        frames(FRAMES_PER_STEP)
        if (clickAt != null) {
            // 一次真实点击：Press → 走一帧 → Release → 再走若干帧（含指示器动画时长）。
            scene.sendPointerEvent(
                eventType = PointerEventType.Press,
                position = clickAt,
                timeMillis = timeNanos / 1_000_000L,
                type = PointerType.Mouse,
                button = PointerButton.Primary,
            )
            frames(1)
            scene.sendPointerEvent(
                eventType = PointerEventType.Release,
                position = clickAt,
                timeMillis = timeNanos / 1_000_000L,
                type = PointerType.Mouse,
                button = PointerButton.Primary,
            )
            frames(FRAMES_AFTER_CLICK)
        }
        val data = image!!.encodeToData(EncodedImageFormat.PNG, 0)
            ?: error("PNG 编码失败")
        out.writeBytes(data.bytes)
    } finally {
        scene.close()
    }
}

/**
 * 主界面取证用的桩 provider：形状与 [com.gimw.arco.ui.login.AppGate] 提供的完全一致，
 * 动作全为 no-op、账号为离线假账号（不读凭据、不联网、不写库）。
 * 🔴 只为让共享 Screen 在离屏场景下具备运行前提；不复制任何业务逻辑（门槛⑦）。
 */
@Composable
private fun ProbeProviders(content: @Composable () -> Unit) {
    val probeAccount = ArcoAccount(
        gameUid = "000000000",
        nickname = "离屏取证",
        avatarType = null,
        avatarThumbKey = null,
        loggedIn = true,
        isCurrent = true,
    )
    CompositionLocalProvider(
        LocalAccounts provides listOf(probeAccount),
        LocalAccountActions provides AccountActions(
            switchAccount = {},
            addAccount = {},
            logout = {},
        ),
        LocalSyncState provides SyncUiState.Idle(null),
        LocalSyncActions provides object : SyncActions {
            override fun syncNow() = Unit
            override fun syncCloudNow() = Unit
        },
        LocalCloudStatus provides CloudStatus(enabled = false, account = null, lastUpload = null),
        LocalCloudRestoreAction provides { },
        LocalAutostartEnabled provides false,
        LocalAutostartActions provides AutostartActions(toggle = {}),
        LocalUpdateState provides UpdateUiState.Idle,
        LocalUpdateActions provides UpdateUiActions(
            checkUpdate = {},
            consumeUpToDate = {},
            consumeFailed = {},
        ),
    ) {
        content()
    }
}
