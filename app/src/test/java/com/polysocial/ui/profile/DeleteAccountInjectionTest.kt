// Contributors: OpenAI Codex (GPT-6.2 Sol, high; consolidated shared Kotlin test helpers, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: Claude Opus 5.5 (a fake FriendRepository for the scanner's ViewModel, #359);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) drafted the account deletion flow through the real
// routes and the lost-session case, #207; Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) bound a fake session guard and its parts after
// the #198 rebase, and the fake registration repository after the #131 rebase; Mohamed Khellaf
// (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) bound fake group and public profile repositories,
// which Find a group's ViewModel needs, #233.
// Contributors: OpenAI Codex (scoped the chat fake to this Hilt test, #238).
// Contributors: Claude Opus 5.5 (test WorkManager initialization, needed once
// DeleteAccountViewModel depends on ReminderScheduler for real DI, #123's second PR review).
// Contributors: Claude (Opus 5.5, Anthropic) (the username fake, for Add by username, #452).
// Contributors: Claude (Opus 5.5, Anthropic) (a fake check-in repository for the Entrance QR's
// ViewModel, #468); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (bound the album's fake, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.profile

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.MainActivity
import com.polysocial.R
import com.polysocial.auth.MemoryVerificationStore
import com.polysocial.model.account.AccountDeletionModule
import com.polysocial.model.account.AccountDeletionRepository
import com.polysocial.model.account.FakeAccountDeletionRepository
import com.polysocial.model.association.AssociationModule
import com.polysocial.model.association.AssociationRepository
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.AssociationSignupStore
import com.polysocial.model.auth.AuthModule
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.AuthSessionSource
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.EmptyAssociationSignupStore
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.FakeAuthSessionSource
import com.polysocial.model.auth.ReauthResult
import com.polysocial.model.auth.VerificationClock
import com.polysocial.model.auth.VerificationStore
import com.polysocial.model.auth.VerificationTiming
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
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.FriendModule
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupModule
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.network.NetworkModule
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.PhotoModule
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.registration.RegistrationModule
import com.polysocial.model.registration.RegistrationRepository
import com.polysocial.model.user.FakeProfileFriendsRepository
import com.polysocial.model.user.FakeProfilePhotoPreparer
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.FakeUsernameRepository
import com.polysocial.model.user.ProfileFriendsModule
import com.polysocial.model.user.ProfileFriendsRepository
import com.polysocial.model.user.ProfilePhotoModule
import com.polysocial.model.user.ProfilePhotoPreparer
import com.polysocial.model.user.ProfilePhotoRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfileModule
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileModule
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameModule
import com.polysocial.model.user.UsernameRepository
import com.polysocial.resources.C
import com.polysocial.ui.auth.WelcomeTags
import com.polysocial.utils.initializeSynchronousWorkManager
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Deletes the account through the production routes and injected ViewModels (#207): Profile →
 * Privacy & data → Delete account, then Welcome with nothing to go back to.
 */
@HiltAndroidTest
@UninstallModules(
    AccountDeletionModule::class,
    AssociationModule::class,
    AuthModule::class,
    CheckInModule::class,
    PhotoModule::class,
    ProfilePhotoModule::class,
    EventModule::class,
    FirebaseModule::class,
    MessageModule::class,
    OneToOneChatModule::class,
    NetworkModule::class,
    RegistrationModule::class,
    FriendModule::class,
    GroupModule::class,
    PublicProfileModule::class,
    ProfileFriendsModule::class,
    UsernameModule::class,
    UserProfileModule::class,
)
@Config(application = HiltTestApplication::class)
@RunWith(AndroidJUnit4::class)
class DeleteAccountInjectionTest {
  private val student = AuthUser("fictional-student", "fictional@epfl.ch", true)
  private val fakeAuth = FakeAuthRepository(student)
  private val fakeDeletion = FakeAccountDeletionRepository()
  private val memory =
      MemoryVerificationStore().apply { timings[student.uid] = VerificationTiming(1, 2) }
  private var clears = 0
  @BindValue @JvmField val messages: MessageRepository = FakeMessageRepository()
  @BindValue @JvmField val oneToOneChats: OneToOneChatRepository = FakeOneToOneChatRepository()
  @BindValue @JvmField val verificationStore: VerificationStore = memory
  @BindValue @JvmField val verificationClock: VerificationClock = VerificationClock { 1000 }
  @BindValue @JvmField val sessionGuard: SessionGuard = FakeSessionGuard()
  // PolySocialApp injects the real guard, which needs these too, though nothing starts it here.
  @BindValue @JvmField val sessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue @JvmField val auth: AuthRepository = fakeAuth
  @BindValue @JvmField val associationSignup: AssociationSignupStore = EmptyAssociationSignupStore
  @BindValue @JvmField val deletion: AccountDeletionRepository = fakeDeletion
  @BindValue @JvmField val events: EventRepository = FakeEventRepository()
  @BindValue @JvmField val friends: FriendRepository = FakeFriendRepository()

  @BindValue @JvmField val registrations: RegistrationRepository = FakeRegistrationRepository()
  @BindValue @JvmField val groups: GroupRepository = FakeGroupRepository()
  @BindValue @JvmField val profileFriends: ProfileFriendsRepository = FakeProfileFriendsRepository()
  @BindValue @JvmField val publicProfiles: PublicProfileRepository = FakePublicProfileRepository()
  @BindValue @JvmField val usernames: UsernameRepository = FakeUsernameRepository()
  @BindValue @JvmField val checkIns: CheckInRepository = FakeCheckInRepository()
  @BindValue @JvmField val photos: PhotoRepository = FakePhotoRepository()
  @BindValue @JvmField val profilePhotos: ProfilePhotoRepository = FakeProfilePhotoRepository()
  @BindValue @JvmField val profilePhotoPreparer: ProfilePhotoPreparer = FakeProfilePhotoPreparer()
  @BindValue @JvmField val associations: AssociationRepository = FakeAssociationRepository()
  @BindValue @JvmField val network: NetworkMonitor = snapshotNetworkMonitor { true }
  @BindValue
  @JvmField
  val profiles: UserProfileRepository =
      FakeUserProfileRepository(
          ProfileResult.Found(UserProfile(student.uid, student.email, "Test Student", "IN", "BA1"))
      )
  @BindValue
  @JvmField
  val cache: SessionCache = FakeSessionCache {
    clears++
    CacheClearResult.Cleared
  }
  @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
  @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

  /**
   * [DeleteAccountViewModel] now depends on a [com.polysocial.model.reminder.ReminderScheduler],
   * which Hilt's real `ReminderModule` backs with WorkManager; it needs test initialization, like
   * [com.polysocial.model.reminder.WorkManagerReminderScheduler]'s own tests already do.
   */
  @Before
  fun initializeTestWorkManager() {
    initializeSynchronousWorkManager()
  }

  @Test
  fun deletingFromPrivacyOpensWelcomeAndBackExits() {
    compose.onNodeWithTag(C.Tag.screen_events).assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.nav_item_profile).performClick()
    compose.onNodeWithTag(C.Tag.profile_privacy_entry).performClick()
    compose.onNodeWithTag(C.Tag.privacy_delete).performScrollTo().performClick()
    compose.onNodeWithTag(DeleteAccountTags.Confirm).performScrollTo().performClick()
    compose.onNodeWithTag(DeleteAccountTags.Password).performTextInput("fictional-password")
    compose.onNodeWithTag(DeleteAccountTags.Continue).performScrollTo().performClick()

    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    compose
        .onNodeWithText(compose.activity.getString(R.string.delete_account_done))
        .assertIsDisplayed()
    compose.onNodeWithTag(C.Tag.app_shell).assertDoesNotExist()
    assertEquals(1, fakeDeletion.calls)
    assertEquals(1, clears)
    assertEquals(1, fakeAuth.logOutCalls)
    assertNull(fakeAuth.user)
    assertEquals(VerificationTiming(), runBlocking { memory.read(student.uid) })
    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
    assertTrue(compose.activity.isFinishing)
  }

  @Test
  fun lostSessionOpensWelcomeWithoutSayingTheAccountWasDeleted() {
    fakeAuth.reauthResult = ReauthResult.NotSignedIn
    compose.onNodeWithTag(C.Tag.nav_item_profile).performClick()
    compose.onNodeWithTag(C.Tag.profile_privacy_entry).performClick()
    compose.onNodeWithTag(C.Tag.privacy_delete).performScrollTo().performClick()
    compose.onNodeWithTag(DeleteAccountTags.Confirm).performScrollTo().performClick()
    compose.onNodeWithTag(DeleteAccountTags.Password).performTextInput("fictional-password")
    compose.onNodeWithTag(DeleteAccountTags.Continue).performScrollTo().performClick()

    compose.onNodeWithTag(WelcomeTags.Screen).assertIsDisplayed()
    compose
        .onNodeWithText(compose.activity.getString(R.string.delete_account_done))
        .assertDoesNotExist()
    compose.onNodeWithTag(C.Tag.app_shell).assertDoesNotExist()
    assertEquals(0, fakeDeletion.calls)
    assertEquals(1, clears)
    assertEquals(1, fakeAuth.logOutCalls)
  }
}
