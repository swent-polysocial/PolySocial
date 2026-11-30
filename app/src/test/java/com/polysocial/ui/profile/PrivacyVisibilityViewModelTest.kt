// Contributors: OpenAI Codex (student audience loading, saves and session isolation, #449).
package com.polysocial.ui.profile

import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.privacy.PrivacyContactLauncher
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.utils.MainDispatcherRule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PrivacyVisibilityViewModelTest {
  @get:Rule val main = MainDispatcherRule()
  private val profile = UserProfile("u1", "student@epfl.ch", "Test Student", "IN", "BA3")
  private val user = AuthUser(profile.uid, profile.email, isEmailVerified = true)
  private val auth = FakeAuthRepository(user)
  private val profiles = FakeUserProfileRepository(ProfileResult.Found(profile))

  private fun model(repository: UserProfileRepository = profiles) =
      PrivacyViewModel("", PrivacyContactLauncher { _, _ -> false }, auth, repository)

  private fun settle() = main.dispatcher.scheduler.advanceUntilIdle()

  private fun PrivacyViewModel.form() = uiState.value.visibility as ProfileVisibilityState.Ready

  private fun loaded(repository: UserProfileRepository = profiles) =
      model(repository).also {
        it.enableVisibility(true)
        settle()
      }

  @Test
  fun noticeAndAssociationPrivacyNeverReadAStudentProfile() {
    val vm = model()
    vm.enableVisibility(false)
    vm.retryVisibility()
    vm.setVisibility(ProfileVisibility.PUBLIC)
    settle()
    assertEquals(ProfileVisibilityState.Hidden, vm.uiState.value.visibility)
    assertEquals(0, profiles.getProfileCalls)
    assertTrue(profiles.updatedProfiles.isEmpty())
  }

  @Test
  fun audiencesShowOnlyConfirmedChoicesAndOfflineRetryKeepsTheBaseline() {
    val vm = loaded()
    vm.enableVisibility(true)
    vm.setVisibility(ProfileVisibility.PRIVATE)
    assertEquals(1, profiles.getProfileCalls)
    assertTrue(profiles.updatedProfiles.isEmpty())

    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    vm.setVisibility(ProfileVisibility.PUBLIC)
    vm.setVisibility(ProfileVisibility.PUBLIC)
    assertTrue(vm.form().saving)
    settle()
    assertEquals(ProfileVisibility.PRIVATE, vm.form().original.profileVisibility)
    assertEquals(ProfileVisibility.PUBLIC, vm.form().requested)
    assertEquals(ProfileVisibilityState.Failure.OFFLINE, vm.form().failure)
    assertEquals(1, profiles.updatedProfiles.size)

    profiles.updateProfileResult = UpdateProfileResult.Updated
    vm.retryVisibility()
    settle()
    assertEquals(ProfileVisibility.PUBLIC, vm.form().original.profileVisibility)
    assertEquals(null, vm.form().requested)
    assertFalse(vm.form().saving)
    vm.setVisibility(ProfileVisibility.PRIVATE)
    settle()
    assertEquals(ProfileVisibility.PRIVATE, vm.form().original.profileVisibility)
    assertEquals(
        listOf(profile, profile, profile.copy(profileVisibility = ProfileVisibility.PUBLIC)),
        profiles.updateOriginals,
    )
  }

  @Test
  fun choosingTheConfirmedAudienceAfterAFailedSaveClearsThePendingChoice() {
    val vm = loaded()
    profiles.updateProfileResult = UpdateProfileResult.UnexpectedError
    vm.setVisibility(ProfileVisibility.PUBLIC)
    settle()
    assertEquals(ProfileVisibilityState.Failure.UNEXPECTED, vm.form().failure)
    vm.setVisibility(ProfileVisibility.PRIVATE)
    vm.retryVisibility()
    settle()
    assertEquals(null, vm.form().failure)
    assertEquals(null, vm.form().requested)
    assertEquals(1, profiles.updatedProfiles.size)
  }

  @Test
  fun missingFailedAndWrongAccountReadsOfferRetry() {
    val vm = model()
    val failures =
        listOf(
            ProfileResult.NotFound,
            ProfileResult.NetworkError,
            ProfileResult.UnexpectedError,
            ProfileResult.Found(profile.copy(uid = "other")),
            ProfileResult.Found(profile.copy(accountType = AccountType.ASSOCIATION)),
        )
    for (result in failures) {
      profiles.getProfileResult = result
      vm.enableVisibility(true)
      vm.retryVisibility()
      settle()
      assertEquals(ProfileVisibilityState.CouldNotLoad, vm.uiState.value.visibility)
    }
    profiles.getProfileResult = ProfileResult.Found(profile)
    vm.retryVisibility()
    settle()
    assertEquals(profile, vm.form().original)
  }

  @Test
  fun stalledReadEndsLoadingAndCanBeRetried() {
    profiles.gate = CompletableDeferred()
    val vm = model()
    vm.enableVisibility(true)
    main.dispatcher.scheduler.runCurrent()
    assertEquals(ProfileVisibilityState.Loading, vm.uiState.value.visibility)
    settle()
    assertEquals(ProfileVisibilityState.CouldNotLoad, vm.uiState.value.visibility)
    profiles.gate = null
    vm.retryVisibility()
    settle()
    assertEquals(profile, vm.form().original)
  }

  @Test
  fun disablingVisibilityCancelsTheReadAndKeepsTheNoticeHidden() {
    val gate = CompletableDeferred<Unit>()
    profiles.gate = gate
    val vm = model()
    vm.enableVisibility(true)
    main.dispatcher.scheduler.runCurrent()
    vm.enableVisibility(false)
    gate.complete(Unit)
    settle()
    assertEquals(ProfileVisibilityState.Hidden, vm.uiState.value.visibility)
  }

  @Test
  fun signedOutAndUnverifiedAccountsNeverReadAProfile() {
    for (account in listOf(null, user.copy(isEmailVerified = false))) {
      auth.user = account
      val vm = loaded()
      assertEquals(ProfileVisibilityState.CouldNotLoad, vm.uiState.value.visibility)
    }
    assertEquals(0, profiles.getProfileCalls)
  }

  @Test
  fun anotherAccountCannotSaveTheLoadedStudentsChoice() {
    val vm = loaded()
    auth.user = user.copy(uid = "other")
    vm.setVisibility(ProfileVisibility.PUBLIC)
    settle()
    assertEquals(ProfileVisibilityState.Failure.UNEXPECTED, vm.form().failure)
    assertTrue(profiles.updatedProfiles.isEmpty())
  }

  @Test
  fun anAccountChangeWhileReadingNeverExposesTheOldProfile() {
    val gate = CompletableDeferred<Unit>()
    profiles.gate = gate
    val vm = model()
    vm.enableVisibility(true)
    main.dispatcher.scheduler.runCurrent()
    auth.user = user.copy(uid = "other")
    gate.complete(Unit)
    settle()
    assertEquals(ProfileVisibilityState.CouldNotLoad, vm.uiState.value.visibility)
  }

  @Test
  fun thrownReadAndWriteFailuresKeepAnExplicitRetry() {
    profiles.gate =
        CompletableDeferred<Unit>().apply { completeExceptionally(IllegalStateException()) }
    var fails = true
    val repository =
        object : UserProfileRepository by profiles {
          override suspend fun updateProfile(
              profile: UserProfile,
              original: UserProfile?,
          ): UpdateProfileResult {
            if (fails) error("Simulated write failure")
            return profiles.updateProfile(profile, original)
          }
        }
    val vm = loaded(repository)
    assertEquals(ProfileVisibilityState.CouldNotLoad, vm.uiState.value.visibility)
    profiles.gate = null
    vm.retryVisibility()
    settle()
    vm.setVisibility(ProfileVisibility.PUBLIC)
    settle()
    assertEquals(ProfileVisibilityState.Failure.UNEXPECTED, vm.form().failure)
    fails = false
    vm.retryVisibility()
    settle()
    assertEquals(ProfileVisibility.PUBLIC, vm.form().original.profileVisibility)
  }

  @Test
  fun cancelledSaveUnlocksTheConfirmedChoiceForRetry() {
    var cancels = true
    val repository =
        object : UserProfileRepository by profiles {
          override suspend fun updateProfile(
              profile: UserProfile,
              original: UserProfile?,
          ): UpdateProfileResult {
            if (cancels) throw CancellationException("Simulated cancellation")
            return profiles.updateProfile(profile, original)
          }
        }
    val vm = loaded(repository)
    vm.setVisibility(ProfileVisibility.PUBLIC)
    settle()
    assertFalse(vm.form().saving)
    assertEquals(ProfileVisibility.PRIVATE, vm.form().original.profileVisibility)
    cancels = false
    vm.retryVisibility()
    settle()
    assertEquals(ProfileVisibility.PUBLIC, vm.form().original.profileVisibility)
  }
}
