package com.gimw.arco.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.gimw.arco.data.sync.EventSyncTrigger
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
import java.awt.GraphicsEnvironment
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

// 🔴 W7c 桌面壳：**零 UI/业务代码复制**。窗口之外的一切（登录墙、四 Tab 导航、主题、强制更新对话框、
//    云/本地同步逻辑）都在共享层，桌面壳只做「装配 + 平台调用」——与 :app 的 MainActivity 同一棵组合树
//    （ArcoTheme { … AppGate() }，AppGate 经 DesktopAppRoot 补齐桌面缺失的 ViewModel/Lifecycle owner）。
private const val TAG = "DesktopShell"
private val DEFAULT_SIZE = DpSize(420.dp, 900.dp)
private val MIN_SIZE = DpSize(360.dp, 640.dp)

// 🔴 2026-10-17（用户实测「非全屏不显示导航」）：默认窗高 900 在高 DPI 屏装不下 —— 本机 2560×1600@175%
//    实测 frame=930 单位×1.75=1628px > 1600px 屏 ⇒ 底部 NavigationBar 整条被裁出屏幕。
//    🔴 CMP 1.8.2 的单位语义（反编译 Windows_desktopKt.setSizeImpl 实证）：WindowState 的 dp 值被
//    roundToInt() 后**直接当 AWT 单位**喂 setSize（show 时走 pack ⇒ frame = state + 窗框 insets ~37 单位），
//    「dp」与 AWT 单位 1:1、与密度无关。⇒ 裁剪 = state 高 ≤ 工作区单位数；maximumWindowBounds 与
//    frame 同一坐标空间可直接比较。系数 0.9 一次覆盖「窗框 insets(~4%) + 任务栏(~3%) + 单位口径残差」，
//    不做 ÷defaultTransform 的换算（JVM 各阶段 DPI 语义不一致，本机实证 scale 读数不可信）。
//    ⚠️ 必须在 rememberWindowState 之前算好：show 后改 state/setSize 都会被 show 初始化打回（实测×3）。
private fun clampedDefaultSize(): DpSize {
    return try {
        val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val workArea = ge.maximumWindowBounds // 与 frame 同一 AWT 单位空间（已扣任务栏）
        ArcoLog.i(TAG, "clampedDefaultSize：workArea=${workArea.width}x${workArea.height} ⇒ ${minOf(DEFAULT_SIZE.width.value, workArea.width * 0.9f)}x${minOf(DEFAULT_SIZE.height.value, workArea.height * 0.9f)}")
        DpSize(
            minOf(DEFAULT_SIZE.width, (workArea.width * 0.9f).dp),
            minOf(DEFAULT_SIZE.height, (workArea.height * 0.9f).dp),
        )
    } catch (_: Throwable) {
        DEFAULT_SIZE // headless/异常环境按原样开（harness 不走这条路）
    }
}

fun main(args: Array<String>) {
    // 平台环境必须**最早**安装：任何共享 DataStore / SyncOrchestrator 工厂在构造前都要读 ArcoRuntime.platform，
    // 未装即 fail-fast（见 PlatformEnv.install 契约）。幂等：只装首个。
    ArcoRuntime.install(DesktopPlatformEnv())
    // 调试入口（--screenshot / --inject-credential / --sync-now）只在 devTools 源集里，发布包无此类。
    // 注意：--ticker-ms / --ticker-force 不在此列——它们只改窗口内 SyncTicker 的周期/force，属无害的
    // 验证开关（不涉及凭据与数据面），故保留在 main 源集。
    if (runDevToolsIfPresent(args)) return
    application {
        Window(
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(position = WindowPosition.PlatformDefault, size = clampedDefaultSize()),
            title = "Arco",
            icon = painterResource(Res.drawable.application_icon),
        ) {
            // 桌面 WindowState 无 min/max（CMP 1.8.2 工厂仅 placement/position/size）⇒ 最小尺寸落到 AWT 窗口。
            // 🔴 2026-10-17（反编译 Windows_desktopKt.setSizeImpl 实证）：CMP 桌面把 state 的 dp 值
            //    roundToInt() 后**直接当 AWT 单位**（minimumSize 同空间）——不乘密度！此前 ×1.75 的写法
            //    把最小宽顶到 630 单位（=实测窗宽被强行撑大的根因）。这里必须传裸 dp 整数值。
            window.minimumSize = Dimension(MIN_SIZE.width.value.toInt(), MIN_SIZE.height.value.toInt())

            // 🔴 L2「回前台」事件同步钩子（spec §1.2 触发点之桌面侧）：
            //    **是什么**：窗口重新获得焦点时唤醒一次同步检查，走共享入口 EventSyncTrigger.fromEvent()
            //        （force = false ⇒ 廉价探测 + 有变化才全量）。
            //    **为什么**：壳层拿不到 GateViewModel，也不该拿；本钩子是壳与「事件路径同步」之间唯一的桥，
            //        几行即完成，不向壳泄漏任何同步策略。
            //    **与冷却的关系**：10min 事件冷却由 EventSyncTrigger 内部统一裁决——冷却未过时静默 return，
            //        所以反复点别的窗口来回切不会放大请求；冷启动后首次获焦同样会走一次，与启动路径
            //        （GateViewModel.autoSync(fromEvent = false)，永远放行）撞车，但同步请求经
            //        SyncOrchestrator 的 runMutex 单飞 + Running 守卫去重 ⇒ 不会产生双重同步。
            //    🔴 只监听 focusGained：focusLost 是「切走」不是「回来」，那里触发等于反语义；
            //        最小化/还原不另设监听——还原窗口天然伴随一次 focusGained，重复监听只会双触发。
            //    📍 内联在 Window 内容 lambda 顶层（不进 DesktopShellRoot）：`window` 是 WindowScope 接收者，
            //        只在该 lambda 内可见；DisposableEffect 离开组合即 onDispose 解绑监听，与 SyncTicker 同生命周期。
            val focusScope = rememberCoroutineScope()
            DisposableEffect(Unit) {
                val listener = object : java.awt.event.WindowFocusListener {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                        focusScope.launch { EventSyncTrigger.fromEvent() }
                    }

                    // 切走窗口不做任何动作（见上：只有「回来」才该唤醒同步）。
                    override fun windowLostFocus(e: java.awt.event.WindowEvent?) = Unit
                }
                window.addWindowFocusListener(listener)
                onDispose { window.removeWindowFocusListener(listener) }
            }

            ArcoTheme {
                DesktopShellRoot(
                    tickerIntervalMs = tickerIntervalFromArgs(args),
                    tickerForce = tickerForceFromArgs(args),
                )
            }
        }
    }
}

/**
 * 调试入口在 devTools 源集（-ParcoDevTools=true 才编译）；发布包没有该类 ⇒ 直接返回 false。
 * 这样生产二进制里既没有 --inject-credential 的行为，也没有对应实现类。
 *
 * 🔴 `invoke` 的第二形参是 Java `Object...`：直接把 `args` 递过去会被当成 vararg 数组本身拆包
 *    （每个元素一个形参）⇒ `run(String[])` 恒抛 IllegalArgumentException。必须用
 *    `*arrayOf<Any?>(args)` 把整个数组作为**一个**实参包一层。
 * 🔴 两类失败不能混：`ClassNotFoundException` = 发布包本来就没入口（正常）；其余异常 =
 *    开发包入口存在却没跑起来，静默吞掉等于取证链当场断掉，必须留痕。
 */
private fun runDevToolsIfPresent(args: Array<String>): Boolean = try {
    val cls = Class.forName("com.gimw.arco.desktop.DevToolsMain")
    cls.getMethod("run", Array<String>::class.java).invoke(null, *arrayOf<Any?>(args)) as Boolean
} catch (_: ClassNotFoundException) {
    false
} catch (e: Throwable) {
    // 只打异常类名，不打 message/堆栈：devTools 里有一条链会碰凭据，日志不许带出去。
    ArcoLog.e(TAG, "DevTools 入口存在但调用失败（调试参数被忽略）：${e.javaClass.simpleName}")
    false
}

/**
 * 桌面窗口根：与 MainActivity 同一棵 [AppGate] 树（经 [DesktopAppRoot] 注入 owner），
 * 外加两项**只有桌面壳该管**的东西——窗口级 toast Snackbar 与 30 分钟 [SyncTicker]。
 * 二者都随窗口关闭（离开组合）自动取消。
 */
@Composable
private fun DesktopShellRoot(
    tickerIntervalMs: Long = SYNC_WAKEUP_INTERVAL_MS,
    tickerForce: Boolean = false,
) {
    val toastHost = remember { SnackbarHostState() }

    // toast 接共享层 Snackbar：PlatformEnv.toast（桌面侧）经 DesktopToastSink 投递，这里单点消费成窗口内提示。
    LaunchedEffect(toastHost) {
        DesktopToastSink.flow.collect { message ->
            toastHost.showSnackbar(message, duration = SnackbarDuration.Short)
        }
    }

    SyncTicker(tickerIntervalMs, tickerForce)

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
private fun SyncTicker(intervalMs: Long, force: Boolean) {
    LaunchedEffect(Unit) {
        val orchestrator = SyncOrchestrator.get()
        ArcoLog.i(TAG, "SyncTicker 启动：唤醒周期=${intervalMs}ms force=$force（实际是否上行由云档位决定）")
        try {
            while (isActive) {
                delay(intervalMs)
                val outcome = try {
                    orchestrator.sync(force = force)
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

// 30 分钟唤醒检查（毫秒，生产值）。harness 可用 `--ticker-ms <ms>` 覆盖（仅当次进程）。
private const val SYNC_WAKEUP_INTERVAL_MS = 30L * 60L * 1000L

/** 解析 `--ticker-ms <ms>`（取证 harness 专用，生产不传 = 30 分钟）；`--ticker-force` = ticker 用 force=true。 */
internal fun tickerIntervalFromArgs(args: Array<String>): Long {
    val i = args.indexOf("--ticker-ms")
    return if (i >= 0) args.getOrElse(i + 1) { "" }.toLongOrNull()?.coerceIn(1000L, SYNC_WAKEUP_INTERVAL_MS) ?: SYNC_WAKEUP_INTERVAL_MS
    else SYNC_WAKEUP_INTERVAL_MS
}

internal fun tickerForceFromArgs(args: Array<String>): Boolean = "--ticker-force" in args
