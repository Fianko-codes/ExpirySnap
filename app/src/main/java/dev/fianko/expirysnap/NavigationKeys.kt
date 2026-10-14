package dev.fianko.expirysnap

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

/** Home: the tracked-items list. */
@Serializable data object Home : NavKey

/** Add (null [itemId]) or edit an item. */
@Serializable data class ItemEditor(val itemId: Long? = null) : NavKey
