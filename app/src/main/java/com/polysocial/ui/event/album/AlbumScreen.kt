// Contributors: Claude (Opus 5.5, Anthropic) (the album screen from Figma section 26, #426);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the decoding and tile colors shared with the
// full-screen photo, and a tile opens its photo, #426); Konstantinos Perdikeas (directed, reviewed
// and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (an empty cached listing, from Lucas Pinto Ricardo's
// #618 review); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (adding photos: the bar, the upload tiles, the notice
// and the picker, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the empty state and tiles shared with Memories,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.photo.MAX_PHOTOS_PER_STUDENT
import com.polysocial.ui.common.ErrorState
import com.polysocial.ui.common.OfflineBanner
import com.polysocial.ui.common.SubpageHeader
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.PlusJakartaSans
import com.polysocial.ui.theme.Surface
import com.polysocial.ui.theme.exact
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Test tags of the album screen. */
object AlbumTags {
  const val SCREEN = "album_screen"
  const val BACK = "album_back"
  const val TITLE = "album_title"
  const val META = "album_meta"
  const val WERE_THERE = "album_were_there"
  const val OFFLINE_BANNER = "album_offline_banner"
  const val GRID = "album_grid"
  const val EMPTY = "album_empty"

  /** A loaded thumbnail's tile, by its photo's ID. */
  fun photo(id: String) = "album_photo_$id"

  /** A tile whose thumbnail is being read. */
  const val LOADING_TILE = "album_loading_tile"

  /** A tile whose thumbnail isn't saved on this device (offline). */
  const val NOT_SAVED_TILE = "album_not_saved_tile"

  /** A tile whose thumbnail couldn't be downloaded (online). */
  const val PLACEHOLDER_TILE = "album_placeholder_tile"
}

/**
 * The album of the event in the navigation arguments (#426); Back calls [onBack], and a tile
 * [onOpenPhoto] with its photo's ID.
 */
@Composable
fun AlbumRoute(
    onBack: () -> Unit,
    onOpenPhoto: (photoId: String) -> Unit,
    viewModel: AlbumViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val notice by viewModel.notice.collectAsStateWithLifecycle()
  val pick by viewModel.pick.collectAsStateWithLifecycle()
  BackHandler(onBack = onBack)
  PhotoPicker(pick, viewModel::pickerOpened, viewModel::onPicked)
  AlbumScreen(
      state,
      onBack,
      viewModel::retry,
      onOpenPhoto,
      adding =
          AlbumAdding(
              notice = notice,
              onAdd = viewModel::addPhotos,
              onRetryUpload = viewModel::retryUpload,
              onTryAgain = viewModel::tryAgain,
              onDismissNotice = viewModel::dismissNotice,
          ),
  )
}

/** The album's adding parts (#388): the [notice] and what the bar, tiles and notice call. */
data class AlbumAdding(
    val notice: AlbumNotice? = null,
    val onAdd: () -> Unit = {},
    val onRetryUpload: (UploadTile) -> Unit = {},
    val onTryAgain: () -> Unit = {},
    val onDismissNotice: () -> Unit = {},
)

/**
 * Opens Android's photo picker when [pick] asks for it, once ([onOpened]), and sends what was
 * picked to [onPicked], nothing when cancelled. It needs no permission: the app reads only the
 * photos picked. One photo uses the single picker, since the multiple one needs at least 2.
 */
@Composable
private fun PhotoPicker(pick: AlbumPick?, onOpened: () -> Unit, onPicked: (List<Uri>) -> Unit) {
  val max = ((pick as? AlbumPick.Photos)?.max ?: MAX_PHOTOS_PER_STUDENT).coerceAtLeast(2)
  val many =
      rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(max)) {
        onPicked(it)
      }
  val one =
      rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        onPicked(listOfNotNull(it))
      }
  LaunchedEffect(pick) {
    val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
    when (pick) {
      null -> return@LaunchedEffect
      is AlbumPick.Photos -> if (pick.max > 1) many.launch(request) else one.launch(request)
      is AlbumPick.Again -> one.launch(request)
    }
    onOpened()
  }
}

/**
 * Draws [state] as Figma's "Event album" frames: the photos (02), loading (03), empty (04), offline
 * (05), empty offline (23) and couldn't load (06), whose Retry calls [onRetry]. A tile, in any
 * state, calls [onOpenPhoto] to open its photo full screen. Once loaded, the user's photos not
 * ready yet come first (07, 08), and the Add photos bar and its notice (09, 10, 21, 24) call
 * [adding].
 */
@Composable
fun AlbumScreen(
    state: AlbumUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpenPhoto: (photoId: String) -> Unit,
    modifier: Modifier = Modifier,
    adding: AlbumAdding = AlbumAdding(),
) {
  Column(
      modifier
          .fillMaxSize()
          .background(Bg)
          .statusBarsPadding()
          .navigationBarsPadding()
          .testTag(AlbumTags.SCREEN)
  ) {
    SubpageHeader(R.string.album_title, AlbumTags.BACK, onBack)
    Box(Modifier.weight(1f)) {
      when (state) {
        is AlbumUiState.Loading -> LoadingAlbum(state.title)
        is AlbumUiState.Loaded ->
            if (state.tiles.isEmpty() && state.uploads.isEmpty()) EmptyAlbum(state)
            else PhotoGrid(state, onOpenPhoto, adding.onRetryUpload)
        AlbumUiState.Failed ->
            ErrorState(
                title = stringResource(R.string.album_error_title),
                message = stringResource(R.string.album_error_body),
                onRetry = onRetry,
                icon = R.drawable.ic_alert,
            )
      }
      adding.notice?.let {
        AlbumNoticeBar(
            it,
            adding.onTryAgain,
            adding.onDismissNotice,
            Modifier.align(Alignment.BottomCenter),
        )
      }
    }
    if (state is AlbumUiState.Loaded) AddPhotosBar(state.adding, adding.onAdd)
  }
}

/** Frame 03: the title, "Loading photos…" and grey tiles. */
@Composable
private fun LoadingAlbum(title: String?) {
  Grid {
    header(HEADING_GAP) {
      EventHeading(title, stringResource(R.string.album_loading), wereThere = false)
    }
    items(LOADING_TILES) { Tile(Surface, Modifier.testTag(AlbumTags.LOADING_TILE)) }
  }
}

private fun uploadKey(tile: UploadTile): String =
    when (tile) {
      is UploadTile.Sending -> "local/${tile.id}"
      is UploadTile.Failed -> "local/${tile.id}"
      is UploadTile.Lost -> "left/${tile.photo.id}/${tile.photo.uploadId}"
    }

/**
 * Frames 02 and 05: the photos, with the offline banner above them when offline, after the user's
 * photos not ready yet (07, 08).
 */
@Composable
private fun PhotoGrid(
    state: AlbumUiState.Loaded,
    onOpenPhoto: (String) -> Unit,
    onRetryUpload: (UploadTile) -> Unit,
) {
  val count = state.tiles.size
  Grid(Modifier.testTag(AlbumTags.GRID)) {
    header(HEADING_GAP) { EventHeading(state.title, metaOf(count, state.date), state.wereThere) }
    if (state.offline) header { AlbumOfflineBanner() }
    items(state.uploads, key = ::uploadKey) { tile ->
      when (tile) {
        is UploadTile.Sending -> SendingTile(tile.progress)
        is UploadTile.Failed,
        is UploadTile.Lost -> FailedTile { onRetryUpload(tile) }
      }
    }
    itemsIndexed(state.tiles, key = { _, tile -> tile.photo.id + "/" + tile.photo.uploadId }) {
        index,
        tile ->
      PhotoTile(
          tile,
          index,
          count,
          state.offline,
          // On the tile's own node, so its test tag and description stay its own.
          modifier =
              Modifier.clickable(onClickLabel = stringResource(R.string.album_photo_open)) {
                onOpenPhoto(tile.photo.id)
              },
      )
    }
  }
}

/** Frame 04: the title and the empty state, centred below it. */
@Composable
private fun EmptyAlbum(state: AlbumUiState.Loaded) {
  Column(Modifier.fillMaxSize()) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
      EventHeading(state.title, metaOf(0, state.date), state.wereThere)
      if (state.offline) {
        Box(Modifier.padding(top = HEADING_GAP)) { AlbumOfflineBanner() }
      }
    }
    // Frame 23: an empty listing offline only says nothing is saved here (#618 review).
    EmptyPhotos(
        title =
            stringResource(
                if (state.offline) R.string.album_empty_offline_title
                else R.string.album_empty_title
            ),
        body =
            stringResource(
                when {
                  state.offline -> R.string.album_empty_offline_body
                  state.adding is AddPhotos.Open -> R.string.album_empty_add_body
                  else -> R.string.album_empty_body
                }
            ),
        tag = AlbumTags.EMPTY,
    )
  }
}

/** Figma's empty state of photos: the photo icon in a circle, [title] and [body], centred. */
@Composable
internal fun EmptyPhotos(title: String, body: String, tag: String) {
  BoxWithConstraints(Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .heightIn(min = maxHeight)
            .padding(horizontal = 40.dp)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(Modifier.size(64.dp).background(Surface, CircleShape), Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_album_photo),
            contentDescription = null,
            tint = Color.Unspecified,
            modifier = Modifier.size(26.dp),
        )
      }
      Text(
          title,
          style = EMPTY_TITLE_STYLE,
          color = Ink,
          modifier = Modifier.semantics { heading() },
      )
      Text(
          body,
          style = EMPTY_BODY_STYLE,
          color = AlbumInk2,
          textAlign = TextAlign.Center,
          modifier = Modifier.width(280.dp),
      )
    }
  }
}

/** The grid: 3 columns of square tiles, 4 dp apart, 20 dp from the edges. */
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

/** A full-width row of the grid, [gap] above the next (with the grid's 4 dp spacing). */
private fun LazyGridScope.header(gap: Dp = BANNER_GAP, content: @Composable () -> Unit) {
  item(span = { GridItemSpan(maxLineSpan) }) {
    Box(Modifier.padding(bottom = gap - GRID_SPACING)) { content() }
  }
}

/**
 * The event's title, [meta] ("23 photos · Fri 3 Oct") and, for a student who was there, the pill.
 */
@Composable
private fun EventHeading(title: String?, meta: String, wereThere: Boolean) {
  // Figma: the meta row starts 2 dp under the title, the pill centred on the meta's line.
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    if (title != null) {
      Text(
          title,
          style = TITLE_STYLE,
          color = Ink,
          modifier = Modifier.semantics { heading() }.testTag(AlbumTags.TITLE),
      )
    }
    Row(
        Modifier.heightIn(min = 23.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(meta, style = META_STYLE, color = AlbumInk2, modifier = Modifier.testTag(AlbumTags.META))
      if (wereThere) {
        Text(
            stringResource(R.string.album_were_there),
            style = PILL_STYLE,
            color = AlbumGreen,
            modifier =
                Modifier.background(AlbumGreenSoft, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag(AlbumTags.WERE_THERE),
        )
      }
    }
  }
}

/** Figma's "23 photos · Fri 3 Oct", or the count alone while the event can't be read. */
@Composable
private fun metaOf(count: Int, date: LocalDate?): String =
    if (date == null) pluralStringResource(R.plurals.album_meta_count, count, count)
    else pluralStringResource(R.plurals.album_meta, count, count, date.format(DAY_FORMAT))

@Composable
internal fun AlbumOfflineBanner() {
  OfflineBanner(
      message = stringResource(R.string.album_offline),
      tag = AlbumTags.OFFLINE_BANNER,
      textStyle = OFFLINE_STYLE,
      verticalAlignment = Alignment.Top,
  )
}

/**
 * One photo (Figma "Album / Photo tile"): its thumbnail, or a state while there is none. A
 * thumbnail that couldn't be read is "Not saved on this device" [offline], and the placeholder
 * online, like one that doesn't decode.
 */
@Composable
internal fun PhotoTile(
    tile: AlbumTile,
    index: Int,
    count: Int,
    offline: Boolean,
    modifier: Modifier = Modifier,
) {
  val description = stringResource(R.string.album_photo, index + 1, count)
  when (val thumbnail = tile.thumbnail) {
    is AlbumThumbnail.Shown -> ShownTile(tile, thumbnail, index, description, modifier)
    AlbumThumbnail.Loading -> LoadingTile(description, modifier)
    AlbumThumbnail.Missing ->
        if (offline) NotSavedTile(description, modifier)
        else PlaceholderTile(index, description, modifier)
  }
}

/** The thumbnail, decoded off the main thread: a loading tile meanwhile, the placeholder if bad. */
@Composable
private fun ShownTile(
    tile: AlbumTile,
    thumbnail: AlbumThumbnail.Shown,
    index: Int,
    description: String,
    modifier: Modifier = Modifier,
) {
  val decoded = decodedImage(thumbnail.bytes)
  val image = decoded?.image
  when {
    decoded == null -> LoadingTile(description, modifier)
    image == null -> PlaceholderTile(index, description, modifier)
    else ->
        Image(
            image,
            contentDescription = description,
            contentScale = ContentScale.Crop,
            modifier =
                Modifier.aspectRatio(1f)
                    .clip(TILE_SHAPE)
                    .then(modifier)
                    .testTag(AlbumTags.photo(tile.photo.id)),
        )
  }
}

/** A decoded JPEG, [image] null when its bytes aren't an image. */
internal class Decoded(val image: ImageBitmap?)

/** [bytes] decoded off the main thread: null while decoding (the thumbnail's or full photo's). */
@Composable
internal fun decodedImage(bytes: ByteArray): Decoded? {
  val decoded by
      produceState<Decoded?>(null, bytes) {
        value =
            withContext(Dispatchers.Default) {
              Decoded(BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap())
            }
      }
  return decoded
}

@Composable
private fun LoadingTile(description: String, modifier: Modifier = Modifier) {
  Tile(
      Surface,
      modifier.semantics { contentDescription = description }.testTag(AlbumTags.LOADING_TILE),
  )
}

/** A thumbnail that couldn't be read online: Figma's photo placeholder, in one of its colors. */
@Composable
private fun PlaceholderTile(index: Int, description: String, modifier: Modifier = Modifier) {
  Tile(
      PLACEHOLDER_COLORS[index % PLACEHOLDER_COLORS.size],
      modifier.semantics { contentDescription = description }.testTag(AlbumTags.PLACEHOLDER_TILE),
  ) {
    Icon(
        painterResource(R.drawable.ic_album_photo),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = Modifier.size(28.dp),
    )
  }
}

/** Figma's "Not saved" tile. */
@Composable
private fun NotSavedTile(description: String, modifier: Modifier = Modifier) {
  Tile(
      Surface,
      modifier
          .semantics(mergeDescendants = true) { contentDescription = description }
          .testTag(AlbumTags.NOT_SAVED_TILE),
  ) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Icon(
          painterResource(R.drawable.ic_cloud_off),
          contentDescription = null,
          tint = Color.Unspecified,
          modifier = Modifier.size(22.dp),
      )
      Text(
          stringResource(R.string.album_not_saved),
          style = NOT_SAVED_STYLE,
          color = AlbumInk2,
          textAlign = TextAlign.Center,
      )
    }
  }
}

/** A square tile of [color] with 8 dp corners, its [content] centred. */
@Composable
internal fun Tile(
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit = {},
) {
  Box(
      modifier.aspectRatio(1f).clip(TILE_SHAPE).background(color),
      contentAlignment = Alignment.Center,
  ) {
    content()
  }
}

internal const val COLUMNS = 3

/** Figma's loading frame: five rows of grey tiles. */
internal const val LOADING_TILES = 15

private val TILE_SHAPE = RoundedCornerShape(8.dp)

internal val GRID_SPACING = 4.dp

/** From the meta row to the banner or the grid (Figma 121 → 136). */
private val HEADING_GAP = 15.dp

/** From the offline banner to the grid. */
private val BANNER_GAP = 12.dp

/** Figma section 26's colors (its variables), where they differ from the app theme's. */
internal val AlbumInk2 = Color(0xFF5D5D68)
internal val AlbumGreen = Color(0xFF2F9E6B)
internal val AlbumGreenSoft = Color(0xFFE5F4EC)

/** The placeholder tiles' colors, in Figma's order; a full-screen photo uses its tile's. */
internal val PLACEHOLDER_COLORS =
    listOf(
        Color(0xFFEAF0FD),
        Color(0xFFFDEDED),
        AlbumGreenSoft,
        Color(0xFFFBF1E1),
        Color(0xFFDCEAD3),
        Color(0xFFCFE1F2),
        Color(0xFFF5F5F2),
    )

/** Figma's "Fri 3 Oct". */
internal val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM")

internal fun jakarta(weight: FontWeight, size: Int, lineHeight: Float? = null) =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = weight,
            fontSize = size.sp,
            lineHeight = lineHeight?.sp ?: TextStyle.Default.lineHeight,
        )
        .exact()

private val TITLE_STYLE = jakarta(FontWeight.ExtraBold, 22)
internal val META_STYLE = jakarta(FontWeight.Normal, 13)
private val PILL_STYLE = jakarta(FontWeight.Bold, 12)
private val OFFLINE_STYLE = jakarta(FontWeight.SemiBold, 13, 19f)
private val NOT_SAVED_STYLE = jakarta(FontWeight.SemiBold, 11, 14f)
private val EMPTY_TITLE_STYLE = jakarta(FontWeight.Bold, 17)
private val EMPTY_BODY_STYLE = jakarta(FontWeight.Normal, 14, 20f)
