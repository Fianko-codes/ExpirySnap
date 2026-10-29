package dev.fianko.expirysnap.data.reminder

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.fianko.expirysnap.domain.reminder.DEFAULT_REMINDER_THRESHOLDS
import dev.fianko.expirysnap.domain.reminder.ReminderSettings
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Global reminder preferences, stored on the device only. */
interface ReminderSettingsRepository {
  val settings: Flow<ReminderSettings>

  suspend fun setEnabled(enabled: Boolean)

  suspend fun setThresholdEnabled(threshold: ReminderThreshold, enabled: Boolean)
}

class DataStoreReminderSettingsRepository(private val dataStore: DataStore<Preferences>) : ReminderSettingsRepository {
  // An unreadable file reads as defaults, which keeps reminders off rather than crashing.
  private val preferences: Flow<Preferences> =
    dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }

  override val settings: Flow<ReminderSettings> = preferences.map { it.toSettings() }.distinctUntilChanged()

  override suspend fun setEnabled(enabled: Boolean) {
    dataStore.edit { it[ENABLED] = enabled }
  }

  override suspend fun setThresholdEnabled(threshold: ReminderThreshold, enabled: Boolean) {
    dataStore.edit { prefs ->
      val current = prefs.toSettings().thresholds
      prefs[THRESHOLDS] = (if (enabled) current + threshold else current - threshold).mapTo(mutableSetOf()) { it.name }
    }
  }

  private fun Preferences.toSettings(): ReminderSettings =
    ReminderSettings(
      enabled = this[ENABLED] ?: false,
      // An absent key means "never customized"; an empty set is a deliberate choice of none.
      // Unknown names (from a newer app version) are ignored.
      thresholds =
        this[THRESHOLDS]?.mapNotNullTo(mutableSetOf()) { name -> ReminderThreshold.entries.firstOrNull { it.name == name } }
          ?: DEFAULT_REMINDER_THRESHOLDS,
    )

  companion object {
    private const val FILE_NAME = "reminder_settings"
    private val ENABLED = booleanPreferencesKey("reminders_enabled")
    private val THRESHOLDS = stringSetPreferencesKey("reminder_thresholds")

    /**
     * Earlier builds stored "the permission prompt was shown" here. That file could be
     * restored onto another device, where the flag was wrong; the fact now lives in
     * [PermissionRequestHistory], in no-backup storage, so the old key is removed.
     */
    private val LEGACY_PROMPT_SHOWN = booleanPreferencesKey("notification_prompt_shown")

    internal val RemoveLegacyPromptFlag =
      object : DataMigration<Preferences> {
        override suspend fun shouldMigrate(currentData: Preferences) = LEGACY_PROMPT_SHOWN in currentData

        override suspend fun migrate(currentData: Preferences): Preferences =
          currentData.toMutablePreferences().apply { remove(LEGACY_PROMPT_SHOWN) }.toPreferences()

        override suspend fun cleanUp() = Unit
      }

    /** Creates the app's single settings store. Call once per process. */
    fun create(context: Context): DataStoreReminderSettingsRepository =
      DataStoreReminderSettingsRepository(
        PreferenceDataStoreFactory.create(
          corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
          migrations = listOf(RemoveLegacyPromptFlag),
          produceFile = { context.applicationContext.preferencesDataStoreFile(FILE_NAME) },
        )
      )
  }
}
