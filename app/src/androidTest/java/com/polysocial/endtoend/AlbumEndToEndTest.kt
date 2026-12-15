// Contributors: Claude (Opus 5.5, Anthropic) (wrote this end-to-end test of the album, #426);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the step that adds a photo, #388); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a past event's photos in Memories, #394);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.endtoend

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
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
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupModule
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.location.LocationModule
import com.polysocial.model.location.LocationService
import com.polysocial.model.location.PreciseLocationResult
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.network.NetworkModule
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.MAX_PHOTOS_PER_STUDENT
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoModule
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PreparedPhoto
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
import com.polysocial.resources.C
import com.polysocial.ui.event.album.AlbumAddTags
import com.polysocial.ui.event.album.AlbumEntryTags
import com.polysocial.ui.event.album.AlbumPhotoTags
import com.polysocial.ui.event.album.AlbumTags
import com.polysocial.ui.event.album.DAY_FORMAT
import com.polysocial.ui.event.checkin.CheckInTags
import com.polysocial.ui.event.list.EventsTags
import com.polysocial.ui.map.localMapHttpRule
import com.polysocial.ui.memories.MemoriesTags
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.UninstallModules
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The album across features (#426): a registered student opens the event, finds its album locked,
 * checks in at the venue through the real Check in screen, then sees the other students' photos,
 * adds one of their own through the photo picker (#388), and still sees the photos offline from
 * this phone's photo cache. The picker is answered by an [Instrumentation.ActivityMonitor] with a
 * real JPEG file, so the real photo preparation runs; CI's emulator has no camera or gallery. The
 * real MainActivity, navigation, Hilt ViewModels and on-disk photo cache run against the shared
 * fakes and a fixed clock; no Firebase or live network is used. A past event the student went to
 * shows its photos in Memories (#394), from the Profile tab.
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
    ProfilePhotoModule::class,
    UsernameModule::class,
    RegistrationModule::class,
    FriendModule::class,
    ReminderModule::class,
)
@RunWith(AndroidJUnit4::class)
class AlbumEndToEndTest {
  private val fakeNetwork = FakeNetworkMonitor()
  private val fakeEvents =
      FakeEventRepository(currentUid = UID, now = NOW).apply {
        seed(EVENT)
        seed(PAST_EVENT)
      }
  private val fakeRegistrations =
      FakeRegistrationRepository(currentUid = UID).apply {
        for (event in listOf(EVENT, PAST_EVENT)) {
          readableEventIds += event.id
          seedRegistration(event.id, UID)
        }
      }
  private val fakeCheckIns =
      FakeCheckInRepository(currentUid = UID, now = NOW).apply {
        readableEvents += EVENT
        seedRegistration(EVENT.id, UID)
      }
  private val fakePhotos =
      FakePhotoRepository(currentUid = UID, now = NOW).apply {
        for (id in PHOTO_IDS) seedPhoto(photo(id), PreparedPhoto(jpeg(), jpeg()))
        seedPhoto(photo(PAST_PHOTO, PAST_EVENT.id), PreparedPhoto(jpeg(), jpeg()))
      }

  @BindValue @JvmField val network: NetworkMonitor = fakeNetwork
  @BindValue @JvmField val events: EventRepository = fakeEvents
  @BindValue @JvmField val registrations: RegistrationRepository = fakeRegistrations
  @BindValue @JvmField val checkIns: CheckInRepository = fakeCheckIns
  @BindValue @JvmField val photos: PhotoRepository = fakePhotos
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
  @BindValue @JvmField val usernames: UsernameRepository = FakeUsernameRepository()
  @BindValue
  @JvmField
  val publicProfiles: PublicProfileRepository =
      FakePublicProfileRepository(mutableMapOf(UID to PublicProfile(UID, NAME, "IN", "BA3")))
  @BindValue @JvmField val profileFriends: ProfileFriendsRepository = FakeProfileFriendsRepository()
  @BindValue @JvmField val profilePhotos: ProfilePhotoRepository = FakeProfilePhotoRepository()
  @BindValue @JvmField val profilePhotoPreparer: ProfilePhotoPreparer = FakeProfilePhotoPreparer()
  @BindValue @JvmField val associations: AssociationRepository = FakeAssociationRepository()
  @BindValue @JvmField val clock: Clock = Clock.fixed(NOW, ZURICH)
  @BindValue @JvmField val verificationClock = VerificationClock { NOW.toEpochMilli() }
  @BindValue @JvmField val verificationStore: VerificationStore = MemoryVerificationStore()
  @BindValue
  @JvmField
  val associationSignupStore: AssociationSignupStore = EmptyAssociationSignupStore
  @BindValue @JvmField val sessionGuard: SessionGuard = FakeSessionGuard()
  @BindValue @JvmField val sessionSource: AuthSessionSource = FakeAuthSessionSource()
  @BindValue @JvmField val sessionOwner: SessionOwnerStore = FakeSessionOwnerStore()
  @BindValue
  @JvmField
  val groups: GroupRepository =
      FakeGroupRepository(currentUid = UID).apply { readableEventIds += EVENT.id }
  @BindValue @JvmField val messages: MessageRepository = FakeMessageRepository(currentUid = UID)
  @BindValue
  @JvmField
  val oneToOneChats: OneToOneChatRepository = FakeOneToOneChatRepository(currentUid = UID)
  @BindValue @JvmField val friends: FriendRepository = FakeFriendRepository()
  @BindValue @JvmField val reminders: ReminderScheduler = FakeReminderScheduler(clock)
  @BindValue @JvmField val deletion: AccountDeletionRepository = FakeAccountDeletionRepository()
  @BindValue
  @JvmField
  val cache: SessionCache =
      object : SessionCache {
        override suspend fun clear() = CacheClearResult.Cleared
      }
  @BindValue
  @JvmField
  val location: LocationService =
      FakeLocationService(
              permissionGranted = true,
              preciseResult = PreciseLocationResult.Available(EVENT.location, accuracyMeters = 5.0),
          )
          .apply { markPermissionRequested() }
  @BindValue @JvmField val geocoding: GeocodingService = FakeGeocodingService()

  @get:Rule(order = 0) val hiltRule = HiltAndroidRule(this)

  // Check in asks Android for precise location itself, before reading the fake's fix.
  @get:Rule(order = 1)
  val permission: GrantPermissionRule =
      GrantPermissionRule.grant(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
  @get:Rule(order = 2) val localMap = localMapHttpRule()
  @get:Rule(order = 3) val compose = createAndroidComposeRule<MainActivity>()

  @Test
  fun studentChecksInToUnlockTheAlbum_addsAPhoto_thenSeesItsPhotosOnlineAndOffline() {
    compose.awaitNode(hasTestTag(EventsTags.card(EVENT.id)), TIMEOUT_MS).performClick()

    // Registered but not checked in: the row is locked and leads to Check in, not the album.
    compose.awaitNode(hasTestTag(AlbumEntryTags.ROW), TIMEOUT_MS)
    node(AlbumEntryTags.SUBTITLE).assertTextEquals(string(R.string.album_entry_locked))
    node(AlbumEntryTags.ROW).performScrollTo().performClick()
    compose.awaitNode(hasTestTag(CheckInTags.LOCATION), TIMEOUT_MS).performClick()
    compose.awaitNode(hasText(string(R.string.check_in_confirmed)), TIMEOUT_MS)
    assertNotNull(fakeCheckIns.checkInOf(EVENT.id, UID))
    node(CheckInTags.BACK).performClick()

    // Checked in: the same row now counts the album's photos and opens it.
    // It opens at once, then counts once the album is listed.
    compose.awaitNode(hasText(string(R.string.album_entry_were_there)), TIMEOUT_MS)
    val count =
        compose.activity.resources.getQuantityString(
            R.plurals.album_entry_count,
            PHOTO_IDS.size,
            PHOTO_IDS.size,
        )
    compose.waitUntil("the row counts the photos", TIMEOUT_MS) {
      compose
          .onAllNodes(hasTestTag(AlbumEntryTags.TITLE) and hasText(count), useUnmergedTree = true)
          .fetchSemanticsNodes()
          .isNotEmpty()
    }
    openAlbumAndSeeEveryPhoto()
    node(AlbumTags.OFFLINE_BANNER).assertDoesNotExist()
    addAPhotoThroughThePicker()
    openPhotoAndClose(PHOTO_IDS.first())
    node(AlbumTags.BACK).performClick()

    // Offline, every download fails: the listing comes from the cache and the thumbnails from
    // this phone's photo cache, filled while online.
    compose.runOnIdle {
      fakeNetwork.online = false
      fakePhotos.fromCache = true
      fakePhotos.readFailure = PhotoBytesResult.NetworkError
    }
    compose.awaitNode(hasTestTag(AlbumEntryTags.ROW), TIMEOUT_MS)
    openAlbumAndSeeEveryPhoto()
    compose.awaitNode(hasTestTag(AlbumTags.OFFLINE_BANNER), TIMEOUT_MS)
    node(AlbumTags.NOT_SAVED_TILE).assertDoesNotExist()
    // The photo opened online is saved on this phone: it still shows full screen.
    openPhotoAndClose(PHOTO_IDS.first())
  }

  @Test
  fun studentSeesAPastEventsPhotosInMemories_andOpensAPhotoAndTheAlbum() {
    compose.awaitNode(hasTestTag(C.Tag.nav_item_profile), TIMEOUT_MS).performClick()
    compose.awaitNode(hasTestTag(MemoriesTags.ENTRY), TIMEOUT_MS).performClick()

    // Only the past event is a memory: the upcoming one isn't listed.
    compose.awaitNode(hasTestTag(MemoriesTags.event(PAST_EVENT.id)), TIMEOUT_MS)
    compose.awaitNode(hasText(PAST_EVENT.title), TIMEOUT_MS)
    compose.awaitNode(hasTestTag(AlbumTags.photo(PAST_PHOTO)), TIMEOUT_MS)
    node(MemoriesTags.event(EVENT.id)).assertDoesNotExist()
    node(AlbumTags.OFFLINE_BANNER).assertDoesNotExist()

    // A photo opens full screen, and closing it returns to Memories.
    node(AlbumTags.photo(PAST_PHOTO)).performClick()
    compose.awaitNode(hasTestTag(AlbumPhotoTags.photo(PAST_PHOTO)), TIMEOUT_MS)
    node(AlbumPhotoTags.CLOSE).performClick()
    compose.awaitNode(hasTestTag(MemoriesTags.GRID), TIMEOUT_MS)

    // The event's heading opens its album; Back returns to Memories.
    node(MemoriesTags.event(PAST_EVENT.id)).performClick()
    compose.awaitNode(hasTestTag(AlbumTags.GRID), TIMEOUT_MS)
    node(AlbumTags.TITLE).assertTextEquals(PAST_EVENT.title)
    compose.awaitNode(hasTestTag(AlbumTags.photo(PAST_PHOTO)), TIMEOUT_MS)
    node(AlbumTags.BACK).performClick()
    compose.awaitNode(hasTestTag(MemoriesTags.GRID), TIMEOUT_MS)
  }

  /**
   * Taps Add photos, answers Android's photo picker with one real JPEG file, and waits for the
   * photo in the student's first slot, then for the bar to count one photo fewer.
   */
  private fun addAPhotoThroughThePicker() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val picked = File(compose.activity.cacheDir, "picked-e2e.jpg").apply { writeBytes(jpeg()) }
    // Only the picker leaves the app: every activity of our own package starts normally.
    val picker =
        object : Instrumentation.ActivityMonitor() {
          override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? =
              if (intent.component?.packageName == compose.activity.packageName) null
              else
                  Instrumentation.ActivityResult(
                      Activity.RESULT_OK,
                      Intent().setData(Uri.fromFile(picked)),
                  )
        }
    instrumentation.addMonitor(picker)
    try {
      node(AlbumAddTags.NOTE)
          .assertTextEquals(
              compose.activity.resources.getQuantityString(
                  R.plurals.album_add_up_to,
                  MAX_PHOTOS_PER_STUDENT,
                  MAX_PHOTOS_PER_STUDENT,
                  DAY_FORMAT.format(LAST_ADDING_DAY),
              )
          )
      node(AlbumAddTags.BUTTON).performClick()
      compose.awaitNode(hasTestTag(AlbumTags.photo(OWN_PHOTO)), TIMEOUT_MS)
      val left =
          compose.activity.resources.getQuantityString(
              R.plurals.album_add_left,
              MAX_PHOTOS_PER_STUDENT - 1,
              MAX_PHOTOS_PER_STUDENT - 1,
              DAY_FORMAT.format(LAST_ADDING_DAY),
          )
      compose.awaitNode(hasTestTag(AlbumAddTags.NOTE) and hasText(left), TIMEOUT_MS)
      assertEquals(PhotoStatus.READY, fakePhotos.photoOf(EVENT.id, OWN_PHOTO)?.status)
      assertEquals(1, picker.hits)
    } finally {
      instrumentation.removeMonitor(picker)
      picked.delete()
    }
  }

  /** Opens the photo [id] full screen from the album, sees its picture, and closes it. */
  private fun openPhotoAndClose(id: String) {
    node(AlbumTags.photo(id)).performClick()
    compose.awaitNode(hasTestTag(AlbumPhotoTags.photo(id)), TIMEOUT_MS)
    node(AlbumPhotoTags.NOT_SAVED).assertDoesNotExist()
    node(AlbumPhotoTags.CLOSE).performClick()
    compose.awaitNode(hasTestTag(AlbumTags.GRID), TIMEOUT_MS)
  }

  private fun openAlbumAndSeeEveryPhoto() {
    node(AlbumEntryTags.ROW).performScrollTo().performClick()
    compose.awaitNode(hasTestTag(AlbumTags.GRID), TIMEOUT_MS)
    node(AlbumTags.TITLE).assertTextEquals(EVENT.title)
    node(AlbumTags.WERE_THERE).assertIsDisplayed()
    for (id in PHOTO_IDS) compose.awaitNode(hasTestTag(AlbumTags.photo(id)), TIMEOUT_MS)
  }

  private fun node(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true)

  private fun string(id: Int) = compose.activity.getString(id)

  private companion object {
    const val TIMEOUT_MS = 30_000L
    const val UID = "album-e2e-student"
    const val EMAIL = "alex.example@epfl.ch"
    const val NAME = "Alex Example"
    val ZURICH: ZoneId = ZoneId.of("Europe/Zurich")
    val NOW: Instant = Instant.parse("2026-03-02T18:50:00Z")

    /** Starts in 10 minutes: still Upcoming, and its check-in opened 20 minutes ago. */
    val EVENT =
        Event(
            id = "fictional-album-evening",
            title = "Fictional album evening",
            description = "A fictional event for the album journey.",
            category = EventCategory.CULTURE,
            location = Coordinates(46.52, 6.57),
            locationName = "Fictional campus hall",
            startTime = Instant.parse("2026-03-02T19:00:00Z"),
            endTime = Instant.parse("2026-03-02T22:00:00Z"),
            isPrivate = false,
            createdBy = "another-student",
            organizerIds = listOf("another-student"),
        )

    /** Ended 10 days ago: past, and its album still kept (30 days). */
    val PAST_EVENT =
        EVENT.copy(
            id = "fictional-past-evening",
            title = "Fictional past evening",
            startTime = Instant.parse("2026-02-20T19:00:00Z"),
            endTime = Instant.parse("2026-02-20T22:00:00Z"),
        )

    /** Another student's photo of [PAST_EVENT]. */
    const val PAST_PHOTO = "peer-c_0"

    /** The student's own photo, in their first slot, once added. */
    const val OWN_PHOTO = "${UID}_0"

    /** Adding closes 7 days after the check-in window (the event's end), in Zurich's days. */
    val LAST_ADDING_DAY: LocalDate = LocalDate.of(2026, 3, 9)

    /** Two other students' photos, already ready. */
    val PHOTO_IDS = listOf("peer-a_0", "peer-b_0")

    fun photo(id: String, eventId: String = EVENT.id) =
        Photo(
            eventId,
            id,
            id.substringBefore('_'),
            "upload-$id",
            PhotoStatus.READY,
            NOW.minusSeconds(60),
            NOW.plusSeconds(30L * 24 * 3600),
        )

    /** A small real JPEG, so the album decodes and shows it. */
    fun jpeg(): ByteArray {
      val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
      bitmap.eraseColor(Color.rgb(51, 102, 204))
      return ByteArrayOutputStream().use {
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it)
        it.toByteArray()
      }
    }
  }
}
