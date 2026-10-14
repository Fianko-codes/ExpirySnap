package dev.fianko.expirysnap.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.fianko.expirysnap.MainActivity
import dev.fianko.expirysnap.domain.DateType
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.reminder.DueReminder
import dev.fianko.expirysnap.domain.reminder.ReminderMessage
import dev.fianko.expirysnap.domain.reminder.ReminderThreshold
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "en-rUS")
class AndroidReminderNotifierTest {

  private val context: Context = ApplicationProvider.getApplicationContext()
  private val manager = context.getSystemService(NotificationManager::class.java)
  private val notifier = AndroidReminderNotifier(context)
  private val today: LocalDate = LocalDate.of(2026, 10, 14)

  @Before
  fun grantPermission() {
    shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
  }

  private fun reminder(id: Long, name: String, daysAway: Int, type: DateType = DateType.USE_BY) =
    DueReminder(
      FoodItem(id = id, name = name, date = today.plusDays(daysAway.toLong()), dateType = type, createdAt = Instant.EPOCH),
      ReminderThreshold.THREE_DAYS,
      daysAway,
    )

  private fun active(): List<Notification> = shadowOf(manager).allNotifications

  private fun posted(tag: String): Notification? = shadowOf(manager).getNotification(tag, AndroidReminderNotifier.NOTIFICATION_ID)

  private fun Notification.title() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()

  private fun Notification.tapIntent(): Intent = shadowOf(contentIntent).savedIntent

  @Test
  fun channel_isCreatedWithNameDescriptionAndDefaultImportance() {
    notifier.ensureChannel()
    val channel = manager.getNotificationChannel(AndroidReminderNotifier.CHANNEL_ID)
    assertEquals("Expiry reminders", channel.name)
    assertEquals("Reminders about saved food dates", channel.description)
    assertEquals(NotificationManager.IMPORTANCE_DEFAULT, channel.importance)
  }

  @Test
  fun access_reflectsPermissionAppSwitchAndChannel() {
    assertEquals(NotificationAccess.ALLOWED, notifier.access())

    shadowOf(manager).setNotificationsEnabled(false)
    assertEquals(NotificationAccess.APP_BLOCKED, notifier.access())
    shadowOf(manager).setNotificationsEnabled(true)

    manager.createNotificationChannel(NotificationChannel(AndroidReminderNotifier.CHANNEL_ID, "Expiry reminders", NotificationManager.IMPORTANCE_NONE))
    assertEquals(NotificationAccess.CHANNEL_BLOCKED, notifier.access())
  }

  @Test
  fun access_isDeniedWithoutPermission() {
    shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    assertEquals(NotificationAccess.PERMISSION_DENIED, notifier.access())
  }

  @Test
  fun deniedPermission_postsNothing() {
    shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    assertEquals(PostResult.BLOCKED, notifier.post(ReminderMessage.Single(reminder(1, "Milk", 1))))
    assertEquals(PostResult.BLOCKED, notifier.postTest())
    assertTrue(active().isEmpty())
  }

  @Test
  fun singleReminder_isPostedOnReminderChannelAndOpensItsItem() {
    assertEquals(PostResult.POSTED, notifier.post(ReminderMessage.Single(reminder(42, "Greek yogurt", 3))))

    val notification = posted(AndroidReminderNotifier.itemTag(42))
    assertNotNull(notification)
    notification!!
    assertEquals(AndroidReminderNotifier.CHANNEL_ID, notification.channelId)
    assertEquals("Greek yogurt has 3 days remaining", notification.title())
    assertEquals(Notification.CATEGORY_REMINDER, notification.category)
    assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
    assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)

    val intent = notification.tapIntent()
    assertEquals(MainActivity::class.java.name, intent.component?.className)
    assertEquals(ReminderTarget.Item(42), reminderTargetFrom(intent))
    assertTrue(intent.flags and Intent.FLAG_ACTIVITY_SINGLE_TOP != 0)
    assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    assertTrue(shadowOf(notification.contentIntent).flags and PendingIntent.FLAG_IMMUTABLE != 0)
  }

  @Test
  fun repostingSameItem_replacesInsteadOfDuplicating() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 3)))
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 1)))
    assertEquals(1, active().size)
    assertEquals("Milk has 1 day remaining", active().single().title())
  }

  @Test
  fun differentItems_getDistinctNotificationsAndTapTargets() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 1)))
    notifier.post(ReminderMessage.Single(reminder(2, "Bread", 1, DateType.BEST_BEFORE)))
    assertEquals(2, active().size)
    assertEquals(ReminderTarget.Item(1), reminderTargetFrom(posted(AndroidReminderNotifier.itemTag(1))!!.tapIntent()))
    assertEquals(ReminderTarget.Item(2), reminderTargetFrom(posted(AndroidReminderNotifier.itemTag(2))!!.tapIntent()))
  }

  @Test
  fun groupedReminder_isOneNotificationOpeningTheListAndReplacesItsItems() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 3)))

    val group = ReminderMessage.Grouped(listOf(reminder(1, "Milk", 1), reminder(2, "Bread", 1, DateType.BEST_BEFORE), reminder(3, "Ham", 0)))
    assertEquals(PostResult.POSTED, notifier.post(group))

    assertEquals(1, active().size)
    assertNull(posted(AndroidReminderNotifier.itemTag(1)))
    val notification = posted(AndroidReminderNotifier.GROUP_TAG)!!
    assertEquals("3 food dates are approaching", notification.title())
    assertEquals(3, notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.size)
    assertEquals(ReminderTarget.ItemList, reminderTargetFrom(notification.tapIntent()))
  }

  @Test
  fun testNotification_usesItsOwnTagAndLeavesRemindersAlone() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 1)))
    assertEquals(PostResult.POSTED, notifier.postTest())
    assertEquals(PostResult.POSTED, notifier.postTest())

    assertEquals(2, active().size)
    assertEquals("Test reminder", posted(AndroidReminderNotifier.TEST_TAG)!!.title())
    assertNotNull(posted(AndroidReminderNotifier.itemTag(1)))
  }
}
