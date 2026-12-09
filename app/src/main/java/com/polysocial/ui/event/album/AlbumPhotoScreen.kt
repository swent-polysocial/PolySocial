// Contributors: Claude (Opus 5.5, Anthropic) (the full-screen photo and its Delete, from Figma
// section 26, #426; Delete passes the photo's upload, after Lucas's review); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.photo.Photo
import com.polysocial.ui.common.CenteredConfirmationSheet
import com.polysocial.ui.common.NoticeSnackbar
import com.polysocial.ui.theme.Ink
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.distinctUntilChanged

/** Test tags of the full-screen photo. */
object AlbumPhotoTags {
  const val SCREEN = "album_photo_screen"
  const val CLOSE = "album_photo_close"
  const val UPLOADER = "album_photo_uploader"
  const val TIME = "album_photo_time"
  const val DELETE = "album_photo_delete"
  const val POSITION = "album_photo_position"
  const val PAGER = "album_photo_pager"
  const val NOT_SAVED = "album_photo_not_saved"
  const val PLACEHOLDER = "album_photo_placeholder"
  const val CONFIRM_DELETE = "album_photo_confirm_delete"
  const val CANCEL_DELETE = "album_photo_cancel_delete"
  const val NOTICE = "album_photo_notice"
  const val TRY_AGAIN = "album_photo_try_again"

  /** The decoded picture of the photo [id]. */
  fun photo(id: String) = "album_photo_image_$id"
}

/**
 * The photo in the navigation arguments, full screen (#426). Close and Back call [onBack], and so
 * does a photo that has nothing left to show ([AlbumPhotoUiState.Closed]): the album then shows
 * why.
 */
@Composable
fun AlbumPhotoRoute(onBack: () -> Unit, viewModel: AlbumPhotoViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val back by rememberUpdatedState(onBack)
  BackHandler(onBack = onBack)
  LaunchedEffect(state is AlbumPhotoUiState.Closed) {
    if (state is AlbumPhotoUiState.Closed) back()
  }
  AlbumPhotoScreen(
      state,
      AlbumPhotoActions(
          onClose = onBack,
          onSelect = viewModel::select,
          onAskDelete = viewModel::askDelete,
          onConfirmDelete = viewModel::confirmDelete,
          onCloseDelete = viewModel::closeDelete,
      ),
  )
}

/** What the full-screen photo's controls do. */
data class AlbumPhotoActions(
    val onClose: () -> Unit,
    val onSelect: (photoId: String) -> Unit,
    val onAskDelete: (Photo) -> Unit,
    val onConfirmDelete: () -> Unit,
    val onCloseDelete: () -> Unit,
)

/**
 * Draws [state] as Figma's full-screen photo frames: someone else's (13), your own with Delete
 * (14), its confirmation (15), its failure with Try again (16), not saved on this device (17) and
 * an association viewing a student's photo, with the time alone (20). A swipe moves between the
 * album's photos.
 */
@Composable
fun AlbumPhotoScreen(
    state: AlbumPhotoUiState,
    actions: AlbumPhotoActions,
    modifier: Modifier = Modifier,
) {
  Box(
      modifier
          .fillMaxSize()
          .background(Ink)
          .statusBarsPadding()
          .navigationBarsPadding()
          .testTag(AlbumPhotoTags.SCREEN)
  ) {
    when (state) {
      AlbumPhotoUiState.Loading,
      AlbumPhotoUiState.Closed -> Header(page = null, onClose = actions.onClose, onDelete = {})
      is AlbumPhotoUiState.Viewing -> Viewing(state, actions)
    }
  }
}

@Composable
private fun Viewing(state: AlbumPhotoUiState.Viewing, actions: AlbumPhotoActions) {
  val current = state.current
  Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
      Header(current, actions.onClose) { actions.onAskDelete(current.photo) }
      Pager(state, actions.onSelect, Modifier.weight(1f))
      Text(
          stringResource(R.string.album_photo_position, state.index + 1, state.pages.size),
          style = POSITION_STYLE,
          color = PhotoGrey,
          textAlign = TextAlign.Center,
          modifier =
              Modifier.fillMaxWidth()
                  .padding(top = 34.dp, bottom = 120.dp)
                  .testTag(AlbumPhotoTags.POSITION),
      )
    }
    val deletion = state.deletion
    when (deletion?.stage) {
      PhotoDeletion.Stage.CONFIRMING -> DeleteSheet(actions)
      PhotoDeletion.Stage.OFFLINE,
      PhotoDeletion.Stage.FAILED ->
          NoticeSnackbar(
              message =
                  stringResource(
                      if (deletion.stage == PhotoDeletion.Stage.OFFLINE)
                          R.string.album_photo_delete_offline
                      else R.string.album_photo_delete_failed
                  ),
              action = stringResource(R.string.album_photo_try_again),
              onAction = actions.onConfirmDelete,
              onDismiss = actions.onCloseDelete,
              tag = AlbumPhotoTags.NOTICE,
              actionTag = AlbumPhotoTags.TRY_AGAIN,
              modifier =
                  Modifier.align(Alignment.BottomCenter)
                      .padding(horizontal = 20.dp, vertical = 36.dp),
          )
      PhotoDeletion.Stage.DELETING,
      null -> {}
    }
  }
}

/**
 * Close, then whose photo it is and when (Figma 64 dp from the left), and Delete on the viewer's
 * own photo. [page] is null while loading: Close alone.
 */
@Composable
private fun Header(page: PhotoPage?, onClose: () -> Unit, onDelete: () -> Unit) {
  Row(
      Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(onClick = onClose, modifier = Modifier.size(44.dp).testTag(AlbumPhotoTags.CLOSE)) {
      Icon(
          painterResource(R.drawable.ic_close),
          contentDescription = stringResource(R.string.album_photo_close),
          tint = Color.White,
          modifier = Modifier.size(22.dp),
      )
    }
    Spacer(Modifier.width(8.dp))
    if (page != null) {
      Column(Modifier.weight(1f)) {
        val time = page.takenAt?.format(TIME_FORMAT)
        when (val uploader = page.uploader) {
          PhotoUploader.Unnamed ->
              // Frame 20: the time alone, in the name's style.
              if (time != null) HeaderTitle(time, AlbumPhotoTags.TIME)
          PhotoUploader.You -> {
            HeaderTitle(stringResource(R.string.album_photo_you), AlbumPhotoTags.UPLOADER)
            if (time != null) HeaderTime(time)
          }
          is PhotoUploader.Named -> {
            HeaderTitle(uploader.name, AlbumPhotoTags.UPLOADER)
            if (time != null) HeaderTime(time)
          }
        }
      }
      if (page.uploader == PhotoUploader.You) {
        IconButton(
            onClick = onDelete,
            modifier = Modifier.size(44.dp).testTag(AlbumPhotoTags.DELETE),
        ) {
          Icon(
              painterResource(R.drawable.ic_delete_account_trash),
              contentDescription = stringResource(R.string.album_photo_delete),
              tint = Color.White,
              modifier = Modifier.size(22.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun HeaderTitle(text: String, tag: String) {
  Text(text, style = UPLOADER_STYLE, color = Color.White, modifier = Modifier.testTag(tag))
}

@Composable
private fun HeaderTime(text: String) {
  Text(
      text,
      style = TIME_STYLE,
      color = PhotoGrey,
      modifier = Modifier.testTag(AlbumPhotoTags.TIME),
  )
}

/**
 * The album's photos, one per page, on [state]'s page; a settled swipe calls [onSelect]. When the
 * shown photo goes (deleted), the pager follows [state] to the photo in its place.
 */
@Composable
private fun Pager(
    state: AlbumPhotoUiState.Viewing,
    onSelect: (String) -> Unit,
    modifier: Modifier,
) {
  val pager = rememberPagerState(initialPage = state.index) { state.pages.size }
  val pages by rememberUpdatedState(state.pages)
  val select by rememberUpdatedState(onSelect)
  LaunchedEffect(state.current.photo.id, state.index) {
    if (pager.currentPage != state.index) pager.scrollToPage(state.index)
  }
  LaunchedEffect(pager) {
    snapshotFlow { pager.settledPage }
        .distinctUntilChanged()
        .collect { page -> pages.getOrNull(page)?.let { select(it.photo.id) } }
  }
  HorizontalPager(
      state = pager,
      key = { state.pages.getOrNull(it)?.photo?.id ?: it },
      modifier = modifier.fillMaxWidth().testTag(AlbumPhotoTags.PAGER),
  ) { index ->
    val page = state.pages.getOrNull(index) ?: return@HorizontalPager
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      PhotoPicture(page, index, state.pages.size, state.offline)
    }
  }
}

/**
 * One photo: its picture, decoded off the main thread, or while there is none Figma's placeholder
 * (loading, or a download that failed online) or "not saved on this phone" (offline, frame 17).
 */
@Composable
private fun PhotoPicture(page: PhotoPage, index: Int, count: Int, offline: Boolean) {
  val description = stringResource(R.string.album_photo, index + 1, count)
  when (val image = page.image) {
    is PhotoImage.Shown -> {
      val decoded = decodedImage(image.bytes)
      val bitmap = decoded?.image
      if (bitmap == null) Placeholder(index, description)
      else
          Image(
              bitmap,
              contentDescription = description,
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize().testTag(AlbumPhotoTags.photo(page.photo.id)),
          )
    }
    PhotoImage.Loading -> Placeholder(index, description)
    PhotoImage.Missing -> if (offline) NotSaved(description) else Placeholder(index, description)
  }
}

/** Figma's 360 × 480 photo placeholder, in the color of the photo's tile in the grid. */
@Composable
private fun Placeholder(index: Int, description: String) {
  Box(
      Modifier.fillMaxWidth()
          .aspectRatio(PHOTO_ASPECT)
          .background(PLACEHOLDER_COLORS[index % PLACEHOLDER_COLORS.size])
          .semantics { contentDescription = description }
          .testTag(AlbumPhotoTags.PLACEHOLDER),
      contentAlignment = Alignment.Center,
  ) {
    Icon(
        painterResource(R.drawable.ic_album_photo),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = Modifier.size(48.dp),
    )
  }
}

/** Frame 17: the cloud and "This photo isn't saved on this phone…". */
@Composable
private fun NotSaved(description: String) {
  Column(
      Modifier.width(280.dp)
          .semantics { contentDescription = description }
          .testTag(AlbumPhotoTags.NOT_SAVED),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Icon(
        painterResource(R.drawable.ic_cloud_off),
        contentDescription = null,
        tint = Color.Unspecified,
        modifier = Modifier.size(40.dp),
    )
    Text(
        stringResource(R.string.album_photo_not_saved),
        style = NOT_SAVED_STYLE,
        color = PhotoGrey,
        textAlign = TextAlign.Center,
    )
  }
}

/** Frame 15: Delete's confirmation, the Unsend sheet's design. */
@Composable
private fun DeleteSheet(actions: AlbumPhotoActions) {
  CenteredConfirmationSheet(
      icon = R.drawable.ic_chats_delete_for_me,
      title = stringResource(R.string.album_photo_delete_title),
      body = stringResource(R.string.album_photo_delete_body),
      confirm = stringResource(R.string.album_photo_delete_confirm),
      keep = R.string.album_photo_delete_cancel,
      confirmTag = AlbumPhotoTags.CONFIRM_DELETE,
      keepTag = AlbumPhotoTags.CANCEL_DELETE,
      onConfirm = actions.onConfirmDelete,
      onKeep = actions.onCloseDelete,
  )
}

/** Figma's grey on the dark screen (the time, the position, frame 17's text). */
private val PhotoGrey = Color(0xFF9B9BA5)

/** Figma's photo area: 360 × 480. */
private const val PHOTO_ASPECT = 360f / 480f

/** Figma's "Fri 3 Oct · 22:02". */
private val TIME_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM · HH:mm")

private val UPLOADER_STYLE = jakarta(FontWeight.Bold, 15)
private val TIME_STYLE = jakarta(FontWeight.Normal, 12)
private val POSITION_STYLE = jakarta(FontWeight.Normal, 13)
private val NOT_SAVED_STYLE = jakarta(FontWeight.Normal, 14, 20f)
