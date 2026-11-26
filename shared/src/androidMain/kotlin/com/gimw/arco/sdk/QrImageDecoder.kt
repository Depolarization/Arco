package com.gimw.arco.sdk

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer

/**
 * 本地二维码图片解码(2026-11-01 扫码授权,同机主通道)。
 *
 * 零信任输入:任何来源的图(相册/文件/网图)只可能返回文本或 null;
 * 解不出码/图损坏/超大图都不抛——调用方按「未识别」呈现。
 *
 * 🔴 降采样上限:先 bounds 后 inSampleSize,把解码尺寸压到 [MAX_DIMEN] 内
 * (防超大图 OOM——图片来自文件选择器,内容不受我们控制)。
 */
object QrImageDecoder {

    private const val MAX_DIMEN = 1500

    /** 解码 [uri] 指向的图片中的二维码文本;解不出/失败 ⇒ null(绝不抛)。 */
    fun decode(context: Context, uri: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = maxOf(bounds.outWidth, bounds.outHeight) / MAX_DIMEN + 1
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        bitmap.use { bmp ->
            val pixels = IntArray(bmp.width * bmp.height)
            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
            val source = RGBLuminanceSource(bmp.width, bmp.height, pixels)
            val reader = MultiFormatReader()
            val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE))
            reader.setHints(hints)
            reader.decode(BinaryBitmap(HybridBinarizer(source))).text
        }
    }.getOrNull()

    private inline fun <T> Bitmap.use(block: (Bitmap) -> T): T = try {
        block(this)
    } finally {
        recycle()
    }
}
