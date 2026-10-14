package dev.fianko.expirysnap.ui.settings

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opens Settings from Home and goes back. Read-only: it changes no preference, so it doesn't
 * disturb the reminder settings saved on the device.
 */
@RunWith(AndroidJUnit4::class)
class SettingsFlowDeviceTest {

  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  private fun waitFor(timeoutMs: Long = 10_000, node: () -> SemanticsNodeInteraction) {
    compose.waitUntil(timeoutMs) { runCatching { node().assertExists() }.isSuccess }
  }

  private fun settingsButton() = compose.onAllNodes(hasContentDescription("Settings.", substring = true)).onFirst()

  @Test
  fun settingsOpensFromHome_showsReminderControls_andBackReturnsHome() {
    waitFor { settingsButton() }
    settingsButton().performClick()

    waitFor { compose.onNode(hasText("Expiry reminders")) }
    compose.onNode(hasText("Expiry reminders")).assertIsDisplayed()
    for (label in listOf("7 days before", "3 days before", "1 day before", "On the recorded date")) {
      compose.onNode(hasText(label)).performScrollTo().assertIsDisplayed()
    }
    compose.onNode(hasText("Notification permission")).performScrollTo().assertIsDisplayed()
    compose.onNode(hasText("Send test notification")).performScrollTo().assertIsDisplayed()
    compose
      .onNode(hasText("Reminders are approximate. Android may delay notifications to conserve battery."))
      .performScrollTo()
      .assertIsDisplayed()

    compose.onNode(hasContentDescription("Back")).performClick()
    waitFor { settingsButton() }
    settingsButton().assertIsDisplayed()
  }
}
