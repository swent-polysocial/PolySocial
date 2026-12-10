// Contributors: Claude (Opus 5.5, Anthropic) (the Add photos bar, the upload tiles and the album's
// notices, #388, from Figma section 26; plurals and a locale's percentage, after Lucas's #637
// review); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.model.photo.MAX_PHOTOS_PER_STUDENT
import com.polysocial.ui.common.NoticeSnackbar
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Disabled
import com.polysocial.ui.theme.Ink
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

/** Test tags of the album's adding parts (#388). */
object AlbumAddTags {
  const val BAR = "album_add_bar"
  const val BUTTON = "album_add_button"
  const val NOTE = "album_add_note"
  const val SENDING_TILE = "album_sending_tile"
  const val FAILED_TILE = "album_failed_tile"
  const val NOTICE = "album_notice"
  const val NOTICE_ACTION = "album_notice_action"
}

/**
 * Frames 02, 04, 07 to 09, 21 and 25: the white bar at the bottom, with "Add photos" (greyed while
 * photos are sent, or at the limit) and a note; before adding opens or once it closed, the note
 * alone.
 */
@Composable
internal fun AddPhotosBar(adding: AddPhotos, onAdd: () -> Unit) {
  if (adding == AddPhotos.Hidden) return
  Column(Modifier.fillMaxWidth().background(Bg).testTag(AlbumAddTags.BAR)) {
    HorizontalDivider(thickness = 1.dp, color = BAR_LINE)
    Column(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (adding is AddPhotos.Open) {
        val enabled = adding.uploading == 0 && adding.left > 0
        AddButton(
            if (adding.uploading > 0)
                pluralStringResource(
                    R.plurals.album_add_uploading,
                    adding.uploading,
                    adding.uploading,
                )
            else stringResource(R.string.album_add_photos),
            enabled,
            onAdd,
        )
      }
      Text(
          noteOf(adding),
          style = NOTE_STYLE,
          color = AlbumInk2,
          textAlign = TextAlign.Center,
          modifier = Modifier.fillMaxWidth().testTag(AlbumAddTags.NOTE),
      )
    }
  }
}

@Composable
private fun noteOf(adding: AddPhotos): String =
    when (adding) {
      AddPhotos.Hidden -> ""
      is AddPhotos.NotYet ->
          stringResource(
              R.string.album_add_not_yet,
              DAY_FORMAT.format(adding.opensAt),
              TIME_FORMAT.format(adding.opensAt),
          )
      is AddPhotos.Closed ->
          stringResource(R.string.album_add_closed, day(adding.closedOn), day(adding.deletedOn))
      is AddPhotos.Open ->
          when (adding.left) {
            0 ->
                pluralStringResource(
                    R.plurals.album_add_full,
                    MAX_PHOTOS_PER_STUDENT,
                    MAX_PHOTOS_PER_STUDENT,
                )
            MAX_PHOTOS_PER_STUDENT ->
                pluralStringResource(
                    R.plurals.album_add_up_to,
                    MAX_PHOTOS_PER_STUDENT,
                    MAX_PHOTOS_PER_STUDENT,
                    day(adding.until),
                )
            else ->
                pluralStringResource(
                    R.plurals.album_add_left,
                    adding.left,
                    adding.left,
                    day(adding.until),
                )
          }
    }

private fun day(date: LocalDate): String = DAY_FORMAT.format(date)

/** Figma's 52 dp pill: dark, or greyed with its own grey text (#9B9BA5) when it can't be used. */
@Composable
private fun AddButton(text: String, enabled: Boolean, onClick: () -> Unit) {
  Box(
      Modifier.fillMaxWidth()
          .height(52.dp)
          .clip(RoundedCornerShape(26.dp))
          .background(if (enabled) Ink else Disabled)
          .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
          .testTag(AlbumAddTags.BUTTON),
      contentAlignment = Alignment.Center,
  ) {
    Text(text, style = BUTTON_STYLE, color = if (enabled) Bg else BUTTON_GREYED_TEXT)
  }
}

/** Frame 07: a photo being sent, with its share sent ("62 %") and a bar. */
@Composable
internal fun SendingTile(progress: Float) {
  val percent = (progress.coerceIn(0f, 1f) * 100).roundToInt()
  val locale = LocalConfiguration.current.locales[0]
  val description =
      stringResource(
          R.string.album_upload_sending,
          NumberFormat.getPercentInstance(locale).format(percent / 100.0),
      )
  Box(
      Modifier.aspectRatio(1f)
          .clip(UPLOAD_TILE_SHAPE)
          .background(AlbumGreenSoft)
          .clearAndSetSemantics { contentDescription = description }
          .testTag(AlbumAddTags.SENDING_TILE)
  ) {
    Box(Modifier.fillMaxSize().background(Ink.copy(alpha = 0.3f)))
    Column(
        Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Text(
          stringResource(R.string.album_upload_percent, percent),
          style = PERCENT_STYLE,
          color = Bg,
      )
      // Figma draws the track and the fill both white; the track is translucent so progress shows.
      Box(
          Modifier.fillMaxWidth()
              .height(4.dp)
              .clip(RoundedCornerShape(2.dp))
              .background(Bg.copy(alpha = 0.35f))
      ) {
        Box(
            Modifier.fillMaxWidth(progress.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Bg)
        )
      }
    }
  }
}

/** Frame 08: a photo that couldn't be sent; tapping it calls [onRetry]. */
@Composable
internal fun FailedTile(onRetry: () -> Unit) {
  val retry = stringResource(R.string.album_upload_retry)
  val description = stringResource(R.string.album_upload_failed)
  Column(
      Modifier.aspectRatio(1f)
          .clip(UPLOAD_TILE_SHAPE)
          .background(FAILED_FILL)
          .clickable(onClickLabel = retry, onClick = onRetry)
          .semantics(mergeDescendants = true) { contentDescription = description }
          .testTag(AlbumAddTags.FAILED_TILE),
      verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Icon(
        painterResource(R.drawable.ic_alert),
        contentDescription = null,
        tint = FAILED_RED,
        modifier = Modifier.size(22.dp),
    )
    Text(description, style = FAILED_STYLE, color = FAILED_RED)
    Text(retry, style = RETRY_STYLE, color = Ink, textDecoration = TextDecoration.Underline)
  }
}

/** Frames 10 and 24: the notice above the bar; offline, its Try again calls [onTryAgain]. */
@Composable
internal fun AlbumNoticeBar(
    notice: AlbumNotice,
    onTryAgain: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
  NoticeSnackbar(
      message =
          when (notice) {
            AlbumNotice.Offline -> stringResource(R.string.album_add_offline)
            is AlbumNotice.NotAdded ->
                pluralStringResource(R.plurals.album_add_not_added, notice.count, notice.count)
          },
      action =
          if (notice == AlbumNotice.Offline) stringResource(R.string.album_photo_try_again)
          else null,
      onAction = onTryAgain,
      onDismiss = onDismiss,
      tag = AlbumAddTags.NOTICE,
      actionTag = AlbumAddTags.NOTICE_ACTION,
      modifier = modifier.padding(horizontal = 20.dp, vertical = 12.dp),
  )
}

/** Figma's "18:30". */
private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

private val UPLOAD_TILE_SHAPE = RoundedCornerShape(8.dp)
private val BAR_LINE = Color(0xFFE6E5E0)
private val BUTTON_GREYED_TEXT = Color(0xFF9B9BA5)
private val FAILED_FILL = Color(0xFFFDEDED)
private val FAILED_RED = Color(0xFFE5484D)

private val BUTTON_STYLE = jakarta(FontWeight.Bold, 15)
private val NOTE_STYLE = jakarta(FontWeight.Normal, 12, 16f)
private val PERCENT_STYLE = jakarta(FontWeight.Bold, 12)
private val FAILED_STYLE = jakarta(FontWeight.Bold, 11)
private val RETRY_STYLE = jakarta(FontWeight.Bold, 12)
