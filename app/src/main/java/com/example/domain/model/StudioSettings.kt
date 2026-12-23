package com.example.domain.model

enum class AppThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

enum class AppLanguage {
    PERSIAN,
    ENGLISH
}

enum class AutoBackupSchedule {
    OFF,
    DAILY,
    WEEKLY,
    MONTHLY
}

data class StudioSettings(
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val language: AppLanguage = AppLanguage.PERSIAN,
    val customRegistryUrl: String = "",
    val autoBackupSchedule: AutoBackupSchedule = AutoBackupSchedule.OFF,
    val lastBackupMillis: Long = 0L
)
