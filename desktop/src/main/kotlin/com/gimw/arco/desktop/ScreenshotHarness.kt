package com.gimw.arco.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.gimw.arco.platform.ArcoLog
import com.gimw.arco.ui.login.DesktopAppRoot
import com.gimw.arco.ui.theme.ArcoTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

// 🔴 验证专用离屏截图 harness（**非运行期行为**，仅 `:desktop:run --args="--screenshot <dir>"` 触发）。
// 本机 GDI 屏幕拷贝拿不到 skiko 合成内容（GPU 表面 / 被全屏应用遮挡）⇒ 用 CMP 的 ImageComposeScene 把
// **窗口真实渲染的那棵组合树**（ArcoTheme { DesktopAppRoot() = owner + AppGate }）离屏渲染成 PNG：
// 不经显示器、尺寸精确到 dp、可稳定复现断点。这里不复制任何 UI/业务实现——被渲染的就是 :desktop 窗口原件。
//
// 🔴 当前覆盖范围 = **未登录（登录墙）分支**：AppGate 无凭据 ⇒ GateState.Login ⇒ LoginScreen，
//    这条路不碰 androidx navigation。已登录后的主界面（ArcoNavHost 的 rail / 底部导航）在 CMP 1.8.2
//    + navigation-compose 2.9.8 下运行期抛 `NotImplementedError`（该库 JVM 变体是 jvmStubs 桩，见 W7c 探针
//    「导航阻塞」一节），故 rail 截图留待导航方案裁定后再补。
private const val TAG = "DesktopScreenshot"
private const val DENSITY = 1f

@OptIn(ExperimentalComposeUiApi::class)
fun runScreenshotHarness(outDir: String) {
    val dir = File(outDir).apply { mkdirs() }
    // (文件名, 内容宽 dp, 内容高 dp)；窗口默认 420×900、最小 360×640、大屏 1200×900。
    val cases = listOf(
        Triple("login-min-360x640", 360, 640),
        Triple("login-default-420x900", 420, 900),
        Triple("login-large-1200x900", 1200, 900),
    )
    for ((name, wDp, hDp) in cases) {
        val out = File(dir, "$name.png")
        try {
            renderToFile(out, wDp, hDp)
            ArcoLog.i(TAG, "截图成功 ${out.absolutePath} (${wDp}x${hDp}dp)")
        } catch (t: Throwable) {
            // 捕获 Throwable：组合期可能抛 Error（含 NotImplementedError），不能让整进程崩掉、其余尺寸还得继续跑。
            ArcoLog.w(TAG, "截图失败 $name：${t.javaClass.name}: ${t.message}")
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun renderToFile(out: File, widthDp: Int, heightDp: Int) {
    val scene = ImageComposeScene(
        width = (widthDp * DENSITY).toInt(),
        height = (heightDp * DENSITY).toInt(),
        density = Density(DENSITY),
        coroutineContext = Dispatchers.Unconfined,
    ) {
        // 与窗口内容区同一棵树：ArcoTheme { DesktopAppRoot() }。未登录 ⇒ AppGate 自行给出 LoginScreen。
        ArcoTheme { DesktopAppRoot() }
    }
    try {
        // 多渲染几帧，等首帧布局/重组稳定（GateViewModel init 异步把 gateState 定到 Login 后需再组一次）。
        var image: Image? = null
        repeat(4) { image?.close(); image = scene.render() }
        val data = image!!.encodeToData(EncodedImageFormat.PNG, 0)
            ?: error("PNG 编码失败")
        out.writeBytes(data.bytes)
    } finally {
        scene.close()
    }
}
