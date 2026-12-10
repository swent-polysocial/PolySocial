// Contributors: Claude (Opus 5.5, Anthropic) (the tests of the queue of photos being added, #388;
// Retry after a lost create answer, after Lucas's review; the account switch and the finish in two
// albums, after Lucas's #637 review); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.FakeAuthSessionSource
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PhotoUploadsTest {
  private val repository = FakePhotoRepository(currentUid = "u1")
  private val preparer = FakePhotoPreparer()
  private val auth = FakeAuthRepository(AuthUser("u1", "u1@epfl.ch", isEmailVerified = true))
  private val sessions = FakeAuthSessionSource("u1")
  private val first: Uri = Uri.parse("content://media/1")
  private val second: Uri = Uri.parse("content://media/2")

  private fun TestScope.uploads() =
      PhotoUploads(repository, preparer, auth, sessions, backgroundScope)

  /** The photos that couldn't be added, as [PhotoUploads.notAdded] reports them from now on. */
  private fun TestScope.notAddedOf(uploads: PhotoUploads): List<PhotosNotAdded> {
    val seen = mutableListOf<PhotosNotAdded>()
    backgroundScope.launch { uploads.notAdded.toList(seen) }
    runCurrent()
    return seen
  }

  @Test
  fun pickedPhotos_areUploadedInTheOrderPicked_intoTheFirstFreeSlots_thenForgotten() = runTest {
    val uploads = uploads()

    uploads.add("e1", listOf(first, second))
    runCurrent()

    assertEquals(listOf(first, second), preparer.prepared)
    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_0")?.status)
    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_1")?.status)
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun everyPickedPhoto_showsAtOnce_andTheyUploadOneAtATime() = runTest {
    val uploads = uploads()
    repository.uploadGate = CompletableDeferred()

    uploads.add("e1", listOf(first, second))
    runCurrent()

    val waiting = uploads.uploads.value
    assertEquals(2, waiting.size)
    assertTrue(waiting.all { it.eventId == "e1" && it.uploaderId == "u1" && !it.failed })
    assertTrue(waiting.all { it.progress == 0f && it.pending == null })
    // The second photo isn't even prepared while the first one uploads.
    assertEquals(listOf(first), preparer.prepared)

    repository.uploadGate!!.complete(Unit)
    runCurrent()
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun aSecondPick_waitsForTheFirst_soSlotsAreTakenInOrder() = runTest {
    val uploads = uploads()
    repository.uploadGate = CompletableDeferred()

    uploads.add("e1", listOf(first))
    uploads.add("e1", listOf(second))
    runCurrent()

    assertEquals(2, uploads.uploads.value.size)
    assertEquals(listOf(first), preparer.prepared)
    repository.uploadGate!!.complete(Unit)
    runCurrent()
    assertEquals(listOf(first, second), preparer.prepared)
  }

  @Test
  fun finishingTheSamePhotoTwice_whileTheFirstRuns_startsOnlyOne() = runTest {
    val uploads = uploads()
    val left = Photo("e1", "u1_3", "u1", "up3", PhotoStatus.UPLOADING, null, Instant.MAX)
    repository.seedPhoto(left)
    repository.uploadGate = CompletableDeferred()

    uploads.finish(left, first)
    runCurrent()
    uploads.finish(left, second)
    runCurrent()

    assertEquals(1, uploads.uploads.value.size)
    repository.uploadGate!!.complete(Unit)
    runCurrent()
    assertEquals(listOf(first), preparer.prepared)
  }

  @Test
  fun finishingTheFirstSlot_ofTwoAlbums_whileTheFirstRuns_finishesBoth() = runTest {
    val uploads = uploads()
    // The same upload ID too, so only the event tells them apart.
    val inA = Photo("eA", "u1_0", "u1", "up0", PhotoStatus.UPLOADING, null, Instant.MAX)
    val inB = inA.copy(eventId = "eB")
    repository.seedPhoto(inA)
    repository.seedPhoto(inB)
    repository.uploadGate = CompletableDeferred()

    uploads.finish(inA, first)
    runCurrent()
    uploads.finish(inB, second)
    runCurrent()

    assertEquals(listOf(inA, inB), uploads.uploads.value.map { it.pending })
    repository.uploadGate!!.complete(Unit)
    runCurrent()
    assertEquals(listOf(first, second), preparer.prepared)
    assertEquals(PhotoStatus.READY, repository.photoOf("eA", "u1_0")?.status)
    assertEquals(PhotoStatus.READY, repository.photoOf("eB", "u1_0")?.status)
  }

  @Test
  fun finishingASlotUsedAgain_whileItsOldUploadRuns_isntTakenForTheOldOne() = runTest {
    val uploads = uploads()
    val old = Photo("e1", "u1_0", "u1", "old", PhotoStatus.UPLOADING, null, Instant.MAX)
    repository.uploadGate = CompletableDeferred()

    uploads.finish(old, first)
    runCurrent()
    uploads.finish(old.copy(uploadId = "new"), second)
    runCurrent()

    assertEquals(listOf("old", "new"), uploads.uploads.value.map { it.pending?.uploadId })
  }

  @Test
  fun aQueuedPhoto_isNeverSentUnderTheNextAccount_norReportedToIt() = runTest {
    val uploads = uploads()
    val notAdded = notAddedOf(uploads)
    repository.uploadGate = CompletableDeferred()
    uploads.add("e1", listOf(first, second))
    runCurrent()

    switchTo("u2")
    repository.uploadGate!!.complete(Unit)
    runCurrent()

    assertEquals(listOf(first), preparer.prepared)
    assertNull(repository.photoOf("e1", "u2_0"))
    assertNull(repository.photoOf("e1", "u2_1"))
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    assertEquals(emptyList<PhotosNotAdded>(), notAdded)
  }

  @Test
  fun aPhotoWhoseTurnComesUnderAnotherAccount_isForgotten_evenBeforeTheSwitchIsReported() =
      runTest {
        val uploads = uploads()
        val notAdded = notAddedOf(uploads)
        repository.uploadGate = CompletableDeferred()
        uploads.add("e1", listOf(first, second))
        runCurrent()

        // Signed in to u2, but the session source hasn't said so yet.
        auth.user = AuthUser("u2", "u2@epfl.ch", isEmailVerified = true)
        repository.currentUid = "u2"
        repository.uploadGate!!.complete(Unit)
        runCurrent()

        assertEquals(listOf(first), preparer.prepared)
        assertNull(repository.photoOf("e1", "u2_0"))
        assertNull(repository.photoOf("e1", "u2_1"))
        assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
        assertEquals(emptyList<PhotosNotAdded>(), notAdded)
      }

  @Test
  fun aPhotoBeingPrepared_whenAnotherAccountSignsIn_isntSentUnderIt() = runTest {
    val gate = CompletableDeferred<Unit>()
    val slow =
        object : PhotoPreparer {
          override suspend fun prepare(uri: Uri): PreparePhotoResult {
            gate.await()
            return preparer.prepare(uri)
          }
        }
    val uploads = PhotoUploads(repository, slow, auth, sessions, backgroundScope)
    uploads.add("e1", listOf(first))
    runCurrent()

    // Signed in to u2 while the photo is prepared, before the session source says so.
    auth.user = AuthUser("u2", "u2@epfl.ch", isEmailVerified = true)
    repository.currentUid = "u2"
    gate.complete(Unit)
    runCurrent()

    assertNull(repository.photoOf("e1", "u2_0"))
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun aPhotoRefusedAfterTheSwitch_isntReportedToTheNextAccount() = runTest {
    val gate = CompletableDeferred<Unit>()
    val refusing =
        object : PhotoRepository by repository {
          override suspend fun upload(
              eventId: String,
              photo: PreparedPhoto,
              resumeUploadId: String?,
              onStart: (uploadId: String) -> Unit,
              onCreated: (Photo) -> Unit,
              onProgress: (Float) -> Unit,
          ): UploadPhotoResult {
            // Started for u1; the rules refuse it once u2's token is in use.
            gate.await()
            return UploadPhotoResult.NotAllowed
          }
        }
    val uploads = PhotoUploads(refusing, preparer, auth, sessions, backgroundScope)
    val notAdded = notAddedOf(uploads)
    uploads.add("e1", listOf(first))
    runCurrent()

    switchTo("u2")
    runCurrent()
    gate.complete(Unit)
    runCurrent()

    assertEquals(emptyList<PhotosNotAdded>(), notAdded)
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun aPictureKeptForRetry_isForgottenOnLogout_andNotSentWhenTheAccountComesBack() = runTest {
    val uploads = uploads()
    repository.failAfterDocument = true
    uploads.add("e1", listOf(first))
    runCurrent()
    val failed = uploads.uploads.value.single()

    sessions.uid = null
    runCurrent()
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)

    sessions.uid = "u1"
    repository.failAfterDocument = false
    uploads.retry(failed.id)
    runCurrent()
    assertEquals(PhotoStatus.UPLOADING, repository.photoOf("e1", "u1_0")?.status)
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun anotherAccount_cantRetryOrFinishThePhotosOfTheFirst() = runTest {
    val uploads = uploads()
    repository.failAfterDocument = true
    uploads.add("e1", listOf(first))
    runCurrent()
    val failed = uploads.uploads.value.single()
    repository.failAfterDocument = false
    // Signed in to u2 before the session source said so.
    auth.user = AuthUser("u2", "u2@epfl.ch", isEmailVerified = true)
    repository.currentUid = "u2"

    uploads.retry(failed.id)
    uploads.finish(failed.pending!!, second)
    runCurrent()

    assertEquals(listOf(first), preparer.prepared)
    assertEquals(listOf(failed), uploads.uploads.value)
  }

  @Test
  fun aLostConnection_keepsThePhotoWithItsDocument_andRetryFinishesThatSlot() = runTest {
    val uploads = uploads()
    repository.failAfterDocument = true

    uploads.add("e1", listOf(first))
    runCurrent()

    val failed = uploads.uploads.value.single()
    assertTrue(failed.failed)
    assertEquals(repository.photoOf("e1", "u1_0"), failed.pending)

    repository.failAfterDocument = false
    uploads.retry(failed.id)
    runCurrent()

    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_0")?.status)
    assertEquals(failed.pending?.uploadId, repository.photoOf("e1", "u1_0")?.uploadId)
    assertNull(repository.photoOf("e1", "u1_1"))
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    // Retry reused the picture kept on this phone: it wasn't prepared again.
    assertEquals(listOf(first), preparer.prepared)
  }

  @Test
  fun aCreateWhoseAnswerIsLost_isFinishedByRetry_inItsOwnSlot_neverASecond() = runTest {
    val uploads = uploads()
    repository.loseCreateAnswer = true

    uploads.add("e1", listOf(first))
    runCurrent()
    val failed = uploads.uploads.value.single()
    assertTrue(failed.failed)
    assertNull(failed.pending)
    val lost = repository.photoOf("e1", "u1_0")!!
    assertEquals(lost.uploadId, failed.uploadId)

    repository.loseCreateAnswer = false
    uploads.retry(failed.id)
    runCurrent()

    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_0")?.status)
    assertEquals(lost.uploadId, repository.photoOf("e1", "u1_0")?.uploadId)
    assertNull(repository.photoOf("e1", "u1_1"))
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun aFailureBeforeTheDocument_keepsThePhoto_andRetryAddsIt() = runTest {
    val uploads = uploads()
    repository.uploadFailure = UploadPhotoResult.NetworkError

    uploads.add("e1", listOf(first))
    runCurrent()
    val failed = uploads.uploads.value.single()
    assertTrue(failed.failed)
    assertNull(failed.pending)

    repository.uploadFailure = null
    uploads.retry(failed.id)
    runCurrent()

    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_0")?.status)
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun aRetryThatFailsAgain_staysFailed_andAnUnknownOrRunningUploadIsntRetried() = runTest {
    val uploads = uploads()
    repository.uploadFailure = UploadPhotoResult.UnexpectedError
    uploads.add("e1", listOf(first))
    runCurrent()
    val failed = uploads.uploads.value.single()

    uploads.retry(failed.id)
    runCurrent()
    assertTrue(uploads.uploads.value.single().failed)

    repository.uploadFailure = null
    uploads.retry(failed.id + 1)
    runCurrent()
    assertTrue(uploads.uploads.value.single().failed)
    assertNull(repository.photoOf("e1", "u1_0"))
  }

  @Test
  fun aPickedFileThatCantBePrepared_isDropped_andCounted() = runTest {
    val uploads = uploads()
    val notAdded = notAddedOf(uploads)
    preparer.result = PreparePhotoResult.Unreadable

    uploads.add("e1", listOf(first, second))
    runCurrent()

    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    assertEquals(listOf(PhotosNotAdded("e1", 2)), notAdded)
    assertNull(repository.photoOf("e1", "u1_0"))
  }

  @Test
  fun photosTheRulesRefuse_areDropped_andCounted_butNotTheOnesAdded() = runTest {
    val uploads = uploads()
    val notAdded = notAddedOf(uploads)
    repeat(MAX_PHOTOS_PER_STUDENT - 1) { slot ->
      repository.seedPhoto(
          Photo(
              "e1",
              photoId("u1", slot),
              "u1",
              "up$slot",
              PhotoStatus.READY,
              Instant.EPOCH,
              Instant.MAX,
          )
      )
    }

    uploads.add("e1", listOf(first, second))
    runCurrent()

    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_9")?.status)
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    assertEquals(listOf(PhotosNotAdded("e1", 1)), notAdded)
  }

  @Test
  fun anExceptionWhilePreparing_keepsThePhotoForRetry_insteadOfCrashing() = runTest {
    val throwing =
        object : PhotoPreparer {
          override suspend fun prepare(uri: Uri): PreparePhotoResult =
              throw IllegalStateException("decoder")
        }
    val uploads = PhotoUploads(repository, throwing, auth, sessions, backgroundScope)

    uploads.add("e1", listOf(first))
    runCurrent()

    assertTrue(uploads.uploads.value.single().failed)
  }

  @Test
  fun anUploadWhoseTaskIsCancelled_isKeptForRetry_andTheNextPhotoStillGoes() = runTest {
    var cancelOnce = true
    val cancelling =
        object : PhotoRepository by repository {
          override suspend fun upload(
              eventId: String,
              photo: PreparedPhoto,
              resumeUploadId: String?,
              onStart: (uploadId: String) -> Unit,
              onCreated: (Photo) -> Unit,
              onProgress: (Float) -> Unit,
          ): UploadPhotoResult {
            if (cancelOnce) {
              cancelOnce = false
              // A Firebase task cancelled while the app runs, not the queue being stopped.
              throw CancellationException("The upload's task was cancelled")
            }
            return repository.upload(eventId, photo, resumeUploadId, onStart, onCreated, onProgress)
          }
        }
    val uploads = PhotoUploads(cancelling, preparer, auth, sessions, backgroundScope)

    uploads.add("e1", listOf(first, second))
    runCurrent()

    // Never stuck sending: the first waits for Retry, and the second was added.
    assertTrue(uploads.uploads.value.single().failed)
    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_0")?.status)
    uploads.retry(uploads.uploads.value.single().id)
    runCurrent()
    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_1")?.status)
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun aPhotoRefusedOnceAddingCloses_isDropped_andCounted() = runTest {
    val uploads = uploads()
    val notAdded = notAddedOf(uploads)
    repository.uploadFailure = UploadPhotoResult.NotAllowed

    uploads.add("e1", listOf(first))
    runCurrent()

    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    assertEquals(listOf(PhotosNotAdded("e1", 1)), notAdded)
  }

  @Test
  fun aPhotoForAnEventDeletedMeanwhile_isForgotten_withoutANotice() = runTest {
    val uploads = uploads()
    val notAdded = notAddedOf(uploads)
    repository.uploadFailure = UploadPhotoResult.NotFound

    uploads.add("e1", listOf(first))
    runCurrent()

    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    assertEquals(emptyList<PhotosNotAdded>(), notAdded)
  }

  @Test
  fun finish_completesALeftUploadingPhoto_inItsOwnSlot_withThePhotoPickedAgain() = runTest {
    val uploads = uploads()
    val left = Photo("e1", "u1_3", "u1", "up3", PhotoStatus.UPLOADING, null, Instant.MAX)
    repository.seedPhoto(left)

    uploads.finish(left, second)
    runCurrent()

    assertEquals(listOf(second), preparer.prepared)
    assertEquals(PhotoStatus.READY, repository.photoOf("e1", "u1_3")?.status)
    assertNull(repository.photoOf("e1", "u1_0"))
    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
  }

  @Test
  fun finish_withAFileThatCantBePrepared_changesNothing_andIsCounted() = runTest {
    val uploads = uploads()
    val notAdded = notAddedOf(uploads)
    val left = Photo("e1", "u1_3", "u1", "up3", PhotoStatus.UPLOADING, null, Instant.MAX)
    repository.seedPhoto(left)
    preparer.result = PreparePhotoResult.TooLarge

    uploads.finish(left, second)
    runCurrent()

    assertEquals(PhotoStatus.UPLOADING, repository.photoOf("e1", "u1_3")?.status)
    assertEquals(listOf(PhotosNotAdded("e1", 1)), notAdded)
  }

  /** A sign-out, then a sign-in to [uid], reported by the session source. */
  private fun TestScope.switchTo(uid: String) {
    auth.user = null
    sessions.uid = null
    runCurrent()
    auth.user = AuthUser(uid, "$uid@epfl.ch", isEmailVerified = true)
    repository.currentUid = uid
    sessions.uid = uid
  }

  @Test
  fun signedOut_nothingIsAdded() = runTest {
    auth.user = null
    val uploads = uploads()

    uploads.add("e1", listOf(first))
    runCurrent()

    assertEquals(emptyList<LocalUpload>(), uploads.uploads.value)
    assertEquals(emptyList<Uri>(), preparer.prepared)
  }
}
