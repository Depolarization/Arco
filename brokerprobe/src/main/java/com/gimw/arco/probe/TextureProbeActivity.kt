package com.gimw.arco.probe

import android.app.Activity
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.SurfaceTexture
import android.os.Bundle
import android.util.Log
import android.view.TextureView

/**
 * 取景变换的**可视化验证台**（2026-11-01，排查「预览被挤压/横纵对调」）。
 *
 * 为什么需要它：真机相机对着桌面时预览全黑，看不到画面就没法判断变换对不对。
 * 这里用 [TextureView.lockCanvas] 往 SurfaceTexture 里画一张**已知图案**（1440×720），
 * 再套上与 `QrCameraScanner.configureTransform` **逐字相同**的矩阵，然后截屏量几何：
 *
 * - 图案四周有四个不同颜色的边带（上红/下蓝/左绿/右黄）+ 一个正圆 + 一个非对称标记。
 * - 若变换正确：圆仍是圆（无挤压），且按 sensor 约定，buffer 的「上」边带应落在屏幕**右侧**
 *   （90° 顺时针旋转），边长比 1.5 倍，垂直方向略裁。
 * - 若看到圆变椭圆 ⇒ 存在非等比缩放（setRectToRect 那类）；若四条边带位置不对 ⇒ 旋转方向错。
 *
 * 用法：`adb shell am start -n com.gimw.arco.brokerprobe/.TextureProbeActivity` 后截屏。
 */
class TextureProbeActivity : Activity() {

    companion object {
        private const val TAG = "ArcoTexProbe"
        private const val BUF_W = 1440
        private const val BUF_H = 720
        private const val ROTATION = 90
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TextureView(this)
        setContentView(view)
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                st.setDefaultBufferSize(BUF_W, BUF_H)
                drawPattern(view)
                applyTransform(view, w, h)
                Log.i(TAG, "视图=${w}x${h} buffer=${BUF_W}x$BUF_H rotation=$ROTATION")
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {
                applyTransform(view, w, h)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture) = true
            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
    }

    /** 与 QrCameraScanner.configureTransform 完全相同的算法（改那边要同步改这里）。 */
    private fun applyTransform(view: TextureView, viewWidth: Int, viewHeight: Int) {
        val variant = intent?.getIntExtra("variant", 1) ?: 1
        val cx = viewWidth / 2f
        val cy = viewHeight / 2f
        val matrix = Matrix()
        val swapped = ROTATION % 180 != 0
        val contentW = if (swapped) BUF_H else BUF_W
        val contentH = if (swapped) BUF_W else BUF_H
        val scale = maxOf(viewWidth.toFloat() / contentW, viewHeight.toFloat() / contentH)

        if (variant == 0) {
            // 旧写法：setRectToRect(viewRect → bufferRect(w,h), FILL) + 等比缩放 + 旋转
            val viewRect = android.graphics.RectF(0f, 0f, viewWidth.toFloat(), viewHeight.toFloat())
            val bufferRect = android.graphics.RectF(0f, 0f, BUF_W.toFloat(), BUF_H.toFloat())
            bufferRect.offset(cx - bufferRect.centerX(), cy - bufferRect.centerY())
            matrix.setRectToRect(viewRect, bufferRect, Matrix.ScaleToFit.FILL)
        } else {
            // 新写法：平移居中 + 等比缩放 + 旋转（不含 setRectToRect）
            matrix.setTranslate(cx - BUF_W / 2f, cy - BUF_H / 2f)
        }
        matrix.postScale(scale, scale, cx, cy)
        matrix.postRotate(ROTATION.toFloat(), cx, cy)
        view.setTransform(matrix)
        Log.i(TAG, "variant=$variant 视图=${viewWidth}x$viewHeight scale=$scale rot=$ROTATION")
    }

    /** 往 surface 里画一张可判读的图案（尺寸 = buffer 尺寸）。 */
    private fun drawPattern(view: TextureView) {
        val canvas: Canvas = view.lockCanvas() ?: return
        canvas.drawColor(Color.rgb(40, 40, 40))

        val paint = Paint()
        // 网格（看是否等比）
        paint.color = Color.rgb(90, 90, 90)
        paint.strokeWidth = 2f
        var x = 0f
        while (x <= BUF_W) {
            canvas.drawLine(x, 0f, x, BUF_H.toFloat(), paint); x += 120f
        }
        var y = 0f
        while (y <= BUF_H) {
            canvas.drawLine(0f, y, BUF_W.toFloat(), y, paint); y += 120f
        }

        // 四条边带：上红 / 下蓝 / 左绿 / 右黄
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(220, 60, 60)
        canvas.drawRect(0f, 0f, BUF_W.toFloat(), 60f, paint)                  // 上
        paint.color = Color.rgb(60, 160, 220)
        canvas.drawRect(0f, BUF_H - 60f, BUF_W.toFloat(), BUF_H.toFloat(), paint) // 下
        paint.color = Color.rgb(60, 200, 90)
        canvas.drawRect(0f, 0f, 60f, BUF_H.toFloat(), paint)                  // 左
        paint.color = Color.rgb(230, 200, 60)
        canvas.drawRect(BUF_W - 60f, 0f, BUF_W.toFloat(), BUF_H.toFloat(), paint) // 右

        // 正圆（判挤压：圆必须还是圆）
        paint.color = Color.WHITE
        canvas.drawCircle(BUF_W / 2f, BUF_H / 2f, 150f, paint)

        // 非对称标记：buffer 上半部分中央画一个方块（判旋转方向）
        paint.color = Color.rgb(160, 90, 220)
        canvas.drawRect(BUF_W / 2f - 90f, 100f, BUF_W / 2f + 90f, 220f, paint)

        // 文字
        paint.color = Color.WHITE
        paint.textSize = 64f
        canvas.drawText("TOP", 120f, 200f, paint)
        canvas.drawText("BOTTOM", 120f, BUF_H - 120f, paint)

        view.unlockCanvasAndPost(canvas)
    }
}
