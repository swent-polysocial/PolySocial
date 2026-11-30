// Contributors: OpenAI Codex (GPT-6.2 Sol, high; onboarding saved state in tests, #303).
// Contributors: OpenAI Codex (retained the shared logout fixture on rebase, #140).
// Contributors: OpenAI Codex (distinguish verified association routing after stack rebase, #140).
// Contributors: OpenAI Codex (preserve association entry and offline retry, #125).
// Contributors: OpenAI Codex (adapted pending flow to startup recovery and setup handoff).
// Contributors: Claude (wrote these tests, #127; logging in again in the same activity, after a
// review, #127); Claude (association log in, non-EPFL accounts that are not associations;
// Log out from the start error, with the cache cleared first, #208).
// Contributors: Claude (Opus 5.5, Anthropic) passed a fake session guard to app start, #198;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) passed the deletion and network fakes, #225;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude Opus 5.5 (passed the new reminder scheduler fake, #123's second PR review).
package com.polysocial.auth

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.account.FakeAccountDeletionRepository
import com.polysocial.model.association.AssociationResult
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.EmptyAssociationSignupStore
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.LogInResult
import com.polysocial.model.auth.VerificationClock
import com.polysocial.model.firebase.CacheClearResult
import com.polysocial.model.firebase.FakeSessionGuard
import com.polysocial.model.firebase.SessionCache
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.resources.C
import com.polysocial.ui.association.AssociationTags
import com.polysocial.ui.association.EditAssociationViewModel
import com.polysocial.ui.association.PendingAssociationApp
import com.polysocial.ui.auth.AuthFlow
import com.polysocial.ui.auth.SignUpViewModel
import com.polysocial.ui.auth.VerifyEmailTags
import com.polysocial.ui.auth.VerifyEmailViewModel
import com.polysocial.ui.auth.WelcomeTags
import com.polysocial.ui.auth.WelcomeViewModel
import com.polysocial.ui.login.LoginScreenTestTags
import com.polysocial.ui.login.LoginViewModel
import com.polysocial.ui.login.UNVERIFIED_REDIRECT_DELAY_MS
import com.polysocial.ui.profile.ProfileSetupTestTags
import com.polysocial.ui.profile.ProfileSetupViewModel
import com.polysocial.ui.profile.ProfileTags
import com.polysocial.ui.profile.ProfileViewModel
import com.polysocial.ui.start.AppStartViewModel
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * App start for association accounts (#127): an association an admin hasn't verified yet always
 * opens its pending app; verified associations open their own app and students the students' app.
 * Logging out of the pending app returns to Welcome. Associations log in through the same screen
 * with any email (#208); non-EPFL accounts without an association profile never reach student setup
 * or the student app.
 */
@RunWith(AndroidJUnit4::class)
class PendingAssociationFlowTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

  private val user = AuthUser("club-uid", "club@example.org", isEmailVerified = true)
  private val auth = FakeAuthRepository(user)
  private val profiles = FakeUserProfileRepository()
  private val associations =
      FakeAssociationRepository(
          AssociationResult.Found(
              com.polysocial.model.association.Association(
                  "club-uid",
                  "Test Club",
                  com.polysocial.model.association.AssociationType.CLUB,
                  "A fictional club for tests.",
              )
          )
      )
  /** Who was signed in at each cache clear: a clear after the sign-out would record null. */
  private val clearedWhileSignedInAs = mutableListOf<AuthUser?>()
  private val cache =
      object : SessionCache {
        override suspend fun clear(): CacheClearResult {
          clearedWhileSignedInAs += auth.currentUser()
          return CacheClearResult.Cleared
        }
      }

  private fun profile(type: AccountType, verified: Boolean = false) =
      ProfileResult.Found(
          UserProfile(
              uid = user.uid,
              email = user.email,
              displayName = "Test Club",
              section = "",
              year = "",
              accountType = type,
              isAssociationVerified = verified,
          )
      )

  private lateinit var start: AppStartViewModel

  private fun launch() {
    start =
        AppStartViewModel(
            auth,
            profiles,
            EmptyAssociationSignupStore,
            associations,
            sessions = FakeSessionGuard(),
        )
    val verification =
        VerifyEmailViewModel(
            auth,
            MemoryVerificationStore(),
            VerificationClock { 1000 },
            FakeAccountDeletionRepository(),
            FakeNetworkMonitor(),
        )
    val signUp = SignUpViewModel(auth, EmptyAssociationSignupStore)
    val login = LoginViewModel(auth)
    val profileStep = ProfileSetupViewModel(auth, profiles, SavedStateHandle())
    val welcome = WelcomeViewModel(auth)
    // One activity-scoped logout ViewModel, shared by the start error and the pending app.
    val logout =
        ProfileViewModel(
            auth,
            cache,
            associations,
            FakeReminderScheduler(java.time.Clock.systemUTC()),
        )
    compose.setContent {
      PolySocialTheme {
        AuthFlow(
            viewModel = signUp,
            onExit = {},
            loginViewModel = login,
            startViewModel = start,
            verificationViewModel = verification,
            profileSetupViewModel = profileStep,
            welcomeViewModel = welcome,
            logoutViewModel = logout,
            // The real apps need Hilt; these tests only check which app opens.
            associationContent = { _, _ ->
              Box(Modifier.fillMaxSize().testTag("verified_association_app"))
            },
            signedInContent = { Box(Modifier.fillMaxSize().testTag(STUDENT_APP)) },
            associationSetupContent = { back, _ ->
              TextButton(back, Modifier.testTag("setup_back")) { Text("Back and sign out") }
            },
            pendingAssociationContent = { done ->
              PendingAssociationApp(
                  onLoggedOut = done,
                  logoutViewModel = logout,
                  editViewModel = { viewModel { EditAssociationViewModel(associations) } },
              )
            },
        )
      }
    }
    compose.waitForIdle()
  }

  @Test
  fun anAssociationAnAdminHasntVerified_opensItsPendingApp_neverTheStudentsOne() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)

    launch()

    compose.onNodeWithTag(AssociationTags.SHELL).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.UNDER_REVIEW).assertIsDisplayed()
    compose.onNodeWithTag(STUDENT_APP).assertDoesNotExist()
  }

  @Test
  fun aVerifiedAssociation_opensTheVerifiedApp_withoutThePendingState() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION, verified = true)

    launch()

    compose.onNodeWithTag("verified_association_app").assertIsDisplayed()
    compose.onNodeWithTag(STUDENT_APP).assertDoesNotExist()
    compose.onNodeWithTag(AssociationTags.SHELL).assertDoesNotExist()
    assertEquals(1, associations.requestedUids.size)
  }

  @Test
  fun incompleteAssociation_canLogOutFromSetup() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    associations.getAssociationResult = AssociationResult.NotFound
    launch()
    compose.onNodeWithTag("setup_back").performClick()
    compose.waitForIdle()
    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
  }

  @Test
  fun pendingAssociationOffline_canRetryItsIdentityRead() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    associations.getAssociationResult = AssociationResult.NetworkError
    launch()
    compose.onNodeWithTag(AssociationTags.NAV_ORGANIZATION).performClick()
    compose.onNodeWithTag(AssociationTags.LOG_OUT).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.LOAD_ERROR).assertIsDisplayed()
    associations.getAssociationResult =
        AssociationResult.Found(
            com.polysocial.model.association.Association(
                "club-uid",
                "Test Club",
                com.polysocial.model.association.AssociationType.CLUB,
                "A fictional club for tests.",
            )
        )
    compose.onNodeWithTag(C.Tag.error_retry).performClick()
    compose
        .onNodeWithTag(AssociationTags.NAME, useUnmergedTree = true)
        .assertTextEquals("Test Club")
  }

  @Test
  fun aStudent_opensTheStudentsApp() {
    auth.user = user.copy(email = "student@epfl.ch")
    profiles.getProfileResult = profile(AccountType.STUDENT)

    launch()

    compose.onNodeWithTag(STUDENT_APP).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.SHELL).assertDoesNotExist()
  }

  @Test
  fun loggingOutOfThePendingApp_returnsToWelcome() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    launch()

    compose.onNodeWithTag(AssociationTags.NAV_ORGANIZATION).performClick()
    compose.onNodeWithTag(AssociationTags.LOG_OUT).performClick()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.waitForIdle()

    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.SHELL).assertDoesNotExist()
    assertEquals(1, auth.logOutCalls)
  }

  @Test
  fun loggingInAgain_inTheSameActivity_opensTheNewAccountsPendingApp_withItsOwnDetails() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    launch()
    compose.onNodeWithTag(AssociationTags.NAV_ORGANIZATION).performClick()
    compose.onNodeWithTag(AssociationTags.LOG_OUT).performClick()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.waitForIdle()
    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()

    // Another pending association logs in without the app being restarted.
    val other = AuthUser("other-uid", "other@example.org", isEmailVerified = true)
    associations.getAssociationResult =
        AssociationResult.Found(
            com.polysocial.model.association.Association(
                "other-uid",
                "Other Club",
                com.polysocial.model.association.AssociationType.COMMISSION,
                "Another fictional club.",
            )
        )
    compose.runOnIdle {
      auth.user = other
      start.refresh()
    }
    compose.waitForIdle()

    // It stays in its pending app (no loop back to Welcome), on Events, with its own details.
    compose.onNodeWithTag(AssociationTags.SHELL).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.EVENTS_SCREEN).assertIsDisplayed()
    compose
        .onNodeWithTag(AssociationTags.HEADER_NAME, useUnmergedTree = true)
        .assertTextEquals("Other Club")
    compose.onNodeWithTag(AssociationTags.NAV_ORGANIZATION).performClick()
    compose
        .onNodeWithTag(AssociationTags.NAME, useUnmergedTree = true)
        .assertTextEquals("Other Club")
    compose.onNodeWithTag(ProfileTags.Dialog).assertDoesNotExist()
    assertEquals(1, auth.logOutCalls)
    assertEquals(
        listOf("club-uid", "club-uid", "other-uid", "other-uid"),
        associations.requestedUids,
    )
  }

  private fun logInFromWelcome(email: String) {
    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    compose.onNodeWithTag(WelcomeTags.LogIn).performScrollTo().performClick()
    compose.onNodeWithTag(LoginScreenTestTags.EMAIL).performTextInput(email)
    compose.onNodeWithTag(LoginScreenTestTags.PASSWORD).performTextInput("password1")
    compose.onNodeWithTag(LoginScreenTestTags.LOG_IN).performScrollTo().performClick()
    compose.waitForIdle()
  }

  private fun signedOutLaunch(logInAs: AuthUser = user) {
    auth.user = null
    auth.logInResult = LogInResult.Success(logInAs)
    launch()
  }

  @Test
  fun aPendingAssociation_logsInWithItsOwnEmail_andOpensItsPendingApp() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    signedOutLaunch()

    logInFromWelcome("club@example.org")

    compose.onNodeWithTag(AssociationTags.SHELL).assertIsDisplayed()
    compose.onNodeWithTag(STUDENT_APP).assertDoesNotExist()
    assertEquals("club@example.org", auth.lastLogInEmail)
    assertEquals(1, auth.logInCalls)
  }

  @Test
  fun anAssociationWithAnUnverifiedEmail_goesThroughVerifyEmail_withoutReadingItsProfile() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    signedOutLaunch(logInAs = user.copy(isEmailVerified = false))

    logInFromWelcome("club@example.org")
    // Log in shows its "not verified" banner for a moment before handing over.
    compose.mainClock.advanceTimeBy(UNVERIFIED_REDIRECT_DELAY_MS)
    compose.waitForIdle()

    compose.onNodeWithTag(VerifyEmailTags.Screen).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.SHELL).assertDoesNotExist()
    assertEquals(0, profiles.getProfileCalls)
  }

  @Test
  fun loggingOutOfThePendingApp_thenLoggingInAgain_reopensThePendingApp() {
    profiles.getProfileResult = profile(AccountType.ASSOCIATION)
    signedOutLaunch()
    logInFromWelcome("club@example.org")
    compose.onNodeWithTag(AssociationTags.NAV_ORGANIZATION).performClick()
    compose.onNodeWithTag(AssociationTags.LOG_OUT).performClick()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.waitForIdle()

    logInFromWelcome("club@example.org")

    compose.onNodeWithTag(AssociationTags.SHELL).assertIsDisplayed()
    compose.onNodeWithTag(STUDENT_APP).assertDoesNotExist()
    assertEquals(1, auth.logOutCalls)
    assertEquals(2, auth.logInCalls)
  }

  @Test
  fun aNonEpflAccountWithoutAProfile_resumesAssociationSetup_neverTheStudentProfileStepOrApp() {
    profiles.getProfileResult = ProfileResult.NotFound
    signedOutLaunch()

    logInFromWelcome("club@example.org")

    compose.onNodeWithTag("setup_back").assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.SHELL).assertDoesNotExist()
    compose.onNodeWithTag(ProfileSetupTestTags.SCREEN).assertDoesNotExist()
    compose.onNodeWithTag(STUDENT_APP).assertDoesNotExist()
  }

  @Test
  fun aNonEpflAccountStuckOnTheStartError_logsOut_andAStudentThenLogsInNormally() {
    // A non-EPFL session with a student profile is what the start error keeps out (#208).
    profiles.getProfileResult = profile(AccountType.STUDENT)
    signedOutLaunch()
    logInFromWelcome("club@example.org")
    compose.onNodeWithTag(C.Tag.error_state).assertIsDisplayed()

    compose.onNodeWithTag(C.Tag.error_secondary).performClick()
    compose.onNodeWithTag(ProfileTags.Dialog).assertIsDisplayed()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.waitForIdle()
    assertEquals(listOf<AuthUser?>(user), clearedWhileSignedInAs)
    assertEquals(1, auth.logOutCalls)
    assertEquals(null, auth.currentUser())

    // The reset form takes the new email alone: a leftover one would be prefixed to it.
    auth.logInResult =
        LogInResult.Success(AuthUser("student-uid", "test.student@epfl.ch", isEmailVerified = true))
    profiles.getProfileResult = ProfileResult.NotFound
    logInFromWelcome("test.student@epfl.ch")

    assertEquals("test.student@epfl.ch", auth.lastLogInEmail)
    compose.onNodeWithTag(ProfileSetupTestTags.SCREEN).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.error_state).assertDoesNotExist()
  }

  @Test
  fun aNonEpflAccountWithAStudentProfile_neverOpensTheStudentsApp() {
    auth.user = AuthUser("club-uid", "club@example.org", isEmailVerified = true)
    profiles.getProfileResult = profile(AccountType.STUDENT)

    launch()

    compose.onNodeWithTag(C.Tag.error_retry).assertIsDisplayed()
    compose.onNodeWithTag(STUDENT_APP).assertDoesNotExist()
  }

  private companion object {
    const val STUDENT_APP = "fake_student_app"
  }
}
