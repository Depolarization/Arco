package com.gimw.arco.sdk

import android.graphics.Matrix
import android.graphics.RectF
import android.view.TextureView

/**
 * 预览变换的**唯一实现**（2026-11-01）。
 *
 * 抽出来的原因：这套矩阵既要用在相机取景上，也要用在校验台（画已知图案）上。
 * 两处各写一遍必然漂移，而漂移的表现就是「画面几何不对」——排查时无法判断是矩阵算错
 * 还是调用时机不对。
 *
 * ## 语义（实测确认，不是推导）
 *
 * TextureView 会把 buffer **拉伸铺满视图**。所以矩阵的第一步必须用
 * `setRectToRect(viewRect → bufferRect, FILL)` 把「视图矩形」映射回「buffer 矩形」，
 * 抵消那次非等比拉伸；之后再等比缩放（覆盖）与旋转，才是纯相似变换。
 *
 * 实测依据见 `docs/ARCO-扫码取景显示与扫码页UI-2026-11-01.md` §10.1：
 * buffer 里 180×120 的方块，正确写法显示成 180×270（等比），
 * 去掉 `setRectToRect` 那步会显示成 503×201（被拉伸 2.8 倍）。
 */
object PreviewTransform {

    /**
     * 相机是否已经用「生产者变换」把画面转正了（2026-11-01 定位到的真凶）。
     *
     * 🔴 背景：相机 HAL 会给 SurfaceTexture 设一个旋转/翻转矩阵，TextureView 渲染时**自动应用**它。
     * K30 实测该矩阵是 `0,-1,0,0 / -1,0,0,0 / …`（转置 + 翻转，等于「转 90° 再镜像」）。
     * 此时若我们再 `postRotate(90)`，就是**两套旋转叠加** ⇒ 画面「横纵对调 + 被挤压」。
     *
     * 判据：生产者变换不是单位阵 ⇒ 画面已由相机转正，我们只做等比缩放，不再旋转，
     * 且 buffer 的宽高在转置后已经互换。
     *
     * ⚠️ 读到的时机很关键：**首帧之前**该矩阵可能还是单位阵（相机尚未写入），
     * 所以首帧到达后要重算一次（见 `QrCameraScanner.onFrame`）。
     */
    fun producerAlreadyRotates(mtx: FloatArray?): Boolean {
        if (mtx == null || mtx.size < 16) return false
        val identity = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f,
        )
        return mtx.indices.any { kotlin.math.abs(mtx[it] - identity[it]) > 1e-3f }
    }

    /** 覆盖缩放：buffer 旋转 [rotation] 后刚好盖满视图。 */
    fun coverScale(
        bufferWidth: Int,
        bufferHeight: Int,
        viewWidth: Int,
        viewHeight: Int,
        rotation: Int,
    ): Float = PreviewGeometry.coverScale(bufferWidth, bufferHeight, viewWidth, viewHeight, rotation)

    /**
     * 应用变换；尺寸非法时返回 false（调用方据此决定是否等下一次回调）。
     *
     * @param rotation 仅当 [producerAlreadyRotates] 为 false 时才是非零值
     */
    fun apply(
        view: TextureView,
        viewWidth: Int,
        viewHeight: Int,
        bufferWidth: Int,
        bufferHeight: Int,
        rotation: Int,
    ): Boolean {
        if (viewWidth <= 0 || viewHeight <= 0 || bufferWidth <= 0 || bufferHeight <= 0) return false
        val matrix = Matrix()
        val viewRect = RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
        val bufferRect = RectF(0f, 0f, bufferWidth.toFloat(), bufferHeight.toFloat())
        val centerX = viewRect.centerX()
        val centerY = viewRect.centerY()
        bufferRect.offset(centerX - bufferRect.centerX(), centerY - bufferRect.centerY())
        matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
        val scale = coverScale(bufferWidth, bufferHeight, viewWidth, viewHeight, rotation)
        matrix.postScale(scale, scale, centerX, centerY)
        if (rotation != 0) matrix.postRotate(rotation.toFloat(), centerX, centerY)
        view.setTransform(matrix)
        return true
    }
}
