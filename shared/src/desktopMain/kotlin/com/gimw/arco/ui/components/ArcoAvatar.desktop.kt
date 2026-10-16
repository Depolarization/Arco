// W7b 桌面远程头像（裁决②乙：**不引 Coil 3**）：OkHttp 取字节 → skia 解码 → ImageBitmap。
// 🔴 三态兜底与 Android 一致：未加载/失败/超时一律回落默认占位图，绝不抛、绝不出破图。
// 🔴 不阻塞 UI：网络走 OkHttp 异步 call（不占组合线程），解码放到 Dispatchers.IO。
// 缓存：有界内存缓存（键 = cacheKey，即内容寻址的 thumbKey，与 Android diskCacheKey 同源，超上限按插入序逐出）
//       + OkHttp 磁盘缓存（落在 PlatformEnv 数据目录，头像不可变 ⇒ 天然免失效）。
package com.gimw.arco.ui.components

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.gimw.arco.platform.DesktopPlatformEnv
import com.gimw.arco.shared.generated.Res
import com.gimw.arco.shared.generated.*
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.skia.Image as SkiaImage

@Composable
internal actual fun RemoteAvatarImage(url: String, cacheKey: String, modifier: Modifier) {
    val bitmap = rememberAvatarBitmap(url, cacheKey)
    if (bitmap != null) {
        Image(bitmap = bitmap, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
    } else {
        Image(
            painter = painterResource(Res.drawable.avatar_placeholder_default),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

@Composable
private fun rememberAvatarBitmap(url: String, cacheKey: String): ImageBitmap? {
    DesktopAvatarCache.peek(cacheKey)?.let { return it }
    val loaded by produceState<ImageBitmap?>(initialValue = null, key1 = url, key2 = cacheKey) {
        value = DesktopAvatarCache.load(url, cacheKey)
    }
    return loaded
}

/** 桌面头像装载器（[RemoteAvatarImage] 的唯一网络出口），失败统一以 null 表达。 */
internal object DesktopAvatarCache {

    private const val MEMORY_ENTRIES = 256
    private const val DISK_DIR_NAME = "avatar_http_cache"
    private const val DISK_MAX_BYTES = 64L * 1024 * 1024

    /** 有界内存缓存（键 = cacheKey）：超上限按插入序逐出最旧一条，保证头像列表滚动时内存有界。 */
    private val memory = LinkedHashMap<String, ImageBitmap>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .apply { diskCache()?.let { cache(it) } }
            .build()
    }

    /** 命中内存直接返回（组合期每帧都问一次，代价 O(1)）。 */
    @Synchronized
    fun peek(cacheKey: String): ImageBitmap? = memory[cacheKey]

    /** 取字节 → 解码 → 入内存缓存；网络失败/非 2xx/空体/非法图/超时 ⇒ null（不抛）。 */
    suspend fun load(url: String, cacheKey: String): ImageBitmap? {
        peek(cacheKey)?.let { return it }
        val bitmap = runCatching { decode(fetchBytes(url)) }.getOrNull() ?: return null
        put(cacheKey, bitmap)
        return bitmap
    }

    private suspend fun fetchBytes(url: String): ByteArray = suspendCancellableCoroutine { cont ->
        val call = client.newCall(Request.Builder().url(url).build())
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    cont.resumeWith(Result.failure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use { resp ->
                            if (!resp.isSuccessful) throw IOException("头像响应非 2xx：${resp.code}")
                            val body: ResponseBody = resp.body ?: throw IOException("头像响应体为空")
                            body.bytes()
                        }
                    }
                    cont.resumeWith(result)
                }
            },
        )
    }

    /** skia 解码放到 IO 线程：解码是原生调用，不能压在组合线程上。 */
    private suspend fun decode(bytes: ByteArray): ImageBitmap =
        withContext(Dispatchers.IO) { SkiaImage.makeFromEncoded(bytes).toComposeImageBitmap() }

    @Synchronized
    private fun put(cacheKey: String, bitmap: ImageBitmap) {
        if (memory.size >= MEMORY_ENTRIES) {
            val oldestKey = memory.keys.firstOrNull()
            if (oldestKey != null) memory.remove(oldestKey)
        }
        memory[cacheKey] = bitmap
    }

    /** 磁盘缓存目录不可用（权限/只读盘）⇒ 退化为无磁盘缓存，不影响加载本身。 */
    private fun diskCache(): Cache? = runCatching {
        Cache(File(DesktopPlatformEnv.resolveFilesDir(), DISK_DIR_NAME), DISK_MAX_BYTES)
    }.getOrNull()
}
