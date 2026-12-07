// Contributors: OpenAI Codex (GPT-6.2 Sol, high; isolated check-in test injection for #469 under
// Lucas Pinto Ricardo’s supervision and approval).
// Contributors: OpenAI Codex (default association onboarding, session cleanup and session-guard
// injection integration and offline Firestore binding, #125).
// Contributors: OpenAI Codex (scoped the chat fake to this Hilt test, #238).
// Contributors: Claude Opus 5.5 (test WorkManager initialization, needed once ProfileViewModel
// depends on ReminderScheduler for real DI, #123's second PR review).
// Contributors: Claude (Opus 5.5, Anthropic) (bound the album's fake, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.auth

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.MainActivity
import com.polysocial.model.association.*
import com.polysocial.model.auth.*
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.MessageModule
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.OneToOneChatModule
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.checkin.CheckInModule
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.*
import com.polysocial.model.firebase.*
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.PhotoModule
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.user.*
import com.polysocial.resources.C
import com.polysocial.ui.association.*
import com.polysocial.ui.auth.*
import com.polysocial.ui.profile.ProfileSetupTestTags
import com.polysocial.ui.profile.ProfileTags
import dagger.hilt.android.testing.*
import io.mockk.mockk
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@HiltAndroidTest
@UninstallModules(
    AuthModule::class,
    UserProfileModule::class,
    AssociationModule::class,
    EventModule::class,
    FirebaseModule::class,
    CheckInModule::class,
    PhotoModule::class,
    MessageModule::class,
    OneToOneChatModule::class,
)
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class AssociationOnboardingInjectionTest {
  private val applicant = AuthUser("association-test", "club@example.org", false)
  private val fakeAuth =
      FakeAuthRepository().apply { signUpResult = SignUpResult.Success(applicant) }
  private val privateProfiles = FakeUserProfileRepository()
  private val identities = FakeAssociationRepository()
  private val writes = mutableListOf<String>()
  private var clears = 0
  @BindValue @JvmField val checkIns: CheckInRepository = FakeCheckInRepository()
  @BindValue @JvmField val photos: PhotoRepository = FakePhotoRepository()

  @BindValue @JvmField val messages: MessageRepository = FakeMessageRepository()
  @BindValue @JvmField val oneToOneChats: OneToOneChatRepository = FakeOneToOneChatRepository()
  @BindValue @JvmField val firestore: FirebaseFirestore = mockk()
  @BindValue @JvmField val auth: AuthRepository = fakeAuth
  @BindValue @JvmField val authSessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue @JvmField val sessions: SessionGuard = FakeSessionGuard()
  @BindValue @JvmField val events: EventRepository = FakeEventRepository()
  @BindValue @JvmField val verificationStore: VerificationStore = MemoryVerificationStore()
  @BindValue @JvmField val verificationClock: VerificationClock = VerificationClock { 1000 }
  @BindValue
  @JvmField
  val signupStore: AssociationSignupStore =
      object : AssociationSignupStore {
        private val emails = mutableSetOf<String>()

        override suspend fun remember(email: String) {
          emails += email.trim().lowercase()
        }

        override suspend fun contains(email: String) = email.trim().lowercase() in emails

        override suspend fun clear(email: String) {
          emails -= email.trim().lowercase()
        }
      }
  @BindValue
  @JvmField
  val cache: SessionCache =
      object : SessionCache {
        override suspend fun clear(): CacheClearResult {
          clears++
          return CacheClearResult.Cleared
        }
      }
  @BindValue
  @JvmField
  val profiles: UserProfileRepository =
      object : UserProfileRepository by privateProfiles {
        override suspend fun createProfile(profile: UserProfile): CreateProfileResult {
          writes += "users"
          return privateProfiles.createProfile(profile).also {
            if (it == CreateProfileResult.Created)
                privateProfiles.getProfileResult = ProfileResult.Found(profile)
          }
        }
      }
  @BindValue
  @JvmField
  val associations: AssociationRepository =
      object : AssociationRepository by identities {
        override suspend fun createAssociation(association: Association): CreateAssociationResult {
          writes += "association"
          return identities.createAssociation(association).also {
            if (it == CreateAssociationResult.Created)
                identities.getAssociationResult = AssociationResult.Found(association)
          }
        }
      }
  @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
  @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

  /**
   * [com.polysocial.ui.profile.ProfileViewModel] now depends on a
   * [com.polysocial.model.reminder.ReminderScheduler], which Hilt's real `ReminderModule` backs
   * with WorkManager; it needs test initialization, like
   * [com.polysocial.model.reminder.WorkManagerReminderScheduler]'s own tests already do.
   */
  @Before
  fun initializeTestWorkManager() {
    WorkManagerTestInitHelper.initializeTestWorkManager(
        ApplicationProvider.getApplicationContext(),
        Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
    )
  }

  @Test
  fun defaultRoutesSaveTheAssociationInOrderAndLogoutClearsTheSession() {
    compose.onNodeWithTag(WelcomeTags.Association).performScrollTo().performClick()
    compose.onNodeWithTag(SignUpTags.input(SignUpField.FullName)).assertDoesNotExist()
    compose.onNodeWithTag(SignUpTags.input(SignUpField.Email)).performTextInput(applicant.email)
    compose.onNodeWithTag(SignUpTags.input(SignUpField.Password)).performTextInput("password1")
    compose
        .onNodeWithTag(SignUpTags.input(SignUpField.ConfirmPassword))
        .performScrollTo()
        .performTextInput("password1")
    compose.onNodeWithTag(SignUpTags.Submit).performScrollTo().performClick()
    compose.onNodeWithTag(VerifyEmailTags.Screen).assertIsDisplayed()
    assertTrue(privateProfiles.createdProfiles.isEmpty())
    compose.runOnIdle { fakeAuth.verificationResult = VerificationResult.Verified }
    compose.waitUntil(5000) {
      compose
          .onAllNodes(hasTestTag(VerifyEmailTags.Continue) and isEnabled())
          .fetchSemanticsNodes()
          .isNotEmpty()
    }
    val checksBefore = fakeAuth.checkCalls
    compose
        .onNodeWithTag(VerifyEmailTags.Continue)
        .performScrollTo()
        .assertIsEnabled()
        .performClick()
    compose.waitUntil(5000) { fakeAuth.checkCalls > checksBefore }
    assertTrue(
        "Continue must verify the fixture account",
        requireNotNull(fakeAuth.currentUser()).isEmailVerified,
    )
    compose.onNodeWithTag(AssociationSetupTags.Screen).assertIsDisplayed()
    compose.onNodeWithTag(ProfileSetupTestTags.SCREEN).assertDoesNotExist()
    compose
        .onNodeWithTag(AssociationSetupTags.field(AssociationSetupField.Name))
        .performScrollTo()
        .performTextInput("Example Club")
    compose
        .onNodeWithTag(AssociationSetupTags.type(AssociationType.CLUB))
        .performScrollTo()
        .performClick()
    compose
        .onNodeWithTag(AssociationSetupTags.field(AssociationSetupField.About))
        .performScrollTo()
        .performTextInput("Fictional campus activities")
    compose
        .onNodeWithTag(AssociationSetupTags.field(AssociationSetupField.Website))
        .performScrollTo()
        .performTextInput("https://example.org")
    compose.onNodeWithTag(AssociationSetupTags.Submit).performScrollTo().performClick()
    compose.onNodeWithTag(AssociationTags.UNDER_REVIEW).assertIsDisplayed()
    compose.onNodeWithTag(AssociationTags.NAV_ORGANIZATION).performClick()
    compose.onNodeWithTag(AssociationTags.LOG_OUT).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.app_shell).assertDoesNotExist()
    assertEquals(listOf("users", "association"), writes)
    assertEquals(AccountType.ASSOCIATION, privateProfiles.createdProfiles.single().accountType)
    assertFalse(privateProfiles.createdProfiles.single().isAssociationVerified)
    assertEquals("Example Club", identities.createdAssociations.single().name)
    assertEquals("https://example.org", identities.createdAssociations.single().website)
    compose.onNodeWithTag(AssociationTags.LOG_OUT).performClick()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    assertEquals(1, clears)
    assertEquals(1, fakeAuth.logOutCalls)
    assertNull(fakeAuth.user)
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    assertTrue(compose.activity.isFinishing)
  }
}
