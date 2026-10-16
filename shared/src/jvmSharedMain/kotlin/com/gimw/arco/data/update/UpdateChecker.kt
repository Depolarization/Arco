package com.gimw.arco.data.update

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

sealed interface UpdateResult {
    data class UpToDate(val versionName: String) : UpdateResult
    data class Available(val info: RemoteUpdateInfo, val source: String) : UpdateResult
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
        } catch (_: Throwable) {
            UpdateResult.NoSource
        }
    }

    private suspend fun checkInternal(): UpdateResult {
        val mirrorResult = runCatching { api.fetchUpdateInfo() }
        if (mirrorResult.isSuccess) {
            val (info, source) = mirrorResult.getOrThrow()
            return evaluateMirrorResult(info, source)
        }

        return try {
            val release = api.fetchLatestRelease()
            evaluateReleaseResult(release)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            UpdateResult.NoSource
        }
    }

    private fun evaluateMirrorResult(info: RemoteUpdateInfo, source: String): UpdateResult {
        if (info.versionName.isNotEmpty()) {
            return if (isNewerVersion(info.versionName, currentVersionName)) {
                UpdateResult.Available(info, source)
            } else {
                UpdateResult.UpToDate(currentVersionName)
            }
        }
        return if (info.versionCode > currentVersionCode) {
            UpdateResult.Available(info, source)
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
        val links = listOf(
            UpdateLink(platform = "android", label = "安卓版", url = htmlUrl),
            UpdateLink(platform = "windows", label = "Windows 版", url = htmlUrl),
        )
        val info = RemoteUpdateInfo(
            versionName = tag,
            versionCode = 0,
            body = release.body,
            links = links,
        )
        return UpdateResult.Available(info, "api:releases/latest")
    }
}
