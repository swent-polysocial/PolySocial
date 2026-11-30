// Contributors: OpenAI Codex (bio UI and retry coverage, #449).
// Contributors: OpenAI Codex (UI tests for editing section, year and interests, including the
// route's offline retry and confirmed save, #235).
package com.polysocial.ui.profile

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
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
import com.polysocial.model.privacy.PrivacyContactLauncher
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.MAX_PROFILE_BIO_LENGTH
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.model.user.UpdateProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.resources.C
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
  fun offlineFailure_keepsTheFormAndShowsTheOfflineMessage() {
    show(
        EditProfileState.Editing(
            profile,
            interests = setOf("music"),
            failure = EditProfileState.Failure.OFFLINE,
        )
    )

    composeTestRule.onNodeWithTag(EditProfileTags.ERROR).performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText(string(R.string.edit_profile_offline)).assertIsDisplayed()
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
    val viewModel = EditProfileViewModel(auth, profiles)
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
    val viewModel = EditProfileViewModel(auth, profiles)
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

  @Test
  fun defaultPrivateChoiceKeepsItsAudienceDuringAnOfflineFailure() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles = FakeUserProfileRepository(ProfileResult.Found(profile))
    profiles.updateProfileResult = UpdateProfileResult.NetworkError
    val viewModel = PrivacyViewModel("", PrivacyContactLauncher { _, _ -> false }, auth, profiles)
    showVisibility(viewModel)
    settleRoute()
    val private = composeTestRule.onNodeWithTag(ProfileVisibilityTags.PRIVATE)
    val public = composeTestRule.onNodeWithTag(ProfileVisibilityTags.PUBLIC)
    private.assertIsSelected()
    capture(C.Tag.privacy_screen, "profile-visibility")
    public.assertIsNotSelected().performClick()
    settleRoute()
    private.assertIsSelected()
    composeTestRule
        .onNodeWithTag(ProfileVisibilityTags.ERROR)
        .assertTextEquals(string(R.string.profile_visibility_offline))
    profiles.updateProfileResult = UpdateProfileResult.Updated
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.RETRY).performClick()
    settleRoute()
    public.assertIsSelected()
    assertEquals(2, profiles.updatedProfiles.size)
  }

  @Test
  fun visibilityLoadFailureOffersRetryWithoutClaimingTheDefaultIsSaved() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles = FakeUserProfileRepository(ProfileResult.NetworkError)
    val viewModel = PrivacyViewModel("", PrivacyContactLauncher { _, _ -> false }, auth, profiles)
    showVisibility(viewModel)
    settleRoute()
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.PRIVATE).assertDoesNotExist()
    composeTestRule
        .onNodeWithTag(ProfileVisibilityTags.ERROR)
        .assertTextEquals(string(R.string.edit_profile_load_failed))
    profiles.getProfileResult = ProfileResult.Found(profile)
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.RETRY).performClick()
    settleRoute()
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.PRIVATE).assertIsSelected()
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.ERROR).assertDoesNotExist()
  }

  @Test
  fun privateChoiceIsConfirmedOnlyAfterTheFailedSaveIsRetried() {
    val auth = FakeAuthRepository(AuthUser(profile.uid, profile.email, isEmailVerified = true))
    val profiles =
        FakeUserProfileRepository(
            ProfileResult.Found(profile.copy(profileVisibility = ProfileVisibility.PUBLIC))
        )
    profiles.updateProfileResult = UpdateProfileResult.UnexpectedError
    val viewModel = PrivacyViewModel("", PrivacyContactLauncher { _, _ -> false }, auth, profiles)
    showVisibility(viewModel)
    settleRoute()
    val private = composeTestRule.onNodeWithTag(ProfileVisibilityTags.PRIVATE)
    val public = composeTestRule.onNodeWithTag(ProfileVisibilityTags.PUBLIC)
    public.assertIsSelected()
    private.assertIsNotSelected().performClick()
    settleRoute()
    composeTestRule
        .onNodeWithTag(ProfileVisibilityTags.ERROR)
        .assertTextEquals(string(R.string.profile_visibility_failed))
    public.assertIsSelected()
    private.assertIsNotSelected()
    profiles.updateProfileResult = UpdateProfileResult.Updated
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.RETRY).performClick()
    settleRoute()
    private.assertIsSelected()
    public.assertIsNotSelected()
    assertEquals(listOf(profile, profile), profiles.updatedProfiles)
    composeTestRule.onNodeWithTag(ProfileVisibilityTags.ERROR).assertDoesNotExist()
  }

  private fun showVisibility(viewModel: PrivacyViewModel) {
    viewModel.enableVisibility(true)
    composeTestRule.setContent {
      val state by viewModel.uiState.collectAsState()
      PolySocialTheme {
        PrivacyScreen(
            state,
            {},
            {},
            {},
            {},
            {},
            onVisibilityRetry = viewModel::retryVisibility,
            onVisibilityChoice = viewModel::setVisibility,
        )
      }
    }
  }

  private fun capture(tag: String, name: String) {
    val image = composeTestRule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
    val output = File("build/reports/privacy/$name.png")
    output.parentFile?.mkdirs()
    output.outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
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
}
