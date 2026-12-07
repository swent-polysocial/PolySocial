// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared end-to-end test helpers, #409).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; hermetic event map in app flows, #389).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; #450 under Lucas Pinto Ricardo's supervision and
// approval).
// Contributors: Claude Opus 5.5 (a fake FriendRepository for the scanner's ViewModel, #359);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: OpenAI Codex (keep association onboarding dependencies fake in Hilt tests, #125).
// Contributors: Claude (end-to-end test of the M1 student flow with Hilt test bindings and a fake
// map renderer, #136; a fake association repository for the association names, #128; the
// student's organizer row, #134; a fake registration repository, #131).
// Contributors: Claude (Opus 5.5, Anthropic) bound a fake session guard and its parts,
// #198; Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (Opus 5.5, Anthropic) added the account deletion step, #207; Mohamed Khellaf
// (reviewed and revised).
// Contributors: Claude (the interests step, #230).
// Contributors: Claude Opus 5.5 (medium) (the My events step, #204).
// Contributors: Claude (Opus 5.5, Anthropic) bound fake group and public profile repositories,
// which Find a group's ViewModel needs, #233.
// Contributors: Claude (Opus 5.5, Anthropic) kept the test store's address cooldown, #225;
// Mohamed Khellaf (reviewed and revised).
// Contributors: Claude (shared fakes and dateDigits instead of private copies, #276).
// Contributors: Claude (Opus 5.5, Anthropic) closed the keyboard before signing up, #314.
// Contributors: Claude Opus 5.5 (the My friend code step, #339); Konstantinos Perdikeas (directed,
// reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the username fake, for Add by username, #452).
// Contributors: OpenAI Codex (scoped the chat fake to this Hilt test, #238).
// Contributors: Claude Fable 5.2 (the organizer's name on an event the student is going to, #281).
// Contributors: Claude (Opus 5.5, Anthropic) typed through typeText, which closes the keyboard
// before the next tap, in every step, the date picker and Delete account included, #427.
// Contributors: Claude (Opus 5.5, Anthropic) (a fake check-in repository for the Entrance QR's
// ViewModel, #468); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (bound the album's fake, #426); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.endtoend

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.MainActivity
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
import com.polysocial.model.auth.SignUpField
import com.polysocial.model.auth.SignUpResult
import com.polysocial.model.auth.VerificationClock
import com.polysocial.model.auth.VerificationResult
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
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileModule
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.UserProfileModule
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.model.user.UsernameModule
import com.polysocial.model.user.UsernameRepository
import com.polysocial.resources.C
import com.polysocial.typeText
import com.polysocial.ui.auth.AuthFlow
import com.polysocial.ui.auth.SignUpTags
import com.polysocial.ui.auth.SignUpViewModel
import com.polysocial.ui.auth.VerifyEmailTags
import com.polysocial.ui.auth.WelcomeTags
import com.polysocial.ui.event.create.LocationPickerTags
import com.polysocial.ui.event.detail.EventDetailTags
import com.polysocial.ui.event.list.EventsTags
import com.polysocial.ui.event.list.MyEventsTags
import com.polysocial.ui.event.list.StudentEventsTags
import com.polysocial.ui.map.MapRenderStatus
import com.polysocial.ui.map.MapRoute
import com.polysocial.ui.map.MapTags
import com.polysocial.ui.map.localMapHttpRule
import com.polysocial.ui.navigation.AppShell
import com.polysocial.ui.profile.DeleteAccountTags
import com.polysocial.ui.profile.ProfileSetupTestTags
import com.polysocial.ui.theme.PolySocialTheme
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
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The M1 end-to-end test: a new student goes through every feature of the app together, from the
 * real [MainActivity] and its Hilt ViewModels, through the UI only (test tags).
 *
 * Features covered, in order:
 * 1. Welcome → Sign up with an `@epfl.ch` email (#30, #87).
 * 2. Verify Email: the email is sent, the student confirms it and taps Continue (#31, #99).
 * 3. Profile step: section and year, then an interest (#230), then the app opens on the Events tab
 *    (#34, #74).
 * 4. Events tab: the upcoming public events, grouped by day (#105).
 * 5. Event detail opened from the list, and Back to the list (#112). 5b. My events: the event the
 *    student is going to, its detail, which names its organizer to a student who is going (#281),
 *    and Back to My events (#204).
 * 6. Create Event from the "+" (#46, #110): "Organized by you" for a student (#134), title,
 *    category, date and time pickers, public, and a place found with the location picker's search
 *    (#111).
 * 7. The new event appears in the Events list and its detail opens (#105, #112).
 * 8. Map tab: both events have a marker, and tapping the new one opens its preview (#50, #94).
 * 9. Profile → My friend code: the student's own QR code, then Close back to Profile (#339).
 * 10. Profile → Privacy & data → Delete account: confirm, re-enter the password, and the app
 *     returns to Welcome with the cache cleared and the student signed out (#207).
 *
 * Every data source is a fake bound through Hilt (no Firebase, no network, no real user data), the
 * clock is fixed, and the location comes from [FakeLocationService]. Mapbox draws its markers
 * outside Compose, so the Map tab gets [FakeMapRenderer] instead (see [useFakeMapRenderer]), like
 * `MapRepositoryRouteTest`; `MapboxRendererTest` covers the real renderer. To extend this test in
 * later sprints, add a step for the new feature in [m1Flow].
 */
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
    MessageModule::class,
    OneToOneChatModule::class,
    GeocodingModule::class,
    LocationModule::class,
    NetworkModule::class,
    UserProfileModule::class,
    RegistrationModule::class,
    FriendModule::class,
    GroupModule::class,
    PublicProfileModule::class,
    ProfileFriendsModule::class,
    UsernameModule::class,
)
@RunWith(AndroidJUnit4::class)
class M1EndToEndTest {
  @BindValue @JvmField val messages: MessageRepository = FakeMessageRepository()
  @BindValue @JvmField val oneToOneChats: OneToOneChatRepository = FakeOneToOneChatRepository()
  @BindValue
  @JvmField
  val associationSignupStore: AssociationSignupStore = EmptyAssociationSignupStore

  private val fakeAuth =
      FakeAuthRepository().apply {
        signUpResult = SignUpResult.Success(AuthUser(UID, EMAIL, isEmailVerified = false, NAME))
      }
  private val fakeEvents = FakeEventRepository(currentUid = UID, now = NOW).apply { seed(PARTY) }
  private val fakeProfiles = FakeUserProfileRepository()
  private val fakeDeletion = FakeAccountDeletionRepository()
  private var cacheClears = 0

  @BindValue @JvmField val auth: AuthRepository = fakeAuth
  @BindValue @JvmField val events: EventRepository = fakeEvents
  // The student already said "I'm going" to the party, so it is in My events (#204).
  @BindValue @JvmField val friends: FriendRepository = FakeFriendRepository()
  @BindValue
  @JvmField
  val registrations: RegistrationRepository =
      FakeRegistrationRepository(currentUid = UID).apply { seedRegistration(PARTY.id, UID) }
  @BindValue @JvmField val usernames: UsernameRepository = FakeUsernameRepository()
  @BindValue @JvmField val checkIns: CheckInRepository = FakeCheckInRepository()
  @BindValue @JvmField val photos: PhotoRepository = FakePhotoRepository()
  @BindValue @JvmField val profilePhotos: ProfilePhotoRepository = FakeProfilePhotoRepository()
  @BindValue @JvmField val profilePhotoPreparer: ProfilePhotoPreparer = FakeProfilePhotoPreparer()
  @BindValue @JvmField val groups: GroupRepository = FakeGroupRepository()
  @BindValue
  @JvmField
  val publicProfiles: PublicProfileRepository =
      FakePublicProfileRepository(
          mutableMapOf(
              PARTY_ORGANIZER to PublicProfile(PARTY_ORGANIZER, PARTY_ORGANIZER_NAME, "SC", "MA1")
          )
      )
  @BindValue @JvmField val profileFriends: ProfileFriendsRepository = FakeProfileFriendsRepository()

  @BindValue @JvmField val profiles: UserProfileRepository = fakeProfiles
  @BindValue @JvmField val associations: AssociationRepository = FakeAssociationRepository()
  @BindValue @JvmField val clock: Clock = Clock.fixed(NOW, ZURICH)
  @BindValue @JvmField val verificationClock = VerificationClock { NOW.toEpochMilli() }
  @BindValue @JvmField val sessionGuard: SessionGuard = FakeSessionGuard()
  // PolySocialApp injects the real guard, which needs these too, though nothing starts it here.
  @BindValue @JvmField val sessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue @JvmField val verificationStore: VerificationStore = MemoryVerificationStore()
  @BindValue @JvmField val network: NetworkMonitor = FakeNetworkMonitor()
  @BindValue @JvmField val deletion: AccountDeletionRepository = fakeDeletion
  @BindValue
  @JvmField
  val cache: SessionCache = FakeSessionCache {
    cacheClears++
    CacheClearResult.Cleared
  }
  // The permission was already asked once and refused, so no system dialog interrupts the test.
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
  fun m1Flow() {
    useFakeMapRenderer()
    signUp()
    verifyEmail()
    setUpProfile()
    browseUpcomingEvents()
    seeMyEvents()
    createPublicEvent()
    findTheNewEvent()
    seeEventsOnTheMap()
    showMyFriendCode()
    deleteTheAccount()
  }

  private fun signUp() {
    compose.awaitTag(WelcomeTags.Screen)
    node(WelcomeTags.SignUp).performScrollTo().performClick()
    compose.awaitTag(SignUpTags.Screen)
    type(SignUpTags.input(SignUpField.FullName), NAME)
    type(SignUpTags.input(SignUpField.Email), EMAIL)
    type(SignUpTags.input(SignUpField.Password), PASSWORD)
    type(SignUpTags.input(SignUpField.ConfirmPassword), PASSWORD)
    node(SignUpTags.Submit).performScrollTo().performClick()

    compose.awaitTag(VerifyEmailTags.Screen)
    assertEquals(EMAIL, fakeAuth.lastSignUpEmail)
  }

  private fun verifyEmail() {
    // Continue is disabled while the first email is being sent (see CONTEXT.md, Traps).
    compose.awaitNode(hasTestTag(VerifyEmailTags.Continue) and isEnabled())
    assertEquals(1, fakeAuth.sendCalls)
    // The student opens the link from the email in the browser.
    fakeAuth.verificationResult = VerificationResult.Verified
    // A semantic click: the "email sent" Snackbar can cover Continue on small screens, where a tap
    // would land on it instead (see CONTEXT.md, Traps).
    node(VerifyEmailTags.Continue).performSemanticsAction(SemanticsActions.OnClick)
  }

  private fun setUpProfile() {
    compose.awaitTag(ProfileSetupTestTags.SCREEN)
    node(ProfileSetupTestTags.FULL_NAME).assertTextContains(NAME)
    // The option lists scroll: on a small screen (like CI's emulator) the option can be below the
    // visible part of the list, where a tap would miss it and leave the list open.
    node(ProfileSetupTestTags.SECTION).performScrollTo().performClick()
    node(ProfileSetupTestTags.sectionOption(SECTION)).performScrollTo().performClick()
    node(ProfileSetupTestTags.YEAR).performScrollTo().performClick()
    node(ProfileSetupTestTags.yearOption(YEAR)).performScrollTo().performClick()
    node(ProfileSetupTestTags.CONTINUE).performScrollTo().performClick()
    // Step 2 of 2 (#230): pick an interest, then Finish saves the profile.
    compose.awaitTag(ProfileSetupTestTags.INTERESTS)
    node(ProfileSetupTestTags.interest(INTEREST)).performScrollTo().performClick()
    node(ProfileSetupTestTags.FINISH).performScrollTo().performClick()

    compose.awaitTag(C.Tag.app_shell)
    val saved = fakeProfiles.createdProfiles.single()
    assertEquals(UID, saved.uid)
    assertEquals(SECTION, saved.section)
    assertEquals(YEAR, saved.year)
    assertEquals(setOf(INTEREST), saved.interests)
  }

  private fun browseUpcomingEvents() {
    compose.awaitTag(EventsTags.LIST)
    node(EventsTags.dayHeader(0)).assertTextContains("Tomorrow")
    node(EventsTags.card(PARTY.id)).assertTextContains(PARTY.title, substring = true)

    node(EventsTags.card(PARTY.id)).performClick()
    compose.awaitTag(EventDetailTags.SCREEN)
    node(EventDetailTags.TITLE).assertTextContains(PARTY.title)
    node(EventDetailTags.BACK).performClick()
    compose.awaitTag(EventsTags.LIST)
  }

  private fun seeMyEvents() {
    node(StudentEventsTags.MY_EVENTS).performClick()
    compose.awaitTag(MyEventsTags.card(PARTY.id))

    node(MyEventsTags.card(PARTY.id)).performClick()
    compose.awaitTag(EventDetailTags.SCREEN)
    node(EventDetailTags.TITLE).assertTextContains(PARTY.title)
    // The student is going, so the party names its organizer (#281).
    compose.awaitNode(
        hasTestTag(EventDetailTags.ORGANIZER_NAME) and hasText("by $PARTY_ORGANIZER_NAME")
    )
    node(EventDetailTags.BACK).performClick()
    // Back returns to My events, not to Upcoming.
    compose.awaitTag(MyEventsTags.card(PARTY.id))

    node(StudentEventsTags.UPCOMING).performClick()
    compose.awaitTag(EventsTags.LIST)
  }

  private fun createPublicEvent() {
    node(C.Tag.create_event_button).performClick()
    compose.awaitTag(C.Tag.create_event_screen)
    // A student organizes in their own name (#134).
    compose.awaitTag(C.Tag.create_event_organized_by)
    node(C.Tag.create_event_organized_by).assertTextEquals("Organized by you")
    type(C.Tag.create_event_title, NEW_TITLE)
    node(C.Tag.createEventCategory(EventCategory.STUDY.name)).performScrollTo().performClick()
    pickDate(NEW_DATE)
    // The time picker opens on 18:00.
    node(C.Tag.create_event_start).performScrollTo().performClick()
    node(C.Tag.create_event_dialog_confirm).performClick()
    pickRolexWithTheSearch()
    node(C.Tag.create_event_public).performScrollTo().performClick()
    node(C.Tag.create_event_submit).performClick()

    compose.awaitTag(C.Tag.event_created_screen)
    val created = fakeEvents.events.single { it.title == NEW_TITLE }
    assertEquals(EventCategory.STUDY, created.category)
    assertEquals(NEW_DATE.atTime(LocalTime.of(18, 0)).atZone(ZURICH).toInstant(), created.startTime)
    assertEquals(ROLEX.coordinates, created.location)
    assertEquals(false, created.isPrivate)
    node(C.Tag.create_event_close).performClick()
  }

  /**
   * Types [date] in the date picker's text input mode: the calendar mode opens on the device's
   * current month, which would make the test depend on the real date.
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
    compose.awaitTag(LocationPickerTags.SCREEN)
    compose.typeText(node(LocationPickerTags.QUERY), "Rolex")
    node(LocationPickerTags.SEARCH).performClick()
    compose.awaitTag(LocationPickerTags.result(0))
    node(LocationPickerTags.result(0)).performClick()
    node(LocationPickerTags.USE).performClick()
    compose.awaitTag(C.Tag.create_event_screen)
    node(C.Tag.create_event_location).assertTextContains(ROLEX.name, substring = true)
  }

  private fun findTheNewEvent() {
    compose.awaitTag(EventsTags.LIST)
    val card = hasText(NEW_TITLE, substring = true) and hasAnyAncestor(hasTestTag(EventsTags.LIST))
    compose.awaitNode(card)
    compose.onNode(card).performScrollTo().performClick()
    compose.awaitTag(EventDetailTags.SCREEN)
    node(EventDetailTags.TITLE).assertTextContains(NEW_TITLE)
    node(EventDetailTags.BACK).performClick()
    compose.awaitTag(EventsTags.LIST)
  }

  private fun seeEventsOnTheMap() {
    node(C.Tag.nav_item_map).performClick()
    compose.awaitTag(C.Tag.screen_map)
    val created = fakeEvents.events.single { it.title == NEW_TITLE }
    compose.awaitTag(MapTags.marker(PARTY.id))
    compose.awaitTag(MapTags.marker(created.id))

    node(MapTags.marker(created.id)).performClick()
    compose.awaitTag(MapTags.PREVIEW)
    node(MapTags.TITLE).assertTextContains(NEW_TITLE)
  }

  private fun showMyFriendCode() {
    node(C.Tag.nav_item_profile).performClick()
    compose.awaitTag(C.Tag.profile_friend_code_entry)
    node(C.Tag.profile_friend_code_entry).performClick()
    compose.awaitTag(C.Tag.friend_code_qr)
    node(C.Tag.friend_code_heading).assertTextEquals("My friend code")
    node(C.Tag.friend_code_error).assertDoesNotExist()
    node(C.Tag.friend_code_close).performClick()
    compose.awaitTag(C.Tag.profile_friend_code_entry)
  }

  private fun deleteTheAccount() {
    node(C.Tag.nav_item_profile).performClick()
    compose.awaitTag(C.Tag.profile_privacy_entry)
    node(C.Tag.profile_privacy_entry).performClick()
    compose.awaitTag(C.Tag.privacy_delete)
    node(C.Tag.privacy_delete).performScrollTo().performClick()
    compose.awaitTag(DeleteAccountTags.Confirm)
    node(DeleteAccountTags.Confirm).performScrollTo().performClick()
    compose.awaitTag(DeleteAccountTags.Password)
    type(DeleteAccountTags.Password, PASSWORD)
    node(DeleteAccountTags.Continue).performScrollTo().performClick()

    compose.awaitTag(WelcomeTags.Screen)
    assertEquals(PASSWORD, fakeAuth.lastReauthPassword)
    assertEquals(1, fakeDeletion.calls)
    assertEquals(1, cacheClears)
    assertNull(fakeAuth.user)
  }

  /**
   * Shows the app as [MainActivity] does (its theme and [AuthFlow] with the activity's Hilt
   * ViewModels), except that the Map tab draws [FakeMapRenderer] instead of Mapbox.
   */
  private fun useFakeMapRenderer() {
    compose.activity.setContent {
      PolySocialTheme {
        AuthFlow(
            viewModel = hiltViewModel<SignUpViewModel>(),
            onExit = {},
            // Logout and account deletion leave the app through `done`, as in MainActivity.
            signedInContent = { done ->
              AppShell(
                  onLoggedOut = done,
                  mapContent = { onViewDetails, onCreateEvent ->
                    MapRoute(
                        onViewDetails,
                        onCreateEvent = onCreateEvent,
                        tokenConfigured = true,
                        renderer = { events, onSelect, onStatus, _ ->
                          FakeMapRenderer(events, onSelect, onStatus)
                        },
                    )
                  },
              )
            },
        )
      }
    }
  }

  private fun node(tag: String) = compose.onNodeWithTag(tag)

  // Typing ends with the keyboard closed: it opens late and would move what the next tap aims at
  // (see CONTEXT.md, Traps).
  private fun type(tag: String, text: String) = compose.typeText(node(tag).performScrollTo(), text)

  private fun count(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size

  /** One button per event marker, tagged like a real marker; the map reports itself loaded. */
  @Composable
  private fun FakeMapRenderer(
      events: List<Event>,
      onSelect: (String) -> Unit,
      onStatus: (MapRenderStatus) -> Unit,
  ) {
    LaunchedEffect(Unit) { onStatus(MapRenderStatus.READY) }
    Column(
        Modifier.fillMaxSize().testTag(MapTags.CANVAS),
        verticalArrangement = Arrangement.Center,
    ) {
      events.forEach { event ->
        TextButton({ onSelect(event.id) }, Modifier.testTag(MapTags.marker(event.id))) {
          Text(event.title)
        }
      }
    }
  }

  private companion object {
    const val UID = "e2e-student"
    const val NAME = "Alex Example"
    const val EMAIL = "alex.example@epfl.ch"
    const val PASSWORD = "password1"
    const val SECTION = "IN"
    const val YEAR = "BA3"
    const val INTEREST = "music"
    const val NEW_TITLE = "Study together"
    const val PARTY_ORGANIZER = "e2e-party-organizer"
    const val PARTY_ORGANIZER_NAME = "Robin Example"

    val ZURICH: ZoneId = ZoneId.of("Europe/Zurich")
    /** Monday 2 March 2026, 09:00 in Zurich. */
    val NOW: Instant = UPCOMING_PARTY_NOW
    /** Thursday, within the 14 days the Events tab shows. */
    val NEW_DATE: LocalDate = LocalDate.of(2026, 3, 5)

    val ROLEX =
        Place(
            name = "Rolex Learning Center",
            address = "Route Cantonale, 1015 Lausanne",
            coordinates = Coordinates(latitude = 46.5184, longitude = 6.5681),
        )

    /** Tomorrow evening, so the Events tab lists it under "Tomorrow". */
    val PARTY = upcomingPartyFixture(PARTY_ORGANIZER, allowedUids = listOf(PARTY_ORGANIZER))
  }
}
