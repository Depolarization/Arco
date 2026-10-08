// 用户设置的持久层（T9 §7）：与窗口偏好解耦，便于后续设置项扩展。
// 🔴 只存「用户选了什么」，派生计算一律交给上游纯函数；本文件不碰 Room / 时间口径。
package com.gimw.arco.data.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 天的分界默认值（D12：原神换日时间 4 点）；全工程引用此常量，禁止各处再写字面量 4。 */
const val DEFAULT_BOUNDARY_HOUR = 4

private val Context.settingsDataStore by preferencesDataStore(name = "arco_settings.preferences_pb")

class SettingsPreferences(context: Context) {

    private val store = context.applicationContext.settingsDataStore

    /** 天分界小时（0 或 4）；键缺失 ⇒ 默认 [DEFAULT_BOUNDARY_HOUR]。 */
    val dayBoundaryHour: Flow<Int> = store.data.map { prefs ->
        prefs[Keys.DAY_BOUNDARY_HOUR] ?: DEFAULT_BOUNDARY_HOUR
    }

    suspend fun setDayBoundaryHour(hour: Int) {
        store.edit { prefs -> prefs[Keys.DAY_BOUNDARY_HOUR] = hour }
    }
}

private object Keys {
    val DAY_BOUNDARY_HOUR = intPreferencesKey("day_boundary_hour")
}
