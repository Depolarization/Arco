// DataStore 单例入口（设置 / 窗口 / 自启 / 赛季四张偏好表）：取代原 android 侧的 `preferencesDataStore` 委托。
// 🔴 原委托的语义是「同一 name 全进程只有一个 DataStore 实例」，对同一个文件建第二个实例会抛异常。
//    这里用 object + by lazy 复刻该唯一性：类里各自引用 ArcoDataStores.settings 等，而非自行 create。
// 落点由 PlatformEnv.dataStorePath(name) 给出——android actual 内部复用 `preferencesDataStoreFile(name)`，
// 与老用户盘上既有 pb 文件逐字节同路径，迁移后设置不丢。
package com.gimw.arco.platform

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import java.io.File

internal object ArcoDataStores {

    val settings: DataStore<Preferences> by lazy { create(SETTINGS) }
    val window: DataStore<Preferences> by lazy { create(WINDOW) }
    val autostart: DataStore<Preferences> by lazy { create(AUTOSTART) }
    val season: DataStore<Preferences> by lazy { create(SEASON) }

    private fun create(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { File(ArcoRuntime.platform.dataStorePath(name)) }

    private const val SETTINGS = "arco_settings.preferences_pb"
    private const val WINDOW = "arco_window.preferences_pb"
    private const val AUTOSTART = "arco_autostart.preferences_pb"
    private const val SEASON = "arco_season.preferences_pb"
}
