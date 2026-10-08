package com.gimw.arco.data.update

import com.gimw.arco.data.local.ArcoDatabase
import com.gimw.arco.data.local.entity.AppVersionEntity
import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AppVersionRepository(context: Context) {
    private val dao = ArcoDatabase.getInstance(context).appVersionDao()
    private val json = Json { ignoreUnknownKeys = true }

    fun observe(): Flow<AppVersionEntity?> = dao.observe()

    suspend fun snapshot(): AppVersionEntity? = dao.get()

    suspend fun recordCurrent(name: String, code: Int) {
        val existing = dao.get()
        val row = AppVersionEntity(
            id = 1,
            currentVersionName = name,
            currentVersionCode = code,
            latestVersionName = existing?.latestVersionName,
            latestVersionCode = existing?.latestVersionCode,
            releaseNotes = existing?.releaseNotes,
            linksJson = existing?.linksJson,
            checkedAtMs = existing?.checkedAtMs ?: 0L,
        )
        dao.upsert(row)
    }

    suspend fun recordLatest(info: RemoteUpdateInfo, atMs: Long) {
        val existing = dao.get()
        val linksJson = json.encodeToString(info.links)
        val row = AppVersionEntity(
            id = 1,
            currentVersionName = existing?.currentVersionName ?: "",
            currentVersionCode = existing?.currentVersionCode ?: 0,
            latestVersionName = info.versionName,
            latestVersionCode = info.versionCode.takeIf { it > 0 },
            releaseNotes = info.body,
            linksJson = linksJson,
            checkedAtMs = atMs,
        )
        dao.upsert(row)
    }

    suspend fun markUpToDate(atMs: Long) {
        val existing = dao.get() ?: return
        val row = existing.copy(
            latestVersionName = null,
            latestVersionCode = null,
            releaseNotes = null,
            linksJson = null,
            checkedAtMs = atMs,
        )
        dao.upsert(row)
    }
}
