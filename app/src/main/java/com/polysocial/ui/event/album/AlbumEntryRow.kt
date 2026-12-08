// Contributors: Claude (Opus 5.5, Anthropic) (the album row of the event detail and manage event,
// from Figma section 26, #426); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.polysocial.R
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.PlusJakartaSans
import com.polysocial.ui.theme.exact

/** Test tags of the album row. */
object AlbumEntryTags {
  const val ROW = "album_entry"
  const val TITLE = "album_entry_title"
  const val SUBTITLE = "album_entry_subtitle"
}

/**
 * The album row (Figma section 26): "Event album · 23 photos" with "You were there" for a student
 * who checked in (01) or "Photos from the students who checked in" for an organizer (18, 22), and
 * "Event album" with "Check in at the venue to see and add photos" when [entry] is locked (19).
 * Tapping it calls [onClick]: the album, or Check in when locked.
 */
@Composable
internal fun AlbumEntryRow(
    entry: AlbumEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = AlbumEntryTags.ROW,
) {
  Row(
      modifier
          .fillMaxWidth()
          .heightIn(min = 62.dp)
          .clip(RoundedCornerShape(18.dp))
          .background(Bg)
          .clickable(role = Role.Button, onClick = onClick)
          .padding(horizontal = 16.dp, vertical = 12.dp)
          .testTag(tag),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
        painterResource(R.drawable.ic_album),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = Modifier.size(22.dp),
    )
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      val count = (entry as? AlbumEntry.Open)?.photoCount
      Text(
          if (count == null) stringResource(R.string.album_title)
          else pluralStringResource(R.plurals.album_entry_count, count, count),
          style = TITLE_STYLE,
          color = Ink,
          modifier = Modifier.testTag(AlbumEntryTags.TITLE),
      )
      val (subtitle, color) =
          when {
            entry == AlbumEntry.Locked -> R.string.album_entry_locked to AlbumInk2
            (entry as AlbumEntry.Open).wereThere -> R.string.album_entry_were_there to AlbumGreen
            else -> R.string.album_entry_organizer to AlbumInk2
          }
      Text(
          stringResource(subtitle),
          style = SUBTITLE_STYLE,
          color = color,
          modifier = Modifier.testTag(AlbumEntryTags.SUBTITLE),
      )
    }
    Spacer(Modifier.width(8.dp))
    Icon(
        painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = Modifier.size(18.dp),
    )
  }
}

private val TITLE_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            lineHeight = 18.9.sp,
        )
        .exact()

private val SUBTITLE_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            lineHeight = 15.1.sp,
        )
        .exact()
