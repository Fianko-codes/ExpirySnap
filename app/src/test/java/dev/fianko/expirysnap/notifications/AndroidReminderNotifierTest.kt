package dev.fianko.expirysnap.notifications

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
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

  // ---- Reading back what is showing, and correcting it ----

  @Test
  fun showingReminders_readsBackEveryListedItem_includingThoseNotDisplayed() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 3)))
    val group = (2L..8L).map { reminder(it, "Item $it", 1) }
    notifier.post(ReminderMessage.Grouped(group))
    notifier.postTest()

    val showing = notifier.showingReminders().associateBy { it.tag }
    // The test notification is never treated as a reminder.
    assertEquals(setOf(AndroidReminderNotifier.itemTag(1), AndroidReminderNotifier.GROUP_TAG), showing.keys)
    assertEquals(
      listOf(ShownReminder(1, today.plusDays(3).toEpochDay(), ReminderThreshold.THREE_DAYS, 3)),
      showing.getValue(AndroidReminderNotifier.itemTag(1)).reminders,
    )
    assertEquals((2L..8L).toList(), showing.getValue(AndroidReminderNotifier.GROUP_TAG).reminders!!.map { it.itemId })
  }

  @Test
  fun update_rewritesInPlaceWithoutAlerting() {
    notifier.post(ReminderMessage.Grouped(listOf(reminder(1, "Milk", 1), reminder(2, "Bread", 1), reminder(3, "Ham", 1))))
    val showing = notifier.showingReminders().single()

    notifier.update(showing, listOf(reminder(3, "Ham", 1)))

    assertEquals(1, active().size)
    val notification = posted(AndroidReminderNotifier.GROUP_TAG)!!
    assertEquals("1 food date is approaching", notification.title())
    assertEquals(listOf("Ham · use-by date tomorrow"), notification.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() })
    assertEquals(listOf(3L), notifier.showingReminders().single().reminders!!.map { it.itemId })
    // Marked silent: a correction never sounds or vibrates again, unlike a new reminder.
    assertEquals(NotificationCompat.GROUP_ALERT_SUMMARY, notification.groupAlertBehavior)
    notifier.post(ReminderMessage.Single(reminder(9, "New", 1)))
    assertEquals(Notification.GROUP_ALERT_ALL, posted(AndroidReminderNotifier.itemTag(9))!!.groupAlertBehavior)
  }

  @Test
  fun update_withNotificationsBlocked_cancelsInstead() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 1)))
    val showing = notifier.showingReminders().single()
    shadowOf(manager).setNotificationsEnabled(false)
    notifier.update(showing, listOf(reminder(1, "Milk", 1)))
    assertNull(posted(AndroidReminderNotifier.itemTag(1)))
  }

  @Test
  fun cancel_removesOnlyThatNotification() {
    notifier.post(ReminderMessage.Single(reminder(1, "Milk", 1)))
    notifier.post(ReminderMessage.Single(reminder(2, "Bread", 1)))
    notifier.postTest()
    notifier.cancel(notifier.showingReminders().first { it.tag == AndroidReminderNotifier.itemTag(1) })
    assertNull(posted(AndroidReminderNotifier.itemTag(1)))
    assertNotNull(posted(AndroidReminderNotifier.itemTag(2)))
    assertNotNull(posted(AndroidReminderNotifier.TEST_TAG))
  }

  @Test
  fun notificationsFromAnOlderVersion_haveUnknownContents() {
    val old = NotificationCompat.Builder(context, AndroidReminderNotifier.CHANNEL_ID).setSmallIcon(android.R.drawable.ic_dialog_info).build()
    manager.notify(AndroidReminderNotifier.itemTag(7), AndroidReminderNotifier.NOTIFICATION_ID, old)
    manager.notify(AndroidReminderNotifier.GROUP_TAG, AndroidReminderNotifier.NOTIFICATION_ID, old)
    // Another id is not ExpirySnap's reminder scheme and is never touched.
    manager.notify(AndroidReminderNotifier.itemTag(8), 99, old)

    val showing = notifier.showingReminders().associateBy { it.tag }
    assertEquals(setOf(AndroidReminderNotifier.itemTag(7), AndroidReminderNotifier.GROUP_TAG), showing.keys)
    assertEquals(ShowingReminders(AndroidReminderNotifier.itemTag(7), reminders = null, legacyItemId = 7), showing[AndroidReminderNotifier.itemTag(7)])
    assertEquals(ShowingReminders(AndroidReminderNotifier.GROUP_TAG, reminders = null, legacyItemId = null), showing[AndroidReminderNotifier.GROUP_TAG])
  }

  // ---- Android applies posts and cancels asynchronously ----

  private fun showing(tag: String, vararg ids: Long) =
    ShowingReminders(tag, ids.map { ShownReminder(it, today.toEpochDay(), ReminderThreshold.ONE_DAY, 1) })

  @Test
  fun recentPost_notYetListedByAndroid_isStillSeen() {
    val posted = showing(AndroidReminderNotifier.itemTag(1), 1)
    val merged = AndroidReminderNotifier.withRecentChanges(active = emptyList(), recent = mapOf(posted.tag to AndroidReminderNotifier.RecentChange(posted, 0)))
    assertEquals(listOf(posted), merged)
  }

  @Test
  fun recentPost_replacesTheOlderVersionAndroidStillLists() {
    val old = showing(AndroidReminderNotifier.GROUP_TAG, 1, 2, 3)
    val updated = showing(AndroidReminderNotifier.GROUP_TAG, 2, 3)
    val merged = AndroidReminderNotifier.withRecentChanges(listOf(old), mapOf(old.tag to AndroidReminderNotifier.RecentChange(updated, 0)))
    assertEquals(listOf(updated), merged)
  }

  @Test
  fun recentCancel_hidesWhatAndroidStillLists_soItIsNeverRewrittenBack() {
    val cancelled = showing(AndroidReminderNotifier.GROUP_TAG, 1, 2)
    val other = showing(AndroidReminderNotifier.itemTag(5), 5)
    val merged =
      AndroidReminderNotifier.withRecentChanges(listOf(cancelled, other), mapOf(cancelled.tag to AndroidReminderNotifier.RecentChange(null, 0)))
    assertEquals(listOf(other), merged)
  }

  @Test
  fun recentChanges_expire_thenAndroidsListIsTrustedAgain() {
    var now = 0L
    val clocked = AndroidReminderNotifier(context, elapsedRealtime = { now })
    clocked.post(ReminderMessage.Single(reminder(1, "Milk", 1)))
    // The user dismisses it; Robolectric applies that at once.
    manager.cancel(AndroidReminderNotifier.itemTag(1), AndroidReminderNotifier.NOTIFICATION_ID)
    // Within the window the post is still trusted...
    assertEquals(listOf(AndroidReminderNotifier.itemTag(1)), clocked.showingReminders().map { it.tag })
    // ...after it, a dismissed notification is not resurrected by later corrections.
    now += AndroidReminderNotifier.RECENT_CHANGE_WINDOW_MS + 1
    assertTrue(clocked.showingReminders().isEmpty())
  }
}
