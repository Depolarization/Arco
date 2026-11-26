package com.gimw.arco.sdk

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * 取景页的**几何计算**（2026-11-01 显示修复 + 取景框即解码区）。
 *
 * 全部是纯算术，放在 jvmSharedMain 是为了能被 JVM 单测钉死——相机预览的变换一旦算错，
 * 真机上只表现为「画面被裁/被拉歪」或「框里明明有码却扫不出」，极难定位。
 *
 * ## 变换模型（TextureView 语义）
 *
 * TextureView 先把 buffer **拉伸铺满视图**，再在视图坐标系里应用 `setTransform` 的矩阵。所以
 * 「buffer 坐标 → 视图坐标」的净效果是（见 [QrCameraScanner.configureTransform]）：
 * ```
 * 视图中心 = buffer 中心
 * p_view = center + scale · R(rotation) · (p_buffer − bufferCenter)
 * ```
 * 其中 `scale` 是「旋转后的内容刚好盖住视图」的**覆盖缩放**（center-crop）。
 *
 * 🔴 反解就是 [viewRectToBuffer]：取景框（视图坐标的矩形）落在 buffer 的哪一块。
 *    这是 D18「框即解码区」的唯一依据，算错的表现是扫不出码。
 */
object PreviewGeometry {

    /** 与平台无关的矩形（避免把 android.graphics.RectF 拖进纯层）。 */
    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /**
     * 覆盖缩放：把 buffer 旋转 [rotation] 度后，让它刚好盖满 [viewWidth] × [viewHeight]。
     *
     * 🔴 这里必须用**旋转后**的内容尺寸配对视图尺寸。用旋转前的配对（横屏 Camera2Basic 的配方）
     * 会让竖屏预览被放大近 2 倍——2026-11-01 用户实测「画面被裁」的根因。
     */
    fun coverScale(
        bufferWidth: Int,
        bufferHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        rotation: Int,
    ): Float {
        if (bufferWidth <= 0 || bufferHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return 1f
        val swapped = rotation % 180 != 0
        val contentW = if (swapped) bufferHeight else bufferWidth
        val contentH = if (swapped) bufferWidth else bufferHeight
        return max(viewWidth.toFloat() / contentW, viewHeight.toFloat() / contentH)
    }

    /** 视图坐标的矩形 → buffer 坐标的矩形（[coverScale] 那套变换的逆）。 */
    fun viewRectToBuffer(
        view: Rect,
        bufferWidth: Int,
        bufferHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        rotation: Int,
    ): Rect {
        val scale = coverScale(bufferWidth, bufferHeight, viewWidth, viewHeight, rotation)
        val cx = viewWidth / 2f
        val cy = viewHeight / 2f
        val rad = Math.toRadians(-rotation.toDouble())
        val cosA = cos(rad).toFloat()
        val sinA = sin(rad).toFloat()

        fun mapPoint(x: Float, y: Float): Pair<Float, Float> {
            val dx = x - cx
            val dy = y - cy
            val rx = dx * cosA - dy * sinA
            val ry = dx * sinA + dy * cosA
            return (bufferWidth / 2f + rx / scale) to (bufferHeight / 2f + ry / scale)
        }

        // 旋转是正交变换，四角映射后取包围盒即矩形（角度为 90 的整数倍时不会多出空白）。
        val corners = listOf(
            mapPoint(view.left, view.top),
            mapPoint(view.right, view.top),
            mapPoint(view.left, view.bottom),
            mapPoint(view.right, view.bottom),
        )
        val xs = corners.map { it.first }
        val ys = corners.map { it.second }
        return Rect(
            left = xs.min(),
            top = ys.min(),
            right = xs.max(),
            bottom = ys.max(),
        )
    }

    /**
     * 把 buffer 坐标的矩形夹进画面内并取整；退化（面积过小）返回 null ⇒ 调用方退回全画面解码。
     *
     * 取整用**向内收**（left/top 向上取整、right/bottom 向下取整）：宁可少一个像素，
     * 也不让越界索引把整帧解码搞崩。
     */
    fun clampToPixels(
        rect: Rect,
        bufferWidth: Int,
        bufferHeight: Int,
        minSide: Int = 32,
    ): IntRect? {
        if (bufferWidth <= 0 || bufferHeight <= 0) return null
        val left = max(0, kotlin.math.ceil(rect.left).toInt())
        val top = max(0, kotlin.math.ceil(rect.top).toInt())
        val right = min(bufferWidth, kotlin.math.floor(rect.right).toInt())
        val bottom = min(bufferHeight, kotlin.math.floor(rect.bottom).toInt())
        if (right - left < minSide || bottom - top < minSide) return null
        return IntRect(left, top, right - left, bottom - top)
    }

    data class IntRect(val left: Int, val top: Int, val width: Int, val height: Int)

    /** 取景框是否与画面同宽高比（用来判断两条流的覆盖范围是否一致）。 */
    fun sameAspect(aW: Int, aH: Int, bW: Int, bH: Int): Boolean {
        if (aW <= 0 || aH <= 0 || bW <= 0 || bH <= 0) return false
        val ra = aW.toDouble() / aH
        val rb = bW.toDouble() / bH
        return abs(ra - rb) < 0.02
    }
}

/**
 * 取景框在视图里的位置（px）。
 *
 * 抽成纯函数是为了让「画出来的框」与「实际解码的区域」用**同一组数字**——
 * 两处各算一遍必然漂移，而漂移的表现就是「框里明明有码却扫不出」。
 */
object ScanFrameGeometry {

    /** 取景框边长：屏宽减两侧留白，上限 [maxSideDp]。 */
    fun sidePx(viewWidth: Int, viewHeight: Int, density: Float): Float {
        val margin = 48f * density
        val maxSide = 280f * density
        val byWidth = viewWidth - margin * 2
        val byHeight = viewHeight * 0.55f
        return min(min(byWidth, maxSide), byHeight)
    }

    /**
     * 取景框矩形（视图坐标 px）：水平居中，垂直中心放在视图高度的 [CENTER_RATIO]。
     * 偏上留白给底部操作条，符合「举着手机、拇指在下方」的手感。
     */
    fun frameRect(viewWidth: Int, viewHeight: Int, density: Float): PreviewGeometry.Rect {
        val side = sidePx(viewWidth, viewHeight, density)
        val cx = viewWidth / 2f
        val cy = viewHeight * CENTER_RATIO
        return PreviewGeometry.Rect(
            left = cx - side / 2f,
            top = cy - side / 2f,
            right = cx + side / 2f,
            bottom = cy + side / 2f,
        )
    }

    const val CENTER_RATIO = 0.42f
}
