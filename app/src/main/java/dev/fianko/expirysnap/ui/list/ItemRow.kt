package dev.fianko.expirysnap.ui.list

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.fianko.expirysnap.R
import dev.fianko.expirysnap.domain.FoodItem
import dev.fianko.expirysnap.domain.ItemStatus
import dev.fianko.expirysnap.domain.SectionKind
import dev.fianko.expirysnap.theme.ExpirySnapTheme
import dev.fianko.expirysnap.ui.common.color
import dev.fianko.expirysnap.ui.common.formatDate
import dev.fianko.expirysnap.ui.common.isTextCrowded
import dev.fianko.expirysnap.ui.common.label
import dev.fianko.expirysnap.ui.common.relativeDateText
import dev.fianko.expirysnap.ui.common.statusTone
import java.time.LocalDate

/** Actions offered by an item's overflow menu. */
internal class ItemRowActions(
  val onMarkConsumed: (FoodItem) -> Unit,
  val onMarkDiscarded: (FoodItem) -> Unit,
  val onRestoreToActive: (FoodItem) -> Unit,
  val onDelete: (FoodItem) -> Unit,
)

/**
 * One tracked item. The row merges its text into a single accessibility node (name, date and status
 * are read together); the overflow button remains separately focusable.
 *
 * When the text is large for the screen width the status moves under the date and nothing is cut
 * short, since a truncated date ("Oct 1…") would hide the very thing the list is for. Side by side,
 * the date may still wrap to a second line rather than be cut.
 */
@Composable
internal fun ItemRow(
  item: FoodItem,
  today: LocalDate,
  onClick: () -> Unit,
  actions: ItemRowActions,
  modifier: Modifier = Modifier,
) {
  val toneColor = statusTone(item, today).color()
  val stacked = isTextCrowded()
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = 72.dp)
        .clickable(onClickLabel = stringResource(R.string.list_item_edit), onClick = onClick)
        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // Decorative: the status is also given as text in the trailing label.
    Box(Modifier.size(12.dp).background(toneColor, CircleShape))
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
      Text(
        text = item.name,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = if (stacked) 3 else 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = stringResource(R.string.list_item_date_line, item.dateType.label(), formatDate(item.date)),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (stacked) Int.MAX_VALUE else 2,
        overflow = TextOverflow.Ellipsis,
      )
      if (stacked) {
        Text(text = relativeDateText(item, today), style = MaterialTheme.typography.labelLarge, color = toneColor)
      }
    }
    if (!stacked) {
      Spacer(Modifier.width(12.dp))
      Text(
        text = relativeDateText(item, today),
        style = MaterialTheme.typography.labelLarge,
        color = toneColor,
        textAlign = TextAlign.End,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 128.dp),
      )
    }
    ItemOverflowMenu(item = item, actions = actions)
  }
}

@Composable
private fun ItemOverflowMenu(item: FoodItem, actions: ItemRowActions) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(
        imageVector = Icons.Filled.MoreVert,
        contentDescription = stringResource(R.string.list_item_more_options, item.name),
      )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      fun select(action: (FoodItem) -> Unit) {
        expanded = false
        action(item)
      }
      if (item.status == ItemStatus.ACTIVE) {
        DropdownMenuItem(
          text = { Text(stringResource(R.string.list_action_mark_consumed)) },
          onClick = { select(actions.onMarkConsumed) },
        )
        DropdownMenuItem(
          text = { Text(stringResource(R.string.list_action_mark_discarded)) },
          onClick = { select(actions.onMarkDiscarded) },
        )
      } else {
        DropdownMenuItem(
          text = { Text(stringResource(R.string.list_action_restore)) },
          onClick = { select(actions.onRestoreToActive) },
        )
      }
      DropdownMenuItem(
        text = { Text(stringResource(R.string.action_delete)) },
        onClick = { select(actions.onDelete) },
      )
    }
  }
}

/** Compact header for a group of active items. Not used for [SectionKind.ALL]. */
@Composable
internal fun SectionHeader(kind: SectionKind, count: Int, modifier: Modifier = Modifier) {
  val title =
    stringResource(
      when (kind) {
        SectionKind.EXPIRED -> R.string.list_section_expired
        SectionKind.EXPIRING_SOON -> R.string.list_section_expiring_soon
        SectionKind.LATER,
        SectionKind.ALL -> R.string.list_section_later
      }
    )
  val color: Color =
    when (kind) {
      SectionKind.EXPIRED -> MaterialTheme.colorScheme.error
      SectionKind.EXPIRING_SOON -> ExpirySnapTheme.extendedColors.warning
      SectionKind.LATER,
      SectionKind.ALL -> MaterialTheme.colorScheme.onSurfaceVariant
    }
  val description = pluralStringResource(R.plurals.list_section_header_description, count, title, count)
  Text(
    text = stringResource(R.string.list_section_header, title, count),
    style = MaterialTheme.typography.titleSmall,
    color = color,
    modifier =
      modifier
        .fillMaxWidth()
        .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
        .semantics {
          heading()
          contentDescription = description
        },
  )
}
