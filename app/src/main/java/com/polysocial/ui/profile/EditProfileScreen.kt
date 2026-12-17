// Contributors: OpenAI Codex (profile edit pending and failed sync notices, #644).
// Contributors: OpenAI Codex (bio field, counter and visibility hint, #449).
// Contributors: OpenAI Codex (profile editor reusing setup fields and chips, #235).
// Contributors: Claude (Sonnet 5.5, Anthropic) (its own screen tag now the pencil is gone, #495).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #449).
// Contributors: OpenAI Codex (username field and validation feedback, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #451).
// Contributors: OpenAI Codex (share profile sync feedback with My profile, #644).
package com.polysocial.ui.profile

import android.Manifest
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.user.INTERESTS
import com.polysocial.model.user.MAX_PROFILE_BIO_LENGTH
import com.polysocial.model.user.ProfileDetailsSync
import com.polysocial.model.user.SECTIONS
import com.polysocial.model.user.YEARS
import com.polysocial.ui.common.ErrorBanner
import com.polysocial.ui.common.ErrorState
import com.polysocial.ui.common.FieldLabel
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.common.PrimaryButton
import com.polysocial.ui.common.ShownPhoto
import com.polysocial.ui.common.openAppSettings
import com.polysocial.ui.friend.hasCameraPermission
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Surface

object EditProfileTags {
  const val SCREEN = "edit_profile_screen"
  const val BACK = "edit_profile_back"
  const val SECTION = "edit_profile_section"
  const val YEAR = "edit_profile_year"
  const val BIO = "edit_profile_bio"
  const val BIO_COUNTER = "edit_profile_bio_counter"
  const val BIO_HINT = "edit_profile_bio_hint"
  const val SAVE = "edit_profile_save"
  const val USERNAME = "edit_profile_username"
  const val USERNAME_ERROR = "edit_profile_username_error"
  const val ERROR = "edit_profile_error"
  const val SYNC = "edit_profile_sync"

  fun section(value: String) = "edit_profile_section_$value"

  fun year(value: String) = "edit_profile_year_$value"

  fun interest(value: String) = "edit_profile_interest_$value"
}

/** Navigation boundary: only a confirmed save returns to Profile, once per visit. */
@Composable
fun EditProfileRoute(onBack: () -> Unit, viewModel: EditProfileViewModel = hiltViewModel()) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val saved = (state as? EditProfileState.Editing)?.saved == true
  var reported by rememberSaveable { mutableStateOf(false) }
  val back by rememberUpdatedState(onBack)
  LaunchedEffect(saved) {
    if (saved && !reported) {
      reported = true
      back()
    }
  }
  val photo by viewModel.photo.collectAsStateWithLifecycle()
  EditProfileScreen(
      state,
      onBack,
      viewModel::retry,
      viewModel::section,
      viewModel::year,
      viewModel::toggleInterest,
      viewModel::save,
      viewModel::bio,
      viewModel::username,
      photo,
      rememberPhotoActions(viewModel),
  )
}

/**
 * The photo row's actions (#453): the system photo picker, and the camera app once the camera
 * permission is granted, asked only when "Take a photo" is tapped. A refused permission says so,
 * with Open settings as on the QR scanner; back from Settings, the row checks again. Each picked or
 * taken photo goes to [viewModel], which prepares and uploads it.
 */
@Composable
private fun rememberPhotoActions(viewModel: EditProfileViewModel): EditPhotoActions {
  val context = LocalContext.current
  // Where the camera app saves, kept across a configuration change while it is open.
  var cameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
  val gallery =
      rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) {
        viewModel.photoPicked(it)
      }
  val camera =
      rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        cameraUri?.let { viewModel.photoTaken(it, saved) }
        cameraUri = null
      }
  val takePhoto = {
    viewModel.cameraTarget()?.let { uri ->
      cameraUri = uri
      try {
        camera.launch(uri)
      } catch (e: ActivityNotFoundException) {
        cameraUri = null
        viewModel.cameraUnavailable()
      }
    }
  }
  val permission =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) takePhoto() else viewModel.cameraDenied()
      }
  LifecycleResumeEffect(viewModel) {
    if (context.hasCameraPermission()) viewModel.cameraAllowed()
    onPauseOrDispose {}
  }
  return EditPhotoActions(
      onGallery = {
        try {
          gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: ActivityNotFoundException) {
          viewModel.galleryUnavailable()
        }
      },
      onCamera = {
        if (context.hasCameraPermission()) takePhoto()
        else permission.launch(Manifest.permission.CAMERA)
      },
      onRemove = viewModel::removePhoto,
      onRetry = viewModel::retryPhoto,
      onOpenSettings = { context.openAppSettings() },
  )
}

/**
 * Reuses onboarding's fixed-list pickers and optional interest chips, with the optional username
 * below section and year. The optional photo ([EditPhotoRow], #453) comes first: [photo] is the one
 * shown, and [photoActions] what its row does.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditProfileScreen(
    state: EditProfileState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onSection: (String) -> Unit,
    onYear: (String) -> Unit,
    onInterest: (String) -> Unit,
    onSave: () -> Unit,
    onBio: (String) -> Unit,
    onUsername: (String) -> Unit,
    photo: ShownPhoto? = null,
    photoActions: EditPhotoActions = EditPhotoActions(),
) {
  val form = state as? EditProfileState.Editing
  val locked = form?.locked == true
  val backLocked = form?.backLocked == true
  BackHandler(backLocked) {}
  Column(
      Modifier.fillMaxSize()
          .background(Bg)
          .windowInsetsPadding(WindowInsets.safeDrawing)
          .testTag(EditProfileTags.SCREEN)
  ) {
    Column(Modifier.padding(horizontal = 20.dp)) {
      ProfileTopBar(onBack, !backLocked, step = null, backTag = EditProfileTags.BACK)
      Spacer(Modifier.height(11.5.dp))
      StepHeading(R.string.action_edit_profile, R.string.edit_profile_subtitle)
    }
    when (state) {
      EditProfileState.Loading -> LoadingState(stringResource(R.string.edit_profile_loading))
      EditProfileState.CouldNotLoad ->
          ErrorState(
              stringResource(R.string.edit_profile_load_failed),
              stringResource(R.string.edit_profile_load_failed_body),
              onRetry,
          )
      is EditProfileState.Editing ->
          Column(
              Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
          ) {
            Spacer(Modifier.height(24.dp))
            EditPhotoRow(state.original.displayName, state.photo, photo, !locked, photoActions)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              Picker(
                  R.string.profile_section,
                  state.section,
                  SECTIONS,
                  onSection,
                  EditProfileTags.SECTION,
                  EditProfileTags::section,
                  14.dp,
                  Modifier.weight(1f),
                  !locked,
              )
              Picker(
                  R.string.profile_year,
                  state.year,
                  YEARS,
                  onYear,
                  EditProfileTags.YEAR,
                  EditProfileTags::year,
                  13.dp,
                  Modifier.weight(1f),
                  !locked,
              )
            }
            Spacer(Modifier.height(24.dp))
            EditUsernameField(state, onUsername)
            Spacer(Modifier.height(24.dp))
            BioField(state.bio, onBio, !locked)
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.profile_interests_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.profile_interests_subtitle),
                color = Ink2,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              INTERESTS.forEach { code ->
                InterestChip(
                    code,
                    code in state.interests,
                    !locked,
                    { onInterest(code) },
                    EditProfileTags.interest(code),
                )
              }
            }
            Spacer(Modifier.height(24.dp))
            if (state.failure == null || state.detailsSync == ProfileDetailsSync.Pending) {
              ProfileDetailsSyncNotice(state.detailsSync, EditProfileTags.SYNC)
            }
            if (state.detailsSync != ProfileDetailsSync.Idle) Spacer(Modifier.height(16.dp))
            state.failure?.let {
              ErrorBanner(
                  stringResource(R.string.edit_profile_save_failed),
                  stringResource(
                      if (it == EditProfileState.Failure.OFFLINE) R.string.edit_profile_offline
                      else R.string.edit_profile_save_failed_body
                  ),
                  it == EditProfileState.Failure.OFFLINE,
                  EditProfileTags.ERROR,
              )
              Spacer(Modifier.height(16.dp))
            }
            PrimaryButton(
                stringResource(
                    if (state.failure == null) R.string.edit_profile_save else R.string.retry
                ),
                enabled = !locked && state.valid && state.changed,
                tag = EditProfileTags.SAVE,
                loading = state.saving && state.detailsSync != ProfileDetailsSync.Pending,
                onClick = onSave,
            )
            Spacer(Modifier.height(28.dp))
          }
    }
  }
}

@Composable
private fun BioField(value: String, onChange: (String) -> Unit, enabled: Boolean) {
  val label = stringResource(R.string.edit_profile_bio)
  val shape = RoundedCornerShape(12.dp)
  FieldLabel(R.string.edit_profile_bio)
  Spacer(Modifier.height(6.dp))
  BasicTextField(
      value = value,
      onValueChange = onChange,
      enabled = enabled,
      textStyle = MaterialTheme.typography.bodyMedium.copy(color = Ink),
      cursorBrush = SolidColor(Ink),
      modifier =
          Modifier.fillMaxWidth()
              .heightIn(min = 74.dp)
              .background(Surface, shape)
              .border(1.dp, Border, shape)
              .padding(12.dp)
              .semantics { contentDescription = label }
              .testTag(EditProfileTags.BIO),
  )
  Spacer(Modifier.height(16.dp))
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(
        stringResource(R.string.edit_profile_bio_hint),
        Modifier.weight(1f).testTag(EditProfileTags.BIO_HINT),
        color = Ink2,
        style = MaterialTheme.typography.bodySmall,
    )
    Text(
        stringResource(R.string.edit_profile_bio_count, value.length, MAX_PROFILE_BIO_LENGTH),
        Modifier.testTag(EditProfileTags.BIO_COUNTER),
        color = Ink2,
        style = MaterialTheme.typography.bodySmall,
    )
  }
}

/** Pending and failed details saves, shown in both the editor and its parent profile. */
@Composable
internal fun ProfileDetailsSyncNotice(sync: ProfileDetailsSync, tag: String) {
  when (sync) {
    ProfileDetailsSync.Pending ->
        Text(
            stringResource(R.string.edit_profile_sync_pending),
            Modifier.testTag(tag).semantics { liveRegion = LiveRegionMode.Polite },
            color = Ink2,
            style = MaterialTheme.typography.bodyMedium,
        )
    ProfileDetailsSync.Failed ->
        ErrorBanner(
            stringResource(R.string.edit_profile_save_failed),
            stringResource(R.string.edit_profile_sync_failed_body),
            false,
            tag,
        )
    ProfileDetailsSync.Idle -> Unit
  }
}
