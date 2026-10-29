package dev.fianko.expirysnap.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo

/**
 * Below this window width, measured in "text-sized" dp (width divided by the system font scale),
 * side-by-side layouts no longer fit their text: 411dp at 130%, or 360dp at 115%.
 */
private const val MIN_SIDE_BY_SIDE_TEXT_WIDTH_DP = 340f

/**
 * True when the window is narrow for the user's text size, so layouts should stack vertically
 * rather than truncate. Depends on both screen width and font scale: large text on a wide screen
 * can still fit side by side, and moderate text on a small screen may not.
 */
@Composable
fun isTextCrowded(): Boolean {
  val density = LocalDensity.current
  val widthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
  return widthDp / density.fontScale < MIN_SIDE_BY_SIDE_TEXT_WIDTH_DP
}
