package dev.fianko.expirysnap.notifications

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import dev.fianko.expirysnap.MainActivity

/** Where tapping a reminder notification takes the user. */
sealed interface ReminderTarget {
  data class Item(val itemId: Long) : ReminderTarget

  data object ItemList : ReminderTarget
}

private const val SCHEME = "expirysnap"
private const val HOST = "reminders"
private const val ITEMS = "items"

/** Reads a reminder target from an intent that opened [MainActivity]; null for anything else. */
fun reminderTargetFrom(intent: Intent?): ReminderTarget? {
  val data = intent?.data ?: return null
  if (data.scheme != SCHEME || data.host != HOST) return null
  val segments = data.pathSegments
  return when {
    segments == listOf(ITEMS) -> ReminderTarget.ItemList
    segments.size == 2 && segments[0] == ITEMS -> segments[1].toLongOrNull()?.takeIf { it > 0 }?.let { ReminderTarget.Item(it) }
    else -> null
  }
}

/**
 * Opens ExpirySnap at [target]. The target is carried in the intent's data, which (unlike extras)
 * keeps each item's PendingIntent distinct. If the app is already open, the existing activity
 * receives it in onNewIntent rather than a second copy being started.
 */
internal fun reminderContentIntent(context: Context, target: ReminderTarget): PendingIntent {
  val uri =
    Uri.Builder().scheme(SCHEME).authority(HOST).appendPath(ITEMS).apply {
      if (target is ReminderTarget.Item) appendPath(target.itemId.toString())
    }.build()
  val intent =
    Intent(context, MainActivity::class.java)
      .setAction(Intent.ACTION_VIEW)
      .setData(uri)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
  return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
