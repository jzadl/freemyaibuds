package io.github.jzadl.betterglasses.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.jzadl.betterglasses.domain.AppSettings
import io.github.jzadl.betterglasses.domain.StreamQuality
import io.github.jzadl.betterglasses.domain.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val lastAddress = stringPreferencesKey("last_address")
        val lastName = stringPreferencesKey("last_name")
        val quality = stringPreferencesKey("stream_quality")
        val onboarding = booleanPreferencesKey("onboarding_done")
        val experimental = booleanPreferencesKey("accepted_experimental")
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val syncIntervalMinutes = intPreferencesKey("media_sync_interval_minutes")
        val deleteAfterSync = booleanPreferencesKey("delete_after_sync")
        val lastSyncAt = longPreferencesKey("last_sync_at")
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data
        .catch { error ->
            if (error is IOException) emit(androidx.datastore.preferences.core.emptyPreferences())
            else throw error
        }
        .map { preferences ->
            AppSettings(
                lastAddress = preferences[Keys.lastAddress],
                lastName = preferences[Keys.lastName],
                quality = preferences[Keys.quality]
                    ?.let { name -> StreamQuality.entries.firstOrNull { it.name == name } }
                    ?: StreamQuality.BALANCED,
                onboardingDone = preferences[Keys.onboarding] ?: false,
                acceptedExperimental = preferences[Keys.experimental] ?: false,
                themeMode = preferences[Keys.themeMode]
                    ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
                    ?: ThemeMode.SYSTEM,
                dynamicColor = preferences[Keys.dynamicColor] ?: true,
                mediaSyncIntervalMinutes = preferences[Keys.syncIntervalMinutes] ?: 0,
                deleteAfterSync = preferences[Keys.deleteAfterSync] ?: true,
                lastSyncAt = preferences[Keys.lastSyncAt] ?: 0L,
            )
        }

    suspend fun rememberDevice(address: String, name: String?) {
        context.settingsDataStore.edit { preferences ->
            preferences[Keys.lastAddress] = address
            if (name.isNullOrBlank()) preferences.remove(Keys.lastName) else preferences[Keys.lastName] = name
        }
    }

    suspend fun forgetDevice() {
        context.settingsDataStore.edit { preferences ->
            preferences.remove(Keys.lastAddress)
            preferences.remove(Keys.lastName)
        }
    }

    suspend fun setQuality(quality: StreamQuality) {
        context.settingsDataStore.edit { it[Keys.quality] = quality.name }
    }

    suspend fun setOnboardingDone() {
        context.settingsDataStore.edit { it[Keys.onboarding] = true }
    }

    suspend fun setExperimentalAccepted() {
        context.settingsDataStore.edit { it[Keys.experimental] = true }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.settingsDataStore.edit { it[Keys.themeMode] = mode.name }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.dynamicColor] = enabled }
    }

    suspend fun setMediaSyncInterval(minutes: Int) {
        context.settingsDataStore.edit { it[Keys.syncIntervalMinutes] = minutes.coerceAtLeast(0) }
    }

    suspend fun setDeleteAfterSync(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.deleteAfterSync] = enabled }
    }

    suspend fun setLastSyncAt(epochMillis: Long) {
        context.settingsDataStore.edit { it[Keys.lastSyncAt] = epochMillis }
    }

    suspend fun resetOnboarding() {
        context.settingsDataStore.edit {
            it[Keys.onboarding] = false
            it.remove(Keys.experimental)
        }
    }
}
