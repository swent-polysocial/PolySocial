// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (the album repository's unit tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (upload reports its pending photo, #388); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseException
import com.google.firebase.Timestamp
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.EventListener
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code.ABORTED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QueryDocumentSnapshot
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.google.firebase.storage.UploadTask
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.event.toFirestoreMap
import com.polysocial.model.event.validEvent
import com.polysocial.model.network.snapshotNetworkMonitor
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Unit tests of [FirestorePhotoRepository] with a mocked Firestore and Storage: the order of its
 * checks and writes, and how each failure is classified. The emulator tests run it against the
 * rules.
 */
@RunWith(AndroidJUnit4::class)
class FirestorePhotoRepositoryTest {
  private val now = Instant.parse("2026-12-02T18:00:00Z")
  private val start = Instant.parse("2026-12-02T17:50:00.123456Z")
  private val event = validEvent(startTime = start, endTime = start + Duration.ofHours(1))
  private val expiresAt = checkInWindow(event).expiresAt
  private val uploadId = "AbCdEfGhIjKlMnOpQr_-09"
  private val prepared = PreparedPhoto(byteArrayOf(1, 2, 3), byteArrayOf(4))

  private val db = mockk<FirebaseFirestore>()
  private val eventDocument = mockk<DocumentReference>()
  private val photos = mockk<CollectionReference>()
  private val ownQuery = mockk<Query>()
  private val readyQuery = mockk<Query>()
  private val transaction = mockk<Transaction>()
  private val documents = mutableMapOf<String, DocumentReference>()

  private val storage = mockk<FirebaseStorage>()
  private val root = mockk<StorageReference>()
  private val files = mutableMapOf<String, StorageReference>()

  /** The paths uploaded, in order. */
  private val uploads = mutableListOf<String>()

  /** What each path was uploaded with: its bytes and its content type. */
  private val uploaded = mutableMapOf<String, Pair<ByteArray, String?>>()

  /** What the next uploads fail with, in order: null succeeds. */
  private val uploadFailures = ArrayDeque<Exception?>()

  /** How the next transactions' commits end, in order: null commits, an exception fails it. */
  private val commits = ArrayDeque<Exception?>()

  /**
   * What the next reads of the student's own photos answer, in order, the last one repeating; when
   * empty, they answer the documents on [server].
   */
  private val ownAnswers = ArrayDeque<Task<QuerySnapshot>>()

  /** The photo documents on the server, by ID, which transactions read and write. */
  private val server = mutableMapOf<String, Map<String, Any?>>()

  /** The writes of the transaction attempt running, applied only if it commits. */
  private val pendingWrites = mutableListOf<() -> Unit>()

  /** Whether the attempt running wrote what the rules refuse: a set over an existing document. */
  private var refusedWrite = false

  /**
   * Which transactions (1 for the first one run) lose their answer: the attempt is applied on the
   * server, then the SDK retries it, as it does after `UNAVAILABLE`, and the caller gets the
   * retry's outcome.
   */
  private val lostAnswersOn = mutableSetOf<Int>()

  /**
   * Which transactions (1 for the first one run) commit on the server, but whose answer then fails
   * with the given exception, as a commit whose response times out.
   */
  private val failAfterCommitOn = mutableMapOf<Int, Exception>()

  /** When true, the next uploads never finish, like a transfer still running. */
  private var uploadsHang = false

  /** The upload tasks that never finish, in order. */
  private val hangingUploads = mutableListOf<UploadTask>()

  /** How many transactions have run. */
  private var transactionsRun = 0

  private val auth = FakeAuthRepository(AuthUser("u1", "u1@epfl.ch", true))
  private var online = true
  private val network = snapshotNetworkMonitor { online }
  private val clock = Clock.fixed(now, ZoneOffset.UTC)

  private val repository = FirestorePhotoRepository({ db }, { storage }, auth, network, clock)

  private fun failed(code: FirebaseFirestoreException.Code) =
      FirebaseFirestoreException("failed", code)

  private fun stored(
      id: String,
      status: String = "ready",
      uploader: String = id.substringBeforeLast('_'),
      upload: String = uploadId,
      expires: Instant = expiresAt,
  ) =
      mockk<QueryDocumentSnapshot>().also {
        every { it.id } returns id
        every { it.data } returns
            mapOf(
                "uploaderId" to uploader,
                "uploadId" to upload,
                "createdAt" to Timestamp(now.epochSecond - 60, 0),
                "status" to status,
                "expiresAt" to Timestamp(expires.epochSecond, expires.nano),
            )
      }

  private fun answer(vararg docs: QueryDocumentSnapshot, fromCache: Boolean = false) =
      mockk<QuerySnapshot>().also {
        every { it.documents } returns docs.toList()
        every { it.metadata } returns
            mockk<SnapshotMetadata>().also { m -> every { m.isFromCache } returns fromCache }
      }

  /** Stores [docs] on the server as the student's own photo documents. */
  private fun ownPhotosAre(vararg docs: QueryDocumentSnapshot) {
    ownAnswers.clear()
    server.clear()
    docs.forEach { server[it.id] = it.data }
  }

  private fun idOf(document: DocumentReference) =
      documents.entries.first { it.value === document }.key

  /** The server's documents as the own-photos query answers them. */
  private fun serverAnswer() =
      answer(
          *server
              .map { (id, data) ->
                mockk<QueryDocumentSnapshot>().also {
                  every { it.id } returns id
                  every { it.data } returns data
                }
              }
              .toTypedArray()
      )

  /** One transaction attempt: its writes apply only if it commits. */
  private fun attempt(function: Transaction.Function<Any>): Task<Any> {
    pendingWrites.clear()
    refusedWrite = false
    return try {
      val result = function.apply(transaction)
      val failure =
          commits.removeFirstOrNull() ?: if (refusedWrite) failed(PERMISSION_DENIED) else null
      if (failure != null) Tasks.forException(failure)
      else {
        pendingWrites.forEach { it() }
        Tasks.forResult(result)
      }
    } catch (e: FirebaseFirestoreException) {
      // A read that fails fails the transaction, like the SDK's.
      Tasks.forException(e)
    }
  }

  @Before
  fun stubFirebase() {
    val events = mockk<CollectionReference>()
    every { db.collection(EVENTS_COLLECTION) } returns events
    every { events.document("e1") } returns eventDocument
    every { eventDocument.collection(PHOTOS_COLLECTION) } returns photos
    every { photos.document(any()) } answers { documents.getOrPut(firstArg()) { mockk() } }
    every { photos.whereEqualTo("uploaderId", "u1") } returns ownQuery
    every { photos.whereEqualTo("status", "ready") } returns readyQuery
    every { ownQuery.get(Source.SERVER) } answers
        {
          when {
            ownAnswers.isEmpty() -> Tasks.forResult(serverAnswer())
            ownAnswers.size > 1 -> ownAnswers.removeFirst()
            else -> ownAnswers.first()
          }
        }
    eventIs(event.toFirestoreMap())
    every { db.runTransaction(any<Transaction.Function<Any>>()) } answers
        {
          val function = firstArg<Transaction.Function<Any>>()
          val run = ++transactionsRun
          if (run in lostAnswersOn) attempt(function)
          val answer = attempt(function)
          failAfterCommitOn[run]?.let { Tasks.forException(it) } ?: answer
        }
    // The rules refuse reading a missing photo document.
    every { transaction.get(any()) } answers
        {
          val data = server[idOf(firstArg())] ?: throw failed(PERMISSION_DENIED)
          mockk<DocumentSnapshot>().also { every { it.data } returns data }
        }
    every { transaction.set(any(), any<Map<String, Any>>()) } answers
        {
          val id = idOf(firstArg())
          val data = secondArg<Map<String, Any?>>()
          // An existing document makes the set an update, which the rules refuse for a new photo.
          if (id in server) refusedWrite = true else pendingWrites += { server[id] = data }
          transaction
        }
    every { transaction.update(any<DocumentReference>(), any<String>(), any()) } answers
        {
          val id = idOf(firstArg())
          val field = secondArg<String>()
          val value = thirdArg<Any?>()
          // The rules let the uploader change only `uploading` to `ready`.
          if (server[id]?.get("status") != "uploading") refusedWrite = true
          else pendingWrites += { server[id] = server.getValue(id) + (field to value) }
          transaction
        }
    every { transaction.delete(any()) } answers
        {
          val id = idOf(firstArg())
          pendingWrites += { server.remove(id) }
          transaction
        }

    every { storage.reference } returns root
    every { root.child(any()) } answers
        {
          val path = firstArg<String>()
          files.getOrPut(path) {
            mockk<StorageReference>().also { ref ->
              every { ref.putBytes(any(), any()) } answers
                  {
                    uploads += path
                    uploaded[path] =
                        firstArg<ByteArray>() to secondArg<StorageMetadata>().contentType
                    if (uploadsHang) runningUpload().also { hangingUploads += it }
                    else
                        finishedUpload(
                            firstArg<ByteArray>().size,
                            uploadFailures.removeFirstOrNull(),
                        )
                  }
            }
          }
        }
  }

  private fun eventIs(data: Map<String, Any?>?) {
    val snapshot = mockk<DocumentSnapshot>()
    every { snapshot.exists() } returns (data != null)
    every { snapshot.data } returns data
    every { eventDocument.get(Source.SERVER) } returns Tasks.forResult(snapshot)
  }

  private fun noWrite() {
    verify(exactly = 0) { db.runTransaction(any<Transaction.Function<Any>>()) }
    assertTrue(uploads.isEmpty())
  }

  // -- upload --

  @Test
  fun upload_writesTheDocument_thenTheThumbnail_thenTheFullPhoto_thenReady() = runTest {
    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.upload("e1", prepared))

    val data = server.getValue("u1_0")
    assertEquals("u1", data["uploaderId"])
    assertEquals("ready", data["status"])
    assertEquals(Timestamp(expiresAt.epochSecond, expiresAt.nano), data["expiresAt"])
    val id = data["uploadId"] as String
    assertEquals(
        listOf("albums/e1/u1_0/$id/thumb.jpg", "albums/e1/u1_0/$id/full.jpg"),
        uploads.toList(),
    )
    val document = documents.getValue("u1_0")
    verifyOrder {
      transaction.set(document, any())
      transaction.update(document, "status", "ready")
    }
  }

  /** 100 bytes of thumbnail and 300 of full photo, so each half-file step is a round fraction. */
  private val sized = PreparedPhoto(ByteArray(300), ByteArray(100))

  @Test
  fun upload_reportsItsProgress_fromTheDocumentAcrossBothFiles() = runTest {
    val progress = mutableListOf<Float>()

    assertEquals(
        UploadPhotoResult.Uploaded("u1_0"),
        repository.upload("e1", sized) { progress += it },
    )

    // 0 once the document is written, then the thumbnail's 100 bytes and the full photo's 300.
    assertEquals(listOf(0f, 0.125f, 0.25f, 0.625f, 1f), progress)
  }

  @Test
  fun upload_whoseFullPhotoFails_neverReportsOne_andARefusalReportsNothing() = runTest {
    val progress = mutableListOf<Float>()
    uploadFailures.addLast(null)
    uploadFailures.addLast(storageError(-2))

    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", sized) { progress += it })
    assertEquals(listOf(0f, 0.125f, 0.25f, 0.625f), progress)

    progress.clear()
    online = false
    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", sized) { progress += it })
    assertEquals(emptyList<Float>(), progress)
  }

  @Test
  fun upload_reportsItsPendingPhoto_onceItsDocumentIsWritten_soRetryFinishesThatPhoto() = runTest {
    val created = mutableListOf<Photo>()
    uploadFailures.addLast(null)
    uploadFailures.addLast(storageError(-2))

    assertEquals(
        UploadPhotoResult.NetworkError,
        repository.upload("e1", sized, onCreated = { created += it }),
    )

    val uploadId = server.getValue("u1_0")["uploadId"] as String
    assertEquals(
        listOf(Photo("e1", "u1_0", "u1", uploadId, PhotoStatus.UPLOADING, null, expiresAt)),
        created,
    )
    // The server's copy, with its time: this mock keeps the write's server-timestamp placeholder.
    ownPhotosAre(stored("u1_0", status = "uploading", upload = uploadId))
    assertEquals(
        UploadPhotoResult.Uploaded("u1_0"),
        repository.retryUpload(created.single(), sized),
    )
    assertEquals("ready", server.getValue("u1_0")["status"])
    assertEquals(setOf("u1_0"), server.keys)
  }

  @Test
  fun upload_reportsNoPendingPhoto_whenNothingIsWritten() = runTest {
    val created = mutableListOf<Photo>()
    commits.addLast(failed(PERMISSION_DENIED))
    assertEquals(
        UploadPhotoResult.NotAllowed,
        repository.upload("e1", prepared, onCreated = { created += it }),
    )

    online = false
    assertEquals(
        UploadPhotoResult.NetworkError,
        repository.upload("e1", prepared, onCreated = { created += it }),
    )

    assertEquals(emptyList<Photo>(), created)
  }

  @Test
  fun upload_reportsOnlyThePhotoItWrote_whenAnotherPhoneTookItsFirstSlot() = runTest {
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forResult(answer()))
    ownAnswers.addLast(Tasks.forResult(answer(stored("u1_0", status = "uploading"))))
    commits.addLast(failed(PERMISSION_DENIED))
    val created = mutableListOf<String>()

    repository.upload("e1", prepared, onCreated = { created += it.id })

    assertEquals(listOf("u1_1"), created)
  }

  @Test
  fun upload_whoseCreateAnswerIsLost_goesOnWithTheSamePhoto_neverAddingItTwice() = runTest {
    // The create was applied, its answer lost; the SDK's retry is refused over the document.
    lostAnswersOn += 1

    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.upload("e1", prepared))

    assertEquals(setOf("u1_0"), server.keys)
    assertEquals("ready", server.getValue("u1_0")["status"])
  }

  @Test
  fun upload_whoseReadyAnswerIsLost_isUploaded() = runTest {
    // The second transaction marks it ready; its retry finds it ready already.
    lostAnswersOn += 2

    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.upload("e1", prepared))
    assertEquals("ready", server.getValue("u1_0")["status"])
  }

  @Test
  fun upload_whoseCreateCommitsButTimesOut_goesOnWithItsOwnDocument_neverASecondSlot() = runTest {
    for (code in listOf(DEADLINE_EXCEEDED, UNAVAILABLE)) {
      ownPhotosAre()
      uploads.clear()
      transactionsRun = 0
      failAfterCommitOn[1] = failed(code)

      assertEquals(code.name, UploadPhotoResult.Uploaded("u1_0"), repository.upload("e1", prepared))

      assertEquals(code.name, setOf("u1_0"), server.keys)
      assertEquals("ready", server.getValue("u1_0")["status"])
      val id = server.getValue("u1_0")["uploadId"] as String
      assertEquals(listOf("albums/e1/u1_0/$id/thumb.jpg", "albums/e1/u1_0/$id/full.jpg"), uploads)
    }
  }

  @Test
  fun upload_whoseCreateIsUnconfirmed_resumesThatDocumentOnRetry_neverASecondSlot() = runTest {
    // The create commits, but its answer and the server read that would confirm it both fail.
    failAfterCommitOn[1] = failed(UNAVAILABLE)
    ownAnswers.addLast(Tasks.forResult(answer()))
    ownAnswers.addLast(Tasks.forException(failed(UNAVAILABLE)))
    val started = mutableListOf<String>()
    val created = mutableListOf<Photo>()

    assertEquals(
        UploadPhotoResult.NetworkError,
        repository.upload(
            "e1",
            prepared,
            onStart = { started += it },
            onCreated = { created += it },
        ),
    )
    val first = started.single()
    assertEquals(first, server.getValue("u1_0")["uploadId"])
    assertEquals(emptyList<Photo>(), created)
    assertTrue(uploads.isEmpty())

    // Retry, with the connection back: the server's copy of that document is finished.
    ownAnswers.clear()
    started.clear()
    assertEquals(
        UploadPhotoResult.Uploaded("u1_0"),
        repository.upload(
            "e1",
            prepared,
            resumeUploadId = first,
            onStart = { started += it },
            onCreated = { created += it },
        ),
    )

    assertEquals(setOf("u1_0"), server.keys)
    assertEquals("ready", server.getValue("u1_0")["status"])
    assertEquals(
        listOf("albums/e1/u1_0/$first/thumb.jpg", "albums/e1/u1_0/$first/full.jpg"),
        uploads,
    )
    assertEquals(
        listOf(Photo("e1", "u1_0", "u1", first, PhotoStatus.UPLOADING, null, expiresAt)),
        created,
    )
    assertEquals(emptyList<String>(), started)
  }

  @Test
  fun upload_resumingAnUploadIdNoDocumentHolds_addsANewPhoto_withANewUploadId() = runTest {
    // u1_0 is another upload now (the unconfirmed one was deleted and replaced): it stays as it is.
    ownPhotosAre(stored("u1_0", status = "uploading", upload = "ZZZZZZZZZZZZZZZZZZZZZZ"))
    val started = mutableListOf<String>()

    assertEquals(
        UploadPhotoResult.Uploaded("u1_1"),
        repository.upload("e1", prepared, resumeUploadId = uploadId, onStart = { started += it }),
    )

    val fresh = started.single()
    assertNotEquals(uploadId, fresh)
    assertEquals(fresh, server.getValue("u1_1")["uploadId"])
    assertEquals("ZZZZZZZZZZZZZZZZZZZZZZ", server.getValue("u1_0")["uploadId"])
    assertEquals("uploading", server.getValue("u1_0")["status"])
  }

  @Test
  fun upload_resumingAReadyPhoto_isUploaded_withoutWritingAgain() = runTest {
    ownPhotosAre(stored("u1_0", status = "ready"))
    val started = mutableListOf<String>()
    val created = mutableListOf<Photo>()

    assertEquals(
        UploadPhotoResult.Uploaded("u1_0"),
        repository.upload(
            "e1",
            prepared,
            resumeUploadId = uploadId,
            onStart = { started += it },
            onCreated = { created += it },
        ),
    )

    assertEquals(0, transactionsRun)
    assertTrue(uploads.isEmpty())
    assertEquals(emptyList<String>(), started)
    assertEquals(emptyList<Photo>(), created)
  }

  @Test
  fun upload_reportsItsUploadId_beforeItsCreate_andNoneWhenRefusedBeforeAnything() = runTest {
    val started = mutableListOf<String>()
    online = false
    repository.upload("e1", prepared, onStart = { started += it })
    assertEquals(emptyList<String>(), started)

    online = true
    commits.addLast(failed(DEADLINE_EXCEEDED))
    assertEquals(
        UploadPhotoResult.NetworkError,
        repository.upload("e1", prepared, onStart = { started += it }),
    )
    // Reported although the create failed: a Retry then finds nothing under it and starts anew.
    assertEquals(1, started.size)
    assertTrue(server.isEmpty())
  }

  @Test
  fun upload_whoseCreateTimesOutWithoutCommitting_fails_withoutFiles() = runTest {
    commits.addLast(failed(DEADLINE_EXCEEDED))

    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", prepared))
    assertTrue(server.isEmpty())
    assertTrue(uploads.isEmpty())
  }

  @Test
  fun upload_whoseReadyCommitsButTimesOut_isUploaded() = runTest {
    failAfterCommitOn[2] = failed(DEADLINE_EXCEEDED)

    assertEquals(UploadPhotoResult.Uploaded("u1_0"), repository.upload("e1", prepared))
    assertEquals("ready", server.getValue("u1_0")["status"])
  }

  @Test
  fun upload_whoseReadyTimesOutWithoutCommitting_staysUploading_forARetry() = runTest {
    commits.addLast(null)
    commits.addLast(failed(DEADLINE_EXCEEDED))

    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", prepared))
    assertEquals("uploading", server.getValue("u1_0")["status"])
  }

  @Test
  fun cancellingTheCaller_cancelsTheFileTransfer_andStopsListeningToIt() = runTest {
    uploadsHang = true
    val progress = mutableListOf<Float>()
    val caller = launch { repository.upload("e1", sized) { progress += it } }
    runCurrent()
    val transfer = hangingUploads.single()

    caller.cancel()
    caller.join()

    verify { transfer.cancel() }
    verify { transfer.removeOnProgressListener(any()) }
    // Only the thumbnail started, and the photo stays `uploading`, for a Retry.
    assertEquals(1, uploads.size)
    assertEquals("uploading", server.getValue("u1_0")["status"])
    assertEquals(listOf(0f), progress)
  }

  @Test
  fun aPhotoDeletedOrReplacedWhileItsFilesUpload_isNotFound_andNothingIsMarkedReady() = runTest {
    // Replaced: the slot now holds another upload, which stays as it is.
    val replaced = pending.copy(id = "u1_4")
    ownAnswers.addLast(Tasks.forResult(answer(stored("u1_4", status = "uploading"))))
    server["u1_4"] = stored("u1_4", status = "uploading", upload = "ZZCdEfGhIjKlMnOpQr_-09").data
    assertEquals(UploadPhotoResult.NotFound, repository.retryUpload(replaced, prepared))
    assertEquals("uploading", server.getValue("u1_4")["status"])

    // Deleted: the rules refuse reading the missing document, and the server confirms it's gone.
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forResult(answer(stored("u1_3", status = "uploading"))))
    ownAnswers.addLast(Tasks.forResult(answer()))
    server.clear()
    assertEquals(UploadPhotoResult.NotFound, repository.retryUpload(pending, prepared))
    assertTrue(server.isEmpty())
  }

  @Test
  fun aReadyRefusedForAPhotoStillThere_isNotAllowed() = runTest {
    // Left the circle, or the adding window closed, while the files uploaded.
    commits.addLast(null)
    commits.addLast(failed(PERMISSION_DENIED))

    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("e1", prepared))
    assertEquals("uploading", server.getValue("u1_0")["status"])
  }

  @Test
  fun upload_refusesBeforeReadingAnything() = runTest {
    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("a/b", prepared))
    assertEquals(
        UploadPhotoResult.InvalidPhoto,
        repository.upload("e1", PreparedPhoto(ByteArray(0), ByteArray(1))),
    )
    online = false
    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", prepared))
    auth.user = null
    assertEquals(UploadPhotoResult.NotSignedIn, repository.upload("e1", prepared))

    verify(exactly = 0) { eventDocument.get(any<Source>()) }
    noWrite()
  }

  @Test
  fun upload_toAnEventTheRulesRefuse_orMissingOrMalformed_isNotAllowed() = runTest {
    every { eventDocument.get(Source.SERVER) } returns Tasks.forException(failed(PERMISSION_DENIED))
    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("e1", prepared))
    eventIs(null)
    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("e1", prepared))
    eventIs(mapOf("title" to 7))
    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("e1", prepared))
    noWrite()
  }

  @Test
  fun upload_withTenPhotos_isLimitReached() = runTest {
    ownPhotosAre(*(0..9).map { stored("u1_$it", status = "uploading") }.toTypedArray())

    assertEquals(UploadPhotoResult.LimitReached, repository.upload("e1", prepared))
    noWrite()
  }

  @Test
  fun upload_countsAMalformedDocumentsSlotAsTaken_soItNeverBlocksTheStudent() = runTest {
    // The rules refuse creating over an existing document, malformed or not.
    ownPhotosAre(stored("u1_0", status = "?"))

    assertEquals(UploadPhotoResult.Uploaded("u1_1"), repository.upload("e1", prepared))
  }

  @Test
  fun delete_ofAPhotoWhoseDocumentIsMalformed_stillDeletesIt() = runTest {
    ownPhotosAre(stored("u1_0", status = "?"))

    assertEquals(DeletePhotoResult.Deleted, repository.delete(mine))
    verify { transaction.delete(documents.getValue("u1_0")) }
  }

  @Test
  fun upload_whoseSlotAnotherPhoneTook_triesTheNextFreeSlot() = runTest {
    // The first read shows slot 0 free; the create is refused because another phone took it.
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forResult(answer()))
    ownAnswers.addLast(Tasks.forResult(answer(stored("u1_0", status = "uploading"))))
    commits.addLast(failed(PERMISSION_DENIED))

    assertEquals(UploadPhotoResult.Uploaded("u1_1"), repository.upload("e1", prepared))
    assertTrue(uploads.all { it.startsWith("albums/e1/u1_1/") })
  }

  @Test
  fun upload_whoseCreateTheRulesRefuse_isNotAllowed_withoutFiles() = runTest {
    commits.addLast(failed(PERMISSION_DENIED))

    assertEquals(UploadPhotoResult.NotAllowed, repository.upload("e1", prepared))
    assertTrue(uploads.isEmpty())
  }

  @Test
  fun upload_thatLosesEverySlotToAnotherPhone_isUnexpected() = runTest {
    // Each read before a create shows slot 0 free, each read after it shows it taken.
    ownAnswers.clear()
    repeat(MAX_PHOTOS_PER_STUDENT) {
      ownAnswers.addLast(Tasks.forResult(answer()))
      ownAnswers.addLast(Tasks.forResult(answer(stored("u1_0", status = "uploading"))))
      commits.addLast(failed(PERMISSION_DENIED))
    }

    assertEquals(UploadPhotoResult.UnexpectedError, repository.upload("e1", prepared))
    assertTrue(uploads.isEmpty())
  }

  @Test
  fun upload_whoseFilesFail_leavesThePhotoUploading_andClassifiesTheFailure() = runTest {
    for ((failure, expected) in
        listOf(
            storageError(403) to UploadPhotoResult.NotAllowed,
            storageError(-2) to UploadPhotoResult.NetworkError,
            storageError(0, IOException("reset")) to UploadPhotoResult.NetworkError,
            storageError(404) to UploadPhotoResult.UnexpectedError,
            storageError(500) to UploadPhotoResult.UnexpectedError,
        )) {
      uploadFailures.addLast(failure)
      assertEquals(failure.toString(), expected, repository.upload("e1", prepared))
    }
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<String>(), any()) }
  }

  @Test
  fun upload_whoseFullPhotoFails_afterTheThumbnail_isNotMarkedReady() = runTest {
    uploadFailures.addLast(null)
    uploadFailures.addLast(storageError(-2))

    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", prepared))
    assertEquals(2, uploads.size)
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<String>(), any()) }
  }

  @Test
  fun upload_firestoreFailures_areClassified() = runTest {
    for ((failure, expected) in
        listOf(
            failed(UNAVAILABLE) to UploadPhotoResult.NetworkError,
            failed(FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) to
                UploadPhotoResult.NetworkError,
            failed(PERMISSION_DENIED) to UploadPhotoResult.NotAllowed,
            failed(ABORTED) to UploadPhotoResult.UnexpectedError,
        )) {
      // The create commits, marking it ready fails.
      commits.addLast(null)
      commits.addLast(failure)
      assertEquals(failure.code.name, expected, repository.upload("e1", prepared))
    }
  }

  @Test
  fun upload_readFailures_areClassified() = runTest {
    every { eventDocument.get(Source.SERVER) } returns Tasks.forException(failed(UNAVAILABLE))
    assertEquals(UploadPhotoResult.NetworkError, repository.upload("e1", prepared))
    every { eventDocument.get(Source.SERVER) } returns Tasks.forException(failed(ABORTED))
    assertEquals(UploadPhotoResult.UnexpectedError, repository.upload("e1", prepared))
    eventIs(event.toFirestoreMap())
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forException(FirebaseException("other")))
    assertEquals(UploadPhotoResult.UnexpectedError, repository.upload("e1", prepared))
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forException(IllegalStateException("terminated")))
    assertEquals(UploadPhotoResult.UnexpectedError, repository.upload("e1", prepared))
    noWrite()
  }

  @Test
  fun upload_whoseTaskIsCancelled_whileTheCallerRuns_isUnexpected() = runTest {
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forCanceled())

    assertEquals(UploadPhotoResult.UnexpectedError, repository.upload("e1", prepared))
  }

  // -- retryUpload --

  private val pending = Photo("e1", "u1_3", "u1", uploadId, PhotoStatus.UPLOADING, null, expiresAt)

  @Test
  fun retryUpload_uploadsTheSameUploadsFiles_thenMarksItReady() = runTest {
    ownPhotosAre(stored("u1_3", status = "uploading"))

    assertEquals(UploadPhotoResult.Uploaded("u1_3"), repository.retryUpload(pending, prepared))

    assertEquals(
        listOf("albums/e1/u1_3/$uploadId/thumb.jpg", "albums/e1/u1_3/$uploadId/full.jpg"),
        uploads.toList(),
    )
    assertEquals("ready", server.getValue("u1_3")["status"])
    verify(exactly = 0) { transaction.set(any(), any()) }
  }

  @Test
  fun retryUpload_reportsItsFilesProgress_butNothingForAReadyPhoto() = runTest {
    ownPhotosAre(stored("u1_3", status = "uploading"))
    val progress = mutableListOf<Float>()

    repository.retryUpload(pending, sized) { progress += it }
    assertEquals(listOf(0f, 0.125f, 0.25f, 0.625f, 1f), progress)

    progress.clear()
    ownPhotosAre(stored("u1_3"))
    repository.retryUpload(pending, sized) { progress += it }
    assertEquals(emptyList<Float>(), progress)
  }

  @Test
  fun retryUpload_ofAPhotoReplacedInItsSlot_isNotFound_andTheNewPhotoIsUntouched() = runTest {
    // The pending photo was deleted, and a new photo took its slot with another upload ID.
    ownPhotosAre(stored("u1_3", status = "uploading", upload = "ZZCdEfGhIjKlMnOpQr_-09"))

    assertEquals(UploadPhotoResult.NotFound, repository.retryUpload(pending, prepared))
    noWrite()
    assertEquals("uploading", server.getValue("u1_3")["status"])
  }

  @Test
  fun retryUpload_ofAReadyPhoto_writesNothing() = runTest {
    ownPhotosAre(stored("u1_3"))

    assertEquals(UploadPhotoResult.Uploaded("u1_3"), repository.retryUpload(pending, prepared))
    noWrite()
  }

  @Test
  fun retryUpload_refusals() = runTest {
    assertEquals(UploadPhotoResult.NotFound, repository.retryUpload(pending, prepared))
    assertEquals(
        UploadPhotoResult.NotAllowed,
        repository.retryUpload(pending.copy(uploaderId = "u2", id = "u2_0"), prepared),
    )
    assertEquals(
        UploadPhotoResult.NotAllowed,
        repository.retryUpload(pending.copy(eventId = " "), prepared),
    )
    assertEquals(
        UploadPhotoResult.InvalidPhoto,
        repository.retryUpload(pending, PreparedPhoto(ByteArray(1), ByteArray(0))),
    )
    online = false
    assertEquals(UploadPhotoResult.NetworkError, repository.retryUpload(pending, prepared))
    auth.user = null
    assertEquals(UploadPhotoResult.NotSignedIn, repository.retryUpload(pending, prepared))
    noWrite()
  }

  @Test
  fun retryUpload_failures_areClassified() = runTest {
    ownPhotosAre(stored("u1_3", status = "uploading"))
    uploadFailures.addLast(storageError(-2))
    assertEquals(UploadPhotoResult.NetworkError, repository.retryUpload(pending, prepared))
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forException(failed(UNAVAILABLE)))
    assertEquals(UploadPhotoResult.NetworkError, repository.retryUpload(pending, prepared))
  }

  // -- reading files --

  private val ready = Photo("e1", "u2_0", "u2", uploadId, PhotoStatus.READY, now, expiresAt)

  private fun fileAnswers(path: String, task: Task<ByteArray>) {
    val ref = mockk<StorageReference>()
    files[path] = ref
    every { ref.getBytes(any()) } returns task
  }

  @Test
  fun reading_returnsTheBytes_withTheRulesSizeAsTheLimit() = runTest {
    val thumb = "albums/e1/u2_0/$uploadId/thumb.jpg"
    val full = "albums/e1/u2_0/$uploadId/full.jpg"
    fileAnswers(thumb, Tasks.forResult(byteArrayOf(7)))
    fileAnswers(full, Tasks.forResult(byteArrayOf(8, 9)))

    assertArrayEquals(
        byteArrayOf(7),
        (repository.readThumbnail(ready) as PhotoBytesResult.Bytes).bytes,
    )
    assertArrayEquals(
        byteArrayOf(8, 9),
        (repository.readFullPhoto(ready) as PhotoBytesResult.Bytes).bytes,
    )
    verify { files.getValue(thumb).getBytes(THUMBNAIL_MAX_BYTES.toLong()) }
    verify { files.getValue(full).getBytes(FULL_PHOTO_MAX_BYTES.toLong()) }
  }

  @Test
  fun reading_failures_areClassified() = runTest {
    val thumb = "albums/e1/u2_0/$uploadId/thumb.jpg"
    for ((failure, expected) in
        listOf(
            storageError(404) to PhotoBytesResult.NotFound,
            storageError(403) to PhotoBytesResult.NotAllowed,
            storageError(-2) to PhotoBytesResult.NetworkError,
            storageError(500) to PhotoBytesResult.UnexpectedError,
            IllegalStateException("no bucket") to PhotoBytesResult.UnexpectedError,
        )) {
      fileAnswers(thumb, Tasks.forException(failure))
      assertEquals(failure.toString(), expected, repository.readThumbnail(ready))
    }
    fileAnswers(thumb, Tasks.forCanceled())
    assertEquals(PhotoBytesResult.UnexpectedError, repository.readThumbnail(ready))
  }

  @Test
  fun reading_offline_isANetworkError_withoutTryingStorage() = runTest {
    online = false

    assertEquals(PhotoBytesResult.NetworkError, repository.readFullPhoto(ready))
    verify(exactly = 0) { root.child(any()) }
  }

  // -- delete --

  private val mine = Photo("e1", "u1_0", "u1", uploadId, PhotoStatus.READY, now, expiresAt)

  @Test
  fun delete_deletesTheOwnDocument() = runTest {
    ownPhotosAre(stored("u1_0"))

    assertEquals(DeletePhotoResult.Deleted, repository.delete(mine))
    verify { transaction.delete(documents.getValue("u1_0")) }
  }

  @Test
  fun delete_whoseAnswerIsLost_isDeleted() = runTest {
    // The delete was applied, its answer lost; the SDK's retry can't read the missing document.
    ownPhotosAre(stored("u1_0"))
    lostAnswersOn += 1

    assertEquals(DeletePhotoResult.Deleted, repository.delete(mine))
    assertTrue(server.isEmpty())
  }

  @Test
  fun delete_ofAPhotoReplacedInItsSlot_keepsTheNewPhoto() = runTest {
    ownPhotosAre(stored("u1_0", upload = "ZZCdEfGhIjKlMnOpQr_-09"))

    assertEquals(DeletePhotoResult.Deleted, repository.delete(mine))
    assertEquals("ZZCdEfGhIjKlMnOpQr_-09", server.getValue("u1_0")["uploadId"])
    noWrite()
  }

  @Test
  fun delete_ofAPhotoReplacedJustBeforeTheTransaction_keepsTheNewPhoto() = runTest {
    // The query still showed this upload; the transaction reads the replacement.
    ownAnswers.addLast(Tasks.forResult(answer(stored("u1_0"))))
    server["u1_0"] = stored("u1_0", upload = "ZZCdEfGhIjKlMnOpQr_-09").data

    assertEquals(DeletePhotoResult.Deleted, repository.delete(mine))
    assertEquals("ZZCdEfGhIjKlMnOpQr_-09", server.getValue("u1_0")["uploadId"])
    verify(exactly = 0) { transaction.delete(any()) }
  }

  @Test
  fun delete_ofAPhotoAlreadyGone_isDeleted_withoutWriting() = runTest {
    assertEquals(DeletePhotoResult.Deleted, repository.delete(mine))
    noWrite()
  }

  @Test
  fun delete_refusesBeforeReading() = runTest {
    assertEquals(DeletePhotoResult.NotAllowed, repository.delete(ready))
    assertEquals(DeletePhotoResult.NotAllowed, repository.delete(mine.copy(eventId = "a/b")))
    online = false
    assertEquals(DeletePhotoResult.NetworkError, repository.delete(mine))
    auth.user = null
    assertEquals(DeletePhotoResult.NotSignedIn, repository.delete(mine))
    verify(exactly = 0) { ownQuery.get(any<Source>()) }
    noWrite()
  }

  @Test
  fun delete_failures_areClassified() = runTest {
    ownPhotosAre(stored("u1_0"))
    for ((failure, expected) in
        listOf(
            failed(UNAVAILABLE) to DeletePhotoResult.NetworkError,
            failed(PERMISSION_DENIED) to DeletePhotoResult.UnexpectedError,
            FirebaseException("other") to DeletePhotoResult.UnexpectedError,
            IllegalStateException("terminated") to DeletePhotoResult.UnexpectedError,
        )) {
      commits.addLast(failure)
      assertEquals(failure.toString(), expected, repository.delete(mine))
    }
    ownAnswers.clear()
    ownAnswers.addLast(Tasks.forCanceled())
    assertEquals(DeletePhotoResult.UnexpectedError, repository.delete(mine))
  }

  // -- observePhotos --

  private val readyListener = slot<EventListener<QuerySnapshot>>()
  private val ownListener = slot<EventListener<QuerySnapshot>>()
  private val readyRegistration = mockk<ListenerRegistration>(relaxed = true)
  private val ownRegistration = mockk<ListenerRegistration>(relaxed = true)

  private fun stubListeners() {
    every {
      readyQuery.addSnapshotListener(MetadataChanges.INCLUDE, capture(readyListener))
    } returns readyRegistration
    every { ownQuery.addSnapshotListener(MetadataChanges.INCLUDE, capture(ownListener)) } returns
        ownRegistration
  }

  @Test
  fun observePhotos_mergesBothQueries_onceBothAnswered_andStopsListening() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        val job = launch { repository.observePhotos("e1").toList(emitted) }

        readyListener.captured.onEvent(answer(stored("u2_0"), stored("bad_0", status = "?")), null)
        assertTrue(emitted.isEmpty())
        ownListener.captured.onEvent(
            answer(stored("u1_0", status = "uploading"), fromCache = true),
            null,
        )
        job.cancel()

        val album = emitted.single() as AlbumPhotos.Photos
        assertEquals(setOf("u1_0", "u2_0"), album.photos.map { it.id }.toSet())
        assertTrue(album.fromCache)
        verify { readyRegistration.remove() }
        verify { ownRegistration.remove() }
      }

  @Test
  fun observePhotos_waitsForTheReadyQuery_whenTheOwnQueryAnswersFirst() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        val job = launch { repository.observePhotos("e1").toList(emitted) }

        ownListener.captured.onEvent(answer(stored("u1_0", status = "uploading")), null)
        assertTrue(emitted.isEmpty())
        readyListener.captured.onEvent(answer(), null)
        job.cancel()

        assertEquals(listOf("u1_0"), (emitted.single() as AlbumPhotos.Photos).photos.map { it.id })
      }

  @Test
  fun observePhotos_endsNotAllowed_whenTheRulesRefuseAListener() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        val job = launch { repository.observePhotos("e1").toList(emitted) }

        ownListener.captured.onEvent(null, failed(PERMISSION_DENIED))

        assertEquals(listOf(AlbumPhotos.NotAllowed), emitted)
        assertTrue(job.isCompleted)
        verify { readyRegistration.remove() }
        verify { ownRegistration.remove() }
      }

  @Test
  fun observePhotos_endsWithAnError_whenAListenerFailsForAnotherReason() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        val job = launch { repository.observePhotos("e1").toList(emitted) }

        readyListener.captured.onEvent(null, failed(UNAVAILABLE))

        // Not a refusal, so reading again may work: Memories offers Retry (#394).
        assertEquals(listOf(AlbumPhotos.Error), emitted)
        assertTrue(job.isCompleted)
      }

  @Test
  fun observePhotos_endsWithAnError_whenASnapshotCantBeRead() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        launch { repository.observePhotos("e1").toList(emitted) }
        val broken = mockk<QuerySnapshot>()
        every { broken.documents } throws IllegalStateException("broken")

        readyListener.captured.onEvent(broken, null)

        assertEquals(listOf(AlbumPhotos.Error), emitted)
      }

  @Test
  fun observePhotos_isAnError_whenListeningThrows_andNotAllowed_signedOutOrForAnInvalidId() =
      runTest {
        every { readyQuery.addSnapshotListener(any<MetadataChanges>(), any()) } throws
            IllegalStateException("terminated")
        assertEquals(listOf(AlbumPhotos.Error), repository.observePhotos("e1").toList())
        assertEquals(listOf(AlbumPhotos.NotAllowed), repository.observePhotos("a/b").toList())
        auth.user = null
        assertEquals(listOf(AlbumPhotos.NotAllowed), repository.observePhotos("e1").toList())
      }

  @Test
  fun aSlotAndItsExpiry_areReadFromTheServerNotTheCache() = runTest {
    repository.upload("e1", prepared)

    verify { eventDocument.get(Source.SERVER) }
    verify { ownQuery.get(Source.SERVER) }
    verify(exactly = 0) { ownQuery.get() }
  }

  // -- gaps found by the testing audit --

  @Test
  fun upload_storesEachFileAsAJpeg_withItsOwnBytes() = runTest {
    val full = byteArrayOf(1, 2, 3)
    val thumbnail = byteArrayOf(4)

    repository.upload("e1", PreparedPhoto(full, thumbnail))

    val (thumbPath, fullPath) = uploads.toList()
    assertArrayEquals(thumbnail, uploaded.getValue(thumbPath).first)
    assertArrayEquals(full, uploaded.getValue(fullPath).first)
    assertEquals("image/jpeg", uploaded.getValue(thumbPath).second)
    assertEquals("image/jpeg", uploaded.getValue(fullPath).second)
  }

  @Test
  fun upload_whoseCreateFailsOtherwiseThanARefusal_isClassified_withoutFiles() = runTest {
    for ((failure, expected) in
        listOf(
            failed(UNAVAILABLE) to UploadPhotoResult.NetworkError,
            failed(ABORTED) to UploadPhotoResult.UnexpectedError,
        )) {
      commits.addLast(failure)
      assertEquals(failure.code.name, expected, repository.upload("e1", prepared))
    }
    assertTrue(uploads.isEmpty())
  }

  @Test
  fun upload_checksTheUser_thenTheFiles_thenTheNetwork() = runTest {
    val invalid = PreparedPhoto(ByteArray(0), ByteArray(1))
    online = false
    assertEquals(UploadPhotoResult.InvalidPhoto, repository.upload("e1", invalid))
    assertEquals(UploadPhotoResult.InvalidPhoto, repository.retryUpload(pending, invalid))
    auth.user = null
    assertEquals(UploadPhotoResult.NotSignedIn, repository.upload("e1", invalid))
    assertEquals(UploadPhotoResult.NotSignedIn, repository.retryUpload(pending, invalid))
    noWrite()
  }

  @Test
  fun eachUpload_hasANewUploadId_thatTheRulesAccept() = runTest {
    repository.upload("e1", prepared)
    repository.upload("e1", prepared)

    // albums/e1/u1_0/<uploadId>/thumb.jpg, once per upload.
    val ids = uploads.filter { it.endsWith("thumb.jpg") }.map { it.split('/')[3] }
    assertEquals(2, ids.size)
    assertNotEquals(ids[0], ids[1])
    assertTrue(ids.toString(), ids.all { Regex("[A-Za-z0-9_-]{22}").matches(it) })
  }

  @Test
  fun aCancelledCaller_isCancelled_insteadOfGettingAResult() =
      runTest(UnconfinedTestDispatcher()) {
        ownAnswers.clear()
        ownAnswers.addLast(TaskCompletionSource<QuerySnapshot>().task)
        fileAnswers("albums/e1/u2_0/$uploadId/thumb.jpg", TaskCompletionSource<ByteArray>().task)
        val results = mutableListOf<Any>()

        val jobs =
            listOf(
                launch { results += repository.upload("e1", prepared) },
                launch { results += repository.retryUpload(pending, prepared) },
                launch { results += repository.readThumbnail(ready) },
                launch { results += repository.delete(mine) },
            )
        jobs.forEach { it.cancel() }
        jobs.forEach { it.join() }

        assertEquals(emptyList<Any>(), results)
        assertTrue(jobs.all { it.isCancelled })
      }

  @Test
  fun observePhotos_isFromCache_whenEitherQueryIs_andNotOnceBothAreFromTheServer() = runTest {
    stubListeners()
    val emitted = mutableListOf<AlbumPhotos>()
    val job =
        launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observePhotos("e1").toList(emitted)
        }

    readyListener.captured.onEvent(answer(stored("u2_0"), fromCache = true), null)
    ownListener.captured.onEvent(answer(), null)
    readyListener.captured.onEvent(answer(stored("u2_0")), null)
    job.cancel()

    assertEquals(listOf(true, false), emitted.map { (it as AlbumPhotos.Photos).fromCache })
  }

  @Test
  fun observePhotos_hidesPhotosWhoseExpiryHasPassed_byTheClock() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        val job = launch { repository.observePhotos("e1").toList(emitted) }

        readyListener.captured.onEvent(
            answer(stored("u2_0"), stored("u3_0", expires = now.minusSeconds(1))),
            null,
        )
        ownListener.captured.onEvent(answer(), null)
        job.cancel()

        assertEquals(listOf("u2_0"), (emitted.single() as AlbumPhotos.Photos).photos.map { it.id })
      }

  @Test
  fun observePhotos_showsAPhotoInBothQueriesOnce_asTheOwnQueryHasIt() =
      runTest(UnconfinedTestDispatcher()) {
        stubListeners()
        val emitted = mutableListOf<AlbumPhotos>()
        val job = launch { repository.observePhotos("e1").toList(emitted) }

        readyListener.captured.onEvent(answer(stored("u1_0")), null)
        ownListener.captured.onEvent(answer(stored("u1_0", status = "uploading")), null)
        job.cancel()

        val photo = (emitted.single() as AlbumPhotos.Photos).photos.single()
        assertEquals(PhotoStatus.UPLOADING, photo.status)
      }

  @Test
  fun observePhotos_aSlowCollector_getsOnlyTheLatestAlbum() = runTest {
    stubListeners()
    val emitted = mutableListOf<AlbumPhotos>()
    val job = launch { repository.observePhotos("e1").toList(emitted) }
    runCurrent()

    readyListener.captured.onEvent(answer(), null)
    for (count in 1..4) {
      ownListener.captured.onEvent(
          answer(*(0 until count).map { stored("u1_$it", status = "uploading") }.toTypedArray()),
          null,
      )
    }
    runCurrent()
    job.cancel()

    val albums = emitted.map { (it as AlbumPhotos.Photos).photos.size }
    assertEquals(4, albums.last())
    assertFalse(albums.toString(), albums.containsAll(listOf(2, 3)))
  }
}
