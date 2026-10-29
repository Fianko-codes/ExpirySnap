package dev.fianko.expirysnap.data.reminder

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class PermissionRequestHistoryTest {

  private val context: Context = ApplicationProvider.getApplicationContext()

  private suspend fun <T> withHistory(file: File, block: suspend (DataStorePermissionRequestHistory) -> T): T {
    val job = SupervisorJob()
    val dataStore = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job), produceFile = { file })
    return try {
      block(DataStorePermissionRequestHistory(dataStore))
    } finally {
      job.cancelAndJoin()
    }
  }

  @Test
  fun storedInNoBackupFiles_whichAndroidNeverBacksUpOrTransfers() {
    val file = DataStorePermissionRequestHistory.file(context)
    assertEquals(context.noBackupFilesDir.canonicalFile, file.parentFile!!.canonicalFile)
  }

  @Test
  fun record_survivesRestart_andClears() = runTest {
    val file = File(context.noBackupFilesDir, "history-test.preferences_pb").apply { delete() }
    withHistory(file) { assertNull(it.blockedOnSdk.first()) }
    withHistory(file) { it.recordBlocked(35) }
    withHistory(file) {
      assertEquals(35, it.blockedOnSdk.first())
      it.clear()
    }
    withHistory(file) { assertNull(it.blockedOnSdk.first()) }
    file.delete()
  }
}
