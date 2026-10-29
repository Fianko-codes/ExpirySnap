package dev.fianko.expirysnap.data.reminder

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What this device remembers about the notification permission prompt (Android 13+).
 *
 * Android's live permission state always decides whether notifications are allowed. Android does
 * not, however, say whether its prompt can still appear: "never asked" and "denied for good" look
 * the same. The only fact kept here tells them apart: the last prompt on this device ended denied
 * with Android no longer offering to ask, on Android version [blockedOnSdk]. After an OS upgrade
 * the record no longer applies.
 *
 * It lives in no-backup storage, so it is never restored onto another device or into a fresh
 * install, where it would wrongly skip a prompt that can appear.
 */
interface PermissionRequestHistory {
  /** The Android SDK level on which the last prompt ended blocked, or null if it didn't. */
  val blockedOnSdk: Flow<Int?>

  suspend fun recordBlocked(sdkInt: Int)

  suspend fun clear()
}

class DataStorePermissionRequestHistory(private val dataStore: DataStore<Preferences>) : PermissionRequestHistory {
  // An unreadable file reads as "not blocked", so the prompt is tried rather than skipped.
  override val blockedOnSdk: Flow<Int?> =
    dataStore.data.catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }.map { it[BLOCKED_ON_SDK] }.distinctUntilChanged()

  override suspend fun recordBlocked(sdkInt: Int) {
    dataStore.edit { it[BLOCKED_ON_SDK] = sdkInt }
  }

  override suspend fun clear() {
    dataStore.edit { it.remove(BLOCKED_ON_SDK) }
  }

  companion object {
    /** In [Context.getNoBackupFilesDir], which Android always leaves out of backups and transfers. */
    const val FILE_NAME = "notification_permission.preferences_pb"
    private val BLOCKED_ON_SDK = intPreferencesKey("prompt_blocked_on_sdk")

    fun file(context: Context): File = File(context.applicationContext.noBackupFilesDir, FILE_NAME)

    /** Creates the app's single store. Call once per process. */
    fun create(context: Context): DataStorePermissionRequestHistory =
      DataStorePermissionRequestHistory(
        PreferenceDataStoreFactory.create(
          corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
          produceFile = { file(context) },
        )
      )
  }
}
