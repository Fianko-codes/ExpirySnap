package dev.fianko.expirysnap

import androidx.navigation3.runtime.NavKey
import dev.fianko.expirysnap.domain.scan.DateScanResult
import kotlinx.serialization.Serializable

/** Home: the tracked-items list. */
@Serializable data object Home : NavKey

/**
 * Add (null [itemId]) or edit an item. When adding, [scan] holds dates found by the camera for the
 * user to confirm, and [initialName] prefills the name (kept across a rescan).
 */
@Serializable
data class ItemEditor(val itemId: Long? = null, val scan: DateScanResult? = null, val initialName: String = "") : NavKey

/** Camera scan of a package's printed date. [itemName] is carried through to the editor. */
@Serializable data class Scanner(val itemName: String = "") : NavKey

/** Reminder and notification settings. */
@Serializable data object Settings : NavKey
