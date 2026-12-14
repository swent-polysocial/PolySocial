// Contributors: OpenAI Codex (profile save sync notices, #644).
// Contributors: OpenAI Codex (bio UI and retry coverage, #449).
// Contributors: OpenAI Codex (UI tests for editing section, year and interests, including the
// route's offline retry and confirmed save, #235).
// Contributors: OpenAI Codex (username field errors and offline retry, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (the "Couldn't connect" wording, #652); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.profile

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.user.FakeCameraPhotoFile
import com.polysocial.model.user.FakeProfilePhotoPreparer
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.FakeUsernameRepository
import com.polysocial.model.user.MAX_PROFILE_BIO_LENGTH
import com.polysocial.model.user.ProfileDetailsSync
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.SetUsernameResult
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.MainDispatcherRule
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The edit form state by state (#235); the ViewModel's rules are in [EditProfileViewModelTest]. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp")
class EditProfileScreenTest {
  @get:Rule(order = 0) val main = MainDispatcherRule()
  @get:Rule(order = 1) val composeTestRule = createComposeRule()

  private val profile =
      UserProfile(
          uid = "u1",
          email = "a@epfl.ch",
          displayName = "Test Student",
          section = "IN",
          year = "BA3",
      )
  private val calls = mutableListOf<String>()

  private fun string(id: Int) =
      ApplicationProvider.getApplicationContext<Application>().getString(id)

  private fun show(state: EditProfileState) {
    composeTestRule.setContent {
      PolySocialTheme {
        EditProfileScreen(
            state = state,
            onBack = { calls += "back" },
            onRetry = { calls += "retry" },
            onSection = { calls += "section:$it" },
            onYear = { calls += "year:$it" },
            onInterest = { calls += "interest:$it" },
            onBio = { calls += "bio:$it" },
            onSave = { calls += "save" },
            onUsername = { calls += "username:$it" },
        )
      }
    }
  }

  @Test
  fun unchangedForm_showsCurrentValues_andSaveIsDisabled() {
    show(EditProfileState.Editing(profile))

    composeTestRule.onNodeWithText("IN").assertIsDisplayed()
    composeTestRule.onNodeWithText("BA3").assertIsDisplayed()
    composeTestRule.onNodeWithTag(EditProfileTags.SAVE).performScrollTo().assertIsNotEnabled()
  }

  @Test
  fun tappingAnInterestChip_reportsIt() {
    show(EditProfileState.Editing(profile))

    composeTestRule
        .onNodeWithTag(EditProfileTags.interest("music"))
        .performScrollTo()
        .performClick()

    assertEquals(listOf("interest:music"), calls)
  }

  @Test
  fun changedForm_enablesSave_andSaveIsReported() {
    show(EditProfileState.Editing(profile, interests = setOf("music")))

    composeTestRule
        .onNodeWithTag(EditProfileTags.SAVE)
        .performScrollTo()
        .assertIsEnabled()
        .performClick()

    assertEquals(listOf("save"), calls)
  }

  @Test
  fun aPendingSave_showsItsStatusAndAllowsBack() {
    show(
        EditProfileState.Editing(
            profile,
            year = "BA4",
            saving = true,
            detailsSync = ProfileDetailsSync.Pending,
        )
    )

    composeTestRule
        .onNodeWithTag(EditProfileTags.SYNC)
        .performScrollTo()
        .assertTextEquals(string(R.string.edit_profile_sync_pending))
    composeTestRule.onNodeWithTag(EditProfileTags.SAVE).performScrollTo().assertIsNotEnabled()
    composeTestRule.onNodeWithTag(EditProfileTags.BACK).performClick()
    assertEquals(listOf("back"), calls)
  }

  @Test
  fun aPreviouslyRejectedSave_showsAnErrorWhenTheEditorIsReopened() {
    show(EditProfileState.Editing(profile, detailsSync = ProfileDetailsSync.Failed))

    composeTestRule
        .onNodeWithText(string(R.string.edit_profile_sync_failed_body))
        .performScrollTo()
        .assertIsDisplayed()
  }

  @Test
  fun offlineFailure_keepsTheFormAndShowsTheOfflineMessage() {
    show(
        EditProfileState.Editing(
            profile,
            interests = setOf("music"),
            failure = EditProfileState.Failure.OFFLINE,
        )
    )

    composeTestRule.onNodeWithTag(EditProfileTags.ERROR).performScrollTo().assertIsDisplayed()
    composeTestRule
        .onNodeWithText("Couldn't connect. Your changes are still here, so try again.")
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithTag(EditProfileTags.interest("music"))
        .performScrollTo()
        .assertIsDisplayed()
  }

  @Test
  fun editsReachTheRepository_andOnlyASuccessfulRetryClosesTheEditor() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles = FakeUserProfileRepository(ProfileResult.Found(profile))
    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    val viewModel =
        EditProfileViewModel(
            auth,
            profiles,
            FakeUsernameRepository(profile.uid),
            FakeProfilePhotoRepository(profile.uid),
            FakeProfilePhotoPreparer(),
            FakeCameraPhotoFile(),
        )
    var closes = 0
    composeTestRule.setContent {
      PolySocialTheme { EditProfileRoute(onBack = { closes++ }, viewModel = viewModel) }
    }
    settleRoute()

    composeTestRule.onNodeWithTag(EditProfileTags.SECTION).performClick()
    composeTestRule.onNodeWithTag(EditProfileTags.section("EL")).performScrollTo().performClick()
    composeTestRule.onNodeWithTag(EditProfileTags.YEAR).performClick()
    composeTestRule.onNodeWithTag(EditProfileTags.year("BA4")).performScrollTo().performClick()
    val bio = composeTestRule.onNodeWithTag(EditProfileTags.BIO)
    bio.performScrollTo().performTextReplacement("Hiking")
    composeTestRule.onNodeWithTag(EditProfileTags.BIO_COUNTER).assertTextEquals("6 / 150")
    composeTestRule
        .onNodeWithTag(EditProfileTags.BIO_HINT)
        .assertTextEquals("Visible to other students, even on a private profile.")
    capture(EditProfileTags.SCREEN, "edit-profile-bio")
    val interest = composeTestRule.onNodeWithTag(EditProfileTags.interest("music"))
    interest.performScrollTo().performClick()
    val save = composeTestRule.onNodeWithTag(EditProfileTags.SAVE)
    save.performScrollTo().performClick()
    settleRoute()

    val updated =
        profile.copy(bio = "Hiking", section = "EL", year = "BA4", interests = setOf("music"))
    assertEquals(listOf(updated), profiles.updatedProfiles)
    assertEquals(0, closes)
    save.performScrollTo()
    composeTestRule.onNodeWithText(string(R.string.edit_profile_offline)).assertIsDisplayed()
    interest.performScrollTo().assertIsOn()
    bio.performScrollTo().assertTextEquals("Hiking")

    profiles.updateProfileResult = UpdateProfileResult.Updated
    save.performScrollTo().performClick()
    settleRoute()

    assertEquals(listOf(updated, updated), profiles.updatedProfiles)
    assertEquals(1, closes)
  }

  @Test
  fun bioCounterAndLimitFollowTheDraft() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles = FakeUserProfileRepository(ProfileResult.Found(profile))
    val viewModel =
        EditProfileViewModel(
            auth,
            profiles,
            FakeUsernameRepository(profile.uid),
            FakeProfilePhotoRepository(profile.uid),
            FakeProfilePhotoPreparer(),
            FakeCameraPhotoFile(),
        )
    composeTestRule.setContent {
      PolySocialTheme { EditProfileRoute(onBack = {}, viewModel = viewModel) }
    }
    settleRoute()
    val bio = composeTestRule.onNodeWithTag(EditProfileTags.BIO)
    bio.performScrollTo().assertTextEquals("")
    composeTestRule.onNodeWithTag(EditProfileTags.BIO_COUNTER).assertTextEquals("0 / 150")
    val limit = "x".repeat(MAX_PROFILE_BIO_LENGTH)
    bio.performTextReplacement(limit)
    composeTestRule.onNodeWithTag(EditProfileTags.BIO_COUNTER).assertTextEquals("150 / 150")
    bio.performTextReplacement(limit + "x")
    bio.assertTextEquals(limit)
  }

  private fun capture(tag: String, name: String) {
    val image = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
    val output = File("build/reports/privacy/$name.png")
    output.parentFile?.mkdirs()
    output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  @Test
  fun usernameErrorsStayInline_andAnOfflineClaimCanBeRetried() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val names = FakeUsernameRepository(profile.uid)
    names.names["taken"] = "another_student"
    val vm =
        EditProfileViewModel(
            auth,
            FakeUserProfileRepository(ProfileResult.Found(profile)),
            names,
            FakeProfilePhotoRepository(profile.uid),
            FakeProfilePhotoPreparer(),
            FakeCameraPhotoFile(),
        )
    var closes = 0
    composeTestRule.setContent {
      PolySocialTheme { EditProfileRoute(onBack = { closes++ }, viewModel = vm) }
    }
    settleRoute()
    val input = composeTestRule.onNodeWithTag(EditProfileTags.USERNAME)
    val problem = composeTestRule.onNodeWithTag(EditProfileTags.USERNAME_ERROR)
    val save = composeTestRule.onNodeWithTag(EditProfileTags.SAVE)
    input.performScrollTo().performTextReplacement("al")
    problem.assertDoesNotExist()
    save.assertIsNotEnabled()
    input.performTextReplacement("@9bad")
    problem.assertTextContains(string(R.string.edit_profile_username_format))
    save.assertIsNotEnabled()
    input.performTextReplacement("ADMIN")
    problem.assertTextContains(string(R.string.edit_profile_username_reserved))
    input.performTextReplacement("@TAKEN")
    save.performScrollTo().performClick()
    settleRoute()
    problem.performScrollTo().assertTextContains(string(R.string.edit_profile_username_taken))
    input.performScrollTo().performTextReplacement("Free_2")
    names.setFailure = SetUsernameResult.NetworkError
    save.performScrollTo().performClick()
    settleRoute()
    save.assertTextContains(string(R.string.retry))
    input.performScrollTo().assertTextContains("free_2")
    assertEquals(0, closes)
    names.setFailure = null
    save.performScrollTo().performClick()
    settleRoute()
    assertEquals(profile.uid, names.names["free_2"])
    assertEquals(1, closes)
  }

  private fun settleRoute() {
    repeat(2) {
      composeTestRule.waitForIdle()
      main.dispatcher.scheduler.runCurrent()
    }
    composeTestRule.waitForIdle()
  }

  @Test
  fun savingLocksTheForm() {
    show(EditProfileState.Editing(profile, interests = setOf("music"), saving = true))

    composeTestRule.onNodeWithTag(EditProfileTags.SAVE).performScrollTo().assertIsNotEnabled()
  }

  @Test
  fun couldNotLoad_offersRetry() {
    show(EditProfileState.CouldNotLoad)

    composeTestRule.onNodeWithText(string(R.string.edit_profile_load_failed)).assertIsDisplayed()
    composeTestRule.onNodeWithText(string(R.string.retry)).performClick()

    assertEquals(listOf("retry"), calls)
  }

  @Test
  fun backIsReported() {
    show(EditProfileState.Editing(profile))

    composeTestRule.onNodeWithTag(EditProfileTags.BACK).performClick()

    assertEquals(listOf("back"), calls)
  }

  @Test
  fun thePhotoRow_saysOnlyItsActionAndFigmasHint_16dpAboveSectionAndYear() {
    show(EditProfileState.Editing(profile))

    composeTestRule
        .onNodeWithTag(EditPhotoTags.ROW)
        .assertTextEquals("TS", "Add photo", "Optional · visible to other students")
    val row = composeTestRule.onNodeWithTag(EditPhotoTags.ROW).getBoundsInRoot()
    val section =
        composeTestRule
            .onNodeWithText(string(R.string.profile_section), useUnmergedTree = true)
            .getBoundsInRoot()
    assertEquals(16f, (section.top - row.bottom).value, 0.5f)
  }

  @Test
  fun whileThePhotoIsRemoved_theRowSaysSo_andCantBeTapped() {
    show(
        EditProfileState.Editing(
            profile,
            photo = EditPhotoState(hasPhoto = true, busy = EditPhotoState.Busy.REMOVING),
        )
    )

    composeTestRule.onNodeWithText(string(R.string.edit_profile_photo_removing)).assertIsDisplayed()
    composeTestRule.onNodeWithTag(EditPhotoTags.BUSY, useUnmergedTree = true).assertIsDisplayed()
    composeTestRule.onNodeWithTag(EditPhotoTags.ROW).assertIsNotEnabled()
  }

  @Test
  fun whileTheFormSaves_thePhotoRowAndItsTryAgainWait() {
    show(
        EditProfileState.Editing(
            profile,
            interests = setOf("music"),
            saving = true,
            photo =
                EditPhotoState(
                    hasPhoto = true,
                    problem = EditPhotoState.Problem.FAILED,
                    retry = EditPhotoState.Retry.Remove,
                ),
        )
    )

    composeTestRule.onNodeWithTag(EditPhotoTags.ROW).assertIsNotEnabled()
    composeTestRule.onNodeWithTag(EditPhotoTags.TRY_AGAIN).assertIsNotEnabled()
  }

  @Test
  fun aFailureWithNothingToTryAgain_offersNoTryAgain() {
    show(
        EditProfileState.Editing(
            profile,
            photo = EditPhotoState(problem = EditPhotoState.Problem.FAILED),
        )
    )

    composeTestRule.onNodeWithTag(EditPhotoTags.PROBLEM).assertIsDisplayed()
    composeTestRule
        .onNodeWithText(string(R.string.edit_profile_photo_save_failed))
        .assertIsDisplayed()
    composeTestRule.onNodeWithTag(EditPhotoTags.TRY_AGAIN).assertDoesNotExist()
    composeTestRule.onNodeWithTag(EditPhotoTags.ROW).assertIsEnabled()
  }
}
