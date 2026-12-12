// Contributors: OpenAI Codex (GPT-6.2 Sol, high; reused the end-to-end wait and cache helpers,
// #409).
// Contributors: Mehdi (@mehdifddl) (directed, reviewed and owns the test); OpenAI Codex (chat
// scenario, delete-for-me coverage and fixtures, #434); Claude (Anthropic) (review fixes: shared
// await helper, header).
// Contributors: Claude (Opus 5.5, Anthropic) (bound the album's fake, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Gemini 4 Neon (high) (Search chats end-to-end step, #646), under Lucas Pinto
// Ricardo's supervision and approval.
// Contributors: Claude (Opus 5.5, Anthropic) (the outbox bound over the chat fakes, #642).
package com.polysocial.endtoend

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
import com.polysocial.model.auth.VerificationClock
import com.polysocial.model.auth.VerificationStore
import com.polysocial.model.chat.ChatOutbox
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.MessageModule
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.OneToOneChatModule
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.chat.fakeChatOutbox
import com.polysocial.model.checkin.CheckInModule
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.EventModule
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.FakeEventRepository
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
import com.polysocial.model.friend.friendshipId
import com.polysocial.model.geocoding.FakeGeocodingService
import com.polysocial.model.geocoding.GeocodingModule
import com.polysocial.model.geocoding.GeocodingService
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupModule
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.location.LocationModule
import com.polysocial.model.location.LocationService
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.network.NetworkModule
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.PhotoModule
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.registration.RegistrationModule
import com.polysocial.model.registration.RegistrationRepository
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.reminder.ReminderModule
import com.polysocial.model.reminder.ReminderScheduler
import com.polysocial.model.time.ClockModule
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
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileModule
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileModule
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameModule
import com.polysocial.model.user.UsernameRepository
import com.polysocial.typeText
import com.polysocial.ui.chat.ChatTags
import com.polysocial.ui.chat.ChatUnsendTags
import com.polysocial.ui.chat.ChatsTags
import com.polysocial.ui.chat.OneToOneChatTags
import com.polysocial.ui.chat.SearchChatsTags
import com.polysocial.ui.friend.FriendsTags
import com.polysocial.ui.navigation.Tab
import com.polysocial.ui.navigation.TabAction
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Drives the real activity through sending, unsending, hiding and reopening a friend's chat. */
@HiltAndroidTest
@UninstallModules(
    AccountDeletionModule::class,
    AssociationModule::class,
    AuthModule::class,
    CheckInModule::class,
    PhotoModule::class,
    ProfilePhotoModule::class,
    ClockModule::class,
    EventModule::class,
    FirebaseModule::class,
    FriendModule::class,
    GeocodingModule::class,
    GroupModule::class,
    LocationModule::class,
    MessageModule::class,
    NetworkModule::class,
    OneToOneChatModule::class,
    ProfileFriendsModule::class,
    PublicProfileModule::class,
    RegistrationModule::class,
    ReminderModule::class,
    UserProfileModule::class,
    UsernameModule::class,
)
@RunWith(AndroidJUnit4::class)
class FriendChatEndToEndTest {
  private val fakeFriends =
      FakeFriendRepository(currentUid = UID).apply { seedAcceptedFriendship(UID, PEER.uid) }
  private val fakeChats =
      FakeOneToOneChatRepository(currentUid = UID).apply { friendshipOf = fakeFriends::friendship }

  @BindValue @JvmField val friends: FriendRepository = fakeFriends
  @BindValue @JvmField val chats: OneToOneChatRepository = fakeChats

  @BindValue
  @JvmField
  val auth: AuthRepository =
      FakeAuthRepository(AuthUser(UID, EMAIL, isEmailVerified = true, displayName = NAME))
  @BindValue
  @JvmField
  val profiles: UserProfileRepository =
      FakeUserProfileRepository(
          getProfileResult = ProfileResult.Found(UserProfile(UID, EMAIL, NAME, "IN", "BA3"))
      )
  @BindValue
  @JvmField
  val publicProfiles: PublicProfileRepository =
      FakePublicProfileRepository(mutableMapOf(PEER.uid to PEER))
  private val fakeGroupChats = FakeMessageRepository(currentUid = UID)
  @BindValue @JvmField val messages: MessageRepository = fakeGroupChats
  @BindValue
  @JvmField
  val events: EventRepository = FakeEventRepository(currentUid = UID, now = NOW)
  @BindValue @JvmField val groups: GroupRepository = FakeGroupRepository(currentUid = UID)
  @BindValue
  @JvmField
  val registrations: RegistrationRepository = FakeRegistrationRepository(currentUid = UID)
  @BindValue @JvmField val associations: AssociationRepository = FakeAssociationRepository()
  @BindValue @JvmField val clock: Clock = Clock.fixed(NOW, ZoneId.of("Europe/Zurich"))
  @BindValue @JvmField val verificationClock = VerificationClock { NOW.toEpochMilli() }
  @BindValue
  @JvmField
  val associationSignupStore: AssociationSignupStore = EmptyAssociationSignupStore
  @BindValue @JvmField val sessionGuard: SessionGuard = FakeSessionGuard()
  @BindValue @JvmField val sessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue @JvmField val verificationStore: VerificationStore = MemoryVerificationStore()
  @BindValue @JvmField val network: NetworkMonitor = FakeNetworkMonitor()
  // Every send goes through the outbox (#642): it writes into the fakes above.
  @BindValue
  @JvmField
  val chatOutbox: ChatOutbox =
      fakeChatOutbox(fakeGroupChats, fakeChats, auth, sessionSource, network, clock)
  @BindValue @JvmField val usernames: UsernameRepository = FakeUsernameRepository()
  @BindValue @JvmField val checkIns: CheckInRepository = FakeCheckInRepository()
  @BindValue @JvmField val photos: PhotoRepository = FakePhotoRepository()
  @BindValue @JvmField val profilePhotos: ProfilePhotoRepository = FakeProfilePhotoRepository()
  @BindValue @JvmField val profilePhotoPreparer: ProfilePhotoPreparer = FakeProfilePhotoPreparer()
  @BindValue @JvmField val profileFriends: ProfileFriendsRepository = FakeProfileFriendsRepository()
  @BindValue @JvmField val reminders: ReminderScheduler = FakeReminderScheduler(clock)
  @BindValue @JvmField val deletion: AccountDeletionRepository = FakeAccountDeletionRepository()
  @BindValue @JvmField val cache: SessionCache = FakeSessionCache()
  @BindValue
  @JvmField
  val location: LocationService = FakeLocationService().apply { markPermissionRequested() }
  @BindValue @JvmField val geocoding: GeocodingService = FakeGeocodingService()

  @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
  @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

  @Test
  fun studentChatsWithAFriendAndKeepsHistoryAfterRemovingThem() {
    openFriends()
    val friendRow = hasTestTag(FriendsTags.row(PEER.uid))
    compose.awaitNode(friendRow and hasText(PEER.displayName)).assertIsDisplayed()
    compose.awaitTag(FriendsTags.options(PEER.uid)).performClick()
    compose.awaitTag(FriendsTags.MESSAGE).performClick()

    compose
        .awaitNode(hasTestTag(OneToOneChatTags.NAME) and hasText(PEER.displayName))
        .assertIsDisplayed()
    compose.awaitTag(OneToOneChatTags.EMPTY).assertIsDisplayed()
    compose.typeText(node(ChatTags.INPUT), MESSAGE)
    compose.awaitNode(hasTestTag(ChatTags.SEND) and isEnabled()).performClick()
    assertTimelineShows(MESSAGE)
    node(OneToOneChatTags.BACK).performClick()
    compose.awaitTag(FriendsTags.SCREEN)
    // The friends screen is full screen, without the bottom bar: Back returns to Profile.
    node(FriendsTags.BACK).performClick()

    compose.awaitTag(Tab.CHATS.navItemTag).performClick()
    val chatRow = hasTestTag(ChatsTags.oneToOneRow(PAIR_ID))
    val ownPreview =
        compose.activity.getString(
            R.string.chats_latest,
            compose.activity.getString(R.string.chats_you),
            MESSAGE,
        )
    compose
        .awaitNode(chatRow and hasText(PEER.displayName) and hasText(ownPreview))
        .assertIsDisplayed()
    node(ChatsTags.oneToOneRow(PAIR_ID)).performClick()
    val sent = fakeChats.messagesOf(PAIR_ID).single()
    val sentId = sent.id
    compose.awaitTag(ChatUnsendTags.bubble(sentId)).performTouchInput { longClick() }
    compose.awaitTag(ChatUnsendTags.MENU).performClick()
    compose.awaitTag(ChatUnsendTags.CONFIRM).performClick()
    val deleted = compose.activity.getString(R.string.chat_unsent)
    compose
        .awaitNode(hasTestTag(ChatUnsendTags.bubble(sentId)) and hasText(deleted))
        .assertIsDisplayed()
    node(OneToOneChatTags.BACK).performClick()
    compose.awaitNode(chatRow and hasText(deleted)).assertIsDisplayed().performTouchInput {
      longClick()
    }
    compose.awaitTag(ChatsTags.DELETE_FOR_ME).performClick()
    compose.awaitTag(ChatsTags.DELETE_FOR_ME_CONFIRM).performClick()
    compose.awaitTag(ChatsTags.EMPTY).assertIsDisplayed()
    compose.onNode(chatRow).assertDoesNotExist()

    fakeChats.seedMessage(PAIR_ID, "friend-reply", PEER.uid, REPLY, sent.createdAt.plusSeconds(1))
    compose.awaitNode(chatRow and hasText(PEER.displayName) and hasText(REPLY)).assertIsDisplayed()

    compose.awaitTag(TabAction.SEARCH_CHATS.tag).performClick()
    compose.awaitTag(SearchChatsTags.EMPTY_QUERY).assertIsDisplayed()
    compose.typeText(node(SearchChatsTags.INPUT), PEER_FIRST_NAME.lowercase())
    compose
        .awaitNode(hasAnyAncestor(hasTestTag(SearchChatsTags.RESULTS)) and chatRow)
        .assertIsDisplayed()
        .performClick()
    compose
        .awaitNode(hasTestTag(OneToOneChatTags.NAME) and hasText(PEER.displayName))
        .assertIsDisplayed()
    node(OneToOneChatTags.BACK).performClick()
    compose.awaitTag(SearchChatsTags.SCREEN).assertIsDisplayed()
    node(SearchChatsTags.BACK).performClick()
    compose.awaitNode(chatRow).assertIsDisplayed()

    openFriends()
    compose.awaitTag(FriendsTags.options(PEER.uid)).performClick()
    compose.awaitTag(FriendsTags.REMOVE).performClick()
    compose.awaitTag(FriendsTags.CONFIRM).performClick()
    compose.awaitTag(FriendsTags.EMPTY).assertIsDisplayed()
    node(FriendsTags.row(PEER.uid)).assertDoesNotExist()
    node(FriendsTags.BACK).performClick()

    compose.awaitTag(Tab.CHATS.navItemTag).performClick()
    compose.awaitNode(chatRow and hasText(REPLY)).performClick()
    compose
        .awaitTag(OneToOneChatTags.READ_ONLY)
        .assertIsDisplayed()
        .assertTextContains(
            compose.activity.getString(R.string.one_to_one_chat_not_friends_named, PEER_FIRST_NAME)
        )
    assertTimelineShows(deleted)
    assertTimelineShows(REPLY)
    node(ChatTags.INPUT).assertDoesNotExist()
    node(ChatTags.SEND).assertDoesNotExist()
  }

  private fun openFriends() {
    compose.awaitTag(Tab.PROFILE.navItemTag).performClick()
    compose.awaitTag(FriendsTags.ENTRY).assertIsDisplayed().performClick()
  }

  private fun assertTimelineShows(text: String) {
    compose
        .awaitNode(hasAnyAncestor(hasTestTag(ChatTags.TIMELINE)) and hasText(text))
        .assertIsDisplayed()
  }

  private fun node(tag: String) = compose.onNodeWithTag(tag)

  private companion object {
    const val UID = "e2e-student"
    const val EMAIL = "alex.example@epfl.ch"
    const val NAME = "Alex Example"
    const val MESSAGE = "Want to meet before the concert?"
    const val REPLY = "Yes, let's meet at the entrance."
    const val PEER_FIRST_NAME = "Julia"
    val NOW: Instant = Instant.parse("2026-03-02T08:00:00Z")
    val PEER = PublicProfile("e2e-friend", "$PEER_FIRST_NAME Example", "IN", "BA3")
    val PAIR_ID = checkNotNull(friendshipId(UID, PEER.uid))
  }
}
