package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AppLanguage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "servedesk_prefs")

data class AppSettings(
  val language: AppLanguage = AppLanguage.ENGLISH,
  val kitchenLanguage: AppLanguage = AppLanguage.ENGLISH,
  val darkTheme: Boolean = false,
  val activeRestaurantId: String = "",
  val yellowWarningMinutes: Int = 15,
  val redUrgentMinutes: Int = 25,
  val escalationSeconds: Int = 30,
  val showGroupingSidePanel: Boolean = true,
  val voiceAlertsEnabled: Boolean = true,
  val backgroundAlwaysOn: Boolean = false
)

class SettingsDataStore(private val context: Context) {
  private object Keys {
    val LANGUAGE = stringPreferencesKey("language")
    val KITCHEN_LANGUAGE = stringPreferencesKey("kitchen_language")
    val DARK_THEME = booleanPreferencesKey("dark_theme")
    val ACTIVE_RESTAURANT_ID = stringPreferencesKey("active_restaurant_id")
    val YELLOW_MIN = intPreferencesKey("yellow_warning_min")
    val RED_MIN = intPreferencesKey("red_urgent_min")
    val ESCALATION_SEC = intPreferencesKey("escalation_sec")
    val SHOW_GROUPING = booleanPreferencesKey("show_grouping_panel")
    val VOICE_ALERTS_ENABLED = booleanPreferencesKey("voice_alerts_enabled")
    val BACKGROUND_ALWAYS_ON = booleanPreferencesKey("background_always_on")
  }

  val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
    AppSettings(
      language = AppLanguage.entries.firstOrNull { it.code == prefs[Keys.LANGUAGE] } ?: AppLanguage.ENGLISH,
      kitchenLanguage = AppLanguage.entries.firstOrNull { it.code == prefs[Keys.KITCHEN_LANGUAGE] } ?: AppLanguage.ENGLISH,
      darkTheme = prefs[Keys.DARK_THEME] ?: false,
      activeRestaurantId = prefs[Keys.ACTIVE_RESTAURANT_ID] ?: "",
      yellowWarningMinutes = prefs[Keys.YELLOW_MIN] ?: 15,
      redUrgentMinutes = prefs[Keys.RED_MIN] ?: 25,
      escalationSeconds = prefs[Keys.ESCALATION_SEC] ?: 30,
      showGroupingSidePanel = prefs[Keys.SHOW_GROUPING] ?: true,
      voiceAlertsEnabled = prefs[Keys.VOICE_ALERTS_ENABLED] ?: true,
      backgroundAlwaysOn = prefs[Keys.BACKGROUND_ALWAYS_ON] ?: false
    )
  }

  suspend fun setLanguage(lang: AppLanguage) = context.dataStore.edit { it[Keys.LANGUAGE] = lang.code }
  suspend fun setKitchenLanguage(lang: AppLanguage) = context.dataStore.edit { it[Keys.KITCHEN_LANGUAGE] = lang.code }
  suspend fun setDarkTheme(enabled: Boolean) = context.dataStore.edit { it[Keys.DARK_THEME] = enabled }
  suspend fun setActiveRestaurantId(id: String) = context.dataStore.edit { it[Keys.ACTIVE_RESTAURANT_ID] = id }
  suspend fun setTimers(yellowMin: Int, redMin: Int, escalationSec: Int) = context.dataStore.edit {
    it[Keys.YELLOW_MIN] = yellowMin.coerceIn(5, 60)
    it[Keys.RED_MIN] = redMin.coerceIn(yellowMin + 1, 90)
    it[Keys.ESCALATION_SEC] = escalationSec.coerceIn(10, 180)
  }
  suspend fun setShowGroupingSidePanel(show: Boolean) = context.dataStore.edit { it[Keys.SHOW_GROUPING] = show }
  suspend fun setVoiceAlertsEnabled(enabled: Boolean) = context.dataStore.edit { it[Keys.VOICE_ALERTS_ENABLED] = enabled }
  suspend fun setBackgroundAlwaysOn(enabled: Boolean) = context.dataStore.edit { it[Keys.BACKGROUND_ALWAYS_ON] = enabled }

  suspend fun clearAccountSpecificOnLogout() {
    context.dataStore.edit { prefs ->
      prefs.remove(Keys.ACTIVE_RESTAURANT_ID)
    }
  }
}
