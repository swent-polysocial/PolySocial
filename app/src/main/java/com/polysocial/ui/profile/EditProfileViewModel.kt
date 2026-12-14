// Contributors: OpenAI Codex (profile edit sync state and retry, #644).
// Contributors: OpenAI Codex (optional bio and retryable saves, #449).
// Contributors: OpenAI Codex (student profile editing and retryable saves, #235).
// Contributors: OpenAI Codex (optional username validation, claims and retry, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (documented which fields the claim-then-save
// path writes, #451 review).
package com.polysocial.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.CameraPhotoFile
import com.polysocial.model.user.EnsurePublicProfileResult
import com.polysocial.model.user.INTERESTS
import com.polysocial.model.user.MAX_PROFILE_BIO_LENGTH
import com.polysocial.model.user.PrepareProfilePhotoResult
import com.polysocial.model.user.ProfileDetailsSync
import com.polysocial.model.user.ProfilePhotoPreparer
import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.RemoveProfilePhotoResult
import com.polysocial.model.user.SECTIONS
import com.polysocial.model.user.SetProfilePhotoResult
import com.polysocial.model.user.SetUsernameResult
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameError
import com.polysocial.model.user.UsernameRepository
import com.polysocial.model.user.YEARS
import com.polysocial.model.user.normalizeUsername
import com.polysocial.model.user.usernameError
import com.polysocial.ui.common.ShownPhoto
import com.polysocial.ui.common.toShownPhoto
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal const val PROFILE_EDITOR_READ_TIMEOUT_MILLIS = 10_000L

/** The editor retains all values after a failed write; only a confirmed update closes it. */
sealed interface EditProfileState {
  data object Loading : EditProfileState

  data object CouldNotLoad : EditProfileState

  data class Editing(
      val original: UserProfile,
      val section: String = original.section,
      val year: String = original.year,
      val interests: Set<String> = original.interests,
      val bio: String = original.bio.orEmpty(),
      val username: String = original.username.orEmpty(),
      val usernameProblem: UsernameProblem? = null,
      val saving: Boolean = false,
      val detailsSync: ProfileDetailsSync = ProfileDetailsSync.Idle,
      val failure: Failure? = null,
      val saved: Boolean = false,
      val photo: EditPhotoState = EditPhotoState(hasPhoto = original.photoUpdatedAt != null),
  ) : EditProfileState {
    /** While the form or the photo (#453) saves, nothing else can change, and Back waits. */
    val locked
      get() = saving || saved || photo.busy != null || detailsSync == ProfileDetailsSync.Pending

    /** A submitted write can finish while the student is back on Profile. */
    val backLocked
      get() = saved || photo.busy != null || (saving && detailsSync != ProfileDetailsSync.Pending)

    val valid
      get() = section in SECTIONS && year in YEARS && usernameProblem == null

    val usernameChanged
      get() = username != original.username.orEmpty()

    // Preserve an untouched legacy bio when a different field is edited.
    val editedBio: String?
      get() = if (bio == original.bio.orEmpty()) original.bio else bio.trim().ifEmpty { null }

    val changed
      get() = usernameChanged || detailsChanged

    /**
     * Every edited field except the username, saved together after the claim. A new profile field
     * belongs here, not only in [changed]: otherwise a save that also renames would claim the name
     * and skip writing that field.
     */
    val detailsChanged
      get() =
          section != original.section ||
              year != original.year ||
              interests != original.interests ||
              editedBio != original.bio
  }

  enum class UsernameProblem {
    FORMAT,
    RESERVED,
    TAKEN,
  }

  enum class Failure {
    OFFLINE,
    UNEXPECTED,
  }
}

/**
 * Edits the signed-in student's optional username, section, year, interests and bio. The repository
 * writes the private and public copies together. Each visit is scoped to its navigation entry; a
 * different account can never save the previous account's form. Missing or failed reads offer Retry
 * and Back, and a failed write retains the form for an explicit retry.
 *
 * The optional photo (#453) is saved on its own, as soon as it is picked or taken, and removed at
 * once: [photoPicked] and [photoTaken] prepare it ([ProfilePhotoPreparer]) and upload it through
 * [ProfilePhotoRepository], which refuses offline without queuing. A failed upload or removal keeps
 * what Try again ([retryPhoto]) needs, the prepared photo included, so nothing is picked or
 * prepared twice. The camera's own file ([CameraPhotoFile]) is deleted once it is prepared. A photo
 * that arrives before the profile has loaded waits for it, the latest one only: Android may close
 * the app while the camera app or the picker is open, and the screen it opens again gets the photo
 * while it reads the profile.
 */
@HiltViewModel
class EditProfileViewModel
@Inject
constructor(
    private val auth: AuthRepository,
    private val profiles: UserProfileRepository,
    private val usernames: UsernameRepository,
    private val photos: ProfilePhotoRepository,
    private val preparer: ProfilePhotoPreparer,
    private val camera: CameraPhotoFile,
) : ViewModel() {
  private val uid = auth.currentUser()?.uid
  private val state = MutableStateFlow<EditProfileState>(EditProfileState.Loading)
  val uiState = state.asStateFlow()

  // Kept apart from the form, which a save writes back whole, so a read answering meanwhile stays.
  private val shownPhoto = MutableStateFlow<ShownPhoto?>(null)

  /** The photo the avatar shows (#453), or null for the initials. */
  val photo = shownPhoto.asStateFlow()
  private var photoRead: Job? = null

  /**
   * A photo picked or taken while the form wasn't loaded, used once it is; [taken] by the camera.
   */
  private class PendingPhoto(val uri: Uri, val taken: Boolean)

  private var pending: PendingPhoto? = null

  private var detailsSync = ProfileDetailsSync.Idle

  init {
    if (uid != null) {
      viewModelScope.launch {
        profiles.observeDetailsSync(uid).collect { sync ->
          val wasPending = detailsSync == ProfileDetailsSync.Pending
          detailsSync = sync
          val form = state.value as? EditProfileState.Editing ?: return@collect
          if (wasPending && !form.saving && !form.saved && form.failure == null) {
            // Another visit started this write. Refresh the baseline after confirmation or
            // rollback.
            load()
          } else {
            state.value = form.copy(detailsSync = sync)
          }
        }
      }
    }
    load()
  }

  fun retry() {
    if (state.value == EditProfileState.CouldNotLoad) load()
  }

  fun section(value: String) {
    if (value in SECTIONS) edit { it.copy(section = value) }
  }

  fun year(value: String) {
    if (value in YEARS) edit { it.copy(year = value) }
  }

  fun toggleInterest(value: String) {
    if (value in INTERESTS)
        edit {
          it.copy(
              interests = if (value in it.interests) it.interests - value else it.interests + value
          )
        }
  }

  fun bio(value: String) {
    if (value.length <= MAX_PROFILE_BIO_LENGTH) edit { it.copy(bio = value) }
  }

  fun username(input: String) = edit { form ->
    val name = normalizeUsername(input)
    val problem =
        if (name == form.username) form.usernameProblem
        else if (name.isEmpty() && form.original.username == null) null
        else usernameError(name)?.toProblem()
    form.copy(username = name, usernameProblem = problem)
  }

  private fun UsernameError.toProblem() =
      when (this) {
        UsernameError.FORMAT -> EditProfileState.UsernameProblem.FORMAT
        UsernameError.RESERVED -> EditProfileState.UsernameProblem.RESERVED
      }

  fun save() {
    val form = state.value as? EditProfileState.Editing ?: return
    if (form.locked || !form.valid || !form.changed) return
    state.value = form.copy(saving = true, failure = null)
    viewModelScope.launch {
      var pending = form.copy(failure = null)
      try {
        if (!sameAccount()) {
          state.value = pending.copy(failure = EditProfileState.Failure.UNEXPECTED)
          return@launch
        }
        if (pending.usernameChanged) {
          pending = claimUsername(pending)
          if (pending.failure != null || pending.usernameProblem != null) {
            state.value = pending
            return@launch
          }
        }
        state.value =
            if (pending.detailsChanged) saveDetails(pending) else pending.copy(saved = true)
      } catch (cancelled: CancellationException) {
        state.value = pending.copy(detailsSync = detailsSync)
        throw cancelled
      } catch (_: Exception) {
        state.value = pending.copy(failure = EditProfileState.Failure.UNEXPECTED)
      }
    }
  }

  /** A name-only save must also show on a legacy profile whose public copy is still missing. */
  private suspend fun claimUsername(form: EditProfileState.Editing): EditProfileState.Editing {
    if (!form.detailsChanged) {
      when (profiles.ensurePublicProfile(form.original.uid)) {
        EnsurePublicProfileResult.NetworkError ->
            return form.copy(failure = EditProfileState.Failure.OFFLINE)
        EnsurePublicProfileResult.NotFound,
        EnsurePublicProfileResult.UnexpectedError ->
            return form.copy(failure = EditProfileState.Failure.UNEXPECTED)
        EnsurePublicProfileResult.Created,
        EnsurePublicProfileResult.NotNeeded -> Unit
      }
    }
    if (!sameAccount()) return form.copy(failure = EditProfileState.Failure.UNEXPECTED)
    return when (val result = usernames.setUsername(form.username)) {
      // Keep the confirmed name if the remaining details fail. Retry only the unsaved edits.
      SetUsernameResult.Saved -> form.copy(original = form.original.copy(username = form.username))
      SetUsernameResult.Taken -> form.copy(usernameProblem = EditProfileState.UsernameProblem.TAKEN)
      is SetUsernameResult.Invalid -> form.copy(usernameProblem = result.error.toProblem())
      SetUsernameResult.NetworkError -> form.copy(failure = EditProfileState.Failure.OFFLINE)
      SetUsernameResult.UnexpectedError -> form.copy(failure = EditProfileState.Failure.UNEXPECTED)
    }
  }

  private suspend fun saveDetails(form: EditProfileState.Editing): EditProfileState.Editing {
    if (!sameAccount()) return form.copy(failure = EditProfileState.Failure.UNEXPECTED)
    val updated =
        form.original.copy(
            section = form.section,
            year = form.year,
            interests = form.interests,
            bio = form.editedBio,
        )
    val result = profiles.saveDetails(updated, form.original)
    val settled = form.copy(detailsSync = detailsSync)
    return when (result) {
      UpdateProfileResult.Updated -> settled.copy(saved = true)
      UpdateProfileResult.NetworkError -> settled.copy(failure = EditProfileState.Failure.OFFLINE)
      else -> settled.copy(failure = EditProfileState.Failure.UNEXPECTED)
    }
  }

  private fun sameAccount() =
      auth.currentUser()?.let { it.uid == uid && it.isEmailVerified } == true

  private fun load() {
    state.value = EditProfileState.Loading
    viewModelScope.launch {
      val profile =
          try {
            if (uid == null || !sameAccount()) null
            else
                withTimeoutOrNull(PROFILE_EDITOR_READ_TIMEOUT_MILLIS) {
                  (profiles.getProfile(uid) as? ProfileResult.Found)?.profile
                }
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (_: Exception) {
            null
          }
      state.value =
          if (
              profile != null &&
                  profile.uid == uid &&
                  sameAccount() &&
                  profile.accountType == AccountType.STUDENT
          )
              EditProfileState.Editing(profile, detailsSync = detailsSync)
          else EditProfileState.CouldNotLoad
      if (state.value !is EditProfileState.Editing) return@launch
      profile?.let(::readPhoto)
      pending?.let {
        pending = null
        usePhoto(it.uri, it.taken)
      }
    }
  }

  /**
   * Shows [profile]'s current photo once read; until then, or if it can't be read, the initials. A
   * photo saved or removed meanwhile cancels the read.
   */
  private fun readPhoto(profile: UserProfile) {
    val updatedAt = profile.photoUpdatedAt ?: return
    photoRead = viewModelScope.launch {
      val read = photos.readPhoto(profile.uid, updatedAt).toShownPhoto()
      ensureActive()
      shownPhoto.value = read
    }
  }

  /** A photo picked in the gallery, or null when the picker closed without one. */
  fun photoPicked(uri: Uri?) {
    if (uri != null) usePhoto(uri, taken = false)
  }

  /**
   * Where the camera app saves a new photo: a [CameraPhotoFile] URI, or null when the form can't
   * change or there is no file to give (then the row says the camera couldn't open).
   */
  fun cameraTarget(): Uri? {
    if (photoForm() == null) return null
    return camera.create() ?: null.also { photoProblem(EditPhotoState.Problem.CAMERA_UNAVAILABLE) }
  }

  /** The camera app closed: [saved] when it saved a photo to [uri], from [cameraTarget]. */
  fun photoTaken(uri: Uri, saved: Boolean) {
    if (saved) usePhoto(uri, taken = true) else camera.delete()
  }

  /** The student refused the camera permission: Open settings is the way to allow it. */
  fun cameraDenied() = photoProblem(EditPhotoState.Problem.CAMERA_DENIED)

  /** The camera permission is granted now, for example in Settings: its problem is gone. */
  fun cameraAllowed() = updatePhoto {
    if (it.problem == EditPhotoState.Problem.CAMERA_DENIED) it.copy(problem = null) else it
  }

  /** No camera app could open: its file is deleted, and the gallery is the way out. */
  fun cameraUnavailable() {
    camera.delete()
    photoProblem(EditPhotoState.Problem.CAMERA_UNAVAILABLE)
  }

  /** No app could open the gallery: taking a photo is the way out. */
  fun galleryUnavailable() = photoProblem(EditPhotoState.Problem.GALLERY_UNAVAILABLE)

  /** Removes the profile's photo, at once; offline or failed, Try again removes it again. */
  fun removePhoto() {
    val form = photoForm() ?: return
    if (form.photo.hasPhoto)
        runPhoto(EditPhotoState.Busy.REMOVING, EditPhotoState.Retry.Remove) { remove() }
  }

  /** Tries the failed upload or removal again, with the same prepared photo. */
  fun retryPhoto() {
    val form = photoForm() ?: return
    when (val retry = form.photo.retry) {
      is EditPhotoState.Retry.Upload ->
          runPhoto(EditPhotoState.Busy.SAVING, retry) { upload(retry.jpeg) }
      EditPhotoState.Retry.Remove -> runPhoto(EditPhotoState.Busy.REMOVING, retry) { remove() }
      null -> Unit
    }
  }

  /**
   * Prepares the photo at [uri], then uploads it; a [taken] photo's file is deleted after. Before
   * the form has loaded (or after it couldn't), the photo waits for it instead, replacing any photo
   * already waiting; while the form saves, it is dropped.
   */
  private fun usePhoto(uri: Uri, taken: Boolean) {
    val form = state.value
    if (form !is EditProfileState.Editing) {
      // The camera's file is the same for every photo taken, so only a picked photo replaces it.
      if (pending?.taken == true && !taken) camera.delete()
      pending = PendingPhoto(uri, taken)
      return
    }
    if (form.locked) {
      if (taken) camera.delete()
      return
    }
    runPhoto(EditPhotoState.Busy.SAVING, retry = null) {
      val prepared =
          try {
            preparer.prepare(uri)
          } finally {
            if (taken) camera.delete()
          }
      when (prepared) {
        is PrepareProfilePhotoResult.Prepared -> upload(prepared.jpeg)
        PrepareProfilePhotoResult.Unreadable,
        PrepareProfilePhotoResult.TooLarge -> withProblem(EditPhotoState.Problem.INVALID_IMAGE)
        // Nothing was prepared, so nothing to try again: choosing the photo again prepares it.
        PrepareProfilePhotoResult.UnexpectedError -> withProblem(EditPhotoState.Problem.FAILED)
      }
    }
  }

  private suspend fun upload(jpeg: ByteArray): (EditPhotoState) -> EditPhotoState {
    val retry = EditPhotoState.Retry.Upload(jpeg)
    if (!sameAccount()) return withProblem(EditPhotoState.Problem.FAILED, retry)
    return when (photos.setPhoto(jpeg)) {
      SetProfilePhotoResult.Saved -> settled(ShownPhoto(jpeg))
      SetProfilePhotoResult.Invalid -> withProblem(EditPhotoState.Problem.INVALID_IMAGE)
      SetProfilePhotoResult.NetworkError -> withProblem(EditPhotoState.Problem.OFFLINE, retry)
      SetProfilePhotoResult.UnexpectedError -> withProblem(EditPhotoState.Problem.FAILED, retry)
    }
  }

  private suspend fun remove(): (EditPhotoState) -> EditPhotoState {
    val retry = EditPhotoState.Retry.Remove
    if (!sameAccount()) return withProblem(EditPhotoState.Problem.FAILED, retry)
    return when (photos.removePhoto()) {
      RemoveProfilePhotoResult.Removed -> settled(null)
      RemoveProfilePhotoResult.NetworkError -> withProblem(EditPhotoState.Problem.OFFLINE, retry)
      RemoveProfilePhotoResult.UnexpectedError -> withProblem(EditPhotoState.Problem.FAILED, retry)
    }
  }

  /**
   * Shows [photo], just saved (null: just removed), instead of the one being read, and clears any
   * earlier problem.
   */
  private fun settled(photo: ShownPhoto?): (EditPhotoState) -> EditPhotoState {
    photoRead?.cancel()
    shownPhoto.value = photo
    return { EditPhotoState(hasPhoto = photo != null) }
  }

  /** Shows [problem], with Try again doing [retry] when there is one. */
  private fun withProblem(problem: EditPhotoState.Problem, retry: EditPhotoState.Retry? = null) =
      { photo: EditPhotoState ->
        photo.copy(problem = problem, retry = retry)
      }

  /**
   * Shows [busy] while [work] runs, then applies what it returns to the photo's state, not busy any
   * more. An unexpected exception is [EditPhotoState.Problem.FAILED], with [retry] when there is
   * one; a cancelled one leaves the photo as it was.
   */
  private fun runPhoto(
      busy: EditPhotoState.Busy,
      retry: EditPhotoState.Retry?,
      work: suspend () -> (EditPhotoState) -> EditPhotoState,
  ) {
    updatePhoto { it.copy(busy = busy, problem = null, retry = null) }
    viewModelScope.launch {
      val change =
          try {
            work()
          } catch (cancelled: CancellationException) {
            updatePhoto { it.copy(busy = null) }
            throw cancelled
          } catch (_: Exception) {
            withProblem(EditPhotoState.Problem.FAILED, retry)
          }
      updatePhoto { change(it).copy(busy = null) }
    }
  }

  /** A photo taken but never used, as when Back left a profile that couldn't load: deleted. */
  override fun onCleared() {
    if (pending?.taken == true) camera.delete()
  }

  /** The form, when its photo may change: loaded and not saving anything. */
  private fun photoForm() = (state.value as? EditProfileState.Editing)?.takeIf { !it.locked }

  private fun photoProblem(problem: EditPhotoState.Problem) = updatePhoto(withProblem(problem))

  private fun updatePhoto(change: (EditPhotoState) -> EditPhotoState) = state.update {
    if (it is EditProfileState.Editing) it.copy(photo = change(it.photo)) else it
  }

  private fun edit(change: (EditProfileState.Editing) -> EditProfileState.Editing) = state.update {
    if (it is EditProfileState.Editing && !it.locked) change(it).copy(failure = null) else it
  }
}
