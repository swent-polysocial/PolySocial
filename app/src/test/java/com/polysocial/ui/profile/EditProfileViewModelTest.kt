// Contributors: OpenAI Codex (pending, rejected and reopened profile saves, #644).
// Contributors: OpenAI Codex (preserve concurrent profile edits, #449).
// Contributors: OpenAI Codex (tests for editing section, year and interests and recovering from
// repository failures, #235).
// Contributors: OpenAI Codex (username validation, claim and retry tests, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (combined with #449's bio after rebase, #451).
package com.polysocial.ui.profile

import android.net.Uri
import androidx.lifecycle.ViewModelStore
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.EnsurePublicProfileResult
import com.polysocial.model.user.FakeCameraPhotoFile
import com.polysocial.model.user.FakeProfilePhotoPreparer
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.FakeUsernameRepository
import com.polysocial.model.user.MAX_PROFILE_BIO_LENGTH
import com.polysocial.model.user.PrepareProfilePhotoResult
import com.polysocial.model.user.ProfileDetailsSync
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.SetUsernameResult
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameError
import com.polysocial.utils.MainDispatcherRule
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditProfileViewModelTest {
  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val user =
      AuthUser(
          uid = "u1",
          email = "a@epfl.ch",
          isEmailVerified = true,
          displayName = "Test Student",
      )
  private val profile =
      UserProfile(
          uid = "u1",
          email = "a@epfl.ch",
          displayName = "Test Student",
          section = "IN",
          year = "BA3",
          interests = setOf("music"),
      )
  private val auth = FakeAuthRepository(user)
  private val profiles = FakeUserProfileRepository(ProfileResult.Found(profile))

  private val names = FakeUsernameRepository(profile.uid)
  private val photos = FakeProfilePhotoRepository(profile.uid)
  private val preparer = FakeProfilePhotoPreparer()
  private val taken = mockk<Uri>()
  private val camera = FakeCameraPhotoFile(taken)

  private fun viewModel(repository: UserProfileRepository = profiles) =
      EditProfileViewModel(auth, repository, names, photos, preparer, camera).also { settle() }

  private fun settle() = mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

  private fun EditProfileViewModel.form() = uiState.value as EditProfileState.Editing

  @Test
  fun loadsTheSignedInStudentsProfile() {
    val vm = viewModel()

    assertEquals(profile, vm.form().original)
    assertEquals("IN", vm.form().section)
    assertEquals(setOf("music"), vm.form().interests)
    assertFalse(vm.form().changed)
  }

  @Test
  fun savingChangedValues_updatesThePrivateAndPublicProfile_andClosesTheEditor() {
    val vm = viewModel()
    vm.section("EL")
    vm.year("MA1")
    vm.toggleInterest("cinema")
    vm.toggleInterest("music")
    vm.save()
    settle()

    assertEquals(
        listOf(profile.copy(section = "EL", year = "MA1", interests = setOf("cinema"))),
        profiles.updatedProfiles,
    )
    assertEquals(listOf(profile), profiles.updateOriginals)
    assertTrue(vm.form().saved)
  }

  @Test
  fun savingWithoutAChange_isIgnored() {
    val vm = viewModel()
    vm.save()
    settle()

    assertTrue(profiles.updatedProfiles.isEmpty())
  }

  @Test
  fun existingBioCanBeClearedAndResaved() {
    profiles.getProfileResult = ProfileResult.Found(profile.copy(bio = "Old bio"))
    val vm = viewModel()
    assertEquals("Old bio", vm.form().bio)
    vm.bio("")
    vm.save()
    settle()
    assertEquals(profile, profiles.updatedProfiles.single())
  }

  @Test
  fun blankBioClearsTheOldValueAndTrimmingPreservesTheDraft() {
    profiles.getProfileResult = ProfileResult.Found(profile.copy(bio = "Old bio"))
    val vm = viewModel()
    vm.bio(" Old bio ")
    assertFalse(vm.form().changed)
    vm.bio("   ")
    vm.save()
    settle()
    assertEquals(null, profiles.updatedProfiles.single().bio)
    assertEquals("   ", vm.form().bio)
  }

  @Test
  fun editingAnotherFieldPreservesAnUntouchedLegacyBio() {
    val original = profile.copy(bio = " Existing bio ")
    profiles.getProfileResult = ProfileResult.Found(original)
    val vm = viewModel()
    vm.year("MA1")
    vm.save()
    settle()
    assertEquals(original.copy(year = "MA1"), profiles.updatedProfiles.single())
  }

  @Test
  fun bioAtTheLimitIsAcceptedAndLongerInputLeavesTheValidDraft() {
    val vm = viewModel()
    val limit = "x".repeat(MAX_PROFILE_BIO_LENGTH)
    vm.bio(limit)
    vm.bio(limit + "x")
    vm.save()
    settle()
    assertEquals(limit, profiles.updatedProfiles.single().bio)
  }

  @Test
  fun nameIsOptionalUntilClaimed_andInvalidNamesNeverReachTheRepository() {
    val vm = viewModel()
    assertEquals("", vm.form().username)
    vm.username("@9WRONG")
    assertEquals("9wrong", vm.form().username)
    assertEquals(EditProfileState.UsernameProblem.FORMAT, vm.form().usernameProblem)
    vm.save()
    vm.username("@ADMIN")
    assertEquals(EditProfileState.UsernameProblem.RESERVED, vm.form().usernameProblem)
    vm.save()
    settle()
    assertTrue(names.setNames.isEmpty())
    vm.username("")
    assertTrue(vm.form().valid)
    assertFalse(vm.form().changed)
  }

  @Test
  fun renamingPrefillsTheOldName_andClaimsTheNewOneWithoutResavingOtherFields() {
    profiles.getProfileResult = ProfileResult.Found(profile.copy(username = "old.name"))
    names.names["old.name"] = profile.uid
    val vm = viewModel()
    assertEquals("old.name", vm.form().username)
    vm.username("")
    assertFalse(vm.form().valid)
    vm.username(" @NEW_1 ")
    vm.save()
    settle()
    assertTrue(vm.form().saved)
    assertEquals(mapOf("new_1" to profile.uid), names.names)
    assertEquals(listOf(profile.uid), profiles.ensuredUids)
    assertTrue(profiles.updatedProfiles.isEmpty())
  }

  @Test
  fun aTakenNamePreventsOtherWrites_andOnlyAChangedNameClearsItsError() {
    names.names["taken"] = "other"
    val vm = viewModel()
    vm.username("taken")
    vm.year("BA4")
    vm.save()
    settle()
    assertEquals(EditProfileState.UsernameProblem.TAKEN, vm.form().usernameProblem)
    assertTrue(profiles.updatedProfiles.isEmpty())
    vm.username("@TAKEN")
    vm.section("EL")
    assertFalse(vm.form().valid)
    vm.username("free.name")
    vm.save()
    settle()
    assertTrue(vm.form().saved)
    assertEquals(
        profile.copy(section = "EL", year = "BA4", username = "free.name"),
        profiles.updatedProfiles.single(),
    )
  }

  @Test
  fun retryAfterTheClaimSavesOnlyOutstandingProfileEdits() {
    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    val vm = viewModel()
    vm.username("new.name")
    vm.section("EL")
    vm.save()
    settle()
    assertEquals(EditProfileState.Failure.OFFLINE, vm.form().failure)
    assertEquals("EL", vm.form().section)
    assertEquals("new.name", vm.form().original.username)
    profiles.updateProfileResult = UpdateProfileResult.Updated
    vm.save()
    settle()
    assertTrue(vm.form().saved)
    assertEquals(listOf("new.name"), names.setNames)
  }

  @Test
  fun repositoryUsernameFailuresKeepTheFormEditable() {
    val vm = viewModel()
    vm.username("free.name")
    for ((result, failure) in
        listOf(
            SetUsernameResult.NetworkError to EditProfileState.Failure.OFFLINE,
            SetUsernameResult.UnexpectedError to EditProfileState.Failure.UNEXPECTED,
        )) {
      names.setFailure = result
      vm.save()
      settle()
      assertEquals(failure, vm.form().failure)
      assertEquals("free.name", vm.form().username)
      assertFalse(vm.form().locked)
    }
    names.setFailure = SetUsernameResult.Invalid(UsernameError.RESERVED)
    vm.save()
    settle()
    assertEquals(EditProfileState.UsernameProblem.RESERVED, vm.form().usernameProblem)
  }

  @Test
  fun oneSaveThatRenamesAndChangesTheBio_claimsTheNameAndWritesTheBio() {
    val vm = viewModel()
    vm.username("new.name")
    vm.bio(" Likes hiking ")
    vm.save()
    settle()

    assertTrue(vm.form().saved)
    assertEquals(listOf("new.name"), names.setNames)
    assertEquals(profile.uid, names.names["new.name"])
    assertTrue(profiles.ensuredUids.isEmpty())
    assertEquals(
        profile.copy(username = "new.name", bio = "Likes hiking"),
        profiles.updatedProfiles.single(),
    )
    assertEquals(listOf(profile.copy(username = "new.name")), profiles.updateOriginals)
  }

  @Test
  fun interruptedClaimRetainsBothEditsAndRetrySavesThem() {
    val gate = CompletableDeferred<Unit>()
    names.setGate = gate
    val vm = viewModel()
    vm.username("new.name")
    vm.year("BA4")
    val edited = vm.form()
    vm.save()
    settle()
    assertTrue(vm.form().saving)
    gate.completeExceptionally(IllegalStateException("Simulated claim failure"))
    settle()
    assertEquals(edited.copy(failure = EditProfileState.Failure.UNEXPECTED), vm.form())
    assertTrue(profiles.updatedProfiles.isEmpty())
    names.setGate = null
    vm.save()
    settle()
    assertTrue(vm.form().saved)
    assertEquals(profile.uid, names.names["new.name"])
    assertEquals(
        profile.copy(username = "new.name", year = "BA4"),
        profiles.updatedProfiles.single(),
    )
  }

  @Test
  fun cancelledClaimUnlocksFormWithBothEdits() {
    val gate = CompletableDeferred<Unit>()
    names.setGate = gate
    val vm = viewModel()
    vm.username("new.name")
    vm.year("BA4")
    val edited = vm.form()
    vm.save()
    settle()
    assertTrue(vm.form().saving)
    gate.cancel()
    settle()
    assertEquals(edited, vm.form())
    assertTrue(names.names.isEmpty())
    assertTrue(profiles.updatedProfiles.isEmpty())
  }

  @Test
  fun aFailedPublicProfileRepairRetainsTheName_andAccountSwitchPreventsTheClaim() {
    val vm = viewModel()
    vm.username("new.name")
    profiles.ensurePublicProfileResult = EnsurePublicProfileResult.NetworkError
    vm.save()
    settle()
    assertEquals(EditProfileState.Failure.OFFLINE, vm.form().failure)
    profiles.ensurePublicProfileResult = EnsurePublicProfileResult.NotFound
    vm.save()
    settle()
    assertEquals(EditProfileState.Failure.UNEXPECTED, vm.form().failure)
    val gate = CompletableDeferred<Unit>()
    profiles.ensureGate = gate
    profiles.ensurePublicProfileResult = EnsurePublicProfileResult.Created
    vm.save()
    settle()
    auth.user = user.copy(uid = "other")
    gate.complete(Unit)
    settle()
    assertEquals(EditProfileState.Failure.UNEXPECTED, vm.form().failure)
    assertTrue(names.setNames.isEmpty())
  }

  @Test
  fun unknownValues_areIgnored() {
    val vm = viewModel()
    vm.section("XX")
    vm.year("PhD")
    vm.toggleInterest("unknown")

    assertFalse(vm.form().changed)
  }

  @Test
  fun offline_keepsTheFormAndTheEditedValues_andRetrySucceeds() {
    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    val vm = viewModel()
    vm.section("EL")
    vm.save()
    settle()

    assertEquals(EditProfileState.Failure.OFFLINE, vm.form().failure)
    assertEquals("EL", vm.form().section)
    assertFalse(vm.form().saved)

    profiles.updateProfileResult = UpdateProfileResult.Updated
    vm.save()
    settle()

    assertTrue(vm.form().saved)
    assertEquals(2, profiles.updatedProfiles.size)
  }

  @Test
  fun anUnexpectedFailure_keepsTheForm() {
    profiles.updateProfileResult = UpdateProfileResult.UnexpectedError
    val vm = viewModel()
    vm.year("BA4")
    vm.save()
    settle()

    assertEquals(EditProfileState.Failure.UNEXPECTED, vm.form().failure)
    assertEquals("BA4", vm.form().year)
  }

  @Test
  fun aQueuedSave_allowsBackAndRetainsRejectedEditsForRetry() {
    val gate = CompletableDeferred<Unit>()
    profiles.detailsGate = gate
    profiles.updateProfileResult = UpdateProfileResult.UnexpectedError
    val vm = viewModel()
    vm.year("BA4")
    vm.save()
    settle()

    assertEquals(ProfileDetailsSync.Pending, vm.form().detailsSync)
    assertTrue(vm.form().locked)
    assertFalse(vm.form().backLocked)
    assertFalse(vm.form().saved)

    gate.complete(Unit)
    settle()
    assertEquals(EditProfileState.Failure.UNEXPECTED, vm.form().failure)
    assertEquals("BA4", vm.form().year)
    assertFalse(vm.form().locked)

    profiles.updateProfileResult = UpdateProfileResult.Updated
    vm.save()
    settle()
    assertTrue(vm.form().saved)
  }

  @Test
  fun aReopenedEditor_refreshesTheProfileWhenAPreviousSaveRollsBack() {
    profiles.detailsSync.value = ProfileDetailsSync.Pending
    val vm = viewModel()
    assertEquals(ProfileDetailsSync.Pending, vm.form().detailsSync)
    assertTrue(vm.form().locked)

    profiles.getProfileResult = ProfileResult.Found(profile.copy(bio = "Restored bio"))
    profiles.detailsSync.value = ProfileDetailsSync.Failed
    settle()

    assertEquals(ProfileDetailsSync.Failed, vm.form().detailsSync)
    assertEquals("Restored bio", vm.form().bio)
    assertFalse(vm.form().locked)
  }

  @Test
  fun aThrownWriteFailure_offersRetryWithTheSameEdits() {
    var writeFails = true
    val repository =
        object : UserProfileRepository by profiles {
          override suspend fun saveDetails(
              profile: UserProfile,
              original: UserProfile,
          ): UpdateProfileResult {
            if (writeFails) error("Simulated repository failure")
            return profiles.saveDetails(profile, original)
          }
        }
    val vm = viewModel(repository)
    vm.year("BA4")
    vm.save()
    settle()

    assertEquals(EditProfileState.Failure.UNEXPECTED, vm.form().failure)
    assertEquals("BA4", vm.form().year)
    assertFalse(vm.form().locked)

    writeFails = false
    vm.save()
    settle()

    assertEquals(listOf(profile.copy(year = "BA4")), profiles.updatedProfiles)
    assertTrue(vm.form().saved)
  }

  @Test
  fun aCancelledWrite_unlocksTheFormAndKeepsTheEdits() {
    val repository =
        object : UserProfileRepository by profiles {
          override suspend fun saveDetails(
              profile: UserProfile,
              original: UserProfile,
          ): UpdateProfileResult = throw CancellationException("Simulated cancelled write")
        }
    val vm = viewModel(repository)
    vm.year("BA4")
    val edited = vm.form()
    vm.save()
    settle()

    assertEquals(edited, vm.uiState.value)
  }

  @Test
  fun editingAfterAFailure_clearsTheError() {
    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    val vm = viewModel()
    vm.section("EL")
    vm.save()
    settle()
    vm.year("BA4")

    assertEquals(null, vm.form().failure)
  }

  @Test
  fun aSecondSave_isIgnored_andTheSavedFormStaysLocked() {
    val vm = viewModel()
    vm.section("EL")
    vm.save()
    vm.save()
    settle()

    assertEquals(1, profiles.updatedProfiles.size)
    vm.section("MA")
    assertEquals("EL", vm.form().section)
  }

  @Test
  fun aMissingProfile_offersRetry_andRecovers() {
    profiles.getProfileResult = ProfileResult.NotFound
    val vm = viewModel()
    assertEquals(EditProfileState.CouldNotLoad, vm.uiState.value)

    profiles.getProfileResult = ProfileResult.Found(profile)
    vm.retry()
    settle()

    assertTrue(vm.uiState.value is EditProfileState.Editing)
  }

  @Test
  fun aThrownReadFailure_offersRetryAndRecovers() {
    profiles.gate =
        CompletableDeferred<Unit>().apply {
          completeExceptionally(IllegalStateException("Simulated repository failure"))
        }
    val vm = viewModel()
    assertEquals(EditProfileState.CouldNotLoad, vm.uiState.value)

    profiles.gate = null
    vm.retry()
    settle()

    assertEquals(profile, vm.form().original)
  }

  @Test
  fun anAssociationProfile_isNotEditable() {
    profiles.getProfileResult =
        ProfileResult.Found(profile.copy(accountType = AccountType.ASSOCIATION))

    assertEquals(EditProfileState.CouldNotLoad, viewModel().uiState.value)
  }

  @Test
  fun noSignedInUser_cannotLoad() {
    auth.user = null

    assertEquals(EditProfileState.CouldNotLoad, viewModel().uiState.value)
  }

  @Test
  fun anotherAccountSigningInDuringTheEdit_isNeverSavedOver() {
    val vm = viewModel()
    vm.section("EL")
    auth.user = user.copy(uid = "other")
    vm.save()
    settle()

    assertTrue(profiles.updatedProfiles.isEmpty())
    assertEquals(EditProfileState.Failure.UNEXPECTED, vm.form().failure)
  }

  // -- A photo that arrives before the profile has loaded (#453) --

  private val picked = mockk<Uri>()
  private val jpeg = byteArrayOf(1, 2, 3)

  /**
   * Android closed the app while the camera app or the photo picker was open: the screen opened
   * again reads the profile, and the photo arrives before that read answers (and before its
   * timeout, which [settle] would reach).
   */
  private fun restartedWhileLoading(): Pair<EditProfileViewModel, CompletableDeferred<Unit>> {
    val read = CompletableDeferred<Unit>()
    profiles.gate = read
    val vm = EditProfileViewModel(auth, profiles, names, photos, preparer, camera)
    runCurrent()
    return vm to read
  }

  private fun runCurrent() = mainDispatcherRule.dispatcher.scheduler.runCurrent()

  private fun clear(vm: EditProfileViewModel) =
      ViewModelStore().apply {
        put("edit_profile", vm)
        clear()
      }

  @Test
  fun aPhotoTakenBeforeTheFormLoads_isSavedOnceItHas() {
    val (vm, read) = restartedWhileLoading()
    preparer.results[taken] = PrepareProfilePhotoResult.Prepared(jpeg)

    vm.photoTaken(taken, saved = true)
    runCurrent()
    assertEquals(EditProfileState.Loading, vm.uiState.value)
    assertEquals(0, camera.deletes)
    read.complete(Unit)
    settle()

    assertEquals(listOf(taken), preparer.prepared)
    assertArrayEquals(jpeg, photos.photos[profile.uid])
    assertEquals(1, camera.deletes)
  }

  @Test
  fun aPhotoPickedBeforeTheFormLoads_isSavedOnceItHas() {
    val (vm, read) = restartedWhileLoading()
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)

    vm.photoPicked(picked)
    read.complete(Unit)
    settle()

    assertEquals(listOf(picked), preparer.prepared)
    assertArrayEquals(jpeg, photos.photos[profile.uid])
  }

  @Test
  fun aPhotoPickedAfterOneWasTaken_replacesIt_andTheCameraFileIsDeleted() {
    val (vm, read) = restartedWhileLoading()
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)

    vm.photoTaken(taken, saved = true)
    vm.photoPicked(picked)
    assertEquals(1, camera.deletes)
    read.complete(Unit)
    settle()

    assertEquals(listOf(picked), preparer.prepared)
    assertArrayEquals(jpeg, photos.photos[profile.uid])
  }

  @Test
  fun aPhotoWaitingForAProfileThatCouldNotLoad_isSavedAfterRetry() {
    profiles.getProfileResult = ProfileResult.NotFound
    val vm = viewModel()
    preparer.results[picked] = PrepareProfilePhotoResult.Prepared(jpeg)

    vm.photoPicked(picked)
    settle()
    assertEquals(EditProfileState.CouldNotLoad, vm.uiState.value)
    assertTrue(preparer.prepared.isEmpty())
    profiles.getProfileResult = ProfileResult.Found(profile)
    vm.retry()
    settle()

    assertEquals(listOf(picked), preparer.prepared)
    assertArrayEquals(jpeg, photos.photos[profile.uid])
  }

  @Test
  fun aTakenPhotoStillWaiting_isDeletedWhenTheScreenCloses_andAPickedOneLeavesTheCameraFile() {
    profiles.getProfileResult = ProfileResult.NotFound
    val waiting = viewModel()
    waiting.photoTaken(taken, saved = true)
    assertEquals(0, camera.deletes)

    clear(waiting)
    assertEquals(1, camera.deletes)

    val picking = viewModel()
    picking.photoPicked(picked)
    clear(picking)
    assertEquals(1, camera.deletes)
    assertTrue(preparer.prepared.isEmpty())
  }
}
