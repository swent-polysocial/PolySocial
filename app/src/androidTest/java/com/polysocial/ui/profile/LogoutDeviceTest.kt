// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared test doubles, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; onboarding saved state in tests, #303).
// Contributors: OpenAI Codex (preserve concurrent profile edits, #449).
// Contributors: Claude (Fable 5.1, Anthropic) drafted the re-authentication stubs for #206; Mohamed
// Khellaf (reviewed and revised).
// Contributors: OpenAI Codex (inject Google entry state after #107 rebase).
// Contributors: OpenAI Codex (association signup contract, #125).
// Contributors: OpenAI Codex (device logout proof with fakes and verification wiring, #109).
// Contributors: Claude (the public profile repair's stub, #291).
// Contributors: OpenAI Codex (Google sign-in contract compatibility during #106 rebase).
// Contributors: Claude (Opus 5.5, Anthropic) passed a fake session guard to app start, #198;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) passed the deletion and network fakes, #225;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude Opus 5.5 (passed the new reminder scheduler fake, #123's second PR review).
package com.polysocial.ui.profile

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.account.FakeAccountDeletionRepository
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.*
import com.polysocial.model.auth.EmptyAssociationSignupStore
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.firebase.*
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.user.*
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.resources.C
import com.polysocial.ui.auth.*
import com.polysocial.ui.login.LoginViewModel
import com.polysocial.ui.navigation.*
import com.polysocial.ui.start.AppStartViewModel
import com.polysocial.ui.theme.PolySocialTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LogoutDeviceTest {
  @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
  private val fakeAuth = FakeAuthRepository(AuthUser("student-one", "student.one@epfl.ch", true))
  private val user
    get() = fakeAuth.user

  private val logouts
    get() = fakeAuth.logOutCalls

  private var clears = 0
  private var exits = 0
  private val auth =
      object : AuthRepository by fakeAuth {
        override suspend fun signInWithGoogle(context: Context): GoogleSignInResult =
            error("Unexpected Google sign-in in this test")

        override suspend fun logIn(email: String, password: String): LogInResult =
            error("Unexpected login in this test")

        override suspend fun sendPasswordResetEmail(email: String): PasswordResetResult =
            error("Unexpected password reset in this test")

        override suspend fun sendVerificationEmail(): SendVerificationResult =
            error("Unexpected verification email in this test")

        override suspend fun reloadAndCheckVerified(): VerificationResult =
            if (user?.isEmailVerified == true) VerificationResult.Verified
            else VerificationResult.NotSignedIn

        override suspend fun signUp(
            fullName: String,
            email: String,
            password: String,
            accountType: AccountType,
        ): SignUpResult = error("Unexpected signup in this test")

        override fun currentSignInMethods(): Set<SignInMethod> = emptySet()

        override suspend fun reauthenticateWithPassword(password: String): ReauthResult =
            error("Unexpected re-authentication in this test")

        override suspend fun reauthenticateWithGoogle(context: Context): ReauthResult =
            error("Unexpected re-authentication in this test")
      }
  private val profiles =
      object :
          UserProfileRepository by FakeUserProfileRepository(
              ProfileResult.Found(
                  UserProfile(
                      checkNotNull(user).uid,
                      "student.one@epfl.ch",
                      "Test Student",
                      "IN",
                      "BA1",
                  )
              )
          ) {

        override suspend fun createProfile(profile: UserProfile): CreateProfileResult =
            error("Unexpected profile write in this test")

        override suspend fun updateProfile(
            profile: UserProfile,
            original: UserProfile?,
        ): UpdateProfileResult = error("Unexpected profile write in this test")
      }
  private val cache =
      object : SessionCache {
        override suspend fun clear(): CacheClearResult {
          clears++
          return CacheClearResult.Cleared
        }
      }

  private fun launch() {
    val signup = SignUpViewModel(auth, EmptyAssociationSignupStore)
    val login = LoginViewModel(auth)
    val start =
        AppStartViewModel(
            auth,
            profiles,
            associationSignup = EmptyAssociationSignupStore,
            associations = FakeAssociationRepository(),
            sessions = FakeSessionGuard(),
        )
    val profileSetup = ProfileSetupViewModel(auth, profiles, SavedStateHandle())
    val welcome = com.polysocial.ui.auth.WelcomeViewModel(auth)
    compose.setContent {
      PolySocialTheme {
        val verification: VerifyEmailViewModel = viewModel {
          VerifyEmailViewModel(
              auth,
              PreferencesVerificationStore(ApplicationProvider.getApplicationContext()),
              VerificationClock { 1000 },
              FakeAccountDeletionRepository(),
              FakeNetworkMonitor(),
          )
        }
        AuthFlow(
            signup,
            { exits++ },
            login,
            start,
            verification,
            profileSetup,
            welcomeViewModel = welcome,
        ) { done ->
          AppShell(
              eventsContent = { TabRootScreen(Tab.EVENTS) },
              onLoggedOut = done,
              profileContent = { callback ->
                val vm: ProfileViewModel = viewModel {
                  ProfileViewModel(
                      auth,
                      cache,
                      FakeAssociationRepository(),
                      FakeReminderScheduler(java.time.Clock.systemUTC()),
                  )
                }
                ProfileRoute(callback, vm)
              },
          )
        }
      }
    }
    compose.onNodeWithTag(C.Tag.nav_item_profile).performClick()
    compose.onNodeWithTag(ProfileTags.Logout).performClick()
    compose.onNodeWithTag(ProfileTags.Dialog).assertIsDisplayed()
  }

  @Test
  fun cancelKeepsProfileSignedIn() {
    launch()
    compose.onNodeWithTag(ProfileTags.Cancel).performClick()
    compose.onNodeWithTag(C.Tag.screen_profile).assertIsDisplayed()
    compose.onNodeWithTag(ProfileTags.Dialog).assertDoesNotExist()
    assertNotNull(user)
    assertEquals(0, logouts)
    assertEquals(0, clears)
  }

  @Test
  fun confirmLogsOutAndBackCannotReturnToApp() {
    launch()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    assertNull(user)
    assertEquals(1, logouts)
    assertEquals(1, clears)
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    assertEquals(1, exits)
    compose.onNodeWithTag(C.Tag.app_shell).assertDoesNotExist()
  }
}
