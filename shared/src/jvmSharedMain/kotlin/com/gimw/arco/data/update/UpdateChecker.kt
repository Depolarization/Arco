package com.gimw.arco.data.update

import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

sealed interface UpdateResult {
    data class UpToDate(val versionName: String) : UpdateResult
    data class Available(val info: RemoteUpdateInfo, val source: String) : UpdateResult

    /**
     * T3-b：通道类失败（断网 / 超时 / 非 2xx / 响应体解析不出）。
     * 与 [NoSource] 分开是为了**说真话**：这种情况该让用户去查网络，而不是含糊成「没有更新源」。
     */
    data class NetworkFailure(val cause: Throwable?) : UpdateResult

    /**
     * T3-b：清单**验签失败**。这是攻击信号 ⇒ 上层绝不降级，正文也必须区别于普通失败
     * （骗用户「检查网络」会把注意力从真正的安全问题上调开）。
     */
    data object SignatureFailure : UpdateResult

    /** 不明原因的失败（发布页是草稿 / 缺 tag / 非网络非验签的异常）。 */
    data object NoSource : UpdateResult
}

class UpdateChecker(
    http: OkHttpClient,
    json: Json,
    private val currentVersionName: String,
    private val currentVersionCode: Int,
) {
    private val api = UpdateApi(http, json)

    suspend fun check(): UpdateResult {
        return try {
            checkInternal()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            classifyFailure(error)
        }
    }

    /**
     * 异常 → 失败原因（T3-b「说真话」的判据）。
     *
     * 🔴 顺序不能反：[ManifestSignatureException] 本身**就是** IOException 的子类，
     *    先判 IO 会把验签失败误报成「网络不通」，上层据此降级就等于绕过验签。
     *    UpdateApi 把 JSON 解析失败也包装成 IOException ⇒ 归网络类（响应本身没读对，重试是对的）。
     */
    private fun classifyFailure(error: Throwable): UpdateResult = when {
        error is ManifestSignatureException -> UpdateResult.SignatureFailure
        error is IOException || error is TimeoutException -> UpdateResult.NetworkFailure(error)
        else -> UpdateResult.NoSource
    }

    private suspend fun checkInternal(): UpdateResult {
        val mirrorResult = runCatching { api.fetchUpdateInfo() }
        if (mirrorResult.isSuccess) {
            val (info, source) = mirrorResult.getOrThrow()
            return evaluateMirrorResult(info, source)
        }

        // 🔴 验签失败 ⇒ **禁止降级**到未签名的 GitHub Releases 路径。
        //    理由是攻击面：清单验签唯一的用途就是防假清单；若「打挂四个镜像即可退回未签名路径」，
        //    那验签等于没做。反之，镜像纯网络故障（非验签类）仍允许回落，避免更新提示长期不可用。
        if (mirrorResult.exceptionOrNull() is ManifestSignatureException) {
            return UpdateResult.SignatureFailure
        }

        return try {
            val release = api.fetchLatestRelease()
            evaluateReleaseResult(release)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            classifyFailure(error)
        }
    }

    /**
     * 当前平台名；**未安装平台环境时返回 null**（纯 JVM 单测不装 `ArcoRuntime`）。
     * 🔴 调用方必须把 null 当「不知道平台 ⇒ 不过滤」处理，否则会在单测里 fail-fast。
     */
    private fun currentPlatformOrNull(): String? =
        runCatching { com.gimw.arco.platform.ArcoRuntime.platform.platformName }.getOrNull()

    private fun evaluateMirrorResult(info: RemoteUpdateInfo, source: String): UpdateResult {
        // 🔴 P2-8 修正（与 evaluateReleaseResult 同一规则）：`update.json` 的 links 带 platform，
        //    原先原样透出 ⇒ 桌面端会看到「安卓版下载」这类本平台用不了的条目。
        //    规则：**本平台有专属链接 ⇒ 只出这些**；否则（含取不到平台名）⇒ 全部透出（绝不让人无路可走）。
        val platform = currentPlatformOrNull()
        val scoped = if (platform != null) {
            val mine = info.links.filter { it.platform == platform }
            if (mine.isNotEmpty()) info.copy(links = mine) else info
        } else {
            info
        }
        if (scoped.versionName.isNotEmpty()) {
            return if (isNewerVersion(scoped.versionName, currentVersionName)) {
                UpdateResult.Available(scoped, source)
            } else {
                UpdateResult.UpToDate(currentVersionName)
            }
        }
        return if (scoped.versionCode > currentVersionCode) {
            UpdateResult.Available(scoped, source)
        } else {
            UpdateResult.UpToDate(currentVersionName)
        }
    }

    private fun evaluateReleaseResult(release: GitHubRelease): UpdateResult {
        if (release.draft) return UpdateResult.NoSource
        val tag = release.tagName.takeIf { it.isNotEmpty() } ?: return UpdateResult.NoSource
        if (!isNewerVersion(tag, currentVersionName)) {
            return UpdateResult.UpToDate(currentVersionName)
        }
        val htmlUrl = release.htmlUrl ?: UpdateMirror.RELEASES_URL
        // 🔴 P2-8 修正：原实现**同时**给出 android + windows 两条链接，且 URL 都指向同一个
        //    GitHub release 页 ⇒ 桌面端会看到「Windows 版」点进去却只放着 APK（误导）。
        //    改为**只出本平台**的一条链接；取不到平台名（纯 JVM 单测未装 ArcoRuntime）时
        //    保持原两条，避免在单测里 fail-fast。将来把绿色 ZIP 挂到同一 release 资产后，
        //    桌面端点它即达对应产物（发布流程见 W9 探针 §7）。
        val platform = currentPlatformOrNull()
        val links = if (platform != null) {
            listOf(
                UpdateLink(
                    platform = platform,
                    label = if (platform == "windows") "Windows 版" else "安卓版",
                    url = htmlUrl,
                ),
            )
        } else {
            listOf(
                UpdateLink(platform = "android", label = "安卓版", url = htmlUrl),
                UpdateLink(platform = "windows", label = "Windows 版", url = htmlUrl),
            )
        }
        val info = RemoteUpdateInfo(
            versionName = tag,
            versionCode = 0,
            body = release.body,
            links = links,
        )
        return UpdateResult.Available(info, "api:releases/latest")
    }
}
