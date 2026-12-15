// Contributors: Claude (Opus 5.5, Anthropic) (the Memories screen from Figma M3 section 33, #394);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the "some couldn't load" Retry note, from Lucas
// Pinto Ricardo's #683 review); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.memories

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.ui.common.ErrorState
import com.polysocial.ui.common.SubpageHeader
import com.polysocial.ui.event.album.AlbumInk2
import com.polysocial.ui.event.album.AlbumOfflineBanner
import com.polysocial.ui.event.album.COLUMNS
import com.polysocial.ui.event.album.DAY_FORMAT
import com.polysocial.ui.event.album.EmptyPhotos
import com.polysocial.ui.event.album.GRID_SPACING
import com.polysocial.ui.event.album.LOADING_TILES
import com.polysocial.ui.event.album.META_STYLE
import com.polysocial.ui.event.album.PhotoTile
import com.polysocial.ui.event.album.Tile
import com.polysocial.ui.event.album.jakarta
import com.polysocial.ui.theme.AccentSoft
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Surface

/** Test tags of the Memories screen. */
object MemoriesTags {
  /** The Profile tab's row that opens Memories. */
  const val ENTRY = "memories_entry"
  const val SCREEN = "memories_screen"
  const val BACK = "memories_back"
  const val INTRO = "memories_intro"
  const val GRID = "memories_grid"
  const val LOADING = "memories_loading"
  const val EMPTY = "memories_empty"
  const val PARTLY_FAILED = "memories_partly_failed"
  const val PARTLY_FAILED_RETRY = "memories_partly_failed_retry"

  /** An event's heading, which opens its album, by its ID. */
  fun event(id: String) = "memories_event_$id"
}

/**
 * Memories (#394): the photos of the student's past events. Back calls [onBack], an event's heading
 * [onOpenAlbum] and a photo [onOpenPhoto], which opens it full screen in its event's album.
 */
@Composable
fun MemoriesRoute(
    onBack: () -> Unit,
    onOpenAlbum: (eventId: String) -> Unit,
    onOpenPhoto: (eventId: String, photoId: String) -> Unit,
    viewModel: MemoriesViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  BackHandler(onBack = onBack)
  MemoriesScreen(state, onBack, viewModel::retry, onOpenAlbum, onOpenPhoto)
}

/**
 * Figma M3 section 33: the frames "Memories · photos, loading, empty, offline, some couldn't load,
 * couldn't load".
 */
@Composable
fun MemoriesScreen(
    state: MemoriesUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenAlbum: (eventId: String) -> Unit,
    onOpenPhoto: (eventId: String, photoId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
  Column(
      modifier
          .fillMaxSize()
          .background(Bg)
          .statusBarsPadding()
          .navigationBarsPadding()
          .testTag(MemoriesTags.SCREEN)
  ) {
    SubpageHeader(R.string.memories_title, MemoriesTags.BACK, onBack)
    Box(Modifier.weight(1f)) {
      when (state) {
        MemoriesUiState.Loading -> LoadingMemories()
        is MemoriesUiState.Loaded ->
            if (state.events.isEmpty()) EmptyMemories(state.offline)
            else MemoriesGrid(state, onRetry, onOpenAlbum, onOpenPhoto)
        MemoriesUiState.Failed ->
            ErrorState(
                title = stringResource(R.string.memories_error_title),
                message = stringResource(R.string.memories_error_body),
                onRetry = onRetry,
                icon = R.drawable.ic_alert,
                retryLabel = stringResource(R.string.memories_try_again),
            )
      }
    }
  }
}

/** "Memories · loading": "Loading photos…" and grey tiles. */
@Composable
private fun LoadingMemories() {
  Grid(Modifier.testTag(MemoriesTags.LOADING)) {
    header(LOADING_GAP) {
      Text(stringResource(R.string.album_loading), style = META_STYLE, color = AlbumInk2)
    }
    items(LOADING_TILES) { Tile(Surface) }
  }
}

/**
 * "Memories · photos", "Memories · offline" and "Memories · some couldn't load": the intro, the
 * banner when offline, the Retry note when some albums failed to load, then each event's heading
 * and its photos.
 */
@Composable
private fun MemoriesGrid(
    state: MemoriesUiState.Loaded,
    onRetry: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onOpenPhoto: (String, String) -> Unit,
) {
  Grid(Modifier.testTag(MemoriesTags.GRID)) {
    header(INTRO_GAP) { Intro() }
    if (state.offline) header(BANNER_GAP) { AlbumOfflineBanner() }
    if (state.partlyFailed) header(BANNER_GAP) { PartlyFailedNote(onRetry) }
    state.events.forEachIndexed { index, event ->
      header(HEADING_GAP, top = if (index == 0) 0.dp else EVENT_GAP) {
        EventHeading(event) { onOpenAlbum(event.eventId) }
      }
      itemsIndexed(
          event.tiles,
          key = { _, tile -> "${event.eventId}/${tile.photo.id}/${tile.photo.uploadId}" },
      ) { photoIndex, tile ->
        PhotoTile(
            tile,
            photoIndex,
            event.tiles.size,
            state.offline,
            // On the tile's own node, so its test tag and description stay its own.
            modifier =
                Modifier.clickable(onClickLabel = stringResource(R.string.album_photo_open)) {
                  onOpenPhoto(event.eventId, tile.photo.id)
                },
        )
      }
    }
  }
}

@Composable
private fun Intro() {
  Text(
      stringResource(R.string.memories_intro),
      style = META_STYLE,
      color = AlbumInk2,
      modifier = Modifier.testTag(MemoriesTags.INTRO),
  )
}

/** An event's title, "Sat 12 Dec · 6 photos" and the chevron; tapping it opens the album. */
@Composable
private fun EventHeading(event: MemoriesEvent, onOpen: () -> Unit) {
  Row(
      Modifier.fillMaxWidth()
          .clickable(onClickLabel = stringResource(R.string.memories_open_album), onClick = onOpen)
          .testTag(MemoriesTags.event(event.eventId)),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
      Text(
          event.title,
          style = EVENT_TITLE_STYLE,
          color = Ink,
          modifier = Modifier.semantics { heading() },
      )
      Text(
          pluralStringResource(
              R.plurals.memories_meta,
              event.tiles.size,
              event.date.format(DAY_FORMAT),
              event.tiles.size,
          ),
          style = META_STYLE,
          color = AlbumInk2,
      )
    }
    // Figma: Ink, darker than a Profile row's chevron.
    Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp), tint = Ink)
  }
}

/** "Memories · empty", or, offline, that none is saved on this phone, below the banner. */
@Composable
private fun EmptyMemories(offline: Boolean) {
  Column(Modifier.fillMaxSize()) {
    if (offline) {
      Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) { AlbumOfflineBanner() }
    }
    EmptyPhotos(
        title =
            stringResource(
                if (offline) R.string.memories_empty_offline_title
                else R.string.memories_empty_title
            ),
        body =
            stringResource(
                if (offline) R.string.memories_empty_offline_body else R.string.memories_empty_body
            ),
        tag = MemoriesTags.EMPTY,
    )
  }
}

/** The album's grid: 3 columns of square tiles, 4 dp apart, 20 dp from the edges. */
@Composable
private fun Grid(modifier: Modifier = Modifier, content: LazyGridScope.() -> Unit) {
  LazyVerticalGrid(
      columns = GridCells.Fixed(COLUMNS),
      modifier = modifier.fillMaxSize(),
      contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
      horizontalArrangement = Arrangement.spacedBy(GRID_SPACING),
      verticalArrangement = Arrangement.spacedBy(GRID_SPACING),
      content = content,
  )
}

/**
 * "Memories · some couldn't load": some albums failed to load, so their photos may be missing;
 * Retry reads them again. Figma reuses the Map's red "Couldn't load events. Retry" note.
 */
@Composable
private fun PartlyFailedNote(onRetry: () -> Unit) {
  Row(
      Modifier.fillMaxWidth()
          .heightIn(min = NOTE_HEIGHT)
          .background(AccentSoft, RoundedCornerShape(14.dp))
          .padding(horizontal = 14.dp)
          .testTag(MemoriesTags.PARTLY_FAILED),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
        painterResource(R.drawable.ic_alert),
        contentDescription = null,
        modifier = Modifier.size(18.dp),
        tint = AccentText,
    )
    Text(
        stringResource(R.string.memories_partly_failed),
        Modifier.weight(1f),
        style = NOTE_STYLE,
        color = AccentText,
    )
    Text(
        stringResource(R.string.retry),
        Modifier.clickable(role = Role.Button, onClick = onRetry)
            .testTag(MemoriesTags.PARTLY_FAILED_RETRY),
        style = NOTE_STYLE.copy(textDecoration = TextDecoration.Underline),
        color = AccentText,
    )
  }
}

/** A full-width row, [top] below the previous one and [gap] above the next (with the spacing). */
private fun LazyGridScope.header(gap: Dp, top: Dp = 0.dp, content: @Composable () -> Unit) {
  item(span = { GridItemSpan(maxLineSpan) }) {
    Box(Modifier.padding(top = top, bottom = gap - GRID_SPACING)) { content() }
  }
}

/** Figma: the "some couldn't load" note (120 → 164). */
private val NOTE_HEIGHT = 44.dp

private val NOTE_STYLE = jakarta(FontWeight.SemiBold, 13, 19f)

/** Figma: from the intro to the banner or the first event (100 → 120). */
private val INTRO_GAP = 20.dp

/** Figma: from the offline banner to the first event (182 → 194), as in the album. */
private val BANNER_GAP = 12.dp

/** Figma: from "Loading photos…" to the grey tiles (84 → 100). */
private val LOADING_GAP = 16.dp

/** Figma: from an event's meta row to its photos (162 → 172). */
private val HEADING_GAP = 10.dp

/** Figma: from an event's last photos to the next title (384 → 408), with the grid's 4 dp. */
private val EVENT_GAP = 20.dp

private val EVENT_TITLE_STYLE = jakarta(FontWeight.Bold, 17)
