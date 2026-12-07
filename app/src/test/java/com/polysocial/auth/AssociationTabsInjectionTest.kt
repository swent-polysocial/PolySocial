// Contributors: OpenAI Codex (GPT-6.2 Sol, high; consolidated shared Kotlin test helpers, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; isolated check-in test injection for #469 under
// Lucas Pinto Ricardo’s supervision and approval).
// Contributors: OpenAI Codex (offline Firestore fixture binding after the rebase, #140).
// Contributors: OpenAI Codex (session-guard fake for rebased association integration tests).
// Contributors: OpenAI Codex (approved association tabs, Privacy return caching and session
// cleanup, #140).
// Contributors: Claude (Opus 5.5, Anthropic) left the association's map, now a real map, to
// MapTabAccountTest, #133; checked its header on the Events tab, #322.
// Contributors: OpenAI Codex (scoped the chat fake to this Hilt test, #238).
// Contributors: Claude Opus 5.5 (test WorkManager initialization, needed once ProfileViewModel
// depends on ReminderScheduler for real DI, #123's second PR review).
// Contributors: Claude (Opus 5.5, Anthropic) (bound the album's fake, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.auth

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.MainActivity
import com.polysocial.model.association.Association
import com.polysocial.model.association.AssociationModule
import com.polysocial.model.association.AssociationRepository
import com.polysocial.model.association.AssociationResult
import com.polysocial.model.association.AssociationType
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.AssociationSignupStore
import com.polysocial.model.auth.AuthModule
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthSessionSource
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.EmptyAssociationSignupStore
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.FakeAuthSessionSource
import com.polysocial.model.auth.VerificationClock
import com.polysocial.model.auth.VerificationStore
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.MessageModule
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.OneToOneChatModule
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.checkin.CheckInModule
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.EventModule
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.firebase.CacheClearResult
import com.polysocial.model.firebase.FakeSessionCache
import com.polysocial.model.firebase.FakeSessionGuard
import com.polysocial.model.firebase.FakeSessionOwnerStore
import com.polysocial.model.firebase.FirebaseModule
import com.polysocial.model.firebase.SessionCache
import com.polysocial.model.firebase.SessionGuard
import com.polysocial.model.firebase.SessionOwnerStore
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.PhotoModule
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.user.AccountType
import com.polysocial.model.user.FakeProfilePhotoPreparer
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.ProfilePhotoModule
import com.polysocial.model.user.ProfilePhotoPreparer
import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileModule
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.resources.C
import com.polysocial.ui.association.AssociationTags
import com.polysocial.ui.association.OrganizationTags
import com.polysocial.ui.auth.WelcomeTags
import com.polysocial.ui.profile.ProfileTags
import com.polysocial.utils.initializeSynchronousWorkManager
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    ProfilePhotoModule::class,
    MessageModule::class,
    OneToOneChatModule::class,
)
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class AssociationTabsInjectionTest {
  private val user = AuthUser("club", "club@example.org", true)
  private val identity =
      Association(
          "club",
          "Example Club",
          AssociationType.CLUB,
          "Campus activities",
          "https://example.org",
      )
  private val fakeAuth = FakeAuthRepository(user)
  private val identities = FakeAssociationRepository(AssociationResult.Found(identity))
  private var clears = 0
  @BindValue @JvmField val checkIns: CheckInRepository = FakeCheckInRepository()
  @BindValue @JvmField val photos: PhotoRepository = FakePhotoRepository()
  @BindValue @JvmField val profilePhotos: ProfilePhotoRepository = FakeProfilePhotoRepository()
  @BindValue @JvmField val profilePhotoPreparer: ProfilePhotoPreparer = FakeProfilePhotoPreparer()

  @BindValue @JvmField val messages: MessageRepository = FakeMessageRepository()
  @BindValue @JvmField val oneToOneChats: OneToOneChatRepository = FakeOneToOneChatRepository()
  @BindValue @JvmField val firestore: FirebaseFirestore = mockk()
  @BindValue @JvmField val authSessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue @JvmField val sessions: SessionGuard = FakeSessionGuard()
  @BindValue @JvmField val auth: AuthRepository = fakeAuth
  @BindValue @JvmField val associations: AssociationRepository = identities
  @BindValue
  @JvmField
  val events: EventRepository =
      FakeEventRepository(currentUid = "club", creatorIsVerifiedAssociation = true)
  @BindValue
  @JvmField
  val profiles: UserProfileRepository =
      FakeUserProfileRepository(
          ProfileResult.Found(
              UserProfile(
                  user.uid,
                  user.email,
                  "Example Club",
                  "",
                  "",
                  AccountType.ASSOCIATION,
                  true,
              )
          )
      )
  @BindValue @JvmField val verificationStore: VerificationStore = MemoryVerificationStore()
  @BindValue @JvmField val verificationClock: VerificationClock = VerificationClock { 1000 }
  @BindValue @JvmField val signupStore: AssociationSignupStore = EmptyAssociationSignupStore
  @BindValue
  @JvmField
  val cache: SessionCache = FakeSessionCache {
    clears++
    CacheClearResult.Cleared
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
    initializeSynchronousWorkManager()
  }

  @Test
  fun approvedAssociationUsesRealOrganizationPrivacyAndLogoutWithoutStudentScreens() {
    compose.onNodeWithTag(C.Tag.app_shell).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.nav_item_chats).assertDoesNotExist()
    // Its header on the Events tab (#322), from its identity.
    compose.onNodeWithTag(AssociationTags.HEADER_NAME).assertTextEquals(identity.name)
    compose.onNodeWithTag(AssociationTags.HEADER_VERIFIED, useUnmergedTree = true).assertExists()
    compose.onNodeWithTag(C.Tag.nav_item_profile).assertDoesNotExist()
    // Not opened: since #133 it draws the real Mapbox map, which can't run under Robolectric.
    // MapTabAccountTest checks the association's map with a fake renderer.
    compose.onNodeWithTag(C.Tag.nav_item_map).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.nav_item_organization).performClick()
    compose.onNodeWithText(identity.name).assertIsDisplayed()
    compose.onNodeWithTag(OrganizationTags.Verified).assertIsDisplayed()
    compose.onNodeWithTag(OrganizationTags.Members).performScrollTo().performClick()
    compose.onNodeWithText("Not available yet").assertIsDisplayed()
    val identityReadsBeforePrivacy = identities.requestedUids.toList()
    compose.onNodeWithTag(C.Tag.profile_privacy_entry).performScrollTo().performClick()
    compose.onNodeWithTag(C.Tag.privacy_screen).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.privacy_full_notice).performScrollTo().performClick()
    compose.onNodeWithTag(C.Tag.privacy_notice_screen).assertIsDisplayed()
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    compose.onNodeWithTag(C.Tag.privacy_screen).assertIsDisplayed()
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    compose.onNodeWithTag(OrganizationTags.Screen).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.loading_state).assertDoesNotExist()
    compose.onNodeWithText(identity.name).performScrollTo().assertIsDisplayed()
    assertEquals(identityReadsBeforePrivacy, identities.requestedUids)
    compose.onNodeWithTag(ProfileTags.Logout).performScrollTo().performClick()
    compose.onNodeWithTag(ProfileTags.Confirm).performClick()
    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    assertEquals(1, clears)
    assertEquals(1, fakeAuth.logOutCalls)
    assertNull(fakeAuth.currentUser())
    assertTrue(identities.requestedUids.all { it == user.uid })
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    assertTrue(compose.activity.isFinishing)
  }
}
