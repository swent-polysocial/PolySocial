// Contributors: Claude (Opus 5.5, Anthropic) (the fake photo repository's tests, #424);
// Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (upload reports its pending photo, and resumes an
// unconfirmed create, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fake follows the [PhotoRepository] contracts the album's screens will be tested against. */
class FakePhotoRepositoryTest {
  private val now = Instant.parse("2026-12-02T18:00:00Z")
  private val repository = FakePhotoRepository(currentUid = "u1", now = now)
  private val prepared = PreparedPhoto(byteArrayOf(1, 2, 3), byteArrayOf(4))

  private fun othersPhoto(
      id: String = "u2_0",
      status: PhotoStatus = PhotoStatus.READY,
      eventId: String = "e1",
  ) =
      Photo(
          eventId,
          id,
          id.substringBeforeLast('_'),
          "AbCdEfGhIjKlMnOpQr_-09",
          status,
          now - Duration.ofHours(1),
          now + Duration.ofDays(30),
      )

  private suspend fun album(eventId: String = "e1") =
      (repository.observePhotos(eventId).first() as AlbumPhotos.Photos).photos

  // -- uploading --

  @Test
  fun upload_storesAReadyPhotoInTheFirstFreeSlot_withItsFiles() = runTest {
    val result = repository.upload("e1", prepared)

    assertEquals(UploadPhotoResult.Uploaded("u1_0"), result)
    val stored = repository.photoOf("e1", "u1_0")!!
    assertEquals(PhotoStatus.READY, stored.status)
    assertEquals("u1", stored.uploaderId)
    assertEquals(now, stored.createdAt)
    assertEquals(now + Duration.ofDays(30), stored.expiresAt)
    assertTrue(Regex("[A-Za-z0-9_-]{22}").matches(stored.uploadId))
    assertSame(prepared, repository.filesOf("e1", "u1_0"))
    assertEquals(UploadPhotoResult.Uploaded("u1_1"), repository.upload("e1", prepared))
  }

  @Test
  fun upload_inAFreedSlot_getsANewUploadId() = runTest {
    repository.upload("e1", prepared)
    val first = repository.photoOf("e1", "u1_0")!!
    repository.delete(first)

    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.upload("e1", prepared))
    assertNotEquals(first.uploadId, repository.photoOf("e1", "u1_0")!!.uploadId)
  }

  @Test
  fun upload_afterTenPhotos_isLimitReached_andOtherEventsAndStudentsDontCount() = runTest {
    repository.seedPhoto(othersPhoto("u2_0"))
    repository.seedPhoto(othersPhoto("u1_0", eventId = "e2"))
    repeat(10) { assertTrue(repository.upload("e1", prepared) is UploadPhotoResult.Uploaded) }

    assertEquals(UploadPhotoResult.LimitReached, repository.upload("e1", prepared))
    assertNull(repository.photoOf("e1", "u1_10"))
  }

  @Test
  fun upload_refusesBeforeWriting_inTheContractsOrder() = runTest {
    repository.uploadFailure = UploadPhotoResult.NotAllowed
    assertEquals(
        UploadPhotoResult.InvalidPhoto,
        repository.upload("e1", PreparedPhoto(ByteArray(0), ByteArray(1))),
    )
    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("e1", prepared))
    repository.currentUid = null
    assertEquals(UploadPhotoResult.NotSignedIn, repository.upload("e1", prepared))
    assertNull(repository.photoOf("e1", "u1_0"))
  }

  @Test
  fun aLostConnection_leavesAPendingPhotoOnlyItsUploaderSees_whichRetryFinishes() = runTest {
    repository.failAfterDocument = true
    repository.seedPhoto(othersPhoto("u2_0"))

    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", prepared))
    val pending = repository.photoOf("e1", "u1_0")!!
    assertEquals(PhotoStatus.UPLOADING, pending.status)
    assertNull(repository.filesOf("e1", "u1_0"))
    assertEquals(listOf("u1_0", "u2_0"), album().map { it.id })
    repository.currentUid = "u2"
    assertEquals(listOf("u2_0"), album().map { it.id })

    repository.currentUid = "u1"
    repository.failAfterDocument = false
    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.retryUpload(pending, prepared))
    val finished = repository.photoOf("e1", "u1_0")!!
    assertEquals(PhotoStatus.READY, finished.status)
    assertEquals(pending.uploadId, finished.uploadId)
    assertSame(prepared, repository.filesOf("e1", "u1_0"))
    // Retry never adds the photo a second time.
    assertNull(repository.photoOf("e1", "u1_1"))
  }

  @Test
  fun upload_reportsThePendingPhotoItWrote_andNothingWhenRefused() = runTest {
    val created = mutableListOf<Photo>()
    repository.uploadFailure = UploadPhotoResult.NetworkError
    repository.upload("e1", prepared, onCreated = { created += it })
    assertEquals(emptyList<Photo>(), created)

    repository.uploadFailure = null
    repository.failAfterDocument = true
    repository.upload("e1", prepared, onCreated = { created += it })

    assertEquals(listOf(repository.photoOf("e1", "u1_0")), created)
    assertEquals(PhotoStatus.UPLOADING, created.single().status)
  }

  @Test
  fun upload_whoseCreateAnswerIsLost_isFoundAgainOnlyByItsUploadId() = runTest {
    val started = mutableListOf<String>()
    val created = mutableListOf<Photo>()
    repository.loseCreateAnswer = true
    assertEquals(
        UploadPhotoResult.NetworkError,
        repository.upload(
            "e1",
            prepared,
            onStart = { started += it },
            onCreated = { created += it },
        ),
    )
    assertEquals(emptyList<Photo>(), created)
    val lost = repository.photoOf("e1", "u1_0")!!
    assertEquals(started.single(), lost.uploadId)

    repository.loseCreateAnswer = false
    assertEquals(
        UploadPhotoResult.Uploaded("u1_0"),
        repository.upload(
            "e1",
            prepared,
            resumeUploadId = lost.uploadId,
            onCreated = { created += it },
        ),
    )

    assertEquals(listOf(lost), created)
    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_0")?.status)
    assertSame(prepared, repository.filesOf("e1", "u1_0"))
    assertNull(repository.photoOf("e1", "u1_1"))
  }

  @Test
  fun upload_resumingAnUploadIdNoPhotoHolds_addsANewPhoto() = runTest {
    val started = mutableListOf<String>()

    assertEquals(
        UploadPhotoResult.Uploaded("u1_0"),
        repository.upload("e1", prepared, resumeUploadId = "gone", onStart = { started += it }),
    )

    assertNotEquals("gone", started.single())
    assertEquals(started.single(), repository.photoOf("e1", "u1_0")?.uploadId)
  }

  @Test
  fun upload_reportsItsProgress_fromTheDocumentToBothFiles() = runTest {
    val progress = mutableListOf<Float>()

    repository.upload("e1", prepared) { progress += it }

    assertEquals(0f, progress.first())
    assertEquals(1f, progress.last())
    assertEquals(progress.sorted(), progress)
    assertTrue(progress.size > 2)
  }

  @Test
  fun upload_reportsNoProgressWhenRefused_andNeverOneWhenTheFilesAreLost() = runTest {
    val progress = mutableListOf<Float>()
    repository.uploadFailure = UploadPhotoResult.NetworkError
    repository.upload("e1", prepared) { progress += it }
    assertEquals(emptyList<Float>(), progress)

    repository.uploadFailure = null
    repository.failAfterDocument = true
    repository.upload("e1", prepared) { progress += it }
    assertEquals(listOf(0f), progress)
  }

  @Test
  fun retryUpload_reportsItsProgress_butNotForAReadyPhoto() = runTest {
    repository.failAfterDocument = true
    repository.upload("e1", prepared)
    val pending = repository.photoOf("e1", "u1_0")!!
    repository.failAfterDocument = false
    val progress = mutableListOf<Float>()

    repository.retryUpload(pending, prepared) { progress += it }
    assertEquals(0f, progress.first())
    assertEquals(1f, progress.last())
    assertEquals(progress.sorted(), progress)

    progress.clear()
    repository.retryUpload(repository.photoOf("e1", "u1_0")!!, prepared) { progress += it }
    assertEquals(emptyList<Float>(), progress)
  }

  @Test
  fun aStalePhoto_afterItsSlotIsReused_neverReachesTheReplacement() = runTest {
    repository.failAfterDocument = true
    repository.upload("e1", prepared)
    val stale = repository.photoOf("e1", "u1_0")!!
    repository.delete(stale)
    repository.failAfterDocument = false
    val replacement = PreparedPhoto(byteArrayOf(7, 7), byteArrayOf(8))
    repository.upload("e1", replacement)
    val current = repository.photoOf("e1", "u1_0")!!

    assertEquals(UploadPhotoResult.NotFound, repository.retryUpload(stale, prepared))
    assertEquals(PhotoBytesResult.NotFound, repository.readThumbnail(stale))
    assertEquals(PhotoBytesResult.NotFound, repository.readFullPhoto(stale))
    assertEquals(DeletePhotoResult.Deleted, repository.delete(stale))
    assertEquals(current, repository.photoOf("e1", "u1_0"))
    assertSame(replacement, repository.filesOf("e1", "u1_0"))
    assertArrayEquals(
        replacement.thumbnail,
        (repository.readThumbnail(current) as PhotoBytesResult.Bytes).bytes,
    )
  }

  @Test
  fun retryUpload_ofAReadyPhoto_writesNothingAgain() = runTest {
    repository.upload("e1", prepared)
    val ready = repository.photoOf("e1", "u1_0")!!
    val other = PreparedPhoto(byteArrayOf(9), byteArrayOf(9))

    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.retryUpload(ready, other))
    assertSame(prepared, repository.filesOf("e1", "u1_0"))
  }

  @Test
  fun retryUpload_ofAGoneOrSomeoneElsesPhoto_isRefused() = runTest {
    val mine = othersPhoto("u1_0", PhotoStatus.UPLOADING)
    assertEquals(UploadPhotoResult.NotFound, repository.retryUpload(mine, prepared))
    val others = othersPhoto("u2_0", PhotoStatus.UPLOADING)
    // Someone else's is refused whether or not it exists, like the real repository.
    assertEquals(UploadPhotoResult.NotAllowed, repository.retryUpload(others, prepared))
    repository.seedPhoto(others)
    assertEquals(UploadPhotoResult.NotAllowed, repository.retryUpload(others, prepared))
    assertEquals(PhotoStatus.UPLOADING, repository.photoOf("e1", "u2_0")!!.status)
    assertEquals(
        UploadPhotoResult.InvalidPhoto,
        repository.retryUpload(mine, PreparedPhoto(ByteArray(1), ByteArray(0))),
    )
    repository.uploadFailure = UploadPhotoResult.NetworkError
    assertEquals(UploadPhotoResult.NetworkError, repository.retryUpload(mine, prepared))
    repository.currentUid = null
    assertEquals(UploadPhotoResult.NotSignedIn, repository.retryUpload(mine, prepared))
  }

  @Test
  fun aSlowUpload_writesNothingUntilItsGateOpens() =
      runTest(UnconfinedTestDispatcher()) {
        val gate = CompletableDeferred<Unit>()
        repository.uploadGate = gate

        val result = async { repository.upload("e1", prepared) }
        assertNull(repository.photoOf("e1", "u1_0"))
        gate.complete(Unit)

        assertEquals(UploadPhotoResult.Uploaded("u1_0"), result.await())
      }

  // -- the album --

  @Test
  fun observePhotos_showsTheAlbumAsAlbumOfDoes_andFollowsChanges() =
      runTest(UnconfinedTestDispatcher()) {
        val emitted = mutableListOf<AlbumPhotos>()
        val collection = async { repository.observePhotos("e1").toList(emitted) }

        repository.seedPhoto(othersPhoto("u2_0"))
        repository.seedPhoto(othersPhoto("u3_0", PhotoStatus.UPLOADING))
        repository.seedPhoto(othersPhoto("u2_1", eventId = "e2"))
        collection.cancel()

        assertEquals(AlbumPhotos.Photos(emptyList(), fromCache = false), emitted.first())
        val last = emitted.last() as AlbumPhotos.Photos
        // Someone else's pending photo and another event's photo are not shown.
        assertEquals(listOf("u2_0"), last.photos.map { it.id })
      }

  @Test
  fun observePhotos_hidesExpiredPhotos_andReportsTheCache() = runTest {
    repository.seedPhoto(othersPhoto("u2_0").copy(expiresAt = now))
    repository.fromCache = true

    assertEquals(
        AlbumPhotos.Photos(emptyList(), fromCache = true),
        repository.observePhotos("e1").first(),
    )
  }

  @Test
  fun observePhotos_isNotAllowed_signedOutForABlankIdOrWhenRefused() = runTest {
    assertEquals(AlbumPhotos.NotAllowed, repository.observePhotos(" ").first())
    repository.observeFailure = true
    assertEquals(listOf(AlbumPhotos.NotAllowed), repository.observePhotos("e1").toList())
    repository.observeFailure = false
    repository.currentUid = null
    assertEquals(listOf(AlbumPhotos.NotAllowed), repository.observePhotos("e1").toList())
  }

  @Test
  fun observePhotos_isAnError_whenTheReadFails() = runTest {
    repository.observeError = true

    assertEquals(listOf(AlbumPhotos.Error), repository.observePhotos("e1").toList())
  }

  // -- reading files --

  @Test
  fun readingAPhoto_returnsItsThumbnailOrFullFile() = runTest {
    repository.upload("e1", prepared)
    val photo = repository.photoOf("e1", "u1_0")!!

    assertArrayEquals(
        prepared.thumbnail,
        (repository.readThumbnail(photo) as PhotoBytesResult.Bytes).bytes,
    )
    assertArrayEquals(
        prepared.full,
        (repository.readFullPhoto(photo) as PhotoBytesResult.Bytes).bytes,
    )
    assertEquals(2, repository.reads)
  }

  @Test
  fun readingAPhotoWithoutFiles_isNotFound_andAFailureIsReturned() = runTest {
    val pending = othersPhoto("u2_0", PhotoStatus.UPLOADING)
    repository.seedPhoto(pending)

    assertEquals(PhotoBytesResult.NotFound, repository.readThumbnail(pending))
    repository.readFailure = PhotoBytesResult.NotAllowed
    assertEquals(PhotoBytesResult.NotAllowed, repository.readFullPhoto(pending))
    assertEquals(1, repository.reads)
  }

  // -- deleting --

  @Test
  fun delete_removesTheOwnPhotoAndItsFiles_andAGonePhotoIsAlreadyDeleted() = runTest {
    repository.upload("e1", prepared)
    val photo = repository.photoOf("e1", "u1_0")!!

    assertEquals(DeletePhotoResult.Deleted, repository.delete(photo))
    assertNull(repository.photoOf("e1", "u1_0"))
    assertNull(repository.filesOf("e1", "u1_0"))
    assertEquals(DeletePhotoResult.Deleted, repository.delete(photo))
  }

  @Test
  fun delete_refusesSomeoneElsesPhoto_signedOut_andOnFailure() = runTest {
    val others = othersPhoto("u2_0")
    repository.seedPhoto(others, prepared)

    assertEquals(DeletePhotoResult.NotAllowed, repository.delete(others))
    // Refused before it is looked for, like the real repository: even once gone.
    assertEquals(DeletePhotoResult.NotAllowed, repository.delete(othersPhoto("u2_5")))
    repository.deleteFailure = DeletePhotoResult.NetworkError
    repository.currentUid = "u2"
    assertEquals(DeletePhotoResult.NetworkError, repository.delete(others))
    repository.currentUid = null
    assertEquals(DeletePhotoResult.NotSignedIn, repository.delete(others))
    assertFalse(repository.photoOf("e1", "u2_0") == null)
  }
}
