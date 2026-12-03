// Contributors: OpenAI Codex (optional bio and retryable saves, #449).
// Contributors: OpenAI Codex (student profile editing and retryable saves, #235).
// Contributors: OpenAI Codex (optional username validation, claims and retry, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (documented which fields the claim-then-save
// path writes, #451 review).
package com.polysocial.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.EnsurePublicProfileResult
import com.polysocial.model.user.INTERESTS
import com.polysocial.model.user.MAX_PROFILE_BIO_LENGTH
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.SECTIONS
import com.polysocial.model.user.SetUsernameResult
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameError
import com.polysocial.model.user.UsernameRepository
import com.polysocial.model.user.YEARS
import com.polysocial.model.user.normalizeUsername
import com.polysocial.model.user.usernameError
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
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
      val failure: Failure? = null,
      val saved: Boolean = false,
  ) : EditProfileState {
    val locked
      get() = saving || saved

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
     * Every edited field except the username, all saved by `updateProfile` after the claim. A new
     * profile field belongs here, not only in [changed]: otherwise a save that also renames would
     * claim the name and skip writing that field.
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
 */
@HiltViewModel
class EditProfileViewModel
@Inject
constructor(
    private val auth: AuthRepository,
    private val profiles: UserProfileRepository,
    private val usernames: UsernameRepository,
) : ViewModel() {
  private val uid = auth.currentUser()?.uid
  private val state = MutableStateFlow<EditProfileState>(EditProfileState.Loading)
  val uiState = state.asStateFlow()

  init {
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
        state.value = pending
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
    return when (profiles.updateProfile(updated, form.original)) {
      UpdateProfileResult.Updated -> form.copy(saved = true)
      UpdateProfileResult.NetworkError -> form.copy(failure = EditProfileState.Failure.OFFLINE)
      else -> form.copy(failure = EditProfileState.Failure.UNEXPECTED)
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
              EditProfileState.Editing(profile)
          else EditProfileState.CouldNotLoad
    }
  }

  private fun edit(change: (EditProfileState.Editing) -> EditProfileState.Editing) = state.update {
    if (it is EditProfileState.Editing && !it.locked) change(it).copy(failure = null) else it
  }
}
