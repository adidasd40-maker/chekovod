package ru.bereza.chekovod.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "chekovod_settings")

enum class ThemeMode(val title: String) {
    SYSTEM("Как в системе"),
    LIGHT("Светлая"),
    DARK("Тёмная")
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** Динамический цвет Material You на Android 12+. */
    val dynamicColor: Boolean = true,
    val onboarded: Boolean = false,
    /**
     * Рекламные карточки в лентах. Сейчас — пробные заглушки: ни сети,
     * ни сторонних SDK. Переключатель нужен, чтобы показ можно было
     * выключить и вернуть приложение к прежнему виду.
     */
    val adsEnabled: Boolean = true,
    /** Токен Яндекс Диска для резервных копий. Пусто — не подключён. */
    val diskToken: String = "",
    /** Когда последний раз отправляли копию на Диск. */
    val diskLastBackupAt: Long = 0L,
    /** Токен Яндекса с правом mail:imap_ro. Пусто — почта не подключена. */
    val mailToken: String = "",
    /** Адрес ящика, к которому подключились. */
    val mailLogin: String = "",
    /** Когда последний раз сканировали почту. */
    val mailLastScanAt: Long = 0L,
    /**
     * Пароль приложения Яндекса. Альтернатива OAuth: работает там,
     * где токен по каким-то причинам не принимается.
     */
    val mailPassword: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val themeMode = stringPreferencesKey("theme_mode")
        val dynamicColor = booleanPreferencesKey("dynamic_color")
        val onboarded = booleanPreferencesKey("onboarded")
        val adsEnabled = booleanPreferencesKey("ads_enabled")
        val diskToken = stringPreferencesKey("disk_token")
        val diskLastBackupAt = longPreferencesKey("disk_last_backup_at")
        val mailToken = stringPreferencesKey("mail_token")
        val mailLogin = stringPreferencesKey("mail_login")
        val mailLastScanAt = longPreferencesKey("mail_last_scan_at")
        val mailPassword = stringPreferencesKey("mail_password")
    }

    val settings: Flow<AppSettings> = context.settingsStore.data.map { p ->
        AppSettings(
            themeMode = runCatching { ThemeMode.valueOf(p[Keys.themeMode] ?: "SYSTEM") }
                .getOrDefault(ThemeMode.SYSTEM),
            dynamicColor = p[Keys.dynamicColor] ?: true,
            onboarded = p[Keys.onboarded] ?: false,
            adsEnabled = p[Keys.adsEnabled] ?: true,
            diskToken = p[Keys.diskToken].orEmpty(),
            diskLastBackupAt = p[Keys.diskLastBackupAt] ?: 0L,
            mailToken = p[Keys.mailToken].orEmpty(),
            mailLogin = p[Keys.mailLogin].orEmpty(),
            mailLastScanAt = p[Keys.mailLastScanAt] ?: 0L,
            mailPassword = p[Keys.mailPassword].orEmpty()
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) = edit { it[Keys.themeMode] = mode.name }

    suspend fun setDynamicColor(value: Boolean) = edit { it[Keys.dynamicColor] = value }

    suspend fun setOnboarded(value: Boolean) = edit { it[Keys.onboarded] = value }

    suspend fun setAdsEnabled(value: Boolean) = edit { it[Keys.adsEnabled] = value }

    suspend fun setDiskToken(value: String) = edit { it[Keys.diskToken] = value }

    suspend fun setDiskLastBackupAt(value: Long) = edit { it[Keys.diskLastBackupAt] = value }

    suspend fun setMailToken(value: String) = edit { it[Keys.mailToken] = value }

    suspend fun setMailLogin(value: String) = edit { it[Keys.mailLogin] = value }

    suspend fun setMailLastScanAt(value: Long) = edit { it[Keys.mailLastScanAt] = value }

    suspend fun setMailPassword(value: String) = edit { it[Keys.mailPassword] = value }

    /** Отключение почты: стираем токен и адрес. */
    suspend fun disconnectMail() = edit {
        it.remove(Keys.mailToken)
        it.remove(Keys.mailLogin)
        it.remove(Keys.mailPassword)
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.settingsStore.edit { block(it) }
    }
}
