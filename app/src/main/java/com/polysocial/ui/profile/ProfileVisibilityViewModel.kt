// Contributors: OpenAI Codex (student friends-list audience state and persistence, #449).
// Contributors: Claude (Opus 5.5, Anthropic) (moved the audience editor out of PrivacyViewModel
// into
// its own student-only ViewModel after review, #449).
package com.polysocial.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The last confirmed audience remains selected while a change is being saved or retried. */
sealed interface ProfileVisibilityState {
  /** Not shown: the full notice and an association's Privacy & data have no audience editor. */
  data object Hidden : ProfileVisibilityState

  data object Loading : ProfileVisibilityState

  data object CouldNotLoad : ProfileVisibilityState

  data class Ready(
      val original: UserProfile,
      val requested: ProfileVisibility? = null,
      val saving: Boolean = false,
      val failure: Failure? = null,
  ) : ProfileVisibilityState

  enum class Failure {
    OFFLINE,
    UNEXPECTED,
  }
}

/**
 * The signed-in student's friends-list audience on Privacy & data (#449). Only the student privacy
 * route creates it, so the full notice and associations never read a profile. It loads the profile
 * once when created; a save passes the loaded profile as `original` to
 * [UserProfileRepository.updateProfile], which updates the private and public copies together and
 * keeps concurrent bio and study-detail edits.
 */
@HiltViewModel
class ProfileVisibilityViewModel
@Inject
constructor(
    private val auth: AuthRepository,
    private val profiles: UserProfileRepository,
) : ViewModel() {
  private val uid = auth.currentUser()?.uid
  private val _uiState = MutableStateFlow<ProfileVisibilityState>(ProfileVisibilityState.Loading)
  val uiState = _uiState.asStateFlow()

  init {
    load()
  }

  /** Reloads after a failed read, or saves the pending choice again after a failed save. */
  fun retry() {
    when (val current = _uiState.value) {
      ProfileVisibilityState.CouldNotLoad -> load()
      is ProfileVisibilityState.Ready -> current.requested?.let(::setVisibility)
      else -> Unit
    }
  }

  /** Saves [choice]; the confirmed audience stays selected until the server accepts it. */
  fun setVisibility(choice: ProfileVisibility) {
    val form = _uiState.value as? ProfileVisibilityState.Ready ?: return
    if (form.saving) return
    if (choice == form.original.profileVisibility) {
      _uiState.value = form.copy(requested = null, failure = null)
      return
    }
    val pending = form.copy(requested = choice, failure = null)
    if (!sameAccount()) {
      _uiState.value = pending.copy(failure = ProfileVisibilityState.Failure.UNEXPECTED)
      return
    }
    _uiState.value = pending.copy(saving = true)
    viewModelScope.launch {
      val edited = form.original.copy(profileVisibility = choice)
      val result =
          try {
            profiles.updateProfile(edited, form.original)
          } catch (cancelled: CancellationException) {
            _uiState.value = pending
            throw cancelled
          } catch (_: Exception) {
            UpdateProfileResult.UnexpectedError
          }
      _uiState.value =
          when {
            !sameAccount() -> ProfileVisibilityState.CouldNotLoad
            result == UpdateProfileResult.Updated -> ProfileVisibilityState.Ready(edited)
            result == UpdateProfileResult.NetworkError ->
                pending.copy(failure = ProfileVisibilityState.Failure.OFFLINE)
            else -> pending.copy(failure = ProfileVisibilityState.Failure.UNEXPECTED)
          }
    }
  }

  private fun load() {
    _uiState.value = ProfileVisibilityState.Loading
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
      _uiState.value =
          if (
              profile != null &&
                  profile.uid == uid &&
                  sameAccount() &&
                  profile.accountType == AccountType.STUDENT
          )
              ProfileVisibilityState.Ready(profile)
          else ProfileVisibilityState.CouldNotLoad
    }
  }

  private fun sameAccount() =
      auth.currentUser()?.let { it.uid == uid && it.isEmailVerified } == true
}
