// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, test-first, #426; a replaced
// photo's Delete and bounded reads, after Lucas's review; a delete that throws or is cancelled);
// Konstantinos Perdikeas (directed,
// reviewed and owns them).
package com.polysocial.ui.event.album

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.DeletePhotoResult
import com.polysocial.model.photo.FakePhotoCache
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PreparedPhoto
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The full-screen photo (#426) with fake repositories, from Fri 4 Dec 2026 22:00 UTC. The viewer is
 * the student [STUDENT]; [LEA] and [TOM] are other students who added photos.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumPhotoViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val start = Instant.parse("2026-12-04T22:00:00Z")
  private val clock =
      object : Clock() {
        override fun instant(): Instant = start.plusMillis(main.dispatcher.scheduler.currentTime)

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId) = this
      }
  private val photos = FakePhotoRepository(currentUid = STUDENT, now = start)
  private val cache = FakePhotoCache()
  private val profiles =
      FakePublicProfileRepository(mutableMapOf(LEA to profile(LEA, "Léa Martin")))
  private var auth =
      FakeAuthRepository(AuthUser(STUDENT, "student@epfl.ch", isEmailVerified = true))
  private val network = FakeNetworkMonitor(online = true)

  private fun profile(uid: String, name: String) = PublicProfile(uid, name, "IN", "BA3")

  private fun TestScope.viewModel(
      opened: String,
      repository: PhotoRepository = photos,
  ): AlbumPhotoViewModel {
    val vm =
        AlbumPhotoViewModel(
            SavedStateHandle(
                mapOf(
                    EventDetailViewModel.EVENT_ID_ARG to EVENT,
                    AlbumPhotoViewModel.PHOTO_ID_ARG to opened,
                )
            ),
            repository,
            CachedPhotoReader(repository, cache, clock),
            profiles,
            auth,
            network,
            clock,
        )
    backgroundScope.launch { vm.uiState.collect {} }
    runCurrent()
    return vm
  }

  /** A ready photo of the event by [uploader], [minutesAgo] old, whose full photo is [full]. */
  private fun seed(
      id: String,
      minutesAgo: Long,
      uploader: String = LEA,
      full: Byte = 1,
      status: PhotoStatus = PhotoStatus.READY,
  ): Photo {
    val photo =
        Photo(
            EVENT,
            id,
            uploader,
            "upload-$id",
            status,
            start.minusSeconds(minutesAgo * 60),
            start.plusSeconds(30L * 86_400),
        )
    photos.seedPhoto(photo, PreparedPhoto(byteArrayOf(full), byteArrayOf(0)))
    return photo
  }

  /** Five photos, newest first: e, d, c, b, a. */
  private fun seedFive() {
    for ((i, id) in listOf("a_0", "b_0", "c_0", "d_0", "e_0").withIndex()) {
      seed(id, minutesAgo = 50L - 10 * i, full = (i + 1).toByte())
    }
  }

  private fun viewing(vm: AlbumPhotoViewModel) = vm.uiState.value as AlbumPhotoUiState.Viewing

  private fun shownId(vm: AlbumPhotoViewModel) = viewing(vm).current.photo.id

  private fun imageOf(vm: AlbumPhotoViewModel, id: String) =
      viewing(vm).pages.single { it.photo.id == id }.image

  /** The photo of the page [id], as the screen passes it to Delete. */
  private fun pageOf(vm: AlbumPhotoViewModel, id: String) =
      viewing(vm).pages.single { it.photo.id == id }.photo

  private fun scripted(listings: MutableSharedFlow<AlbumPhotos>) =
      object : PhotoRepository by photos {
        override fun observePhotos(eventId: String): Flow<AlbumPhotos> = listings
      }

  @Test
  fun theTappedPhoto_opensAmongTheReadyPhotos_newestFirst_withItsPosition() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 90)
        seed("b_0", minutesAgo = 30)
        // The viewer's own upload still running isn't in the album yet.
        seed("c_0", minutesAgo = 10, uploader = STUDENT, status = PhotoStatus.UPLOADING)

        val vm = viewModel(opened = "a_0")

        val state = viewing(vm)
        assertEquals(listOf("b_0", "a_0"), state.pages.map { it.photo.id })
        assertEquals(1, state.index)
        assertEquals(LocalDateTime.of(2026, 12, 4, 20, 30), state.current.takenAt)
        assertEquals(false, state.offline)
        assertNull(state.deletion)
      }

  @Test
  fun aStudent_seesTheUploadersNames_You_forTheirOwn_andTheTimeAloneWithoutAProfile() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = LEA)
        seed("b_0", minutesAgo = 20, uploader = STUDENT)
        seed("c_0", minutesAgo = 10, uploader = TOM)

        val vm = viewModel(opened = "a_0")

        val uploaders = viewing(vm).pages.associate { it.photo.id to it.uploader }
        assertEquals(PhotoUploader.Named("Léa Martin"), uploaders["a_0"])
        assertEquals(PhotoUploader.You, uploaders["b_0"])
        // Tom has no public profile: the time alone, as for an association.
        assertEquals(PhotoUploader.Unnamed, uploaders["c_0"])
        // The viewer's own profile isn't read.
        assertEquals(setOf(LEA, TOM), profiles.requestedUids.flatten().toSet())
      }

  @Test
  fun profilesThatCantBeRead_showTheTimeAlone() =
      runTest(main.dispatcher) {
        profiles.failure = FakePublicProfileRepository.Failure.Offline
        seed("a_0", minutesAgo = 30, uploader = LEA)

        val vm = viewModel(opened = "a_0")

        assertEquals(PhotoUploader.Unnamed, viewing(vm).current.uploader)
      }

  @Test
  fun anAssociation_neverReadsStudentsProfiles_andSeesYouOnlyOnItsOwnPhotos() =
      runTest(main.dispatcher) {
        auth = FakeAuthRepository(AuthUser(ASSOCIATION, "club@example.org", isEmailVerified = true))
        seed("a_0", minutesAgo = 30, uploader = LEA)
        seed("b_0", minutesAgo = 20, uploader = ASSOCIATION)

        val vm = viewModel(opened = "a_0")

        val uploaders = viewing(vm).pages.associate { it.photo.id to it.uploader }
        assertEquals(PhotoUploader.Unnamed, uploaders["a_0"])
        assertEquals(PhotoUploader.You, uploaders["b_0"])
        assertTrue(profiles.requestedUids.isEmpty())
      }

  @Test
  fun theShownPhotoAndItsNeighbours_areRead_theOthersNot() =
      runTest(main.dispatcher) {
        seedFive()

        val vm = viewModel(opened = "c_0")

        assertArrayEquals(byteArrayOf(3), (imageOf(vm, "c_0") as PhotoImage.Shown).bytes)
        assertArrayEquals(byteArrayOf(4), (imageOf(vm, "d_0") as PhotoImage.Shown).bytes)
        assertArrayEquals(byteArrayOf(2), (imageOf(vm, "b_0") as PhotoImage.Shown).bytes)
        assertEquals(PhotoImage.Loading, imageOf(vm, "e_0"))
        assertEquals(PhotoImage.Loading, imageOf(vm, "a_0"))
        assertEquals(3, photos.reads)
      }

  @Test
  fun swiping_readsTheNewNeighbours_andForgetsTheFarOnes_readingEachOnlyOnce() =
      runTest(main.dispatcher) {
        seedFive()
        val vm = viewModel(opened = "e_0")
        assertEquals(2, photos.reads)

        vm.select("c_0")
        runCurrent()

        assertEquals("c_0", shownId(vm))
        assertEquals(2, viewing(vm).index)
        // e_0 is two pages away now: forgotten, so a big album doesn't stay in memory.
        assertEquals(PhotoImage.Loading, imageOf(vm, "e_0"))
        assertTrue(imageOf(vm, "b_0") is PhotoImage.Shown)
        // d_0 was already read: only c_0 and b_0 are new.
        assertEquals(4, photos.reads)
      }

  @Test
  fun offline_aPhotoNotSavedOnThePhone_isMissing_andIsReadAgainOnceBackOnline() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, full = 7)
        network.online = false
        photos.readFailure = PhotoBytesResult.NetworkError

        val vm = viewModel(opened = "a_0")
        assertEquals(PhotoImage.Missing, viewing(vm).current.image)
        assertTrue(viewing(vm).offline)

        photos.readFailure = null
        network.online = true
        runCurrent()

        assertArrayEquals(byteArrayOf(7), (viewing(vm).current.image as PhotoImage.Shown).bytes)
        assertEquals(false, viewing(vm).offline)
      }

  @Test
  fun aPhotoAlreadyOpened_showsOffline_fromThePhonesCache() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, full = 7)
        viewModel(opened = "a_0")
        network.online = false
        photos.readFailure = PhotoBytesResult.NetworkError

        val again = viewModel(opened = "a_0")

        assertArrayEquals(byteArrayOf(7), (viewing(again).current.image as PhotoImage.Shown).bytes)
      }

  @Test
  fun theShownPhoto_deletedBySomeoneElse_givesWayToTheNextOlder_orThePreviousWhenLast() =
      runTest(main.dispatcher) {
        seedFive()
        val vm = viewModel(opened = "c_0")

        photos.deletePhotoDirectly("c_0")
        runCurrent()
        assertEquals("b_0", shownId(vm))

        vm.select("a_0")
        runCurrent()
        photos.deletePhotoDirectly("a_0")
        runCurrent()
        assertEquals("b_0", shownId(vm))
      }

  @Test
  fun theAlbumEmptied_closesThePhoto() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30)
        val vm = viewModel(opened = "a_0")

        photos.deletePhotoDirectly("a_0")
        runCurrent()

        assertEquals(AlbumPhotoUiState.Closed, vm.uiState.value)
      }

  @Test
  fun aPhotoDeletedBeforeItOpened_closes() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30)

        val vm = viewModel(opened = "gone_0")

        assertEquals(AlbumPhotoUiState.Closed, vm.uiState.value)
      }

  @Test
  fun aCachedListingWithoutTheOpenedPhoto_online_waitsForTheServers() =
      runTest(main.dispatcher) {
        val listings = MutableSharedFlow<AlbumPhotos>()
        val photo = seed("a_0", minutesAgo = 30)
        val vm = viewModel(opened = "a_0", repository = scripted(listings))

        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = true))
        runCurrent()
        assertEquals(AlbumPhotoUiState.Loading, vm.uiState.value)

        listings.emit(AlbumPhotos.Photos(listOf(photo), fromCache = false))
        runCurrent()
        assertEquals("a_0", shownId(vm))
      }

  @Test
  fun anAlbumThatCantBeRead_closes() =
      runTest(main.dispatcher) {
        photos.observeFailure = true

        val vm = viewModel(opened = "a_0")

        assertEquals(AlbumPhotoUiState.Closed, vm.uiState.value)
      }

  @Test
  fun noListingWithin10Seconds_closes_soTheScreenNeverStaysLoading() =
      runTest(main.dispatcher) {
        val vm = viewModel(opened = "a_0", repository = scripted(MutableSharedFlow()))

        advanceTimeBy(AlbumPhotoViewModel.LOAD_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(AlbumPhotoUiState.Loading, vm.uiState.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlbumPhotoUiState.Closed, vm.uiState.value)
      }

  @Test
  fun delete_asksFirst_andCancellingKeepsThePhoto() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        val vm = viewModel(opened = "a_0")

        vm.askDelete(pageOf(vm, "a_0"))
        runCurrent()
        assertEquals(
            PhotoDeletion(photos.photoOf(EVENT, "a_0")!!, PhotoDeletion.Stage.CONFIRMING),
            viewing(vm).deletion,
        )

        vm.closeDelete()
        runCurrent()
        assertNull(viewing(vm).deletion)
        assertEquals("a_0", shownId(vm))
      }

  @Test
  fun confirmingDelete_deletesTheOwnPhoto_andShowsTheNextOne() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = LEA)
        seed("b_0", minutesAgo = 20, uploader = STUDENT)
        val vm = viewModel(opened = "b_0")

        vm.askDelete(pageOf(vm, "b_0"))
        vm.confirmDelete()
        runCurrent()

        assertNull(photos.photoOf(EVENT, "b_0"))
        assertEquals("a_0", shownId(vm))
        assertNull(viewing(vm).deletion)
      }

  @Test
  fun deleteOffline_isRefused_keepsThePhoto_andTryAgainDeletesIt() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        seed("b_0", minutesAgo = 20, uploader = STUDENT)
        val vm = viewModel(opened = "b_0")
        photos.deleteFailure = DeletePhotoResult.NetworkError

        vm.askDelete(pageOf(vm, "b_0"))
        vm.confirmDelete()
        runCurrent()
        assertEquals(
            PhotoDeletion(photos.photoOf(EVENT, "b_0")!!, PhotoDeletion.Stage.OFFLINE),
            viewing(vm).deletion,
        )
        assertEquals("b_0", shownId(vm))

        photos.deleteFailure = null
        vm.confirmDelete()
        runCurrent()
        assertNull(photos.photoOf(EVENT, "b_0"))
        assertNull(viewing(vm).deletion)
      }

  @Test
  fun aDeleteThatFails_keepsThePhoto_withTryAgain() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        val vm = viewModel(opened = "a_0")
        photos.deleteFailure = DeletePhotoResult.UnexpectedError

        vm.askDelete(pageOf(vm, "a_0"))
        vm.confirmDelete()
        runCurrent()

        assertEquals(
            PhotoDeletion(photos.photoOf(EVENT, "a_0")!!, PhotoDeletion.Stage.FAILED),
            viewing(vm).deletion,
        )
        assertEquals("a_0", photos.photoOf(EVENT, "a_0")?.id)
      }

  @Test
  fun aDeleteRefusedByTheRules_isAFailure_notASuccess() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        val vm = viewModel(opened = "a_0")
        photos.deleteFailure = DeletePhotoResult.NotAllowed

        vm.askDelete(pageOf(vm, "a_0"))
        vm.confirmDelete()
        runCurrent()

        assertEquals(PhotoDeletion.Stage.FAILED, viewing(vm).deletion?.stage)
      }

  @Test
  fun whileADeleteRuns_tapsOnDeleteCancelOrConfirm_areIgnored_andItDeletesOnce() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        val answer = CompletableDeferred<Unit>()
        var deletes = 0
        val slow =
            object : PhotoRepository by photos {
              override suspend fun delete(photo: Photo): DeletePhotoResult {
                deletes++
                answer.await()
                return photos.delete(photo)
              }
            }
        val vm = viewModel(opened = "a_0", repository = slow)
        val asked = pageOf(vm, "a_0")
        vm.askDelete(asked)
        vm.confirmDelete()
        runCurrent()

        vm.askDelete(asked)
        vm.closeDelete()
        vm.confirmDelete()
        runCurrent()

        assertEquals(PhotoDeletion(asked, PhotoDeletion.Stage.DELETING), viewing(vm).deletion)
        answer.complete(Unit)
        runCurrent()
        assertEquals(1, deletes)
        assertNull(photos.photoOf(EVENT, "a_0"))
      }

  @Test
  fun aDeleteAfterSigningOut_isAFailure_withTryAgain() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        val vm = viewModel(opened = "a_0")
        photos.deleteFailure = DeletePhotoResult.NotSignedIn

        vm.askDelete(pageOf(vm, "a_0"))
        vm.confirmDelete()
        runCurrent()

        assertEquals(PhotoDeletion.Stage.FAILED, viewing(vm).deletion?.stage)
        assertEquals("a_0", photos.photoOf(EVENT, "a_0")?.id)
      }

  @Test
  fun aDeleteThatThrows_isAFailure_withTryAgain_neverStuckDeleting() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        val throwing =
            object : PhotoRepository by photos {
              override suspend fun delete(photo: Photo): DeletePhotoResult =
                  throw IllegalStateException("The Firestore client was terminated")
            }
        val vm = viewModel(opened = "a_0", repository = throwing)

        vm.askDelete(pageOf(vm, "a_0"))
        vm.confirmDelete()
        runCurrent()

        assertEquals(PhotoDeletion.Stage.FAILED, viewing(vm).deletion?.stage)
        assertEquals("a_0", photos.photoOf(EVENT, "a_0")?.id)
      }

  @Test
  fun aDeleteWhoseTaskIsCancelled_goesBackToTheConfirmation_neverStuckDeleting() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        var cancelOnce = true
        val cancelling =
            object : PhotoRepository by photos {
              override suspend fun delete(photo: Photo): DeletePhotoResult {
                if (cancelOnce) {
                  cancelOnce = false
                  throw CancellationException("The delete's task was cancelled")
                }
                return photos.delete(photo)
              }
            }
        val vm = viewModel(opened = "a_0", repository = cancelling)
        val asked = pageOf(vm, "a_0")

        vm.askDelete(asked)
        vm.confirmDelete()
        runCurrent()

        assertEquals(PhotoDeletion(asked, PhotoDeletion.Stage.CONFIRMING), viewing(vm).deletion)
        // Confirming again still works: nothing was left half done.
        vm.confirmDelete()
        runCurrent()
        assertNull(photos.photoOf(EVENT, "a_0"))
      }

  @Test
  fun yourPhotoJustAdded_withoutItsServerTimeYet_opensWithNoTime() =
      runTest(main.dispatcher) {
        // Its create is still on its way: the server's time isn't on this phone yet.
        val justAdded =
            Photo(
                EVENT,
                "a_0",
                STUDENT,
                "upload-a_0",
                PhotoStatus.READY,
                null,
                start.plusSeconds(30L * 86_400),
            )
        photos.seedPhoto(justAdded, PreparedPhoto(byteArrayOf(1), byteArrayOf(0)))

        val vm = viewModel(opened = "a_0")

        assertEquals("a_0", shownId(vm))
        assertNull(viewing(vm).current.takenAt)
        assertEquals(PhotoUploader.You, viewing(vm).current.uploader)
      }

  @Test
  fun confirmingDelete_ofAPhotoGoneMeanwhile_justClosesTheSheet() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        seed("b_0", minutesAgo = 20, uploader = STUDENT)
        val vm = viewModel(opened = "b_0")
        vm.askDelete(pageOf(vm, "b_0"))
        photos.deletePhotoDirectly("b_0")
        runCurrent()
        // The sheet no longer asks about a photo that's gone.
        assertNull(viewing(vm).deletion)

        vm.confirmDelete()
        runCurrent()

        assertNull(viewing(vm).deletion)
        assertEquals("a_0", shownId(vm))
      }

  @Test
  fun aConfirmation_whosePhotoIsReplacedInItsSlot_closes_andNeverDeletesTheReplacement() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 30, uploader = STUDENT)
        seed("b_0", minutesAgo = 20, uploader = STUDENT)
        val vm = viewModel(opened = "b_0")
        vm.askDelete(pageOf(vm, "b_0"))
        runCurrent()

        // Another phone deletes b_0 and adds a new photo in the same slot meanwhile.
        val replacement = photos.replaceInItsSlot("b_0")
        runCurrent()
        assertNull(viewing(vm).deletion)

        vm.confirmDelete()
        runCurrent()
        assertEquals(replacement, photos.photoOf(EVENT, "b_0"))
      }

  @Test
  fun tryAgain_afterThePhotoWasReplacedInItsSlot_neverDeletesTheReplacement() =
      runTest(main.dispatcher) {
        seed("b_0", minutesAgo = 20, uploader = STUDENT)
        val vm = viewModel(opened = "b_0")
        photos.deleteFailure = DeletePhotoResult.NetworkError
        vm.askDelete(pageOf(vm, "b_0"))
        vm.confirmDelete()
        runCurrent()
        assertEquals(PhotoDeletion.Stage.OFFLINE, viewing(vm).deletion?.stage)

        photos.deleteFailure = null
        val replacement = photos.replaceInItsSlot("b_0")
        runCurrent()
        assertNull(viewing(vm).deletion)
        // Try again, as a notice still on screen would.
        vm.confirmDelete()
        runCurrent()

        assertEquals(replacement, photos.photoOf(EVENT, "b_0"))
      }

  @Test
  fun swiping_readsAtMostThreePhotosAtOnce_andSkipsThoseSwipedPastBeforeTheirTurn() =
      runTest(main.dispatcher) {
        // Twelve photos, p11 the newest, so the album lists p11, p10, …, p0.
        for (i in 0..11) seed("p${i}_0", minutesAgo = 100L - i, full = i.toByte())
        val reads = CountingReads(photos)
        photos.readGate = CompletableDeferred()
        val vm = viewModel(opened = "p11_0", repository = reads)

        // Eight swipes while every download is slow.
        for (i in 10 downTo 3) {
          vm.select("p${i}_0")
          runCurrent()
        }
        assertEquals("p3_0", shownId(vm))
        assertEquals(3, reads.most)

        photos.readGate?.complete(Unit)
        runCurrent()

        // The three started first, then only the pages near p3: those swiped past were skipped.
        assertEquals(listOf("p11_0", "p10_0", "p9_0"), reads.started.take(3))
        assertEquals(setOf("p4_0", "p3_0", "p2_0"), reads.started.drop(3).toSet())
        assertEquals(6, reads.started.size)
        assertArrayEquals(byteArrayOf(3), (viewing(vm).current.image as PhotoImage.Shown).bytes)
      }

  @Test
  fun aSlowPhotoSwipedAwayAndBack_isDownloadedOnce() =
      runTest(main.dispatcher) {
        for (i in 0..11) seed("p${i}_0", minutesAgo = 100L - i, full = i.toByte())
        val reads = CountingReads(photos)
        val slow = CompletableDeferred<Unit>()
        reads.gates["p11_0"] = slow
        val vm = viewModel(opened = "p11_0", repository = reads)
        // p11 leaves the pages kept, then comes back while its download still runs.
        for (id in listOf("p10_0", "p9_0", "p8_0", "p9_0", "p10_0")) {
          vm.select(id)
          runCurrent()
        }

        slow.complete(Unit)
        runCurrent()

        assertEquals(1, reads.started.count { it == "p11_0" })
        assertArrayEquals(byteArrayOf(11), (imageOf(vm, "p11_0") as PhotoImage.Shown).bytes)
      }

  /**
   * Records the full-photo downloads started, and the most running at once. A photo with a gate
   * downloads only once its gate completes.
   */
  private class CountingReads(private val photos: FakePhotoRepository) : PhotoRepository by photos {
    val started = mutableListOf<String>()
    val gates = mutableMapOf<String, CompletableDeferred<Unit>>()
    var most = 0
    private var running = 0

    override suspend fun readFullPhoto(photo: Photo): PhotoBytesResult {
      started += photo.id
      running++
      most = maxOf(most, running)
      try {
        gates[photo.id]?.await()
        return photos.readFullPhoto(photo)
      } finally {
        running--
      }
    }
  }

  /** Deletes [id] and adds a new upload in its slot, as another of the student's phones would. */
  private fun FakePhotoRepository.replaceInItsSlot(id: String): Photo {
    val old = requireNotNull(photoOf(EVENT, id))
    deletePhotoDirectly(id)
    val replacement = old.copy(uploadId = "upload-$id-new")
    seedPhoto(replacement, PreparedPhoto(byteArrayOf(9), byteArrayOf(9)))
    return replacement
  }

  /** Deletes the photo [id] as another device would, so the listener drops it. */
  private fun FakePhotoRepository.deletePhotoDirectly(id: String) {
    val photo = requireNotNull(photoOf(EVENT, id))
    val uid = currentUid
    currentUid = photo.uploaderId
    kotlinx.coroutines.runBlocking { delete(photo) }
    currentUid = uid
  }

  private companion object {
    const val EVENT = "event-1"
    const val STUDENT = "student-uid"
    const val LEA = "lea-uid"
    const val TOM = "tom-uid"
    const val ASSOCIATION = "association-uid"
  }
}
