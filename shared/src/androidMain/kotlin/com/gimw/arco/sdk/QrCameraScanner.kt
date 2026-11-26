package com.gimw.arco.sdk

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.StreamConfigurationMap
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.util.Size
import android.view.Surface
import android.view.TextureView
import com.gimw.arco.platform.ArcoLog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 相机扫码取景器（2026-11-01 扫码授权 · 跨设备主形态）。
 *
 * ## 为什么自己写 Camera2 而不用 CameraX / zxing-android-embedded
 *
 * 报告 §2.2 的 D13 两条路线里，本轮走 **② zxing core + Camera2**：解码引擎 zxing core
 * 已在依赖里（与 `QrImageSaver` / `QrImageDecoder` 同一份），Camera2 是系统框架 API ⇒
 * **零新增依赖**，`--offline` 构建不受影响，也不用为一个取景器引入第二套相机生命周期。
 *
 * ## 数据流（与「从相册选图」共用同一条解码/路由管线）
 *
 * ```
 * TextureView(SurfaceTexture) ┐
 *                             ├─ CameraCaptureSession(TEMPLATE_PREVIEW, 连续 AF)
 * ImageReader(YUV_420_888)    ┘
 *        │ 每帧取 Y 平面（= 亮度）→ PlanarYUVLuminanceSource
 *        ▼ 节流解码（≥[DECODE_INTERVAL_MS]，且同一时刻只跑一个）
 *   MultiFormatReader(仅 QR) → 文本 → [onDecoded]（由调用方交给 ScanContentRouter 严格分流）
 * ```
 *
 * 🔴 **零信任**：本类只负责「从画面里读出字符串」，**不做任何判定**——是不是合法授权码
 *    由 [ScanContentRouter] 决定；这里解出什么就原样交出去，绝不执行。
 * 🔴 **不落盘、不写日志内容**：二维码原文不进日志（与登录二维码同一条纪律）。
 * 🔴 **一次性**：解出第一个码后立即 [stop]，避免重复回调（上层已经在弹确认页）。
 */
class QrCameraScanner(
    private val context: Context,
    private val textureView: TextureView,
    private val onDecoded: (String) -> Unit,
    private val onFailure: (String) -> Unit,
) : TextureView.SurfaceTextureListener {

    companion object {
        private const val TAG = "ArcoScan"

        /** 解码节流：取景 30fps 但每秒最多解 4 次——够快，又不会把 CPU 烤热。 */
        private const val DECODE_INTERVAL_MS = 250L

        /** 预览/分析的目标尺寸（按可用尺寸就近取，不是硬要求）。 */
        private const val TARGET_LONG = 1280
        private const val TARGET_SHORT = 720
    }

    private val cameraThread = HandlerThread("ArcoScanCamera").apply { start() }
    private val cameraHandler = Handler(cameraThread.looper)
    private val decodeThread = HandlerThread("ArcoScanDecode").apply { start() }
    private val decodeHandler = Handler(decodeThread.looper)

    private val decoding = AtomicBoolean(false)

    /** 用户意图：页面是否还想看取景。与「当前相机是否已打开」分开，才能支持后台返回后自恢复。 */
    @Volatile private var wantsPreview = false

    /**
     * 宿主是否处于**前台可交互**状态（ON_RESUME..ON_PAUSE 之间）。
     *
     * 🔴 息屏/切后台时必须先关相机再回来：Android 11+ 的「仅在使用中允许」会在应用不可见时
     * 收回相机权限，此时 `openCamera` 抛 SecurityException ⇒ 界面上表现为「未获得相机权限」，
     * 而用户明明授权过（2026-11-01 用户实测「息屏后再开有概率显示权限不足」）。
     */
    @Volatile private var resumed = false

    /**
     * 布局兜底：视图尺寸一变就重算变换。
     *
     * 🔴 为什么必须有它：TextureView 在 attach 时就能给出 Surface，**可能早于首次 layout**。
     * 那一刻 `textureView.width == 0`，[configureTransform] 只能跳过；若此后没有尺寸变化回调，
     * 变换就永远不生效——用户看到的是「横向 buffer 被直接拉进竖向视图」，
     * 表现为**画面又扁又像转了 90°**（2026-11-01 用户实测就是这个）。
     */
    private val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        previewSize?.let { configureTransform(textureView.width, textureView.height, it) }
    }

    init {
        textureView.addOnLayoutChangeListener(layoutListener)
    }
    @Volatile private var lastDecodeAt = 0L
    @Volatile private var delivered = false
    @Volatile private var loggedCrop = false

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var imageReader: ImageReader? = null
    private var previewSize: Size? = null
    private var analysisSize: Size? = null
    private var sensorOrientation = 90

    /**
     * 取景框在**视图坐标**里的位置（由 UI 传入，与画出来的框同一组数字）。
     *
     * 🔴 null 或「分析流与预览流覆盖范围不一致」时退回**全画面解码**——
     *    宁可多解一些像素，也不按一个可能算错的区域去裁（裁错的表现是「框里有码却扫不出」）。
     */
    @Volatile private var scanRegionView: PreviewGeometry.Rect? = null

    /** UI 每次布局后调用：告诉取景器「用户以为的有效区」在哪（视图坐标 px）。 */
    fun setScanRegion(rect: PreviewGeometry.Rect?) {
        scanRegionView = rect
    }

    /** 相机是否已用自己的生产者变换把画面转正（转置+翻转）。 */
    @Volatile private var producerRotates = false

    /**
     * 分析流与预览流的宽高比一致时才允许按框裁剪（两条流覆盖的视野才对得上）。
     *
     * 🔴 生产者已转正时**一律不裁**：此时预览是「转置后」的画面，而分析流是**未转置**的原始帧，
     * 两者之间差一次转置，框的映射要另算一套——在没把这一套算对之前，宁可全画面解码。
     */
    private fun cropTrustworthy(): Boolean {
        if (producerRotates) return false
        val p = previewSize ?: return false
        val a = analysisSize ?: return false
        return PreviewGeometry.sameAspect(a.width, a.height, p.width, p.height)
    }

    // ------------------------------------------------------------------ 生命周期

    /**
     * 幂等启动（表示「本页要取景」）。真正开相机还要满足：宿主已 resume + Surface 就绪。
     * 线程**不在**这里创建/销毁——后台往返一次就要重建线程的话，代价比收益大。
     */
    fun start() {
        wantsPreview = true
        maybeOpen()
    }

    /** 宿主回到前台：只有这时才允许开相机（见 [resumed] 的说明）。 */
    fun onResume() {
        resumed = true
        maybeOpen()
    }

    /** 宿主离开前台：立即释放相机，避免「不可见时仍占用」被系统判为越权。 */
    fun onPause() {
        resumed = false
        releaseCamera()
    }

    /** 条件满足才开：想取景 + 在前台 + Surface 就绪。三缺一都等下一次回调。 */
    private fun maybeOpen() {
        if (!wantsPreview || !resumed) return
        if (!textureView.isAvailable) return
        if (cameraDevice != null) return
        openCamera(textureView.surfaceTexture)
    }

    /** 停取景（释放相机，但保留线程，允许 [start] 再开）。解出码或页面离开时调用。 */
    fun stop() {
        wantsPreview = false
        releaseCamera()
    }

    /** 彻底释放：停取景 + 退出线程。只在宿主 View 被释放时调用一次。 */
    fun release() {
        stop()
        runCatching { textureView.removeOnLayoutChangeListener(layoutListener) }
        runCatching { cameraThread.quitSafely() }
        runCatching { decodeThread.quitSafely() }
    }

    private fun releaseCamera() {
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { imageReader?.close() }
        imageReader = null
    }

    // ------------------------------------------------------------------ TextureView 回调

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        // 从后台回来时 Surface 会重建：只要用户仍想看取景且在前台，就自动重开。
        maybeOpen()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        previewSize?.let { configureTransform(width, height, it) }
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        // 只放相机，不清 wantsPreview：宿主还在，回来要能继续看。
        releaseCamera()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    // ------------------------------------------------------------------ Camera2

    private fun openCamera(surfaceTexture: SurfaceTexture?) {
        if (surfaceTexture == null) {
            fail("相机不可用")
            return
        }
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: run {
            fail("相机不可用")
            return
        }
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            fail("未获得相机权限")
            return
        }
        val cameraId = runCatching {
            manager.cameraIdList.firstOrNull { id ->
                manager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: manager.cameraIdList.first()
        }.getOrNull()
        if (cameraId == null) {
            fail("相机不可用")
            return
        }
        try {
            val characteristics = manager.getCameraCharacteristics(cameraId)
            sensorOrientation = characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val map = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val hint = previewSizeHint(textureView.width, textureView.height)
            // 预览与分析的**尺寸集合不同**：预览取自 SurfaceTexture 的支持集，分析取自 YUV_420_888。
            // 混用会在部分机型上配置会话直接失败（IllegalArgumentException）。
            val chosen = pickPreviewSize(map, hint)
            val analysis = pickAnalysisSize(map, hint)
            previewSize = chosen
            analysisSize = analysis
            // 预览 Surface 的缓冲尺寸必须与选中的流尺寸一致，否则某些机型会拉伸/黑屏。
            surfaceTexture.setDefaultBufferSize(chosen.width, chosen.height)
            val surface = Surface(surfaceTexture)
            val imageReader = ImageReader.newInstance(
                analysis.width,
                analysis.height,
                android.graphics.ImageFormat.YUV_420_888,
                2,
            )
            this.imageReader = imageReader
            imageReader.setOnImageAvailableListener({ r -> onFrame(r) }, decodeHandler)
            configureTransform(textureView.width, textureView.height, chosen)

            manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                override fun onOpened(device: CameraDevice) {
                    if (!wantsPreview) {
                        device.close()
                        return
                    }
                    cameraDevice = device
                    createSession(device, surface, imageReader)
                }

                override fun onDisconnected(device: CameraDevice) {
                    device.close()
                    cameraDevice = null
                    // 别静默卡住：告诉上层，界面会降级成「从相册选择」。
                    fail("相机已断开")
                }

                override fun onError(device: CameraDevice, error: Int) {
                    device.close()
                    cameraDevice = null
                    fail(
                        when (error) {
                            ERROR_CAMERA_IN_USE, ERROR_MAX_CAMERAS_IN_USE -> "相机被其它应用占用"
                            ERROR_CAMERA_DISABLED -> "相机被系统禁用"
                            else -> "相机启动失败"
                        },
                    )
                }
            }, cameraHandler)
        } catch (e: CameraAccessException) {
            fail("相机启动失败")
        } catch (e: SecurityException) {
            fail("未获得相机权限")
        } catch (e: IllegalArgumentException) {
            fail("相机启动失败")
        }
    }

    @Suppress("DEPRECATION")
    private fun createSession(device: CameraDevice, previewSurface: Surface, imageReader: ImageReader) {
        try {
            val surfaces = listOf(previewSurface, imageReader.surface)
            // 用 List<Surface> 重载而不是 SessionConfiguration：后者要 API 28+，本工程 minSdk 24。
            device.createCaptureSession(surfaces, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (!wantsPreview) {
                        session.close()
                        return
                    }
                    captureSession = session
                    try {
                        val request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(previewSurface)
                            addTarget(imageReader.surface)
                            // 连续对焦：二维码在近处，定焦镜头常糊。
                            set(
                                CaptureRequest.CONTROL_AF_MODE,
                                CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                            )
                        }.build()
                        session.setRepeatingRequest(request, null, cameraHandler)
                        // 一行诊断：真机上核「预览尺寸 / 分析尺寸 / 是否按框裁剪」只看这条。
                        ArcoLog.i(
                            TAG,
                            "取景已启动：preview=${previewSize?.width}x${previewSize?.height} " +
                                "analysis=${analysisSize?.width}x${analysisSize?.height} " +
                                "cropByFrame=${cropTrustworthy()} rot=${previewRotationDegrees()}",
                        )
                    } catch (e: CameraAccessException) {
                        fail("相机启动失败")
                    } catch (e: IllegalStateException) {
                        fail("相机启动失败")
                    }
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    fail("相机启动失败")
                }
            }, cameraHandler)
        } catch (e: CameraAccessException) {
            fail("相机启动失败")
        } catch (e: IllegalArgumentException) {
            fail("相机启动失败")
        }
    }

    // ------------------------------------------------------------------ 逐帧解码

    private fun onFrame(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            if (!wantsPreview || delivered) return
            val now = System.currentTimeMillis()
            if (now - lastDecodeAt < DECODE_INTERVAL_MS) return
            if (!decoding.compareAndSet(false, true)) return
            lastDecodeAt = now
            val text = runCatching { decode(image) }.getOrNull()
            if (!text.isNullOrBlank() && !delivered) {
                delivered = true
                // 🔴 先停相机再回调：上层要立刻切到确认页，继续出帧只会白烧电。
                stop()
                onDecoded(text)
            }
        } finally {
            decoding.set(false)
            runCatching { image.close() }
        }
    }

    /** 取 Y 平面（即亮度）交给 [QrLuminanceDecoder]；不申请 RGBA，省一次整帧转换。 */
    /**
     * 取 Y 平面交给 [QrLuminanceDecoder]；**只解取景框那一块**（D18-② 框即解码区）。
     *
     * 裁剪能省掉约 77% 的像素（1080×2080 的画面对应 buffer 里约 493×493），
     * 单帧解码成本降到 1/3，暗光/抖动时更容易出码。
     * 映射由 [PreviewGeometry.viewRectToBuffer] 给出，与预览变换同源。
     */
    private fun decode(image: Image): String? {
        val plane = image.planes.firstOrNull() ?: return null
        val region = scanRegionView
        val crop = if (region != null && cropTrustworthy()) {
            val bufferRect = PreviewGeometry.viewRectToBuffer(
                view = region,
                bufferWidth = image.width,
                bufferHeight = image.height,
                viewWidth = textureView.width,
                viewHeight = textureView.height,
                rotation = previewRotationDegrees(),
            )
            PreviewGeometry.clampToPixels(bufferRect, image.width, image.height)
        } else {
            null
        }
        val data = QrLuminanceDecoder.copyLuminance(
            buffer = plane.buffer,
            rowStride = plane.rowStride,
            width = image.width,
            height = image.height,
            crop = crop,
        )
        // 一次性诊断：把「框 → buffer」的换算结果打出来，真机上可对着日志核数字。
        if (crop != null && !loggedCrop) {
            loggedCrop = true
            ArcoLog.i(
                TAG,
                "按框裁剪：buffer ${image.width}x${image.height} → " +
                    "left=${crop.left} top=${crop.top} ${crop.width}x${crop.height}",
            )
            // 相机可能给 SurfaceTexture 设了「生产者变换」（裁剪/缩放），它会叠加在 setTransform 之上。
            // 若它不是单位阵，预览就会在我们算好的几何之外再被拉一次——这正是「缩放异常」的嫌疑来源。
            val m = FloatArray(16)
            runCatching { textureView.surfaceTexture?.getTransformMatrix(m) }
            ArcoLog.i(TAG, "生产者变换矩阵：${m.joinToString(",") { "%.3f".format(it) }}")
            // 🔴 决定性证据：预览 buffer 的**真实**尺寸。
            // 变换是按 previewSize 算的；若相机实际出帧尺寸与之不符，画面必然被拉伸——
            // 而这条只能从 surface 本身问出来（lockCanvas 的画布尺寸就是 buffer 尺寸）。
            runCatching {
                val canvas = textureView.lockCanvas()
                if (canvas != null) {
                    ArcoLog.i(TAG, "预览 buffer 实际尺寸：${canvas.width}x${canvas.height}")
                    textureView.unlockCanvasAndPost(canvas)
                }
            }
            // 首帧到达后重算一次：生产者变换可能到这时才写入，早算会按「未转正」处理。
            textureView.post {
                previewSize?.let { configureTransform(textureView.width, textureView.height, it) }
            }
        }
        return if (crop != null) {
            QrLuminanceDecoder.decode(data, crop.width, crop.height)
        } else {
            QrLuminanceDecoder.decode(data, image.width, image.height)
        }
    }

    // ------------------------------------------------------------------ 尺寸与预览变换

    private fun previewSizeHint(viewWidth: Int, viewHeight: Int): Size =
        if (viewWidth > 0 && viewHeight > 0) Size(viewWidth, viewHeight)
        else Size(TARGET_LONG, TARGET_SHORT)

    /** 预览尺寸：按 SurfaceTexture 支持集挑。 */
    private fun pickPreviewSize(map: StreamConfigurationMap?, hint: Size): Size =
        bestOf(map?.getOutputSizes(SurfaceTexture::class.java)?.toList(), hint)

    /** 分析尺寸：按 YUV_420_888 支持集挑（与预览尺寸集合**不通用**）。 */
    private fun pickAnalysisSize(map: StreamConfigurationMap?, hint: Size): Size =
        bestOf(map?.getOutputSizes(android.graphics.ImageFormat.YUV_420_888)?.toList(), hint)

    /** 在给定尺寸集里挑「不超 1920、宽高比最接近取景框、长边接近 1280」的那个。 */
    private fun bestOf(sizes: List<Size>?, hint: Size): Size {
        if (sizes.isNullOrEmpty()) return Size(TARGET_LONG, TARGET_SHORT)
        val targetRatio = maxOf(
            hint.width.toDouble() / hint.height.toDouble(),
            hint.height.toDouble() / hint.width.toDouble(),
        )
        return sizes
            .filter { maxOf(it.width, it.height) <= 1920 }
            .minByOrNull { s ->
                val ratio = maxOf(s.width, s.height).toDouble() / minOf(s.width, s.height)
                kotlin.math.abs(ratio - targetRatio) * 1000 +
                    kotlin.math.abs(maxOf(s.width, s.height) - TARGET_LONG)
            }
            ?: sizes.minByOrNull { it.width * it.height }!!
    }

    /**
     * 预览方向/比例校正。
     *
     * ## 2026-11-01 第三次修正（用 probe 实验定案，不再靠推理）
     *
     * 结论来自真机实测而不是推导：`brokerprobe` 里用 [TextureView.lockCanvas] 往 surface 画一张
     * 已知图案（1440×720：上红/下蓝/左绿/右黄 + 正圆 + 紫色方块），套不同变换后截屏量尺寸。
     *
     * | 写法 | 紫块（buffer 180×120）显示尺寸 | 判定 |
     * |---|---|---|
     * | **setRectToRect(viewRect→bufferRect) + 等比缩放 + 旋转**（本实现） | 180×270 | ✅ 等比，边带方位正确 |
     * | 平移居中 + 等比缩放 + 旋转（曾误改为此） | 503×201 | ❌ 被拉伸 2.8 倍 |
     *
     * 即：**TextureView 会把 buffer 拉伸铺满视图**，所以必须先用 `setRectToRect(FILL)`
     * 把「视图矩形」映射回「buffer 矩形」抵消这次拉伸，再做等比缩放与旋转。
     *
     * 🔴 真正会让人看到「横向挤压 + 横纵对调」的是**这个变换压根没生效**：
     *    没套变换时，TextureView 会把横向的 buffer 直接拉伸进竖向视图——画面既扁又像转了 90°。
     *    因此本函数除了算对，还要**保证一定被调用**：见 [onLayoutChange] 的兜底重算。
     */
    private fun configureTransform(viewWidth: Int, viewHeight: Int, size: Size) {
        // 相机是否已经用自己的「生产者变换」把画面转正（见 PreviewTransform.producerAlreadyRotates）。
        val producer = FloatArray(16)
        runCatching { textureView.surfaceTexture?.getTransformMatrix(producer) }
        val producerRotates = PreviewTransform.producerAlreadyRotates(producer)
        this.producerRotates = producerRotates
        // 转置后宽高互换；且此时不能再转第二次。
        val bufferW = if (producerRotates) size.height else size.width
        val bufferH = if (producerRotates) size.width else size.height
        val rotation = if (producerRotates) 0 else previewRotationDegrees()

        val applied = PreviewTransform.apply(
            view = textureView,
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            bufferWidth = bufferW,
            bufferHeight = bufferH,
            rotation = rotation,
        )
        if (!applied) {
            // 尺寸还没测量出来（TextureView 在 attach 时就可能给出 Surface，早于首次 layout）。
            // 不能静默跳过：记一条，等 layout 回调补算。
            ArcoLog.w(TAG, "跳过变换：视图尚未测量 ${viewWidth}x$viewHeight")
            return
        }
        ArcoLog.i(
            TAG,
            "预览变换：view=${viewWidth}x$viewHeight buffer=${bufferW}x$bufferH " +
                "scale=${"%.3f".format(PreviewTransform.coverScale(bufferW, bufferH, viewWidth, viewHeight, rotation))} " +
                "rot=$rotation producerRotates=$producerRotates",
        )
    }

    /** 后摄 `(sensor − display + 360) % 360`；前摄 `(sensor + display + 360) % 360`（本类只用后摄）。 */
    private fun previewRotationDegrees(): Int {
        val display = runCatching {
            @Suppress("DEPRECATION")
            when (textureView.display?.rotation ?: Surface.ROTATION_0) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
        }.getOrDefault(0)
        return (sensorOrientation - display + 360) % 360
    }

    private fun fail(message: String) {
        if (delivered) return
        // 失败必须留痕：`ERROR_CAMERA_DISABLED` 这类「权限被策略层拒绝」在界面上的文案
        // 与「相机坏了」长得一样，没有这行日志就分不清该让用户去设置还是重试。
        ArcoLog.w(TAG, "取景失败：$message")
        stop()
        onFailure(message)
    }

}
