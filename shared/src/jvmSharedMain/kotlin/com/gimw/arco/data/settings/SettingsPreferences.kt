// 用户设置的持久层（T9 §7）：与窗口偏好解耦，便于后续设置项扩展。
// 🔴 只存「用户选了什么」，派生计算一律交给上游纯函数；本文件不碰 Room / 时间口径。
package com.gimw.arco.data.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import com.gimw.arco.domain.sync.CloudSyncInterval
import com.gimw.arco.platform.ArcoDataStores
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 天的分界默认值（D12：原神换日时间 4 点）；全工程引用此常量，禁止各处再写字面量 4。 */
const val DEFAULT_BOUNDARY_HOUR = 4

/** R-06：「忽略完成对局」默认打开——只影响可见性，本地/云端照常存储、照常上传。 */
const val DEFAULT_IGNORE_FINISHED = true

/** 云端同步间隔默认档（用户裁决：7 天）；0 = 永不。判定逻辑见 [shouldSyncCloud]。 */
const val DEFAULT_CLOUD_SYNC_INTERVAL_DAYS = CloudSyncInterval.DEFAULT

class SettingsPreferences internal constructor() {

    private val store = ArcoDataStores.settings

    /** 天分界小时（0 或 4）；键缺失 ⇒ 默认 [DEFAULT_BOUNDARY_HOUR]。 */
    val dayBoundaryHour: Flow<Int> = store.data.map { prefs ->
        prefs[Keys.DAY_BOUNDARY_HOUR] ?: DEFAULT_BOUNDARY_HOUR
    }

    suspend fun setDayBoundaryHour(hour: Int) {
        store.edit { prefs -> prefs[Keys.DAY_BOUNDARY_HOUR] = hour }
    }

    /** 是否忽略完成对局（R-06）；键缺失 ⇒ 默认 [DEFAULT_IGNORE_FINISHED]。纯可见性开关，不碰数据链路。 */
    val ignoreFinished: Flow<Boolean> = store.data.map { prefs ->
        prefs[Keys.IGNORE_FINISHED] ?: DEFAULT_IGNORE_FINISHED
    }

    suspend fun setIgnoreFinished(value: Boolean) {
        store.edit { prefs -> prefs[Keys.IGNORE_FINISHED] = value }
    }

    /**
     * 云端同步间隔（天）：3 / 7 / 20 / 0（永不，[CloudSyncInterval.NEVER]）。
     * 键缺失 ⇒ 默认 [DEFAULT_CLOUD_SYNC_INTERVAL_DAYS]。
     *
     * 🔴 这是「云是否启用」的**运行期**判据，取代原先编译期看盐的写法；
     * 只影响云端这一层，米哈游网关拉战绩不受它控制（两层拆分见 [shouldSyncCloud]）。
     */
    val cloudSyncIntervalDays: Flow<Int> = store.data.map { prefs ->
        prefs[Keys.CLOUD_SYNC_INTERVAL_DAYS] ?: DEFAULT_CLOUD_SYNC_INTERVAL_DAYS
    }

    suspend fun setCloudSyncIntervalDays(days: Int) {
        store.edit { prefs -> prefs[Keys.CLOUD_SYNC_INTERVAL_DAYS] = days }
    }

    /**
     * 该账号上次**云端**同步成功的墙钟；null = 从未同步过。
     *
     * 🔴 按 gameUid 分键：多账号各自计时，切号不会互相"蹭"掉彼此的到期窗口。
     */
    fun lastCloudSyncAtMs(gameUid: String): Flow<Long?> = store.data.map { prefs ->
        prefs[Keys.cloudSyncAt(gameUid)]
    }

    suspend fun setLastCloudSyncAtMs(gameUid: String, atMs: Long) {
        store.edit { prefs -> prefs[Keys.cloudSyncAt(gameUid)] = atMs }
    }
}

private object Keys {
    val DAY_BOUNDARY_HOUR = intPreferencesKey("day_boundary_hour")
    val IGNORE_FINISHED = booleanPreferencesKey("ignore_finished")
    val CLOUD_SYNC_INTERVAL_DAYS = intPreferencesKey("cloud_sync_interval_days")

    /** 动态键：每个 gameUid 一条上次云端同步时刻。 */
    fun cloudSyncAt(gameUid: String) = longPreferencesKey("cloud_sync_at_$gameUid")
}

/**
 * 🔴 W5b：`Any?` 容错工厂（照 `ArcoDatabase.getInstance` 先例，语义同 [com.gimw.arco.data.window.WindowPreferences]）：
 * androidMain actual 传 Context 就用它、传平台无关句柄则回退已装 application Context；desktopMain actual 忽略参数。
 */
expect fun SettingsPreferences(context: Any? = null): SettingsPreferences
