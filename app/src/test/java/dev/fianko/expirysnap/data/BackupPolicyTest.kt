package dev.fianko.expirysnap.data

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.MainActivity
import dev.fianko.expirysnap.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * The app's data must stay on the device: no cloud backup and no device-to-device transfer, on every
 * supported Android version. These tests read the configuration the app actually ships with.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BackupPolicyTest {

  private val context: Context = ApplicationProvider.getApplicationContext()

  /** Every domain Android's backup rules can name; each must be excluded. */
  private val allDomains =
    setOf("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref")

  /** Reads `<section>` → (element, domain, path) rules from an XML resource. */
  private fun rules(xmlRes: Int): Map<String, List<Triple<String, String, String>>> {
    val parser = context.resources.getXml(xmlRes)
    val result = linkedMapOf<String, MutableList<Triple<String, String, String>>>()
    var section = ""
    while (parser.next() != XmlPullParser.END_DOCUMENT) {
      if (parser.eventType != XmlPullParser.START_TAG) continue
      when (parser.name) {
        "include", "exclude" ->
          result.getOrPut(section) { mutableListOf() } += Triple(parser.name, parser.getAttributeValue(null, "domain"), parser.getAttributeValue(null, "path"))
        else -> section = parser.name
      }
    }
    return result
  }

  private fun assertExcludesEverything(rules: List<Triple<String, String, String>>?) {
    requireNotNull(rules)
    // An <include> would switch to backing up only what it names; there must be none.
    assertTrue(rules.none { it.first == "include" })
    assertEquals(allDomains, rules.filter { it.first == "exclude" && it.third == "." }.map { it.second }.toSet())
  }

  @Test
  fun backupIsDisabled() {
    assertEquals(0, context.applicationInfo.flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
  }

  @Test
  fun android12Rules_excludeAllDataFromCloudBackupAndDeviceTransfer() {
    val rules = rules(R.xml.data_extraction_rules)
    assertEquals(setOf("cloud-backup", "device-transfer"), rules.keys)
    assertExcludesEverything(rules["cloud-backup"])
    assertExcludesEverything(rules["device-transfer"])
  }

  @Test
  fun android11AndLowerRules_excludeAllData() {
    val rules = rules(R.xml.backup_rules)
    assertExcludesEverything(rules["full-backup-content"])
  }

  /** The rules only apply if the manifest points at them. */
  @Test
  fun manifestReferencesBothRuleFiles() {
    val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(File("src/main/AndroidManifest.xml"))
    val application = manifest.getElementsByTagName("application").item(0) as org.w3c.dom.Element
    val android = "http://schemas.android.com/apk/res/android"
    assertEquals("false", application.getAttributeNS(android, "allowBackup"))
    assertEquals("@xml/data_extraction_rules", application.getAttributeNS(android, "dataExtractionRules"))
    assertEquals("@xml/backup_rules", application.getAttributeNS(android, "fullBackupContent"))
  }

  /** Where the app keeps its data today; all of it falls under the excluded domains. */
  @Test
  fun everyAppDataLocation_isCoveredByAnExcludedDomain() {
    val dataDir = context.applicationInfo.dataDir.let(::File).canonicalFile
    val locations =
      listOf(
        context.getDatabasePath("expirysnap.db"), // food items and reminder history
        File(context.filesDir, "datastore/reminder_settings.preferences_pb"), // reminder settings
        context.getDatabasePath("com.google.android.datatransport.events"), // ML Kit diagnostics queue
      )
    for (file in locations) assertTrue(file.canonicalPath, file.canonicalFile.startsWith(dataDir))
  }

  @Test
  fun mainActivity_isSingleTop_soReminderTapsNeverStackDuplicates() {
    val info = context.packageManager.getActivityInfo(ComponentName(context, MainActivity::class.java), 0)
    assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, info.launchMode)
  }

  /** No network, storage, location or other unexpected permission may slip in through a library. */
  @Test
  fun mergedManifest_requestsOnlyExpectedPermissions() {
    @Suppress("DEPRECATION")
    val requested = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
    assertEquals(
      setOf(
        "android.permission.CAMERA",
        "android.permission.POST_NOTIFICATIONS",
        // WorkManager: keeps the reminder schedule across restarts.
        "android.permission.WAKE_LOCK",
        "android.permission.RECEIVE_BOOT_COMPLETED",
        // AndroidX Core: protects the app's own non-exported dynamic receivers (signature-level).
        "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
      ),
      requested,
    )
  }
}
