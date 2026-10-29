package dev.fianko.expirysnap.data.reminder

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.fianko.expirysnap.domain.reminder.DEFAULT_REMINDER_THRESHOLDS
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReminderSettingsRepositoryTest {

  @get:Rule val folder = TemporaryFolder()

  private val file: File by lazy { File(folder.root, "reminder_settings.preferences_pb") }

  /** Opens the store, runs [block], then shuts the store down as a process exit would. */
  private suspend fun <T> withStore(block: suspend (DataStoreReminderSettingsRepository) -> T): T {
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job), produceFile = { file })
    return try {
      block(DataStoreReminderSettingsRepository(dataStore))
    } finally {
      job.cancelAndJoin()
    }
  }

  @Test
  fun defaults_areDisabledWithThreeAndOneDay() = runTest {
    withStore { repo ->
      val settings = repo.settings.first()
      assertFalse(settings.enabled)
      assertEquals(DEFAULT_REMINDER_THRESHOLDS, settings.thresholds)
    }
  }

  @Test
  fun preferences_surviveRestart() = runTest {
    withStore { repo ->
      repo.setEnabled(true)
      repo.setThresholdEnabled(ReminderThreshold.SEVEN_DAYS, true)
      repo.setThresholdEnabled(ReminderThreshold.THREE_DAYS, false)
    }
    withStore { repo ->
      val settings = repo.settings.first()
      assertTrue(settings.enabled)
      assertEquals(setOf(ReminderThreshold.SEVEN_DAYS, ReminderThreshold.ONE_DAY), settings.thresholds)
    }
  }

  @Test
  fun disabling_keepsChosenThresholds() = runTest {
    withStore { repo ->
      repo.setEnabled(true)
      repo.setThresholdEnabled(ReminderThreshold.ON_DATE, true)
      repo.setEnabled(false)
      val settings = repo.settings.first()
      assertFalse(settings.enabled)
      assertTrue(ReminderThreshold.ON_DATE in settings.thresholds)
    }
  }

  @Test
  fun clearingEveryThreshold_isKeptAsEmptyNotDefaults() = runTest {
    withStore { repo ->
      ReminderThreshold.entries.forEach { repo.setThresholdEnabled(it, false) }
    }
    withStore { repo -> assertEquals(emptySet<ReminderThreshold>(), repo.settings.first().thresholds) }
  }

  @Test
  fun unknownThresholdNames_areIgnored() = runTest {
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job), produceFile = { file })
    try {
      dataStore.edit { it[stringSetPreferencesKey("reminder_thresholds")] = setOf("ONE_DAY", "FORTNIGHT") }
      assertEquals(setOf(ReminderThreshold.ONE_DAY), DataStoreReminderSettingsRepository(dataStore).settings.first().thresholds)
    } finally {
      job.cancelAndJoin()
    }
  }

  /** An earlier build's settings file, as it may also arrive through a backup restore. */
  @Test
  fun legacyPromptFlag_isRemoved_andUserSettingsAreKept() = runTest {
    val legacyFlag = booleanPreferencesKey("notification_prompt_shown")
    val oldJob = SupervisorJob()
    val oldStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + oldJob), produceFile = { file })
    try {
      oldStore.edit {
        it[booleanPreferencesKey("reminders_enabled")] = true
        it[stringSetPreferencesKey("reminder_thresholds")] = setOf("SEVEN_DAYS")
        it[legacyFlag] = true
      }
    } finally {
      oldJob.cancelAndJoin()
    }

    val job = SupervisorJob()
    val migrated =
      PreferenceDataStoreFactory.create(
        migrations = listOf(DataStoreReminderSettingsRepository.RemoveLegacyPromptFlag),
        scope = CoroutineScope(Dispatchers.IO + job),
        produceFile = { file },
      )
    try {
      val settings = DataStoreReminderSettingsRepository(migrated).settings.first()
      assertTrue(settings.enabled)
      assertEquals(setOf(ReminderThreshold.SEVEN_DAYS), settings.thresholds)
      assertFalse(legacyFlag in migrated.data.first())
    } finally {
      job.cancelAndJoin()
    }
  }
}
