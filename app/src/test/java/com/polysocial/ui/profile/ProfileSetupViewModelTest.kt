// Contributors: OpenAI Codex (GPT-6.2 Sol, high; onboarding restoration and reopening tests, #303).
// Contributors: OpenAI Codex (profile reset and account isolation regression for #107).
// Contributors: Claude Opus 5.5 (wrote these tests; unverified account refused); Claude Opus 5.5
// (testing agent: the lock after saving, no signed-in user); Claude (reset, #74; offline vs generic
// save errors, #142); Claude Opus 5.5 (testing agent: generic save error tests, #142); Claude (the
// full name's limit, written test-first, #143; the interests step, written test-first, #230);
// Claude (testing agent: Continue on the interests step, Finish with incomplete details, #230).
package com.polysocial.ui.profile

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.CreateProfileResult
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.INTERESTS
import com.polysocial.model.user.MAX_DISPLAY_NAME_LENGTH
import com.polysocial.model.user.UserProfile
import com.polysocial.utils.MainDispatcherRule
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ProfileSetupViewModelTest {
  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val user =
      AuthUser(
          uid = "u1",
          email = "a@epfl.ch",
          isEmailVerified = true,
          displayName = "Test Student",
      )
  private val auth = FakeAuthRepository(user)
  private val profiles = FakeUserProfileRepository()

  private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) =
      ProfileSetupViewModel(auth, profiles, handle)

  private fun ProfileSetupViewModel.fill(section: String = "IN", year: String = "BA3") {
    onSectionChange(section)
    onYearChange(year)
  }

  /** Continue to the interests step (#230), then Finish, which saves, and lets the save run. */
  private fun ProfileSetupViewModel.finishAndSettle() {
    onContinue()
    onFinish()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
  }

  private fun ProfileSetupViewModel.page() = uiState.value.page

  private fun ProfileSetupViewModel.status() = uiState.value.status

  // ---- The full name's limit (#143) ----

  @Test
  fun aNameOverTheLimit_isFlaggedBlocksContinueAndIsNeverSaved() {
    val vm = viewModel()
    vm.fill()
    vm.onDisplayNameChange("a".repeat(MAX_DISPLAY_NAME_LENGTH + 1))

    assertTrue(vm.uiState.value.nameTooLong)
    assertFalse(vm.uiState.value.canContinue)
    vm.finishAndSettle()

    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.Editing, vm.status())
  }

  @Test
  fun aNameAtTheLimit_isSavedTrimmed() {
    val atTheLimit = "a".repeat(MAX_DISPLAY_NAME_LENGTH)
    val vm = viewModel()
    vm.fill()
    vm.onDisplayNameChange("  $atTheLimit ")

    assertFalse(vm.uiState.value.nameTooLong)
    assertTrue(vm.uiState.value.canContinue)
    vm.finishAndSettle()

    assertEquals(atTheLimit, profiles.createdProfiles.single().displayName)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun aPrefilledNameOverTheLimit_isFlaggedFromTheStart() {
    // For example a long name kept by the account from sign-up or Google.
    auth.user = user.copy(displayName = "b".repeat(MAX_DISPLAY_NAME_LENGTH + 5))
    val vm = viewModel()
    vm.fill()

    assertTrue(vm.uiState.value.nameTooLong)
    assertFalse(vm.uiState.value.canContinue)
  }

  @Test
  fun shorteningTheName_clearsTheFlagAndAllowsContinue() {
    val vm = viewModel()
    vm.fill()
    vm.onDisplayNameChange("a".repeat(MAX_DISPLAY_NAME_LENGTH + 1))

    vm.onDisplayNameChange("a".repeat(MAX_DISPLAY_NAME_LENGTH))

    assertFalse(vm.uiState.value.nameTooLong)
    assertTrue(vm.uiState.value.canContinue)
  }

  @Test
  fun aBlankName_isNotTooLong_butStillCannotContinue() {
    val vm = viewModel()
    vm.fill()
    vm.onDisplayNameChange(" ".repeat(80))

    assertFalse(vm.uiState.value.nameTooLong)
    assertFalse(vm.uiState.value.canContinue)
  }

  @Test
  fun initialState_prefillsTheNameAndVerifiedEmailAndCannotContinue() {
    val state = viewModel().uiState.value

    assertEquals("Test Student", state.displayName)
    assertEquals("a@epfl.ch", state.email)
    assertEquals(null, state.section)
    assertEquals(null, state.year)
    assertEquals(ProfileSetupStatus.Editing, state.status)
    assertFalse(state.canContinue)
  }

  @Test
  fun accountWithoutDisplayName_startsWithAnEmptyName() {
    auth.user = user.copy(displayName = "")

    assertEquals("", viewModel().uiState.value.displayName)
  }

  @Test
  fun continue_createsExactlyOneProfileWithTheUidNameSectionAndYear() {
    val vm = viewModel()
    vm.fill(section = "SC", year = "MA1")

    vm.finishAndSettle()

    assertEquals(
        listOf(
            UserProfile(
                uid = "u1",
                email = "a@epfl.ch",
                displayName = "Test Student",
                section = "SC",
                year = "MA1",
                accountType = AccountType.STUDENT,
            )
        ),
        profiles.createdProfiles,
    )
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun continue_savesTheEditedNameTrimmed() {
    val vm = viewModel()
    vm.onDisplayNameChange("  New Name ")
    vm.fill()

    vm.finishAndSettle()

    assertEquals("New Name", profiles.createdProfiles.single().displayName)
  }

  @Test
  fun missingSection_blocksContinueBeforeAnyRepositoryCall() {
    val vm = viewModel()
    vm.onYearChange("BA3")

    assertFalse(vm.uiState.value.canContinue)
    vm.finishAndSettle()

    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.Editing, vm.status())
  }

  @Test
  fun missingYear_blocksContinueBeforeAnyRepositoryCall() {
    val vm = viewModel()
    vm.onSectionChange("IN")

    assertFalse(vm.uiState.value.canContinue)
    vm.finishAndSettle()

    assertTrue(profiles.createdProfiles.isEmpty())
  }

  @Test
  fun blankName_blocksContinueBeforeAnyRepositoryCall() {
    val vm = viewModel()
    vm.fill()
    vm.onDisplayNameChange("   ")

    assertFalse(vm.uiState.value.canContinue)
    vm.finishAndSettle()

    assertTrue(profiles.createdProfiles.isEmpty())
  }

  @Test
  fun sectionAndYear_enableContinue() {
    val vm = viewModel()
    vm.fill()

    assertTrue(vm.uiState.value.canContinue)
  }

  @Test
  fun saving_isShownWhileTheProfileIsWrittenAndBlocksASecondTap() {
    val vm = viewModel()
    vm.fill()
    profiles.createGate = CompletableDeferred()

    vm.finishAndSettle()

    assertEquals(ProfileSetupStatus.Saving, vm.status())
    assertFalse(vm.uiState.value.canFinish)
    vm.finishAndSettle()
    assertEquals(1, profiles.createdProfiles.size)

    profiles.createGate?.complete(Unit)
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun editing_isIgnoredWhileSaving() {
    val vm = viewModel()
    vm.fill()
    profiles.createGate = CompletableDeferred()
    vm.finishAndSettle()

    vm.onSectionChange("SC")
    vm.onDisplayNameChange("Other")

    assertEquals("IN", vm.uiState.value.section)
    assertEquals("Test Student", vm.uiState.value.displayName)
    assertEquals(ProfileSetupStatus.Saving, vm.status())
  }

  @Test
  fun existingProfile_countsAsSaved() {
    profiles.createProfileResult = CreateProfileResult.AlreadyExists
    val vm = viewModel()
    vm.fill()

    vm.finishAndSettle()

    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun offline_showsCouldNotSaveAndContinueRetries() {
    profiles.createProfileResult = CreateProfileResult.NetworkError
    val vm = viewModel()
    vm.fill()

    vm.finishAndSettle()
    assertEquals(ProfileSetupStatus.CouldNotSave, vm.status())
    assertTrue(vm.uiState.value.canFinish)

    profiles.createProfileResult = CreateProfileResult.Created
    vm.finishAndSettle()

    assertEquals(2, profiles.createdProfiles.size)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun unexpectedError_showsTheGenericError() {
    profiles.createProfileResult = CreateProfileResult.UnexpectedError
    val vm = viewModel()
    vm.fill()

    vm.finishAndSettle()

    assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())
  }

  @Test
  fun unexpectedError_keepsContinueEnabledAndARetryCanSucceed() {
    profiles.createProfileResult = CreateProfileResult.UnexpectedError
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()
    assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())
    assertTrue(vm.uiState.value.canFinish)

    profiles.createProfileResult = CreateProfileResult.Created
    vm.finishAndSettle()

    assertEquals(2, profiles.createdProfiles.size)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun unverifiedUser_continueStaysEnabledAndSavesOnceTheAccountIsVerified() {
    auth.user = user.copy(isEmailVerified = false)
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()
    assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())
    assertTrue(vm.uiState.value.canFinish)

    auth.user = user
    vm.finishAndSettle()

    assertEquals(1, profiles.createdProfiles.size)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun editingAfterTheGenericError_clearsIt() {
    profiles.createProfileResult = CreateProfileResult.UnexpectedError
    val vm = viewModel()
    vm.fill()

    for (edit in
        listOf<ProfileSetupViewModel.() -> Unit>(
            { onDisplayNameChange("New Name") },
            { onSectionChange("SC") },
            { onYearChange("MA1") },
        )) {
      vm.finishAndSettle()
      assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())
      vm.edit()
      assertEquals(ProfileSetupStatus.Editing, vm.status())
    }
    assertEquals("New Name", vm.uiState.value.displayName)
    assertEquals("SC", vm.uiState.value.section)
    assertEquals("MA1", vm.uiState.value.year)
  }

  @Test
  fun editingAfterAFailedSave_clearsTheError() {
    profiles.createProfileResult = CreateProfileResult.NetworkError
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()

    vm.onYearChange("BA4")

    assertEquals(ProfileSetupStatus.Editing, vm.status())
    assertEquals("BA4", vm.uiState.value.year)
  }

  @Test
  fun signedOutUser_showsTheGenericErrorWithoutARepositoryCall() {
    val vm = viewModel()
    vm.fill()
    auth.user = null

    vm.finishAndSettle()

    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())
  }

  @Test
  fun unverifiedUser_neverGetsAProfileAndSeesTheGenericError() {
    auth.user = user.copy(isEmailVerified = false)
    val vm = viewModel()
    vm.fill()

    vm.finishAndSettle()

    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())
  }

  @Test
  fun afterSaving_continueAndEditsAreIgnored() {
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()

    vm.onDisplayNameChange("Other")
    vm.onSectionChange("SC")
    vm.onYearChange("MA1")
    vm.finishAndSettle()

    assertEquals(1, profiles.createdProfiles.size)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
    assertEquals("Test Student", vm.uiState.value.displayName)
    assertEquals("IN", vm.uiState.value.section)
    assertEquals("BA3", vm.uiState.value.year)
  }

  @Test
  fun noSignedInUser_startsWithAnEmptyNameAndEmail() {
    auth.user = null

    val state = viewModel().uiState.value

    assertEquals("", state.displayName)
    assertEquals("", state.email)
  }

  @Test
  fun resetDiscardsPreviousAccountEditsAndClearsSignedOutIdentity() {
    val vm = viewModel()
    vm.fill()
    vm.onDisplayNameChange("Edited name")
    profiles.createProfileResult = CreateProfileResult.NetworkError
    vm.finishAndSettle()
    auth.user = user.copy(uid = "u2", email = "other@epfl.ch", displayName = null)

    vm.reset()

    assertEquals(ProfileSetupUiState(email = "other@epfl.ch"), vm.uiState.value)
    vm.onDisplayNameChange("Another edit")
    auth.user = null
    vm.reset()
    assertEquals(ProfileSetupUiState(), vm.uiState.value)
    assertEquals(1, profiles.createdProfiles.size)
  }

  @Test
  fun initialsOf_takesTheFirstAndLastWords() {
    assertEquals("AM", initialsOf("Alex Morel"))
    assertEquals("JD", initialsOf("  jean   paul  doe "))
    assertEquals("A", initialsOf("Ada"))
    assertEquals("", initialsOf("   "))
  }

  @Test
  fun reset_startsAgainForTheAccountSignedInNow() {
    val viewModel = viewModel()
    viewModel.onDisplayNameChange("Edited Name")
    viewModel.fill()

    auth.user = user.copy(uid = "u2", email = "b@epfl.ch", displayName = "Other Student")
    viewModel.reset()

    assertEquals(
        ProfileSetupUiState(displayName = "Other Student", email = "b@epfl.ch"),
        viewModel.uiState.value,
    )
  }

  @Test
  fun reset_afterASignOut_keepsNothingOfThePreviousAccount() {
    val viewModel = viewModel()
    viewModel.fill()
    viewModel.finishAndSettle()
    assertEquals(ProfileSetupStatus.Saved, viewModel.status())

    auth.logOut()
    viewModel.reset()

    assertEquals(ProfileSetupUiState(), viewModel.uiState.value)
  }

  @Test
  fun reset_cancelsASaveStillRunning() {
    profiles.createGate = CompletableDeferred()
    val viewModel = viewModel()
    viewModel.fill()
    viewModel.finishAndSettle()
    assertEquals(ProfileSetupStatus.Saving, viewModel.status())

    viewModel.reset()
    profiles.createGate?.complete(Unit)
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    // The late result must not mark the fresh step as saved.
    assertEquals(ProfileSetupStatus.Editing, viewModel.status())
  }

  @Test
  fun recreatedDraftRestoresChoicesAndPageWithoutRestartingTheSave() {
    profiles.createGate = CompletableDeferred()
    val handle = SavedStateHandle()
    val before = viewModel(handle)
    before.onDisplayNameChange("Edited Student")
    before.fill()
    before.onContinue()
    before.onInterestToggle(INTERESTS.first())
    before.onFinish()
    mainDispatcherRule.dispatcher.scheduler.runCurrent()
    val saving = before.uiState.value
    assertEquals(ProfileSetupStatus.Saving, saving.status)
    auth.user = user.copy(email = "current@epfl.ch")

    val restored = viewModel(SavedStateHandle(handle.keys().associateWith { handle.get<Any>(it) }))
    restored.open()

    assertEquals(
        saving.copy(email = "current@epfl.ch", status = ProfileSetupStatus.Editing),
        restored.uiState.value,
    )
    assertTrue(restored.uiState.value.canFinish)
    before.reset()
  }

  @Test
  fun returningToDetailsPersistsThePageAndEvenAnEmptyEditedName() {
    val handle = SavedStateHandle()
    val before = viewModel(handle)
    before.fill()
    before.onContinue()
    before.onInterestToggle(INTERESTS.first())
    before.onBackToDetails()
    before.onDisplayNameChange("")

    val restored = viewModel(handle)

    assertEquals(before.uiState.value, restored.uiState.value)
    assertEquals("", restored.uiState.value.displayName)
    assertEquals(ProfileSetupPage.Details, restored.uiState.value.page)
    assertFalse(restored.uiState.value.canContinue)
  }

  @Test
  fun aDraftCannotFollowAnAccountChangeOrSignOut() {
    val handle = SavedStateHandle()
    val before = viewModel(handle)
    before.fill()
    before.onDisplayNameChange("First student's draft")
    before.onContinue()
    before.onInterestToggle(INTERESTS.first())

    val other = AuthUser("u2", "other@epfl.ch", true, "Other Student")
    auth.user = other
    val otherDefaults = ProfileSetupUiState(displayName = "Other Student", email = other.email)
    assertEquals(otherDefaults, viewModel(handle).uiState.value)
    before.open()
    assertEquals(otherDefaults, before.uiState.value)
    before.fill()
    before.onDisplayNameChange("Second student's draft")

    auth.logOut()
    before.reset()
    auth.user = other
    assertEquals(otherDefaults, viewModel(handle).uiState.value)
  }

  @Test
  fun reopeningAfterACompletedSaveStartsAnEditableDraftForTheSameAccount() {
    val handle = SavedStateHandle()
    val model = viewModel(handle)
    model.onDisplayNameChange("Edited Student")
    model.fill()
    model.onContinue()
    model.onInterestToggle(INTERESTS.first())
    model.finishAndSettle()
    assertEquals(ProfileSetupStatus.Saved, model.status())

    model.open()

    assertEquals(
        ProfileSetupUiState(displayName = user.displayName.orEmpty(), email = user.email),
        model.uiState.value,
    )
    assertTrue(handle.keys().isEmpty())
    model.fill()
    assertTrue(model.uiState.value.canContinue)
    assertEquals(1, profiles.createdProfiles.size)
  }

  @Test
  fun reopeningWhileSavingLetsTheOriginalWriteFinish() {
    val model = viewModel()
    profiles.createGate = CompletableDeferred()
    model.fill()
    model.finishAndSettle()

    model.open()

    assertEquals(ProfileSetupStatus.Saving, model.status())
    assertEquals(1, profiles.createdProfiles.size)
    profiles.createGate?.complete(Unit)
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(ProfileSetupStatus.Saved, model.status())
  }

  @Test
  fun anUnchangedEditDoesNotCreateADraft() {
    val handle = SavedStateHandle()
    val model = viewModel(handle)

    model.onDisplayNameChange(user.displayName.orEmpty())

    assertTrue(handle.keys().isEmpty())
    assertEquals(ProfileSetupStatus.Editing, model.status())
  }

  // ---- The interests step (#230) ----

  @Test
  fun continue_opensTheInterestsStep_andSavesNothing() {
    val vm = viewModel()
    vm.fill()

    vm.onContinue()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertEquals(ProfileSetupPage.Interests, vm.page())
    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.Editing, vm.status())
    assertTrue(vm.uiState.value.canFinish)
  }

  @Test
  fun continue_withIncompleteDetails_staysOnTheDetailsStep() {
    val vm = viewModel()
    vm.onSectionChange("IN")

    vm.onContinue()

    assertEquals(ProfileSetupPage.Details, vm.page())
  }

  @Test
  fun finish_onTheDetailsStep_savesNothing() {
    val vm = viewModel()
    vm.fill()

    vm.onFinish()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.Editing, vm.status())
  }

  @Test
  fun startsWithNoInterests() {
    assertEquals(emptySet<String>(), viewModel().uiState.value.interests)
  }

  @Test
  fun toggling_addsAnInterestThenRemovesIt() {
    val vm = viewModel()

    vm.onInterestToggle("music")
    vm.onInterestToggle("tech")
    assertEquals(setOf("music", "tech"), vm.uiState.value.interests)

    vm.onInterestToggle("music")
    assertEquals(setOf("tech"), vm.uiState.value.interests)
  }

  @Test
  fun toggling_anUnknownInterest_isIgnored() {
    val vm = viewModel()

    vm.onInterestToggle("chess")

    assertEquals(emptySet<String>(), vm.uiState.value.interests)
  }

  @Test
  fun finish_savesTheChosenInterests() {
    val vm = viewModel()
    vm.fill()
    vm.onContinue()
    vm.onInterestToggle("tech")
    vm.onInterestToggle("music")

    vm.onFinish()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertEquals(setOf("music", "tech"), profiles.createdProfiles.single().interests)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun finish_withEveryInterest_savesThemAll() {
    val vm = viewModel()
    vm.fill()
    vm.onContinue()
    INTERESTS.forEach(vm::onInterestToggle)

    vm.onFinish()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertEquals(INTERESTS.toSet(), profiles.createdProfiles.single().interests)
  }

  @Test
  fun finish_withNoInterests_savesNone() {
    val vm = viewModel()
    vm.fill()

    vm.finishAndSettle()

    assertEquals(emptySet<String>(), profiles.createdProfiles.single().interests)
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun backToDetails_keepsTheDetailsAndTheChosenInterests() {
    val vm = viewModel()
    vm.fill(section = "SC", year = "MA1")
    vm.onContinue()
    vm.onInterestToggle("cinema")

    vm.onBackToDetails()

    assertEquals(ProfileSetupPage.Details, vm.page())
    assertEquals("SC", vm.uiState.value.section)
    assertEquals("MA1", vm.uiState.value.year)
    assertEquals(setOf("cinema"), vm.uiState.value.interests)
    vm.onContinue()
    assertEquals(setOf("cinema"), vm.uiState.value.interests)
  }

  @Test
  fun backToDetails_afterAFailedSave_clearsTheError() {
    profiles.createProfileResult = CreateProfileResult.NetworkError
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()
    assertEquals(ProfileSetupStatus.CouldNotSave, vm.status())

    vm.onBackToDetails()

    assertEquals(ProfileSetupPage.Details, vm.page())
    assertEquals(ProfileSetupStatus.Editing, vm.status())
  }

  @Test
  fun backToDetails_isIgnoredWhileSavingAndOnceSaved() {
    profiles.createGate = CompletableDeferred()
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()

    vm.onBackToDetails()
    assertEquals(ProfileSetupPage.Interests, vm.page())
    assertEquals(ProfileSetupStatus.Saving, vm.status())

    profiles.createGate?.complete(Unit)
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    vm.onBackToDetails()
    assertEquals(ProfileSetupPage.Interests, vm.page())
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun toggling_isIgnoredWhileSaving() {
    profiles.createGate = CompletableDeferred()
    val vm = viewModel()
    vm.fill()
    vm.onContinue()
    vm.onInterestToggle("music")
    vm.onFinish()

    vm.onInterestToggle("tech")
    vm.onInterestToggle("music")

    assertEquals(setOf("music"), vm.uiState.value.interests)
  }

  @Test
  fun toggling_afterAFailedSave_clearsTheError_andFinishRetriesWithTheNewChoice() {
    profiles.createProfileResult = CreateProfileResult.UnexpectedError
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()
    assertEquals(ProfileSetupStatus.CouldNotSaveGeneric, vm.status())

    vm.onInterestToggle("games")
    assertEquals(ProfileSetupStatus.Editing, vm.status())
    profiles.createProfileResult = CreateProfileResult.Created
    vm.onFinish()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertEquals(listOf(emptySet(), setOf("games")), profiles.createdProfiles.map { it.interests })
    assertEquals(ProfileSetupStatus.Saved, vm.status())
  }

  @Test
  fun continue_onTheInterestsStep_keepsAFailedSavesError() {
    profiles.createProfileResult = CreateProfileResult.NetworkError
    val vm = viewModel()
    vm.fill()
    vm.finishAndSettle()

    vm.onContinue()

    assertEquals(ProfileSetupPage.Interests, vm.page())
    assertEquals(ProfileSetupStatus.CouldNotSave, vm.status())
  }

  @Test
  fun finish_withTheNameBlankedOnTheInterestsStep_savesNothing() {
    // Finish needs complete details too, not only the interests step and no save running.
    val vm = viewModel()
    vm.fill()
    vm.onContinue()
    vm.onDisplayNameChange("  ")

    assertFalse(vm.uiState.value.canFinish)
    vm.onFinish()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertTrue(profiles.createdProfiles.isEmpty())
    assertEquals(ProfileSetupStatus.Editing, vm.status())
  }

  @Test
  fun reset_returnsToTheDetailsStepWithNoInterests() {
    val vm = viewModel()
    vm.fill()
    vm.onContinue()
    vm.onInterestToggle("music")

    vm.reset()

    assertEquals(ProfileSetupPage.Details, vm.page())
    assertEquals(emptySet<String>(), vm.uiState.value.interests)
  }
}
