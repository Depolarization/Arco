package com.gimw.arco.data.keepalive

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import com.gimw.arco.platform.ArcoDataStores
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class AutostartPreference internal constructor() {

    private val store = ArcoDataStores.autostart

    val enabled: Flow<Boolean> = store.data.map { it[KEY] ?: false }

    suspend fun setEnabled(value: Boolean) {
        store.edit { it[KEY] = value }
    }

    private companion object {
        val KEY = booleanPreferencesKey("autostart_enabled")
    }
}
