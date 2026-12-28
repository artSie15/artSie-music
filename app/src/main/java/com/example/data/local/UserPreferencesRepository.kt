package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.artSongDataStore: DataStore<Preferences> by preferencesDataStore(name = "artsong_prefs")

class UserPreferencesRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefsKey = stringPreferencesKey("user_preferences_json")
    private val volumeCap100MigratedKey = booleanPreferencesKey("volume_cap_100_migrated_v1")
    private val deepSpaceDefaultMigratedKey = booleanPreferencesKey("deep_space_default_migrated_v1")
    private val systemEqDefaultMigratedKey = booleanPreferencesKey("system_eq_default_migrated_v1")
    private val defaultSkinMigratedKey = booleanPreferencesKey("default_skin_migrated_v1")

    private fun applyMigrations(prefs: Preferences, decoded: UserPreferences): UserPreferences {
        var result = decoded
        if (prefs[volumeCap100MigratedKey] != true && result.safeVolumeCapPercent == 85) {
            result = result.copy(safeVolumeCapPercent = 100)
        }
        if (prefs[deepSpaceDefaultMigratedKey] != true && result.themeMode == com.example.data.model.ThemeMode.LIGHT) {
            result = result.copy(themeMode = com.example.data.model.ThemeMode.DEEP_SPACE)
        }
        if (prefs[systemEqDefaultMigratedKey] != true && !result.useSystemEqualizer) {
            result = result.copy(useSystemEqualizer = true)
        }
        if (prefs[defaultSkinMigratedKey] != true && result.nowPlayingSkin == com.example.data.model.NowPlayingSkin.VINYL) {
            result = result.copy(nowPlayingSkin = com.example.data.model.NowPlayingSkin.DEFAULT)
        }
        return result
    }

    val preferencesFlow: Flow<UserPreferences> = context.artSongDataStore.data.map { prefs ->
        val raw = prefs[prefsKey]
        val base = if (raw.isNullOrBlank()) {
            UserPreferences()
        } else {
            runCatching { json.decodeFromString<UserPreferences>(raw) }.getOrDefault(UserPreferences())
        }
        applyMigrations(prefs, base)
    }

    suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        context.artSongDataStore.edit { prefs ->
            val decoded = prefs[prefsKey]?.let {
                runCatching { json.decodeFromString<UserPreferences>(it) }.getOrNull()
            } ?: UserPreferences()
            val current = applyMigrations(prefs, decoded)
            val updated = transform(current)
            prefs[prefsKey] = json.encodeToString(updated)
            prefs[volumeCap100MigratedKey] = true
            prefs[deepSpaceDefaultMigratedKey] = true
            prefs[systemEqDefaultMigratedKey] = true
            prefs[defaultSkinMigratedKey] = true
        }
    }

    suspend fun replace(newPreferences: UserPreferences) {
        context.artSongDataStore.edit { prefs ->
            prefs[prefsKey] = json.encodeToString(newPreferences)
            prefs[volumeCap100MigratedKey] = true
            prefs[deepSpaceDefaultMigratedKey] = true
            prefs[systemEqDefaultMigratedKey] = true
            prefs[defaultSkinMigratedKey] = true
        }
    }
}
