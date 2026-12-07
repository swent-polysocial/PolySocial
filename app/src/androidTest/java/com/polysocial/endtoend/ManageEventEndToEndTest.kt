// Contributors: OpenAI Codex (GPT-6.2 Sol, high; hermetic event map in app flows, #389).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: Claude Opus 5.5 (a fake FriendRepository for the scanner's ViewModel, #359);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (end-to-end test of the organizer flow: create, edit and cancel an event,
// #239; every data source bound to a fake, as in M1EndToEndTest, #239 review).
// Contributors: Claude (Opus 5.5, Anthropic) bound fake group and public profile repositories,
// which Find a group's ViewModel needs, #233.
// Contributors: Claude (Opus 5.5, Anthropic) kept the test store's address cooldown, #225.
// Contributors: Claude (shared fakes and dateDigits instead of private copies, #276).
// Contributors: OpenAI Codex (scoped the chat fake to this Hilt test, #238).
// Contributors: Claude Fable 5.2 (the organizer's own name on the detail, #281).
// Contributors: Claude (Opus 5.5, Anthropic) typed through typeText, which closes the keyboard
// before the next tap, the date picker's included, #427.
// Contributors: Claude (Opus 5.5, Anthropic) (the username fake, for Add by username, #452).
// Contributors: Claude (Opus 5.5, Anthropic) (a fake check-in repository for the Entrance QR's
// ViewModel, #468); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (bound the album's fake, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.endtoend

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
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
import com.polysocial.model.chat.FakeMessageRepository
import com.polysocial.model.chat.FakeOneToOneChatRepository
import com.polysocial.model.chat.MessageModule
import com.polysocial.model.chat.MessageRepository
import com.polysocial.model.chat.OneToOneChatModule
import com.polysocial.model.chat.OneToOneChatRepository
import com.polysocial.model.checkin.CheckInModule
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.EventModule
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.firebase.CacheClearResult
import com.polysocial.model.firebase.FakeSessionGuard
import com.polysocial.model.firebase.FakeSessionOwnerStore
import com.polysocial.model.firebase.FirebaseModule
import com.polysocial.model.firebase.SessionCache
import com.polysocial.model.firebase.SessionGuard
import com.polysocial.model.firebase.SessionOwnerStore
import com.polysocial.model.friend.FakeFriendRepository
import com.polysocial.model.friend.FriendModule
import com.polysocial.model.friend.FriendRepository
import com.polysocial.model.geocoding.FakeGeocodingService
import com.polysocial.model.geocoding.GeocodingModule
import com.polysocial.model.geocoding.GeocodingService
import com.polysocial.model.geocoding.Place
import com.polysocial.model.geocoding.PlaceSearchResult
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
import com.polysocial.model.time.ClockModule
import com.polysocial.model.user.FakeProfileFriendsRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.model.user.FakeUsernameRepository
import com.polysocial.model.user.ProfileFriendsModule
import com.polysocial.model.user.ProfileFriendsRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileModule
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.UserProfileModule
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameModule
import com.polysocial.model.user.UsernameRepository
import com.polysocial.resources.C
import com.polysocial.typeText
import com.polysocial.ui.event.create.LocationPickerTags
import com.polysocial.ui.event.detail.EventDetailTags
import com.polysocial.ui.event.list.EventsTags
import com.polysocial.ui.map.localMapHttpRule
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The organizer's end-to-end test (M2): a signed-in student manages an event they organize, from
 * the real [MainActivity] and its Hilt ViewModels, through the UI only (test tags).
 *
 * Steps, in order:
 * 1. The app opens on the Events tab for a student who is already signed in (#74, #105).
 * 2. Create Event from the "+" (#46, #110), with a place found by the location picker's search
 *    (#111), then "View event" opens its detail (#211) with "Organized by you" (#131) and the
 *    organizer's name as the students going see it (#281).
 * 3. Edit opens the form filled with the event, a new title is saved, and the detail shows it
 *    (#130, #131).
 * 4. Cancel event, confirmed in its sheet, deletes the event: the Events tab says so and no longer
 *    lists it, while another organizer's event stays (#130, #131).
 *
 * Every data source is a fake bound through Hilt (no Firebase, no network, no real user data) and
 * the clock is fixed, as in [M1EndToEndTest]. The embedded map's SDK requests are intercepted.
 */
@HiltAndroidTest
@UninstallModules(
    AccountDeletionModule::class,
    AssociationModule::class,
    AuthModule::class,
    CheckInModule::class,
    PhotoModule::class,
    ClockModule::class,
    EventModule::class,
    FirebaseModule::class,
    MessageModule::class,
    OneToOneChatModule::class,
    GeocodingModule::class,
    GroupModule::class,
    LocationModule::class,
    NetworkModule::class,
    UserProfileModule::class,
    PublicProfileModule::class,
    ProfileFriendsModule::class,
    UsernameModule::class,
    RegistrationModule::class,
    FriendModule::class,
)
@RunWith(AndroidJUnit4::class)
class ManageEventEndToEndTest {

  private val fakeEvents = FakeEventRepository(currentUid = UID, now = NOW).apply { seed(PARTY) }

  @BindValue @JvmField val messages: MessageRepository = FakeMessageRepository()
  @BindValue @JvmField val oneToOneChats: OneToOneChatRepository = FakeOneToOneChatRepository()
  @BindValue
  @JvmField
  val auth: AuthRepository =
      FakeAuthRepository(AuthUser(UID, EMAIL, isEmailVerified = true, displayName = NAME))
  @BindValue @JvmField val events: EventRepository = fakeEvents
  @BindValue
  @JvmField
  val profiles: UserProfileRepository =
      FakeUserProfileRepository(
          getProfileResult =
              ProfileResult.Found(UserProfile(UID, EMAIL, NAME, section = "IN", year = "BA3"))
      )
  @BindValue @JvmField val associations: AssociationRepository = FakeAssociationRepository()
  @BindValue @JvmField val clock: Clock = Clock.fixed(NOW, ZURICH)
  @BindValue @JvmField val verificationClock = VerificationClock { NOW.toEpochMilli() }
  @BindValue
  @JvmField
  val associationSignupStore: AssociationSignupStore = EmptyAssociationSignupStore
  @BindValue @JvmField val sessionGuard: SessionGuard = FakeSessionGuard()
  // PolySocialApp injects the real guard, which needs these too, though nothing starts it here.
  @BindValue @JvmField val sessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue @JvmField val verificationStore: VerificationStore = MemoryVerificationStore()
  @BindValue @JvmField val network: NetworkMonitor = FakeNetworkMonitor()
  @BindValue @JvmField val friends: FriendRepository = FakeFriendRepository()

  @BindValue @JvmField val usernames: UsernameRepository = FakeUsernameRepository()
  @BindValue @JvmField val checkIns: CheckInRepository = FakeCheckInRepository()
  @BindValue @JvmField val photos: PhotoRepository = FakePhotoRepository()
  @BindValue @JvmField val registrations: RegistrationRepository = FakeRegistrationRepository()
  @BindValue @JvmField val groups: GroupRepository = FakeGroupRepository()
  @BindValue
  @JvmField
  val publicProfiles: PublicProfileRepository =
      FakePublicProfileRepository(mutableMapOf(UID to PublicProfile(UID, NAME, "IN", "BA3")))
  // The flow never logs out or deletes the account, but the app's graph still needs these.
  @BindValue @JvmField val profileFriends: ProfileFriendsRepository = FakeProfileFriendsRepository()

  @BindValue @JvmField val deletion: AccountDeletionRepository = FakeAccountDeletionRepository()
  @BindValue
  @JvmField
  val cache: SessionCache =
      object : SessionCache {
        override suspend fun clear() = CacheClearResult.Cleared
      }
  @BindValue
  @JvmField
  val location: LocationService = FakeLocationService().apply { markPermissionRequested() }
  @BindValue
  @JvmField
  val geocoding: GeocodingService =
      FakeGeocodingService(searchResult = PlaceSearchResult.Found(listOf(ROLEX)))

  @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)
  @get:Rule(order = 1) val localMap = localMapHttpRule()
  @get:Rule(order = 2) val compose = createAndroidComposeRule<MainActivity>()

  @Test
  fun organizerManagesTheirEvent() {
    openTheApp()
    val id = createAndOpenEvent()
    editTheTitle(id)
    cancelTheEvent(id)
  }

  private fun openTheApp() {
    await(EventsTags.LIST)
    await(EventsTags.card(PARTY.id))
  }

  /** Creates the event, opens its detail from the confirmation and returns the new event's id. */
  private fun createAndOpenEvent(): String {
    node(C.Tag.create_event_button).performClick()
    await(C.Tag.create_event_screen)
    type(C.Tag.create_event_title, TITLE)
    node(C.Tag.createEventCategory(EventCategory.STUDY.name)).performScrollTo().performClick()
    pickDate(DATE)
    // The time picker opens on 18:00.
    node(C.Tag.create_event_start).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_confirm).performClick()
    pickRolexWithTheSearch()
    node(C.Tag.create_event_public).performScrollTo().performClick()
    node(C.Tag.create_event_submit).performClick()

    await(C.Tag.event_created_screen)
    val created = fakeEvents.events.single { it.title == TITLE }
    assertEquals(DATE.atTime(LocalTime.of(18, 0)).atZone(ZURICH).toInstant(), created.startTime)
    assertEquals(listOf(UID), created.organizerIds)
    // The form starts private, so this checks that "Public" took effect.
    assertFalse(created.isPrivate)

    node(C.Tag.event_created_view_event).performClick()
    await(EventDetailTags.SCREEN)
    awaitMatch(hasTestTag(EventDetailTags.TITLE) and hasText(TITLE))
    await(EventDetailTags.ORGANIZED_BY_YOU)
    // Their name from their public profile, as the students going to the event see it (#281).
    awaitMatch(hasTestTag(EventDetailTags.ORGANIZER_NAME) and hasText("by $NAME"))
    return created.id
  }

  private fun editTheTitle(id: String) {
    node(EventDetailTags.EDIT).performClick()
    // The form opens filled with the stored event.
    awaitMatch(hasTestTag(C.Tag.create_event_title) and hasText(TITLE))
    node(C.Tag.create_event_title).performScrollTo().performTextClearance()
    type(C.Tag.create_event_title, EDITED_TITLE)
    node(C.Tag.create_event_submit).performClick()

    // Saving closes the form, and the live detail shows the stored change.
    await(EventDetailTags.SCREEN)
    awaitMatch(hasTestTag(EventDetailTags.TITLE) and hasText(EDITED_TITLE))
    val edited = fakeEvents.events.single { it.id == id }
    assertEquals(EDITED_TITLE, edited.title)
    assertEquals(EventCategory.STUDY, edited.category)
    assertEquals(ROLEX.coordinates, edited.location)
    assertFalse(edited.isPrivate)
  }

  private fun cancelTheEvent(id: String) {
    // In the detail's action bar, which doesn't scroll.
    node(EventDetailTags.CANCEL_EVENT).performClick()
    await(EventDetailTags.CANCEL_SHEET)
    node(EventDetailTags.CONFIRM_CANCEL).performClick()

    // Back on the Events tab, which says the event is cancelled and no longer lists it.
    await(EventsTags.LIST)
    awaitMatch(hasText(compose.activity.getString(R.string.event_cancelled)))
    compose.waitUntil(TIMEOUT_MS) { count(EventsTags.card(id)) == 0 }
    node(EventsTags.card(PARTY.id)).assertTextContains(PARTY.title, substring = true)
    assertEquals(
        0,
        compose.onAllNodes(hasText(EDITED_TITLE, substring = true)).fetchSemanticsNodes().size,
    )
    assertEquals(listOf(id), fakeEvents.deleteRequests)
    assertTrue(fakeEvents.events.none { it.id == id })
  }

  /**
   * Types [date] in the date picker's text input mode: the calendar mode opens on the device's
   * current month, which would make the test depend on the real date (see CONTEXT.md, Traps).
   */
  private fun pickDate(date: LocalDate) {
    node(C.Tag.create_event_date).performScrollTo().performClick()
    compose.onNode(hasContentDescription("text input mode", substring = true)).performClick()
    compose.typeText(
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())),
        dateDigits(date),
    )
    node(C.Tag.create_event_dialog_confirm).performClick()
    node(C.Tag.create_event_date).assertTextContains(date.dayOfMonth.toString(), substring = true)
  }

  private fun pickRolexWithTheSearch() {
    node(C.Tag.create_event_location).performScrollTo().performClick()
    await(LocationPickerTags.SCREEN)
    compose.typeText(node(LocationPickerTags.QUERY), "Rolex")
    node(LocationPickerTags.SEARCH).performClick()
    await(LocationPickerTags.result(0))
    node(LocationPickerTags.result(0)).performClick()
    node(LocationPickerTags.USE).performClick()
    await(C.Tag.create_event_screen)
    node(C.Tag.create_event_location).assertTextContains(ROLEX.name, substring = true)
  }

  private fun node(tag: String) = compose.onNodeWithTag(tag)

  // Typing ends with the keyboard closed: it opens late and would move what the next tap aims at
  // (see CONTEXT.md, Traps).
  private fun type(tag: String, text: String) = compose.typeText(node(tag).performScrollTo(), text)

  private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

  private fun await(tag: String) = awaitMatch(hasTestTag(tag))

  private fun awaitMatch(matcher: SemanticsMatcher) =
      compose.waitUntil(TIMEOUT_MS) {
        compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
      }

  private companion object {
    // Generous for CI's freshly booted emulator; a passing run doesn't wait for it.
    const val TIMEOUT_MS = 30_000L
    const val UID = "e2e-organizer"
    const val NAME = "Sam Example"
    const val EMAIL = "sam.example@epfl.ch"
    const val TITLE = "Study together"
    const val EDITED_TITLE = "Study together for the exam"

    val ZURICH: ZoneId = ZoneId.of("Europe/Zurich")
    /** Monday 2 March 2026, 09:00 in Zurich. */
    val NOW: Instant = Instant.parse("2026-03-02T08:00:00Z")
    /** Thursday, within the 14 days the Events tab shows. */
    val DATE: LocalDate = LocalDate.of(2026, 3, 5)

    val ROLEX =
        Place(
            name = "Rolex Learning Center",
            address = "Route Cantonale, 1015 Lausanne",
            coordinates = Coordinates(latitude = 46.5184, longitude = 6.5681),
        )

    /** Another organizer's event, which must stay listed after the cancellation. */
    val PARTY =
        Event(
            id = "party",
            title = "Balelec warm-up",
            description = "Meet before the concerts.",
            category = EventCategory.PARTY,
            location = Coordinates(latitude = 46.5197, longitude = 6.5657),
            startTime = Instant.parse("2026-03-03T19:00:00Z"),
            endTime = Instant.parse("2026-03-03T22:00:00Z"),
            capacity = null,
            isPrivate = false,
            createdBy = "another-student",
            organizerIds = listOf("another-student"),
        )
  }
}
