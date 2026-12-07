// Contributors: Claude
package com.polysocial.model.user

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND
import com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
import com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
import com.google.firebase.firestore.Transaction
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.StorageReference
import com.google.firebase.storage.UploadTask
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.finishedUpload
import com.polysocial.model.photo.runningUpload
import com.polysocial.model.photo.storageError
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Unit tests of [FirebaseProfilePhotoRepository] with a mocked Firestore and Storage and a real
 * [ProfilePhotoCache] in a temporary folder: the order of its checks and writes, how each failure
 * is classified, and what trying again after one does. The emulator tests run it against the rules.
 */
@RunWith(AndroidJUnit4::class)
class FirebaseProfilePhotoRepositoryTest {
  @get:Rule val folder = TemporaryFolder()

  private val jpeg = byteArrayOf(1, 2, 3)
  private val time = Instant.parse("2026-12-07T10:00:00.123456Z")

  private val db = mockk<FirebaseFirestore>()
  private val profile = mockk<DocumentReference>()
  private val publicProfile = mockk<DocumentReference>()
  private val transaction = mockk<Transaction>()

  private val storage = mockk<FirebaseStorage>()
  private val root = mockk<StorageReference>()
  private val ownFile = mockk<StorageReference>()
  private val otherFile = mockk<StorageReference>()

  /** What the next uploads fail with, in order: null succeeds. */
  private val uploadFailures = ArrayDeque<Exception?>()

  /** Whether the next uploads keep running, never ending until they are cancelled. */
  private var uploadsHang = false

  /** The bytes uploaded, with their content type, in order. */
  private val uploads = mutableListOf<Pair<ByteArray, String?>>()

  /** How the next deletes of the file end, in order: null deletes it. */
  private val deleteFailures = ArrayDeque<Exception?>()

  /** How the next transactions' commits end, in order: null commits. */
  private val commits = ArrayDeque<Exception?>()

  /** Each profile's photo time on the server; null when it has none. */
  private val times = mutableMapOf<DocumentReference, Any?>()

  /** The writes of the transaction attempt running, applied only if it commits. */
  private val pendingWrites = mutableListOf<() -> Unit>()

  private val auth = FakeAuthRepository(AuthUser("u1", "u1@epfl.ch", true))
  private val network = FakeNetworkMonitor()
  private val cache by lazy { ProfilePhotoCache(File(folder.root, "profile_photos")) }
  private val repository by lazy {
    FirebaseProfilePhotoRepository({ db }, { storage }, auth, network, cache)
  }

  private fun failed(code: FirebaseFirestoreException.Code) =
      FirebaseFirestoreException("failed", code)

  @Before
  fun stubFirebase() {
    val users = mockk<CollectionReference>()
    val publicProfiles = mockk<CollectionReference>()
    every { db.collection(USERS_COLLECTION) } returns users
    every { db.collection(PUBLIC_PROFILES_COLLECTION) } returns publicProfiles
    every { users.document("u1") } returns profile
    every { publicProfiles.document("u1") } returns publicProfile
    every { db.runTransaction(any<Transaction.Function<Any>>()) } answers
        {
          pendingWrites.clear()
          val result = firstArg<Transaction.Function<Any>>().apply(transaction)
          val failure = commits.removeFirstOrNull()
          if (failure != null) Tasks.forException(failure)
          else {
            pendingWrites.forEach { it() }
            Tasks.forResult(result)
          }
        }
    every { transaction.get(profile) } answers
        {
          mockk<DocumentSnapshot>().also {
            every { it.contains(PHOTO_UPDATED_AT_FIELD) } returns (times[profile] != null)
          }
        }
    every { transaction.update(any<DocumentReference>(), any<String>(), any()) } answers
        {
          val document = firstArg<DocumentReference>()
          val value = thirdArg<Any?>()
          pendingWrites += { times[document] = if (value == FieldValue.delete()) null else value }
          transaction
        }

    every { storage.reference } returns root
    every { root.child("profilePhotos/u1.jpg") } returns ownFile
    every { root.child("profilePhotos/u2.jpg") } returns otherFile
    every { ownFile.putBytes(any(), any()) } answers
        {
          uploads += firstArg<ByteArray>() to secondArg<StorageMetadata>().contentType
          if (uploadsHang) runningUpload()
          else finishedUpload(firstArg<ByteArray>().size, uploadFailures.removeFirstOrNull())
        }
    every { ownFile.delete() } answers
        {
          deleteFailures.removeFirstOrNull()?.let { Tasks.forException(it) }
              ?: Tasks.forResult(null)
        }
  }

  /** Whether the profile and the public profile both hold the server's time. */
  private fun bothHoldTheServerTime() =
      times[profile] == FieldValue.serverTimestamp() &&
          times[publicProfile] == FieldValue.serverTimestamp()

  private fun noTimeWritten() =
      verify(exactly = 0) { db.runTransaction(any<Transaction.Function<Any>>()) }

  // -- setPhoto --

  @Test
  fun setPhoto_uploadsTheJpeg_thenSetsTheServerTimeInBothProfiles() = runTest {
    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))

    assertArrayEquals(jpeg, uploads.single().first)
    assertEquals("image/jpeg", uploads.single().second)
    assertTrue(bothHoldTheServerTime())
  }

  @Test
  fun setPhoto_checksThePhoto_thenTheStudent_thenTheConnection_beforeSendingAnything() = runTest {
    assertEquals(SetProfilePhotoResult.Invalid, repository.setPhoto(ByteArray(0)))
    assertEquals(
        SetProfilePhotoResult.Invalid,
        repository.setPhoto(ByteArray(PROFILE_PHOTO_MAX_BYTES + 1)),
    )
    network.online = false
    assertEquals(SetProfilePhotoResult.NetworkError, repository.setPhoto(jpeg))
    auth.user = null
    assertEquals(SetProfilePhotoResult.UnexpectedError, repository.setPhoto(jpeg))
    assertEquals(SetProfilePhotoResult.Invalid, repository.setPhoto(ByteArray(0)))

    verify(exactly = 0) { root.child(any()) }
    noTimeWritten()
  }

  @Test
  fun setPhoto_acceptsAPhotoOfExactlyTheLimit() = runTest {
    assertEquals(
        SetProfilePhotoResult.Saved,
        repository.setPhoto(ByteArray(PROFILE_PHOTO_MAX_BYTES)),
    )
  }

  @Test
  fun setPhoto_whoseUploadFails_setsNoTime_classifiesTheFailure_andTryingAgainSaves() = runTest {
    for ((failure, expected) in
        listOf(
            storageError(-2) to SetProfilePhotoResult.NetworkError,
            storageError(0, IOException("reset")) to SetProfilePhotoResult.NetworkError,
            storageError(403) to SetProfilePhotoResult.UnexpectedError,
            storageError(500) to SetProfilePhotoResult.UnexpectedError,
        )) {
      uploadFailures.addLast(failure)
      assertEquals(failure.toString(), expected, repository.setPhoto(jpeg))
    }
    noTimeWritten()

    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))
    assertTrue(bothHoldTheServerTime())
  }

  @Test
  fun setPhoto_whoseTimeFails_isAFailure_andTryingAgainFinishesIt() = runTest {
    commits.addLast(failed(UNAVAILABLE))

    assertEquals(SetProfilePhotoResult.NetworkError, repository.setPhoto(jpeg))
    // The file is stored, but the profiles still name no photo.
    assertEquals(1, uploads.size)
    assertNull(times[profile])

    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))
    assertEquals(2, uploads.size)
    assertTrue(bothHoldTheServerTime())
  }

  @Test
  fun setPhoto_whoseTimeIsRefused_isAnUnexpectedError() = runTest {
    // No public profile yet (NOT_FOUND), or an account the rules refuse.
    for (code in listOf(NOT_FOUND, PERMISSION_DENIED)) {
      commits.addLast(failed(code))
      assertEquals(code.name, SetProfilePhotoResult.UnexpectedError, repository.setPhoto(jpeg))
    }
    assertNull(times[profile])
  }

  @Test
  fun setPhoto_whileTheSessionsCleanupBlocksFirestore_isAnUnexpectedError() = runTest {
    val blocked =
        FirebaseProfilePhotoRepository(
            { throw IllegalStateException("cleanup") },
            { storage },
            auth,
            network,
            cache,
        )

    assertEquals(SetProfilePhotoResult.UnexpectedError, blocked.setPhoto(jpeg))
  }

  @Test
  fun cancellingTheCaller_cancelsTheUpload_andSetsNoTime() = runTest {
    val running: UploadTask = runningUpload()
    every { ownFile.putBytes(any(), any()) } returns running
    var result: SetProfilePhotoResult? = null
    val caller = launch { result = repository.setPhoto(jpeg) }
    runCurrent()

    caller.cancel()
    caller.join()

    verify { running.cancel() }
    assertNull(result)
    noTimeWritten()
  }

  @Test
  fun anUploadCancelledWhileTheCallerRuns_isAnUnexpectedError_andSetsNoTime() = runTest {
    val cancelled = finishedUpload(jpeg.size, null)
    every { cancelled.isCanceled } returns true
    every { cancelled.cancel() } returns true
    every { ownFile.putBytes(any(), any()) } returns cancelled

    assertEquals(SetProfilePhotoResult.UnexpectedError, repository.setPhoto(jpeg))
    noTimeWritten()
  }

  @Test
  fun aSaveTheCallerCancelled_isFinishedByTheNextAttempt() = runTest {
    uploadsHang = true
    val caller = launch { repository.setPhoto(jpeg) }
    runCurrent()
    caller.cancel()
    caller.join()

    uploadsHang = false
    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))
    // The photo is sent again, whole, then both times are set.
    assertEquals(2, uploads.size)
    assertTrue(bothHoldTheServerTime())
  }

  // -- removePhoto --

  @Test
  fun removePhoto_deletesTheFile_thenTheTimeFromBothProfiles() = runTest {
    times[profile] = FieldValue.serverTimestamp()
    times[publicProfile] = FieldValue.serverTimestamp()

    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())

    verify { ownFile.delete() }
    assertNull(times[profile])
    assertNull(times[publicProfile])
  }

  @Test
  fun removePhoto_whoseTimeFails_isAFailure_andTryingAgainFindsTheFileGone_andFinishes() = runTest {
    times[profile] = FieldValue.serverTimestamp()
    times[publicProfile] = FieldValue.serverTimestamp()
    commits.addLast(failed(UNAVAILABLE))

    assertEquals(RemoveProfilePhotoResult.NetworkError, repository.removePhoto())
    assertEquals(FieldValue.serverTimestamp(), times[profile])

    // The file is gone already.
    deleteFailures.addLast(storageError(404))
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())
    assertNull(times[profile])
    assertNull(times[publicProfile])
  }

  @Test
  fun removePhoto_withoutATime_onlyDeletesTheFile() = runTest {
    // A student without a public profile can upload a file, but never gets a time.
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())

    verify { ownFile.delete() }
    verify(exactly = 0) { transaction.update(any<DocumentReference>(), any<String>(), any()) }
  }

  @Test
  fun removePhoto_whoseDeleteFails_isClassified_keepsTheTime_andRetryRemoves() = runTest {
    times[profile] = FieldValue.serverTimestamp()
    times[publicProfile] = FieldValue.serverTimestamp()
    for ((failure, expected) in
        listOf(
            storageError(-2) to RemoveProfilePhotoResult.NetworkError,
            storageError(403) to RemoveProfilePhotoResult.UnexpectedError,
            storageError(500) to RemoveProfilePhotoResult.UnexpectedError,
        )) {
      deleteFailures.addLast(failure)
      assertEquals(failure.toString(), expected, repository.removePhoto())
    }
    // A removed photo is never left readable: the time goes only after the file.
    noTimeWritten()
    assertEquals(FieldValue.serverTimestamp(), times[profile])

    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())
    assertNull(times[profile])
    assertNull(times[publicProfile])
  }

  @Test
  fun removePhoto_signedOut_orOffline_sendsNothing() = runTest {
    network.online = false
    assertEquals(RemoveProfilePhotoResult.NetworkError, repository.removePhoto())
    auth.user = null
    assertEquals(RemoveProfilePhotoResult.UnexpectedError, repository.removePhoto())

    verify(exactly = 0) { root.child(any()) }
  }

  @Test
  fun removePhoto_whoseTimeIsRefused_isAnUnexpectedError() = runTest {
    times[profile] = FieldValue.serverTimestamp()
    commits.addLast(failed(PERMISSION_DENIED))

    assertEquals(RemoveProfilePhotoResult.UnexpectedError, repository.removePhoto())
  }

  // -- readPhoto --

  private fun downloads(vararg answers: Task<ByteArray>) {
    val queue = ArrayDeque(answers.toList())
    every { otherFile.getBytes(any()) } answers { queue.removeFirst() }
  }

  @Test
  fun readPhoto_downloadsOnceWithTheRulesLimit_thenReadsTheCache_onlineAndOffline() = runTest {
    downloads(Tasks.forResult(jpeg))

    assertArrayEquals(jpeg, (repository.readPhoto("u2", time) as ProfilePhotoResult.Photo).jpeg)
    verify { otherFile.getBytes(PROFILE_PHOTO_MAX_BYTES.toLong()) }

    // Online, the same version comes from the cache, without a second download.
    assertArrayEquals(jpeg, (repository.readPhoto("u2", time) as ProfilePhotoResult.Photo).jpeg)
    verify(exactly = 1) { otherFile.getBytes(any()) }

    network.online = false
    assertArrayEquals(jpeg, (repository.readPhoto("u2", time) as ProfilePhotoResult.Photo).jpeg)
    verify(exactly = 1) { otherFile.getBytes(any()) }
  }

  @Test
  fun aNewTime_downloadsTheNewPhoto_neverShowingTheOldOne() = runTest {
    downloads(Tasks.forResult(byteArrayOf(1)), Tasks.forResult(byteArrayOf(2)))
    repository.readPhoto("u2", time)

    val changed = repository.readPhoto("u2", time.plusSeconds(60))

    assertArrayEquals(byteArrayOf(2), (changed as ProfilePhotoResult.Photo).jpeg)
    assertNull(cache.read("u2", time))
  }

  @Test
  fun readPhoto_offlineWithoutThatVersion_isANetworkError_withoutTryingStorage() = runTest {
    network.online = false

    assertEquals(ProfilePhotoResult.NetworkError, repository.readPhoto("u2", time))
    verify(exactly = 0) { root.child(any()) }
  }

  @Test
  fun readPhoto_signedOut_isAnUnexpectedError_evenCached() = runTest {
    cache.store("u2", time, jpeg, cache.session)
    auth.user = null

    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))
  }

  @Test
  fun readPhoto_failures_areClassified_cacheNothing_andTheNextReadSucceeds() = runTest {
    for ((failure, expected) in
        listOf(
            storageError(404) to ProfilePhotoResult.NoPhoto,
            storageError(-2) to ProfilePhotoResult.NetworkError,
            storageError(0, IOException("reset")) to ProfilePhotoResult.NetworkError,
            storageError(403) to ProfilePhotoResult.UnexpectedError,
            storageError(500) to ProfilePhotoResult.UnexpectedError,
            IllegalStateException("no bucket") to ProfilePhotoResult.UnexpectedError,
        )) {
      downloads(Tasks.forException(failure))
      assertEquals(failure.toString(), expected, repository.readPhoto("u2", time))
      assertNull(cache.read("u2", time))
    }
    downloads(Tasks.forCanceled())
    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))

    downloads(Tasks.forResult(jpeg))
    assertTrue(repository.readPhoto("u2", time) is ProfilePhotoResult.Photo)
    assertArrayEquals(jpeg, cache.read("u2", time))
  }

  @Test
  fun aDownloadTheSessionsCleanupOvertook_isNotShown_norCached_andTheNextSessionReads() = runTest {
    // Logout clears the cache while the photo downloads.
    every { otherFile.getBytes(any()) } answers
        {
          runBlocking { cache.clear() }
          Tasks.forResult(jpeg)
        }

    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))
    assertNull(cache.read("u2", time))

    downloads(Tasks.forResult(jpeg))
    assertTrue(repository.readPhoto("u2", time) is ProfilePhotoResult.Photo)
    assertArrayEquals(jpeg, cache.read("u2", time))
  }

  @Test
  fun aPhotoThatCantBeCached_isStillShown_andDownloadedAgainNextTime() = runTest {
    val full =
        ProfilePhotoCache(File(folder.root, "full")) { _, _ -> throw IOException("disk full") }
    val repository = FirebaseProfilePhotoRepository({ db }, { storage }, auth, network, full)
    downloads(Tasks.forResult(jpeg), Tasks.forResult(jpeg))

    assertTrue(repository.readPhoto("u2", time) is ProfilePhotoResult.Photo)
    assertTrue(repository.readPhoto("u2", time) is ProfilePhotoResult.Photo)
    verify(exactly = 2) { otherFile.getBytes(any()) }
  }

  @Test
  fun aCachedPhotoTheSessionsCleanupOvertook_isNotShown() = runTest {
    // The photo is in the cache, and logout clears it right after it was read: a new session.
    val racing = mockk<ProfilePhotoCache>()
    every { racing.session } returnsMany listOf(1L, 2L)
    coEvery { racing.read("u2", time) } returns jpeg
    val repository = FirebaseProfilePhotoRepository({ db }, { storage }, auth, network, racing)

    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))
    verify(exactly = 0) { root.child(any()) }
  }

  @Test
  fun aReadTheCallerCancelled_cachesNothing_andTheNextReadDownloadsIt() = runTest {
    val downloading = CompletableDeferred<Unit>()
    val late = TaskCompletionSource<ByteArray>()
    val answers = ArrayDeque(listOf(late.task, Tasks.forResult(jpeg)))
    every { otherFile.getBytes(any()) } answers
        {
          downloading.complete(Unit)
          answers.removeFirst()
        }
    var result: ProfilePhotoResult? = null
    val caller = launch { result = repository.readPhoto("u2", time) }
    downloading.await()

    caller.cancel()
    caller.join()
    // The download the caller left still ends: nobody shows or caches it.
    late.setResult(byteArrayOf(9))

    assertNull(result)
    assertNull(cache.read("u2", time))
    assertArrayEquals(jpeg, (repository.readPhoto("u2", time) as ProfilePhotoResult.Photo).jpeg)
    assertArrayEquals(jpeg, cache.read("u2", time))
  }

  @Test
  fun everyCallRefusedOffline_worksOnceTheDeviceIsBackOnline() = runTest {
    downloads(Tasks.forResult(jpeg))
    network.online = false
    assertEquals(SetProfilePhotoResult.NetworkError, repository.setPhoto(jpeg))
    assertEquals(ProfilePhotoResult.NetworkError, repository.readPhoto("u2", time))

    network.online = true
    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))
    assertTrue(bothHoldTheServerTime())
    assertArrayEquals(jpeg, (repository.readPhoto("u2", time) as ProfilePhotoResult.Photo).jpeg)

    network.online = false
    assertEquals(RemoveProfilePhotoResult.NetworkError, repository.removePhoto())
    network.online = true
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())
    assertNull(times[profile])
    assertNull(times[publicProfile])
  }

  // -- forgetPhoto --

  @Test
  fun forgetPhoto_deletesThatStudentsCachedPhoto_only() = runTest {
    cache.store("u2", time, jpeg, cache.session)
    cache.store("u3", time, jpeg, cache.session)

    repository.forgetPhoto("u2")

    assertNull(cache.read("u2", time))
    assertArrayEquals(jpeg, cache.read("u3", time))
  }

  @Test
  fun removePhoto_deletesTheOwnCachedPhoto_evenWhenTheTimeCantBeRemovedYet() = runTest {
    times[profile] = FieldValue.serverTimestamp()
    times[publicProfile] = FieldValue.serverTimestamp()
    cache.store("u1", time, jpeg, cache.session)
    commits.addLast(failed(UNAVAILABLE))

    assertEquals(RemoveProfilePhotoResult.NetworkError, repository.removePhoto())

    assertNull(cache.read("u1", time))
  }

  @Test
  fun removePhoto_whoseDeleteFails_keepsTheOwnCachedPhoto() = runTest {
    cache.store("u1", time, jpeg, cache.session)
    deleteFailures.addLast(storageError(-2))

    assertEquals(RemoveProfilePhotoResult.NetworkError, repository.removePhoto())

    assertArrayEquals(jpeg, cache.read("u1", time))
  }

  @Test
  fun aPhotoRemovedSinceTheProfileWasRead_forgetsTheOlderVersionCached() = runTest {
    cache.store("u2", time, jpeg, cache.session)
    downloads(Tasks.forException(storageError(404)))

    assertEquals(ProfilePhotoResult.NoPhoto, repository.readPhoto("u2", time.plusSeconds(60)))

    assertNull(cache.read("u2", time))
  }
}
