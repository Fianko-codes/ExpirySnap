package dev.fianko.expirysnap.ui.scanner

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.fianko.expirysnap.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the real scanner on a device with the real camera: open, capture, recognise, and leave.
 * It never saves an item. Whatever the camera happens to see, the flow must end in either the
 * confirmation editor or a problem card with a way to enter the item manually.
 *
 * The permission-denied path needs the system dialog and is tested by hand.
 */
@RunWith(AndroidJUnit4::class)
class ScannerFlowDeviceTest {
  @get:Rule val compose = createAndroidComposeRule<MainActivity>()

  @Before
  fun grantCamera() {
    // Granting (unlike revoking) doesn't restart the app process. Some devices (e.g. Xiaomi without
    // "USB debugging (Security settings)") forbid it, so an existing grant is used when present.
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
      instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.CAMERA)
    }
  }

  private fun waitFor(timeoutMs: Long = 15_000, node: () -> SemanticsNodeInteraction) {
    compose.waitUntil(timeoutMs) { runCatching { node().assertExists() }.isSuccess }
  }

  private fun captureButton() = compose.onNode(hasContentDescription("Capture"))

  private fun openScanner() {
    compose.onAllNodes(hasText("Scan item")).onFirst().performClick()
    // Enabled only once the camera is streaming.
    waitFor { compose.onNode(hasContentDescription("Capture") and isEnabled()) }
  }

  @Test
  fun captureRecognisesAndEndsInConfirmationOrManualFallback() {
    openScanner()
    captureButton().performClick()

    waitFor(timeoutMs = 30_000) {
      compose.onAllNodes(hasText("Confirm item") or hasText("Enter manually")).onFirst()
    }
    val confirmed = runCatching { compose.onNode(hasText("Confirm item")).assertExists() }.isSuccess
    if (!confirmed) {
      compose.onNode(hasText("Enter manually")).performClick()
      waitFor { compose.onNode(hasText("Add item")) }
    }

    // Leaving the editor (scanner was replaced, so back returns home).
    compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    // A prefilled scan asks before discarding; manual entry with no changes just closes.
    runCatching { compose.onNode(hasText("Discard")).assertExists().performClick() }
    waitFor { compose.onAllNodes(hasText("Scan item")).onFirst() }
  }

  @Test
  fun cameraRecoversAfterBackgroundAndForeground() {
    openScanner()
    compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
    compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
    waitFor { compose.onNode(hasContentDescription("Capture") and isEnabled()) }
    captureButton().assertIsEnabled()
  }

  @Test
  fun cameraRecoversAfterActivityRecreation() {
    // Same path as a rotation: the activity is destroyed and rebuilt while scanning.
    openScanner()
    compose.activityRule.scenario.recreate()
    waitFor { compose.onNode(hasContentDescription("Capture") and isEnabled()) }
  }

  @Test
  fun closingTheScannerReturnsHome() {
    openScanner()
    compose.onNode(hasContentDescription("Close scanner")).performClick()
    waitFor { compose.onAllNodes(hasText("Scan item")).onFirst() }
  }

  @Test
  fun rapidOpenAndClose_leavesTheCameraUsable() {
    repeat(5) {
      compose.onAllNodes(hasText("Scan item")).onFirst().performClick()
      // Closed straight away, often before the camera has finished starting.
      waitFor { compose.onNode(hasContentDescription("Close scanner")) }
      compose.onNode(hasContentDescription("Close scanner")).performClick()
      waitFor { compose.onAllNodes(hasText("Scan item")).onFirst() }
    }
    openScanner()
    captureButton().assertIsEnabled()
  }

  @Test
  fun closingWhileReading_thenScanningAgain_works() {
    openScanner()
    captureButton().performClick()
    // Leaves while the photo is being captured or read; ML Kit may still be working on it.
    compose.onNode(hasContentDescription("Close scanner")).performClick()
    waitFor { compose.onAllNodes(hasText("Scan item")).onFirst() }

    openScanner()
    captureButton().performClick()
    waitFor(timeoutMs = 30_000) { compose.onAllNodes(hasText("Confirm item") or hasText("Enter manually")).onFirst() }
  }

  @Test
  fun repeatedCaptures_eachEndInAResultOrAProblem() {
    openScanner()
    repeat(3) {
      captureButton().performClick()
      waitFor(timeoutMs = 30_000) { compose.onAllNodes(hasText("Confirm item") or hasText("Try again")).onFirst() }
      if (runCatching { compose.onNode(hasText("Try again")).assertExists() }.isSuccess) {
        compose.onNode(hasText("Try again")).performClick()
      } else {
        // Dates were found: leave the confirmation without saving and scan again.
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        runCatching { compose.onNode(hasText("Discard")).assertExists().performClick() }
        waitFor { compose.onAllNodes(hasText("Scan item")).onFirst() }
        openScanner()
      }
      waitFor { compose.onNode(hasContentDescription("Capture") and isEnabled()) }
    }
  }
}
