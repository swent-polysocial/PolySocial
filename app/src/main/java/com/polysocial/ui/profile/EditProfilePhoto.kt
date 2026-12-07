// Contributors: Claude
package com.polysocial.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.ui.common.ActionMenu
import com.polysocial.ui.common.ActionMenuItem
import com.polysocial.ui.common.ErrorBanner
import com.polysocial.ui.common.ShownPhoto
import com.polysocial.ui.common.StudentAvatar
import com.polysocial.ui.common.TextLink
import com.polysocial.ui.common.screenTextStyle
import com.polysocial.ui.common.studentInitials
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.SuccessSoft

/** Edit profile's photo (#453): whether there is one, and what is happening to it. */
data class EditPhotoState(
    /** Whether the profile has a photo now, so Change photo and Remove photo are offered. */
    val hasPhoto: Boolean = false,
    val busy: Busy? = null,
    val problem: Problem? = null,
    /** What Try again does after [Problem.OFFLINE] or [Problem.FAILED]; null otherwise. */
    val retry: Retry? = null,
) {
  enum class Busy {
    SAVING,
    REMOVING,
  }

  enum class Problem {
    /**
     * The device is offline: nothing is queued, but a connection lost after the file step may
     * already have changed the photo, so the message only asks to connect and try again.
     */
    OFFLINE,
    FAILED,
    /** The picked or taken file isn't an image the app can use. */
    INVALID_IMAGE,
    CAMERA_DENIED,
    /** No camera app could take a photo, or there was no file to give it. */
    CAMERA_UNAVAILABLE,
    GALLERY_UNAVAILABLE,
  }

  sealed interface Retry {
    /** Uploads [jpeg] again: the photo already prepared, never picked twice. */
    class Upload(val jpeg: ByteArray) : Retry

    data object Remove : Retry
  }
}

/** What the photo row's controls do; the route wires them to the picker, camera and ViewModel. */
class EditPhotoActions(
    val onGallery: () -> Unit = {},
    val onCamera: () -> Unit = {},
    val onRemove: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
)

object EditPhotoTags {
  const val ROW = "edit_profile_photo"
  const val INITIALS = "edit_profile_photo_initials"
  const val BUSY = "edit_profile_photo_busy"
  const val GALLERY = "edit_profile_photo_gallery"
  const val CAMERA = "edit_profile_photo_camera"
  const val REMOVE = "edit_profile_photo_remove"
  const val PROBLEM = "edit_profile_photo_problem"
  const val TRY_AGAIN = "edit_profile_photo_try_again"
  const val OPEN_SETTINGS = "edit_profile_photo_open_settings"
}

/**
 * Figma's "Optional profile photo" row (#367's Edit profile frames): [shown] or the initials of
 * [name] in a 60 dp circle, then "Add photo" (or Change photo) and Figma's hint; Privacy & data
 * says the photo stays visible on a private profile (Sprint 9 PO). Tapping the row opens the shared
 * [ActionMenu]: choose from the gallery, take a photo, and remove it when there is one. While a
 * photo is saved or removed, the avatar shows a spinner and the row can't be tapped; a problem
 * shows under it, with Try again or Open settings when either helps. [enabled] is false while the
 * rest of the form saves.
 */
@Composable
internal fun EditPhotoRow(
    name: String,
    photo: EditPhotoState,
    shown: ShownPhoto?,
    enabled: Boolean,
    actions: EditPhotoActions,
) {
  var menu by remember { mutableStateOf(false) }
  val busy = photo.busy
  Box {
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = enabled && busy == null, role = Role.Button) { menu = true }
            .testTag(EditPhotoTags.ROW),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(contentAlignment = Alignment.Center) {
        StudentAvatar(shown, Modifier.size(60.dp).background(SuccessSoft, CircleShape)) {
          Text(
              studentInitials(name),
              color = Ink,
              style = screenTextStyle(19, 24f, FontWeight.Bold),
              modifier = Modifier.testTag(EditPhotoTags.INITIALS),
          )
        }
        if (busy != null) {
          Box(
              Modifier.matchParentSize().background(Ink.copy(alpha = 0.4f), CircleShape),
              contentAlignment = Alignment.Center,
          ) {
            CircularProgressIndicator(
                Modifier.size(22.dp).testTag(EditPhotoTags.BUSY),
                color = Bg,
                strokeWidth = 2.dp,
            )
          }
        }
      }
      Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            stringResource(photoTitle(photo)),
            color = Ink,
            style = screenTextStyle(15, 19f, FontWeight.Bold),
        )
        Text(
            stringResource(R.string.edit_profile_photo_hint),
            color = Ink2,
            style = screenTextStyle(12, 15f),
        )
      }
    }
    ActionMenu(
        expanded = menu,
        onDismissRequest = { menu = false },
        items =
            listOfNotNull(
                ActionMenuItem(
                    stringResource(R.string.edit_profile_photo_gallery),
                    EditPhotoTags.GALLERY,
                    actions.onGallery,
                ),
                ActionMenuItem(
                    stringResource(R.string.edit_profile_photo_camera),
                    EditPhotoTags.CAMERA,
                    actions.onCamera,
                ),
                if (photo.hasPhoto)
                    ActionMenuItem(
                        stringResource(R.string.edit_profile_photo_remove),
                        EditPhotoTags.REMOVE,
                        actions.onRemove,
                    )
                else null,
            ),
    )
  }
  photo.problem?.let { PhotoProblem(it, photo.retry, enabled, actions) }
}

private fun photoTitle(photo: EditPhotoState): Int =
    when {
      photo.busy == EditPhotoState.Busy.SAVING -> R.string.edit_profile_photo_saving
      photo.busy == EditPhotoState.Busy.REMOVING -> R.string.edit_profile_photo_removing
      photo.hasPhoto -> R.string.edit_profile_photo_change
      else -> R.string.edit_profile_photo_add
    }

/**
 * The form's red banner ([ErrorBanner]) for a photo [problem], then its way out: Try again when
 * there is something to [retry], Open settings for a denied camera. Otherwise the row itself is the
 * way out (another photo, or the other source).
 */
@Composable
private fun PhotoProblem(
    problem: EditPhotoState.Problem,
    retry: EditPhotoState.Retry?,
    enabled: Boolean,
    actions: EditPhotoActions,
) {
  val (title, body) =
      when (problem) {
        EditPhotoState.Problem.OFFLINE,
        EditPhotoState.Problem.FAILED ->
            (if (retry == EditPhotoState.Retry.Remove) R.string.edit_profile_photo_remove_failed
            else R.string.edit_profile_photo_save_failed) to
                (if (problem == EditPhotoState.Problem.OFFLINE) R.string.edit_profile_photo_offline
                else R.string.edit_profile_photo_failed_body)
        EditPhotoState.Problem.INVALID_IMAGE ->
            R.string.edit_profile_photo_invalid_title to R.string.edit_profile_photo_invalid_body
        EditPhotoState.Problem.CAMERA_DENIED ->
            R.string.edit_profile_photo_camera_off_title to
                R.string.edit_profile_photo_camera_off_body
        EditPhotoState.Problem.CAMERA_UNAVAILABLE ->
            R.string.edit_profile_photo_no_camera_title to
                R.string.edit_profile_photo_no_camera_body
        EditPhotoState.Problem.GALLERY_UNAVAILABLE ->
            R.string.edit_profile_photo_no_gallery_title to
                R.string.edit_profile_photo_no_gallery_body
      }
  val link =
      when {
        retry != null -> R.string.edit_profile_photo_try_again to EditPhotoTags.TRY_AGAIN
        problem == EditPhotoState.Problem.CAMERA_DENIED ->
            R.string.edit_profile_photo_open_settings to EditPhotoTags.OPEN_SETTINGS
        else -> null
      }
  Spacer(Modifier.height(12.dp))
  ErrorBanner(
      stringResource(title),
      stringResource(body),
      offline = problem == EditPhotoState.Problem.OFFLINE,
      tag = EditPhotoTags.PROBLEM,
  )
  link?.let { (text, tag) ->
    TextLink(
        stringResource(text),
        onClick = if (retry != null) actions.onRetry else actions.onOpenSettings,
        modifier = Modifier.testTag(tag),
        enabled = enabled,
        contentPadding = PaddingValues(vertical = 13.dp),
    )
  }
}
