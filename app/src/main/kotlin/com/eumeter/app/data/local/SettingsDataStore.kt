package com.eumeter.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "eumeter_settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val pulseGraceKey = intPreferencesKey("pulse_grace_minutes")

    val pulseGraceMinutes: Flow<Int> = context.dataStore.data
        .map { prefs -> prefs[pulseGraceKey] ?: 5 }

    suspend fun setPulseGraceMinutes(minutes: Int) {
        context.dataStore.edit { it[pulseGraceKey] = minutes }
    }
}
