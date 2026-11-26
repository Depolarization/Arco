package com.gimw.arco.ui.broker

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.gimw.arco.sdk.PreviewTransform

/**
 * **诊断用**：把一张已知图案画进与取景器同款配置的 TextureView，并套同一个 [PreviewTransform]。
 *
 * 存在的理由：真机相机对着桌面时预览全黑，看不到画面就无法判断「几何对不对」；
 * 而 `brokerprobe` 里的同类校验台跑的是**另一个应用、另一套视图层级**，
 * 结论不一定能直接搬到本页（Compose AndroidView 里的 TextureView）。
 *
 * 触发方式（不参与业务，随时可删）：
 * ```
 * adb shell am start -n com.gimw.arco/.ui.broker.ScanEntryActivity --ez pattern true
 * ```
 * 图案判读：buffer 1440×720，上红/下蓝/左绿/右黄 + 正圆 + 紫色方块。
 * - 正圆仍是正圆 ⇒ 等比正确；紫块（buffer 180×120）显示成 180×270 即为正确。
 * - 红带应在屏幕**右侧**（sensor 90 ⇒ 顺时针 90°）。
 */
@Composable
internal fun PatternPreview(
    modifier: Modifier = Modifier,
    bufferWidth: Int = 1440,
    bufferHeight: Int = 720,
    rotation: Int = 90,
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TextureView(ctx).also { view ->
                view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                        st.setDefaultBufferSize(bufferWidth, bufferHeight)
                        val canvas = view.lockCanvas() ?: return
                        drawTestPattern(canvas, bufferWidth, bufferHeight)
                        view.unlockCanvasAndPost(canvas)
                        PreviewTransform.apply(view, w, h, bufferWidth, bufferHeight, rotation)
                    }

                    override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                        PreviewTransform.apply(view, w, h, bufferWidth, bufferHeight, rotation)
                    }

                    override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture) = true
                    override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
                }
            }
        },
    )
}

private fun drawTestPattern(canvas: Canvas, w: Int, h: Int) {
    canvas.drawColor(Color.rgb(40, 40, 40))
    val paint = Paint()
    paint.color = Color.rgb(90, 90, 90)
    paint.strokeWidth = 2f
    var x = 0f
    while (x <= w) {
        canvas.drawLine(x, 0f, x, h.toFloat(), paint); x += 120f
    }
    var y = 0f
    while (y <= h) {
        canvas.drawLine(0f, y, w.toFloat(), y, paint); y += 120f
    }
    paint.style = Paint.Style.FILL
    paint.color = Color.rgb(220, 60, 60)
    canvas.drawRect(0f, 0f, w.toFloat(), 60f, paint)
    paint.color = Color.rgb(60, 160, 220)
    canvas.drawRect(0f, h - 60f, w.toFloat(), h.toFloat(), paint)
    paint.color = Color.rgb(60, 200, 90)
    canvas.drawRect(0f, 0f, 60f, h.toFloat(), paint)
    paint.color = Color.rgb(230, 200, 60)
    canvas.drawRect(w - 60f, 0f, w.toFloat(), h.toFloat(), paint)
    paint.color = Color.WHITE
    canvas.drawCircle(w / 2f, h / 2f, 150f, paint)
    paint.color = Color.rgb(160, 90, 220)
    canvas.drawRect(w / 2f - 90f, 100f, w / 2f + 90f, 220f, paint)
    paint.color = Color.WHITE
    paint.textSize = 64f
    canvas.drawText("TOP", 120f, 200f, paint)
    canvas.drawText("BOTTOM", 120f, h - 120f, paint)
}
