// Contributors: Claude (Opus 5.5, Anthropic) (registration, check-in and the album together on the
// emulators, #654); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.emulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.checkin.CheckInResult
import com.polysocial.model.checkin.FirestoreCheckInRepository
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.toFirestoreMap
import com.polysocial.model.event.validEvent
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.DeletePhotoResult
import com.polysocial.model.photo.FirestorePhotoRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PreparedPhoto
import com.polysocial.model.photo.UploadPhotoResult
import com.polysocial.model.registration.CancelRegistrationResult
import com.polysocial.model.registration.FirestoreRegistrationRepository
import com.polysocial.model.registration.RegisterResult
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Registration, check-in and the album together (#654), as the coaches asked: integration between
 * features, with the security held by the backend. Every step goes through the real repositories
 * and #423's and #467's Security Rules on the emulators, for several students signed in at once;
 * only the event is seeded as an admin. The album decides who sees it "as the circle is now" (a
 * check-in or an organizer), and cancelling a registration deletes the check-in, so one feature's
 * action changes another's access. The rules compare times with the real `request.time`, so the
 * event runs around now.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class AlbumAcrossFeaturesEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator(withStorage = true)

  private val prepared =
      PreparedPhoto(full = ByteArray(2_000) { 1 }, thumbnail = ByteArray(300) { 2 })

  /** One student's repositories, on their own signed-in app. */
  private inner class Student(
      val uid: String,
      firestore: FirebaseFirestore,
      auth: FirebaseAuth,
      photosWithFiles: Boolean,
  ) {
    private val user = EmulatorSignedInUser(emulator, auth)
    val registrations = FirestoreRegistrationRepository(firestore, user, AlwaysOnline)
    val checkIns = FirestoreCheckInRepository(firestore, user, AlwaysOnline, Clock.systemUTC())
    val photos =
        FirestorePhotoRepository(
            { firestore },
            // Only the main app has Storage on the emulator; the others only list the album.
            { if (photosWithFiles) emulator.storage else error("This student only lists") },
            user,
            AlwaysOnline,
            Clock.systemUTC(),
        )

    /** Registers, then checks in at the live event, as the app's two buttons do. */
    suspend fun registerAndCheckIn() {
      assertEquals(RegisterResult.Registered, registrations.register(EVENT))
      assertEquals(CheckInResult.CheckedIn, checkIns.checkIn(EVENT))
    }

    /**
     * The first album listing from the server that [condition] accepts, or the first refusal. A
     * listing from this phone's cache is skipped: it may come before the server refuses.
     */
    suspend fun album(condition: (List<Photo>) -> Boolean = { true }): AlbumPhotos =
        withTimeout(TIMEOUT_MS) {
          photos.observePhotos(EVENT).first {
            it is AlbumPhotos.NotAllowed ||
                (it is AlbumPhotos.Photos && !it.fromCache && condition(it.photos))
          }
        }

    /** Adds a photo, failing the test with the result if it isn't added. */
    suspend fun addPhoto(): String {
      val result = photos.upload(EVENT, prepared)
      assertTrue("Expected the photo added, got $result", result is UploadPhotoResult.Uploaded)
      return (result as UploadPhotoResult.Uploaded).photoId
    }
  }

  /** The uploader, on the main app, the only one with Storage. */
  private suspend fun uploader() =
      Student(
          emulator.signInVerifiedUser(UPLOADER_EMAIL).uid,
          emulator.firestore,
          emulator.auth,
          photosWithFiles = true,
      )

  /** Another student, on the [index]th of [StudentApps]. */
  private suspend fun otherStudent(index: Int, email: String): Student {
    val app = StudentApps.all[index]
    val uid = emulator.signInVerifiedUser(email, auth = app.auth).uid
    return Student(uid, app.firestore, app.auth, photosWithFiles = false)
  }

  /** The live event, started 10 minutes ago for an hour: check-in and adding photos are open. */
  private suspend fun seedLiveEvent() {
    val start = Instant.now() - Duration.ofMinutes(10)
    val event =
        validEvent(startTime = start, endTime = start + Duration.ofHours(1))
            .copy(
                isPrivate = false,
                createdBy = ORGANIZER_UID,
                organizerIds = listOf(ORGANIZER_UID),
                allowedUids = listOf(ORGANIZER_UID),
            )
    emulator.createAsAdmin(EVENTS_COLLECTION, EVENT, event.toFirestoreMap())
  }

  private fun AlbumPhotos.ids() = (this as AlbumPhotos.Photos).photos.map { it.id }

  @After fun signOutTheOtherStudents() = StudentApps.signOutAll()

  @Test
  fun studentsWhoCheckedIn_shareTheAlbum_andOneWhoOnlyRegistered_cantSeeOrAddToIt() = runBlocking {
    seedLiveEvent()
    val uploader = uploader()
    val friend = otherStudent(0, FRIEND_EMAIL)
    val onlyRegistered = otherStudent(1, REGISTERED_EMAIL)
    uploader.registerAndCheckIn()
    friend.registerAndCheckIn()
    assertEquals(RegisterResult.Registered, onlyRegistered.registrations.register(EVENT))

    val added = uploader.addPhoto()

    assertEquals(listOf(added), friend.album { it.isNotEmpty() }.ids())
    // Registered isn't enough: the album is for the people who were there.
    assertEquals(AlbumPhotos.NotAllowed, onlyRegistered.album())
  }

  @Test
  fun aStudentWhoOnlyRegistered_cantAddAPhoto_evenThroughTheRepository() = runBlocking {
    seedLiveEvent()
    val student = uploader()
    assertEquals(RegisterResult.Registered, student.registrations.register(EVENT))

    assertEquals(UploadPhotoResult.NotAllowed, student.photos.upload(EVENT, prepared))
  }

  @Test
  fun cancellingAfterAddingAPhoto_endsAlbumAccess_butThePhotoStays_untilItsUploaderDeletesIt() =
      runBlocking {
        seedLiveEvent()
        val uploader = uploader()
        val friend = otherStudent(0, FRIEND_EMAIL)
        uploader.registerAndCheckIn()
        friend.registerAndCheckIn()
        val added = uploader.addPhoto()
        val photo = (uploader.album { it.isNotEmpty() } as AlbumPhotos.Photos).photos.single()
        assertEquals(added, photo.id)

        // Cancelling deletes the check-in (#467), so the uploader is no longer in the circle.
        assertEquals(CancelRegistrationResult.Cancelled, uploader.registrations.cancel(EVENT))

        assertEquals(AlbumPhotos.NotAllowed, uploader.album())
        assertEquals(UploadPhotoResult.NotAllowed, uploader.photos.upload(EVENT, prepared))
        // What they added while they were there stays for the others...
        assertEquals(listOf(photo.id), friend.album { it.isNotEmpty() }.ids())
        // ...and only they can take it back, even from outside the circle.
        assertEquals(DeletePhotoResult.Deleted, uploader.photos.delete(photo))
        assertEquals(emptyList<String>(), friend.album { it.isEmpty() }.ids())
      }

  private companion object {
    const val EVENT = "live"
    const val ORGANIZER_UID = "fictional-organizer"
    const val UPLOADER_EMAIL = "test.student@epfl.ch"
    const val FRIEND_EMAIL = "friend.student@epfl.ch"
    const val REGISTERED_EMAIL = "registered.student@epfl.ch"
    const val TIMEOUT_MS = 15_000L
  }
}
