package com.gimw.arco.data.keepalive

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.autostartDataStore by preferencesDataStore(name = "arco_autostart.preferences_pb")

class AutostartPreference(context: Context) {

    private val store = context.applicationContext.autostartDataStore

    val enabled: Flow<Boolean> = store.data.map { it[KEY] ?: false }

    suspend fun setEnabled(value: Boolean) {
        store.edit { it[KEY] = value }
    }

    private companion object {
        val KEY = booleanPreferencesKey("autostart_enabled")
    }
}
