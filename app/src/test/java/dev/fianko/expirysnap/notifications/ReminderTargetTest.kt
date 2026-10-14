package dev.fianko.expirysnap.notifications

import android.content.Intent
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ReminderTargetTest {

  private fun target(uri: String?) = reminderTargetFrom(Intent(Intent.ACTION_VIEW).apply { uri?.let { data = Uri.parse(it) } })

  @Test
  fun parsesItemAndListTargets() {
    assertEquals(ReminderTarget.Item(7), target("expirysnap://reminders/items/7"))
    assertEquals(ReminderTarget.ItemList, target("expirysnap://reminders/items"))
  }

  @Test
  fun ignoresLauncherAndMalformedIntents() {
    assertNull(reminderTargetFrom(null))
    assertNull(target(null))
    assertNull(target("expirysnap://reminders/items/abc"))
    assertNull(target("expirysnap://reminders/items/0"))
    assertNull(target("expirysnap://reminders/items/-3"))
    assertNull(target("expirysnap://reminders/items/1/extra"))
    assertNull(target("expirysnap://other/items/1"))
    assertNull(target("https://reminders/items/1"))
  }
}
