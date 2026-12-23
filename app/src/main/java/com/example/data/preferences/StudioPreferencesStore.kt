package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AutoBackupSchedule
import com.example.domain.model.StudioSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ai_studio_mobile_settings"
)

class StudioPreferencesStore(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val CUSTOM_REGISTRY_URL = stringPreferencesKey("custom_registry_url")
        val AUTO_BACKUP_SCHEDULE = stringPreferencesKey("auto_backup_schedule")
        val LAST_BACKUP_MILLIS = longPreferencesKey("last_backup_millis")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]
            ?.let { runCatching { AppThemeMode.valueOf(it) }.getOrNull() }
            ?: AppThemeMode.DARK
        val language = prefs[Keys.APP_LANGUAGE]
            ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
            ?: AppLanguage.PERSIAN
        val registryUrl = prefs[Keys.CUSTOM_REGISTRY_URL].orEmpty()
        val schedule = prefs[Keys.AUTO_BACKUP_SCHEDULE]
            ?.let { runCatching { AutoBackupSchedule.valueOf(it) }.getOrNull() }
            ?: AutoBackupSchedule.OFF
        val lastBackup = prefs[Keys.LAST_BACKUP_MILLIS] ?: 0L
        StudioSettings(
            themeMode = theme,
            language = language,
            customRegistryUrl = registryUrl,
            autoBackupSchedule = schedule,
            lastBackupMillis = lastBackup
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.name
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.APP_LANGUAGE] = language.name
        }
    }

    suspend fun setCustomRegistryUrl(url: String) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.CUSTOM_REGISTRY_URL] = url.trim()
        }
    }

    suspend fun setAutoBackupSchedule(schedule: AutoBackupSchedule) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.AUTO_BACKUP_SCHEDULE] = schedule.name
        }
    }

    suspend fun setLastBackupMillis(timestampMillis: Long) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.LAST_BACKUP_MILLIS] = timestampMillis
        }
    }

    suspend fun applyRestoredSettings(settings: StudioSettings) {
        context.studioDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = settings.themeMode.name
            prefs[Keys.APP_LANGUAGE] = settings.language.name
            prefs[Keys.CUSTOM_REGISTRY_URL] = settings.customRegistryUrl.trim()
            prefs[Keys.AUTO_BACKUP_SCHEDULE] = settings.autoBackupSchedule.name
            if (settings.lastBackupMillis > 0L) {
                prefs[Keys.LAST_BACKUP_MILLIS] = settings.lastBackupMillis
            }
        }
    }
}
