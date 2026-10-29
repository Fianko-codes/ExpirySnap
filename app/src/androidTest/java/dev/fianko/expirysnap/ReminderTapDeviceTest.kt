package dev.fianko.expirysnap

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Taps on reminder notifications, using the same intent a notification carries. Read-only: the
 * item id used never exists, so nothing saved on the device is read or changed.
 */
@RunWith(AndroidJUnit4::class)
class ReminderTapDeviceTest {
  @get:Rule val compose = createEmptyComposeRule()

  private val context: Context = ApplicationProvider.getApplicationContext()

  /** What tapping a reminder for an item that no longer exists sends. */
  private fun missingItemIntent(): Intent =
    Intent(context, MainActivity::class.java)
      .setAction(Intent.ACTION_VIEW)
      .setData(Uri.parse("expirysnap://reminders/items/$MISSING_ITEM_ID"))

  private fun waitFor(timeoutMs: Long = 10_000, node: () -> SemanticsNodeInteraction) {
    compose.waitUntil(timeoutMs) { runCatching { node().assertExists() }.isSuccess }
  }

  private fun homeIsShowing() = compose.onAllNodes(hasContentDescription("Settings.", substring = true)).onFirst()

  private fun resumedActivities(): List<Activity> {
    var activities: List<Activity> = emptyList()
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
      activities = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList()
    }
    return activities
  }

  @Test
  fun reminderForADeletedItem_explainsIt_andGoesBackToTheList() {
    ActivityScenario.launch<MainActivity>(missingItemIntent()).use {
      waitFor { compose.onNode(hasText("This item no longer exists")) }
      compose.onNode(hasText("It may have been deleted. Go back to see your saved items.")).assertIsDisplayed()

      compose.onNode(hasText("Go back")).performClick()
      waitFor { homeIsShowing() }
      homeIsShowing().assertIsDisplayed()
    }
  }

  @Test
  fun reminderTappedWhileTheAppIsOpen_reusesTheSameActivity() {
    ActivityScenario.launch(MainActivity::class.java).use {
      waitFor { homeIsShowing() }
      val before = resumedActivities().single()

      // A notification's PendingIntent uses these flags.
      context.startActivity(
        missingItemIntent().addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
      )
      waitFor { compose.onNode(hasText("This item no longer exists")) }

      val after = resumedActivities()
      assertEquals(1, after.size)
      assertSame(before, after.single())
    }
  }

  private companion object {
    const val MISSING_ITEM_ID = Long.MAX_VALUE
  }
}
