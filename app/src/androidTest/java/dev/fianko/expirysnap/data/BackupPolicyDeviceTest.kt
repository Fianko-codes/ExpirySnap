package dev.fianko.expirysnap.data

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.data.reminder.DataStorePermissionRequestHistory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** The installed app's backup configuration, as the device's package manager reports it. Read-only. */
@RunWith(AndroidJUnit4::class)
class BackupPolicyDeviceTest {
  private val context: Context = ApplicationProvider.getApplicationContext()

  @Test
  fun installedAppHasBackupDisabled() {
    assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
  }

  @Test
  fun permissionPromptHistory_livesInNoBackupStorage() {
    assertEquals(context.noBackupFilesDir.canonicalFile, DataStorePermissionRequestHistory.file(context).parentFile!!.canonicalFile)
  }
}
