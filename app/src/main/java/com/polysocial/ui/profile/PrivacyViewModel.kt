// Contributors: OpenAI Codex (student friends-list audience state and persistence, #449).
// Contributors: OpenAI Codex (privacy availability state and private contact draft coordination,
// #103).
// Contributors: Claude (Opus 5.5, Anthropic) moved in-app deletion out of the unavailable actions,
// #207; Mohamed Khellaf (reviewed and revised).
package com.polysocial.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.privacy.PrivacyContactAddress
import com.polysocial.model.privacy.PrivacyContactLauncher
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Notice actions and the student-only friends-list audience editor. */
data class PrivacyUiState(
    val showUnavailable: Boolean = false,
    val contactMessage: PrivacyContactMessage? = null,
    val visibility: ProfileVisibilityState = ProfileVisibilityState.Hidden,
)

/** The last confirmed audience remains selected while a change is being saved or retried. */
sealed interface ProfileVisibilityState {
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

/** Actionable reasons why the private contact draft could not open. */
enum class PrivacyContactMessage {
  NotConfigured,
  NoEmailApp,
}

/**
 * Owns Privacy & data's actions and student audience setting. Loading is explicit: opening the full
 * notice or an association's privacy screen never reads a student profile. Saves update the private
 * and public copies together and preserve concurrent bio and study-detail edits.
 */
@HiltViewModel
class PrivacyViewModel
@Inject
constructor(
    @PrivacyContactAddress private val contactEmail: String,
    private val contactLauncher: PrivacyContactLauncher,
    private val auth: AuthRepository,
    private val profiles: UserProfileRepository,
) : ViewModel() {
  private val uid by lazy { auth.currentUser()?.uid }
  private var visibilityJob: Job? = null
  private val _uiState = MutableStateFlow(PrivacyUiState())
  val uiState = _uiState.asStateFlow()

  /** Only the student privacy route enables this; the notice and associations leave it hidden. */
  fun enableVisibility(enabled: Boolean) {
    if (!enabled) {
      visibilityJob?.cancel()
      showVisibility(ProfileVisibilityState.Hidden)
    } else if (_uiState.value.visibility == ProfileVisibilityState.Hidden) loadVisibility()
  }

  fun retryVisibility() {
    when (val current = _uiState.value.visibility) {
      ProfileVisibilityState.CouldNotLoad -> loadVisibility()
      is ProfileVisibilityState.Ready -> current.requested?.let(::setVisibility)
      else -> Unit
    }
  }

  fun setVisibility(choice: ProfileVisibility) {
    val form = _uiState.value.visibility as? ProfileVisibilityState.Ready ?: return
    if (form.saving) return
    if (choice == form.original.profileVisibility) {
      showVisibility(form.copy(requested = null, failure = null))
      return
    }
    val pending = form.copy(requested = choice, failure = null)
    if (!sameAccount()) {
      showVisibility(pending.copy(failure = ProfileVisibilityState.Failure.UNEXPECTED))
      return
    }
    showVisibility(pending.copy(saving = true))
    visibilityJob = viewModelScope.launch {
      val edited = form.original.copy(profileVisibility = choice)
      val result =
          try {
            profiles.updateProfile(edited, form.original)
          } catch (cancelled: CancellationException) {
            if (_uiState.value.visibility != ProfileVisibilityState.Hidden) showVisibility(pending)
            throw cancelled
          } catch (_: Exception) {
            UpdateProfileResult.UnexpectedError
          }
      if (_uiState.value.visibility == ProfileVisibilityState.Hidden) return@launch
      if (!sameAccount()) {
        showVisibility(ProfileVisibilityState.CouldNotLoad)
        return@launch
      }
      showVisibility(
          when (result) {
            UpdateProfileResult.Updated -> ProfileVisibilityState.Ready(edited)
            UpdateProfileResult.NetworkError ->
                pending.copy(failure = ProfileVisibilityState.Failure.OFFLINE)
            else -> pending.copy(failure = ProfileVisibilityState.Failure.UNEXPECTED)
          }
      )
    }
  }

  private fun loadVisibility() {
    showVisibility(ProfileVisibilityState.Loading)
    visibilityJob = viewModelScope.launch {
      val studentUid = uid
      val profile =
          try {
            if (studentUid == null || !sameAccount()) null
            else
                withTimeoutOrNull(PROFILE_EDITOR_READ_TIMEOUT_MILLIS) {
                  (profiles.getProfile(studentUid) as? ProfileResult.Found)?.profile
                }
          } catch (cancelled: CancellationException) {
            throw cancelled
          } catch (_: Exception) {
            null
          }
      showVisibility(
          if (
              profile != null &&
                  profile.uid == uid &&
                  sameAccount() &&
                  profile.accountType == AccountType.STUDENT
          )
              ProfileVisibilityState.Ready(profile)
          else ProfileVisibilityState.CouldNotLoad
      )
    }
  }

  private fun sameAccount() =
      auth.currentUser()?.let { it.uid == uid && it.isEmailVerified } == true

  private fun showVisibility(value: ProfileVisibilityState) {
    _uiState.update { it.copy(visibility = value) }
  }

  /** Request the shared not-available message for export or matching. */
  fun onUnavailableAction() {
    _uiState.update { it.copy(showUnavailable = true) }
  }

  /** Clear a dismissed message, including when its screen leaves composition. */
  fun onMessageDismissed() {
    _uiState.update { it.copy(showUnavailable = false) }
  }

  /** Opens a user-controlled email draft once the team has supplied its private address. */
  fun onContactRequested(subject: String) {
    val message =
        if (contactEmail.isBlank()) PrivacyContactMessage.NotConfigured
        else if (!contactLauncher.openDraft(contactEmail, subject)) PrivacyContactMessage.NoEmailApp
        else null
    _uiState.update { it.copy(contactMessage = message) }
  }

  /** Allows another contact attempt after feedback is dismissed. */
  fun onContactMessageDismissed() {
    _uiState.update { it.copy(contactMessage = null) }
  }
}
