// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (the album repository's tests against the rules,
// #424); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.emulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.checkin.CHECK_INS_COLLECTION
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.toFirestoreMap
import com.polysocial.model.event.validEvent
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.DeletePhotoResult
import com.polysocial.model.photo.FirestorePhotoRepository
import com.polysocial.model.photo.PHOTOS_COLLECTION
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PreparedPhoto
import com.polysocial.model.photo.UploadPhotoResult
import java.time.Clock
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests [FirestorePhotoRepository] against the Firestore, Storage and Auth emulators, so its
 * transactions, its two listeners, its files and #423's rules all run for real. Events, check-ins
 * and other students' photos are seeded as an admin would, bypassing the rules. The rules compare
 * times with the real `request.time`, so the event runs around now.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class FirestorePhotoRepositoryEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator(withStorage = true)

  private val prepared =
      PreparedPhoto(full = ByteArray(2_000) { 1 }, thumbnail = ByteArray(300) { 2 })

  /** The live event, started 10 minutes ago for an hour, so adding photos is open. */
  private val start = Instant.now() - Duration.ofMinutes(10)
  private val event =
      validEvent(startTime = start, endTime = start + Duration.ofHours(1))
          .copy(
              isPrivate = false,
              createdBy = ORGANIZER_UID,
              organizerIds = listOf(ORGANIZER_UID),
              allowedUids = listOf(ORGANIZER_UID),
          )

  private fun repository(network: NetworkMonitor = AlwaysOnline) =
      FirestorePhotoRepository(
          { emulator.firestore },
          { emulator.storage },
          EmulatorSignedInUser(emulator),
          network,
          Clock.systemUTC(),
      )

  private suspend fun seedEvent(id: String = "live") =
      emulator.createAsAdmin(EVENTS_COLLECTION, id, event.toFirestoreMap())

  private suspend fun seedCheckIn(uid: String, eventId: String = "live") =
      emulator.createAsAdmin(
          "$EVENTS_COLLECTION/$eventId/$CHECK_INS_COLLECTION",
          uid,
          mapOf("uid" to uid, "checkedInAt" to Instant.now(), "method" to "location"),
      )

  /** Signs a student in and checks them in at the live event; returns their UID. */
  private suspend fun checkedInStudent(email: String = STUDENT_EMAIL): String {
    val uid = emulator.signInVerifiedUser(email).uid
    seedCheckIn(uid)
    return uid
  }

  /** Stores another student's photo as an admin, with its files when [ready]. */
  private suspend fun seedPhoto(uid: String, slot: Int, ready: Boolean): Photo {
    val photo =
        Photo(
            "live",
            "${uid}_$slot",
            uid,
            "Up${slot}CdEfGhIjKlMnOpQr_-0",
            if (ready) PhotoStatus.READY else PhotoStatus.UPLOADING,
            Instant.now() - Duration.ofMinutes(slot.toLong()),
            checkInWindow(event).expiresAt,
        )
    emulator.createAsAdmin(
        "$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION",
        photo.id,
        mapOf(
            "uploaderId" to uid,
            "uploadId" to photo.uploadId,
            "createdAt" to photo.createdAt,
            "status" to if (ready) "ready" else "uploading",
            "expiresAt" to photo.expiresAt,
        ),
    )
    if (ready) {
      emulator.uploadAsAdmin(filePath(photo, "thumb.jpg"), prepared.thumbnail)
      emulator.uploadAsAdmin(filePath(photo, "full.jpg"), prepared.full)
    }
    return photo
  }

  private fun filePath(photo: Photo, file: String) =
      "albums/${photo.eventId}/${photo.id}/${photo.uploadId}/$file"

  /** The first album that satisfies [condition]. */
  private suspend fun FirestorePhotoRepository.albumWhere(
      condition: (List<Photo>) -> Boolean
  ): List<Photo> =
      withTimeout(TIMEOUT_MS) {
        (observePhotos("live").first { it is AlbumPhotos.Photos && condition(it.photos) }
                as AlbumPhotos.Photos)
            .photos
      }

  @Test
  fun upload_storesTheFilesAndAReadyPhoto_inTheFirstSlot_withTheRulesExpiresAt() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val repository = repository()

    assertEquals(UploadPhotoResult.Uploaded("${uid}_0"), repository.upload("live", prepared))

    val photo = repository.albumWhere { it.isNotEmpty() }.single()
    assertEquals(PhotoStatus.READY, photo.status)
    assertEquals(uid, photo.uploaderId)
    assertEquals(checkInWindow(event).expiresAt, photo.expiresAt)
    assertTrue(emulator.existsInStorageAsAdmin(filePath(photo, "thumb.jpg")))
    assertTrue(emulator.existsInStorageAsAdmin(filePath(photo, "full.jpg")))
    assertArrayEquals(
        prepared.thumbnail,
        (repository.readThumbnail(photo) as PhotoBytesResult.Bytes).bytes,
    )
    assertArrayEquals(
        prepared.full,
        (repository.readFullPhoto(photo) as PhotoBytesResult.Bytes).bytes,
    )
  }

  @Test
  fun aSecondUpload_takesTheNextSlot_withItsOwnUploadId() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val repository = repository()
    repository.upload("live", prepared)

    assertEquals(UploadPhotoResult.Uploaded("${uid}_1"), repository.upload("live", prepared))

    val album = repository.albumWhere { it.size == 2 }
    assertNotEquals(album[0].uploadId, album[1].uploadId)
  }

  @Test
  fun anOrganizer_addsPhotosWithoutCheckingIn() = runBlocking {
    val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid
    emulator.createAsAdmin(
        EVENTS_COLLECTION,
        "live",
        event
            .copy(createdBy = uid, organizerIds = listOf(uid), allowedUids = listOf(uid))
            .toFirestoreMap(),
    )

    assertEquals(UploadPhotoResult.Uploaded("${uid}_0"), repository().upload("live", prepared))
  }

  @Test
  fun afterTenPhotos_theLimitIsReached_andNothingIsWritten() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    for (slot in 0..9) seedPhoto(uid, slot, ready = true)

    assertEquals(UploadPhotoResult.LimitReached, repository().upload("live", prepared))
  }

  @Test
  fun aStudentWhoDidntCheckIn_isNotAllowed_andNothingIsStored() = runBlocking {
    seedEvent()
    val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid

    assertEquals(UploadPhotoResult.NotAllowed, repository().upload("live", prepared))
    assertFalse(emulator.existsAsAdmin("$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION", "${uid}_0"))
  }

  @Test
  fun aMissingEvent_isNotAllowed() = runBlocking {
    checkedInStudent()

    assertEquals(UploadPhotoResult.NotAllowed, repository().upload("live", prepared))
  }

  @Test
  fun offline_nothingIsWrittenOrQueued() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val offline = snapshotNetworkMonitor { false }

    assertEquals(UploadPhotoResult.NetworkError, repository(offline).upload("live", prepared))
    assertFalse(emulator.existsAsAdmin("$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION", "${uid}_0"))
  }

  @Test
  fun aLostConnection_whileTheMonitorSaysOnline_isANetworkError_andNothingIsWritten() =
      runBlocking {
        seedEvent()
        val uid = checkedInStudent()
        val event = emulator.firestore.collection(EVENTS_COLLECTION).document("live")

        // Airplane mode: disableNetwork() isn't enough, transactions still reach the server. The
        // server reads before any write fail at once, so nothing is attempted.
        val result = whileOffline(event) { repository().upload("live", prepared) }

        assertEquals(UploadPhotoResult.NetworkError, result)
        assertFalse(
            emulator.existsAsAdmin("$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION", "${uid}_0")
        )
      }

  @Test
  fun theAlbum_showsOthersReadyPhotos_andOnlyTheStudentsOwnPendingOnes() = runBlocking {
    seedEvent()
    seedPhoto(OTHER_UID, 0, ready = false)
    seedPhoto(OTHER_UID, 1, ready = true)
    val uid = checkedInStudent()
    val mine = seedPhoto(uid, 0, ready = false)

    val album = repository().albumWhere { it.size == 2 }

    assertEquals(setOf(mine.id, "${OTHER_UID}_1"), album.map { it.id }.toSet())
  }

  @Test
  fun theAlbum_isNotAllowed_forAStudentWhoWasntThere() = runBlocking {
    seedEvent()
    seedPhoto(OTHER_UID, 0, ready = true)
    emulator.signInVerifiedUser(STUDENT_EMAIL)

    assertEquals(
        AlbumPhotos.NotAllowed,
        withTimeout(TIMEOUT_MS) { repository().observePhotos("live").first() },
    )
  }

  @Test
  fun retryUpload_finishesAPendingPhoto_withItsUploadId() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val pending = seedPhoto(uid, 3, ready = false)
    val repository = repository()

    assertEquals(UploadPhotoResult.Uploaded(pending.id), repository.retryUpload(pending, prepared))

    val photo = repository.albumWhere { it.any { p -> p.status == PhotoStatus.READY } }.single()
    assertEquals(pending.uploadId, photo.uploadId)
    assertTrue(emulator.existsInStorageAsAdmin(filePath(pending, "full.jpg")))
    // Retrying a ready photo writes nothing again.
    assertEquals(UploadPhotoResult.Uploaded(pending.id), repository.retryUpload(photo, prepared))
  }

  @Test
  fun retryUpload_ofADeletedPhoto_isNotFound() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val pending = seedPhoto(uid, 0, ready = false)
    emulator.deleteAsAdmin("$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION", pending.id)

    assertEquals(UploadPhotoResult.NotFound, repository().retryUpload(pending, prepared))
    assertFalse(emulator.existsInStorageAsAdmin(filePath(pending, "full.jpg")))
  }

  @Test
  fun delete_removesTheOwnPhotosDocument_andAGonePhotoIsDeletedAlready() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val repository = repository()
    repository.upload("live", prepared)
    val photo = repository.albumWhere { it.isNotEmpty() }.single()

    assertEquals(DeletePhotoResult.Deleted, repository.delete(photo))

    assertFalse(emulator.existsAsAdmin("$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION", "${uid}_0"))
    assertEquals(DeletePhotoResult.Deleted, repository.delete(photo))
    // The slot is free again, and the next photo gets a new upload ID.
    assertEquals(UploadPhotoResult.Uploaded("${uid}_0"), repository.upload("live", prepared))
    assertNotEquals(photo.uploadId, repository.albumWhere { it.isNotEmpty() }.single().uploadId)
  }

  @Test
  fun anUploaderOutOfTheCircle_stillDeletesTheirPhoto() = runBlocking {
    seedEvent()
    val uid = checkedInStudent()
    val repository = repository()
    repository.upload("live", prepared)
    val photo = repository.albumWhere { it.isNotEmpty() }.single()
    // Cancelling after the event deletes the check-in, so the student leaves the circle (#421).
    emulator.deleteAsAdmin("$EVENTS_COLLECTION/live/$CHECK_INS_COLLECTION", uid)

    assertEquals(DeletePhotoResult.Deleted, repository.delete(photo))

    assertFalse(emulator.existsAsAdmin("$EVENTS_COLLECTION/live/$PHOTOS_COLLECTION", photo.id))
  }

  @Test
  fun readingFiles_followsTheRules() = runBlocking {
    seedEvent()
    val ready = seedPhoto(OTHER_UID, 0, ready = true)
    val pending = seedPhoto(OTHER_UID, 1, ready = false)
    checkedInStudent()
    val repository = repository()

    assertTrue(repository.readThumbnail(ready) is PhotoBytesResult.Bytes)
    assertEquals(PhotoBytesResult.NotFound, repository.readFullPhoto(pending))

    // A student who wasn't there.
    emulator.signInVerifiedUser("someone.else@epfl.ch")
    assertEquals(PhotoBytesResult.NotAllowed, repository.readThumbnail(ready))
  }

  private companion object {
    const val STUDENT_EMAIL = "album.student@epfl.ch"
    const val ORGANIZER_UID = "organizer"
    const val OTHER_UID = "other"
    const val TIMEOUT_MS = 15_000L
  }
}
