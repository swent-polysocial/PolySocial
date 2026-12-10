// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, test-first, #426; an empty cached
// listing, from Lucas Pinto Ricardo's #618 review); Konstantinos Perdikeas (directed, reviewed and
// owns them).
// Contributors: Claude (Opus 5.5, Anthropic) (a new wait after a failed one, from Lucas Pinto
// Ricardo's #618 review); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the tests of adding photos, #388); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.auth.FakeAuthSessionSource
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.EventResult
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.FakePhotoCache
import com.polysocial.model.photo.FakePhotoPreparer
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoFile
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PhotoUploads
import com.polysocial.model.photo.PreparePhotoResult
import com.polysocial.model.photo.PreparedPhoto
import com.polysocial.model.photo.UploadPhotoResult
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The album screen (#426) with fake repositories and a clock that follows the test's virtual time,
 * from Fri 4 Dec 2026 22:00 UTC, after an event that started at 19:00 that day.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val start = Instant.parse("2026-12-04T22:00:00Z")
  private val clock =
      object : Clock() {
        override fun instant(): Instant = start.plusMillis(main.dispatcher.scheduler.currentTime)

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId) = this
      }
  private val eventStart = Instant.parse("2026-12-04T19:00:00Z")
  private val events =
      FakeEventRepository().apply {
        seed(
            validEvent("Balélec warm-up", eventStart, eventStart.plusSeconds(7_200))
                .copy(id = EVENT)
        )
      }
  private val photos = FakePhotoRepository(currentUid = STUDENT, now = start)
  private val cache = FakePhotoCache()
  private val checkIns = FakeCheckInRepository(currentUid = STUDENT)
  private val auth = FakeAuthRepository(AuthUser(STUDENT, "lea@epfl.ch", isEmailVerified = true))
  private val network = FakeNetworkMonitor(online = true)
  private val preparer = FakePhotoPreparer()

  private fun TestScope.viewModel(
      repository: PhotoRepository = photos,
      events: EventRepository = this@AlbumViewModelTest.events,
      collect: Boolean = true,
  ): AlbumViewModel {
    val vm =
        AlbumViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to EVENT)),
            events,
            repository,
            CachedPhotoReader(repository, cache, clock),
            cache,
            PhotoUploads(
                repository,
                preparer,
                auth,
                FakeAuthSessionSource(STUDENT),
                backgroundScope,
            ),
            checkIns,
            auth,
            network,
            clock,
        )
    if (collect) backgroundScope.launch { vm.uiState.collect {} }
    runCurrent()
    return vm
  }

  /** A photo of the event, [minutesAgo] old, with its thumbnail's bytes [thumb]. */
  private fun seed(
      id: String,
      minutesAgo: Long,
      status: PhotoStatus = PhotoStatus.READY,
      thumb: Byte = 1,
      uploader: String = "someone",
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
    photos.seedPhoto(photo, PreparedPhoto(byteArrayOf(9), byteArrayOf(thumb)))
    return photo
  }

  private fun loaded(vm: AlbumViewModel) = vm.uiState.value as AlbumUiState.Loaded

  private fun thumbnailOf(vm: AlbumViewModel, id: String) =
      loaded(vm).tiles.single { it.photo.id == id }.thumbnail

  @Test
  fun theAlbum_showsTheEventAndItsReadyPhotos_newestFirst_withTheirThumbnails_notOwnUploads() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 90, thumb = 1)
        seed("b_0", minutesAgo = 30, thumb = 2)
        // The viewer's own upload is listed while it runs, but the album waits until it's ready.
        seed("c_0", minutesAgo = 10, status = PhotoStatus.UPLOADING, uploader = STUDENT)

        val vm = viewModel()

        val state = loaded(vm)
        assertEquals("Balélec warm-up", state.title)
        assertEquals(LocalDate.of(2026, 12, 4), state.date)
        assertEquals(listOf("b_0", "a_0"), state.tiles.map { it.photo.id })
        assertArrayEquals(
            byteArrayOf(2),
            (thumbnailOf(vm, "b_0") as AlbumThumbnail.Shown).bytes,
        )
        assertFalse(state.offline)
      }

  @Test
  fun anAlbumWithoutPhotos_isLoadedAndEmpty() =
      runTest(main.dispatcher) {
        val vm = viewModel()

        assertTrue(loaded(vm).tiles.isEmpty())
      }

  @Test
  fun aPhotoSomeoneAddsOrDeletes_appearsOrGoesByItself() =
      runTest(main.dispatcher) {
        val first = seed("a_0", minutesAgo = 60)
        val vm = viewModel()

        seed("b_0", minutesAgo = 5)
        runCurrent()
        assertEquals(listOf("b_0", "a_0"), loaded(vm).tiles.map { it.photo.id })

        photos.currentUid = "someone"
        photos.delete(first)
        runCurrent()
        assertEquals(listOf("b_0"), loaded(vm).tiles.map { it.photo.id })
      }

  @Test
  fun whileThumbnailsAreRead_theirTilesAreLoading() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        photos.readGate = CompletableDeferred()

        val vm = viewModel()
        assertEquals(AlbumThumbnail.Loading, thumbnailOf(vm, "a_0"))

        photos.readGate?.complete(Unit)
        runCurrent()
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
      }

  @Test
  fun thumbnails_areReadFourAtATime() =
      runTest(main.dispatcher) {
        repeat(6) { seed("p_$it", minutesAgo = it.toLong()) }
        val gate = CompletableDeferred<Unit>()
        var started = 0
        val slow =
            object : PhotoRepository by photos {
              override suspend fun readThumbnail(photo: Photo): PhotoBytesResult {
                started++
                gate.await()
                return photos.readThumbnail(photo)
              }
            }

        val vm = viewModel(slow)
        assertEquals(AlbumViewModel.PARALLEL_READS, started)

        gate.complete(Unit)
        runCurrent()
        assertEquals(6, started)
        assertTrue(loaded(vm).tiles.all { it.thumbnail is AlbumThumbnail.Shown })
      }

  @Test
  fun aThumbnailAlreadyCached_isShownWithoutDownloadingIt() =
      runTest(main.dispatcher) {
        val photo = seed("a_0", minutesAgo = 60)
        cache.store(photo, PhotoFile.THUMBNAIL, byteArrayOf(7), cache.session)

        val vm = viewModel()

        assertArrayEquals(byteArrayOf(7), (thumbnailOf(vm, "a_0") as AlbumThumbnail.Shown).bytes)
        assertEquals(0, photos.reads)
      }

  @Test
  fun offline_theCachedAlbumShowsTheBanner_andAThumbnailNotSavedIsMissing() =
      runTest(main.dispatcher) {
        val saved = seed("a_0", minutesAgo = 60)
        seed("b_0", minutesAgo = 30)
        cache.store(saved, PhotoFile.THUMBNAIL, byteArrayOf(7), cache.session)
        photos.fromCache = true
        photos.readFailure = PhotoBytesResult.NetworkError
        network.online = false

        val vm = viewModel()

        assertTrue(loaded(vm).offline)
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
        assertEquals(AlbumThumbnail.Missing, thumbnailOf(vm, "b_0"))
      }

  @Test
  fun aCachedAlbumWhileOnline_showsNoBanner() =
      runTest(main.dispatcher) {
        // Not empty: an empty cached listing online keeps loading (see the tests below).
        seed("a_0", minutesAgo = 30)
        photos.fromCache = true

        val vm = viewModel()

        assertFalse(loaded(vm).offline)
      }

  @Test
  fun aMissingThumbnail_isReadAgainOnceBackOnline() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        photos.readFailure = PhotoBytesResult.NetworkError
        network.online = false
        val vm = viewModel()
        assertEquals(AlbumThumbnail.Missing, thumbnailOf(vm, "a_0"))

        photos.readFailure = null
        network.online = true
        runCurrent()

        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
      }

  @Test
  fun aThumbnailThatFailsOnline_isMissingUntilRetry_orTheNextListing() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        photos.readFailure = PhotoBytesResult.UnexpectedError
        val vm = viewModel()
        assertEquals(AlbumThumbnail.Missing, thumbnailOf(vm, "a_0"))

        photos.readFailure = null
        vm.retry()
        runCurrent()

        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
      }

  @Test
  fun anAlbumThatCantBeRead_failed_andRetryReadsItAgain() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        photos.observeFailure = true
        val vm = viewModel()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)

        photos.observeFailure = false
        vm.retry()
        runCurrent()

        assertEquals(listOf("a_0"), loaded(vm).tiles.map { it.photo.id })
      }

  /** The album's listings as the test emits them, like a Firestore listener. */
  private fun scripted(listings: MutableSharedFlow<AlbumPhotos>) =
      object : PhotoRepository by photos {
        override fun observePhotos(eventId: String): Flow<AlbumPhotos> = listings
      }

  @Test
  fun aFirstVisitOnline_withAnEmptyCachedListing_keepsLoading_untilTheServersListing() =
      runTest(main.dispatcher) {
        // The cache holds nothing yet, but the album has a photo (#618 review).
        val listings = MutableSharedFlow<AlbumPhotos>()
        val photo = seed("a_0", minutesAgo = 30)
        val vm = viewModel(scripted(listings))

        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = true))
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)

        listings.emit(AlbumPhotos.Photos(listOf(photo), fromCache = false))
        runCurrent()
        assertEquals(listOf("a_0"), loaded(vm).tiles.map { it.photo.id })
      }

  @Test
  fun anEmptyCachedListingOnline_withoutTheServers_failsAfter10Seconds() =
      runTest(main.dispatcher) {
        val listings = MutableSharedFlow<AlbumPhotos>()
        val vm = viewModel(scripted(listings))
        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = true))

        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)
      }

  @Test
  fun offline_anEmptyCachedListing_isEmptyOffline_notAConfirmedEmptyAlbum() =
      runTest(main.dispatcher) {
        network.online = false
        photos.fromCache = true

        val vm = viewModel()

        // The screen then says nothing is saved on this device, not "No photos yet".
        assertTrue(loaded(vm).tiles.isEmpty())
        assertTrue(loaded(vm).offline)
      }

  @Test
  fun backOnline_afterAnEmptyOfflineAlbum_waitsForTheServer_againWithin10Seconds() =
      runTest(main.dispatcher) {
        network.online = false
        val listings = MutableSharedFlow<AlbumPhotos>()
        val vm = viewModel(scripted(listings))
        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = true))
        runCurrent()
        assertTrue(loaded(vm).offline)
        // Shown offline for longer than the first wait: the new wait starts when loading again.
        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS * 2)

        network.online = true
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)
        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)
      }

  @Test
  fun backOnline_afterTheFirstWaitFailed_andAnEmptyOfflineAlbum_waitsAgainWithin10Seconds() =
      runTest(main.dispatcher) {
        // Lucas's review of #618: the first wait has already failed when the listing comes.
        val listings = MutableSharedFlow<AlbumPhotos>()
        val vm = viewModel(scripted(listings))
        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)
        network.online = false
        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = true))
        runCurrent()
        assertTrue(loaded(vm).offline)

        network.online = true
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)
        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)
      }

  @Test
  fun anAlbumThatDoesntAnswer_failsAfter10Seconds_andALateListingStillReplacesIt() =
      runTest(main.dispatcher) {
        val listings = MutableSharedFlow<AlbumPhotos>()
        val silent =
            object : PhotoRepository by photos {
              override fun observePhotos(eventId: String): Flow<AlbumPhotos> = listings
            }
        val vm = viewModel(silent)
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)

        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(AlbumUiState.Loading("Balélec warm-up"), vm.uiState.value)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)

        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = false))
        runCurrent()
        assertTrue(loaded(vm).tiles.isEmpty())
      }

  @Test
  fun aListing_doesntFailLater() =
      runTest(main.dispatcher) {
        val vm = viewModel()

        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS * 2)
        runCurrent()

        loaded(vm)
      }

  @Test
  fun aStudentWhoCheckedIn_wasThere() =
      runTest(main.dispatcher) {
        checkIns.seedCheckIn(EVENT, STUDENT, eventStart)

        val vm = viewModel()

        assertTrue(loaded(vm).wereThere)
      }

  @Test
  fun aStudentNotCheckedIn_isNotSaidToHaveBeenThere() =
      runTest(main.dispatcher) {
        val vm = viewModel()

        assertFalse(loaded(vm).wereThere)
      }

  @Test
  fun anAssociation_isNeverSaidToHaveBeenThere_norReadsACheckIn() =
      runTest(main.dispatcher) {
        auth.user = AuthUser(STUDENT, "events@agepoly.ch", isEmailVerified = true)
        checkIns.seedCheckIn(EVENT, STUDENT, eventStart)

        val vm = viewModel()

        assertFalse(loaded(vm).wereThere)
      }

  @Test
  fun aServerListing_keepsOnlyItsPhotosInTheCache_butACachedOneKeepsEverything() =
      runTest(main.dispatcher) {
        val gone =
            Photo(
                EVENT,
                "gone_0",
                "someone",
                "upload-gone",
                PhotoStatus.READY,
                start,
                start.plusSeconds(86_400),
            )
        cache.store(gone, PhotoFile.THUMBNAIL, byteArrayOf(5), cache.session)
        photos.fromCache = true
        viewModel()
        assertTrue(cache.contains(gone, PhotoFile.THUMBNAIL))

        photos.fromCache = false
        viewModel()

        assertFalse(cache.contains(gone, PhotoFile.THUMBNAIL))
      }

  @Test
  fun theEventUnreadable_stillShowsTheAlbum_withoutATitle() =
      runTest(main.dispatcher) {
        events.remove(EVENT)
        seed("a_0", minutesAgo = 60)

        val vm = viewModel()

        assertEquals(null, loaded(vm).title)
        assertEquals(1, loaded(vm).tiles.size)
      }

  @Test
  fun leavingForMoreThan5Seconds_showsTheAlbumAgainAtOnce_withoutReadingItsThumbnailsAgain() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        val vm = viewModel(collect = false)
        val states = mutableListOf<AlbumUiState>()
        val first = backgroundScope.launch { vm.uiState.collect { states += it } }
        runCurrent()
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
        first.cancel()
        advanceTimeBy(6_000)
        runCurrent()
        states.clear()

        backgroundScope.launch { vm.uiState.collect { states += it } }
        runCurrent()

        assertTrue(states.none { it is AlbumUiState.Loading })
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
        assertEquals("Balélec warm-up", loaded(vm).title)
        assertEquals(1, photos.reads)
      }

  @Test
  fun retry_readsAgainOnlyTheThumbnailsThatCouldntBeRead() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        val vm = viewModel()
        assertEquals(1, photos.reads)

        vm.retry()
        runCurrent()

        assertEquals(1, photos.reads)
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
      }

  @Test
  fun aTitleThatComesAfterTheTimeout_keepsTheFailure() =
      runTest(main.dispatcher) {
        val listings = MutableSharedFlow<AlbumPhotos>()
        val silent =
            object : PhotoRepository by photos {
              override fun observePhotos(eventId: String): Flow<AlbumPhotos> = listings
            }
        val header = MutableSharedFlow<EventResult>()
        val slowEvent =
            object : EventRepository by events {
              override fun getEvent(id: String): Flow<EventResult> = header
            }
        val vm = viewModel(silent, slowEvent)
        advanceTimeBy(AlbumViewModel.LOAD_TIMEOUT_MILLIS)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)

        header.emit(events.getEvent(EVENT).first { it is EventResult.Found })
        runCurrent()

        assertEquals(AlbumUiState.Failed, vm.uiState.value)
      }

  @Test
  fun aPhotoDeletedWhileItsThumbnailIsDownloaded_isNeitherShownNorKeptOnThePhone() =
      runTest(main.dispatcher) {
        val photo = seed("a_0", minutesAgo = 60)
        val gate = CompletableDeferred<Unit>()
        // Like Storage, whose files outlive their document until deletePhotoFiles runs.
        val lagging =
            object : PhotoRepository by photos {
              override suspend fun readThumbnail(photo: Photo): PhotoBytesResult {
                gate.await()
                return PhotoBytesResult.Bytes(byteArrayOf(1))
              }
            }
        val vm = viewModel(lagging)
        assertEquals(AlbumThumbnail.Loading, thumbnailOf(vm, "a_0"))

        photos.currentUid = "someone"
        photos.delete(photo)
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertTrue(loaded(vm).tiles.isEmpty())
        assertFalse(cache.contains(photo, PhotoFile.THUMBNAIL))
      }

  @Test
  fun aSlotUsedAgain_showsTheNewUploadsThumbnail() =
      runTest(main.dispatcher) {
        val old = seed("a_0", minutesAgo = 60, thumb = 1)
        val vm = viewModel()
        assertArrayEquals(byteArrayOf(1), (thumbnailOf(vm, "a_0") as AlbumThumbnail.Shown).bytes)

        photos.seedPhoto(
            old.copy(uploadId = "upload-new"),
            PreparedPhoto(byteArrayOf(9), byteArrayOf(2)),
        )
        runCurrent()

        assertArrayEquals(byteArrayOf(2), (thumbnailOf(vm, "a_0") as AlbumThumbnail.Shown).bytes)
      }

  @Test
  fun aThumbnailMissingOnline_isNotReadAgainAtEachListenerEvent_onlyWhenThePhotosChange() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        photos.readFailure = PhotoBytesResult.UnexpectedError
        val vm = viewModel()
        assertEquals(AlbumThumbnail.Missing, thumbnailOf(vm, "a_0"))
        photos.readFailure = null

        // A check-in arriving changes the screen, not the photos.
        checkIns.seedCheckIn(EVENT, STUDENT, start)
        runCurrent()
        assertEquals(AlbumThumbnail.Missing, thumbnailOf(vm, "a_0"))
        assertTrue(loaded(vm).wereThere)

        seed("b_0", minutesAgo = 5)
        runCurrent()
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)
      }

  @Test
  fun offline_aMissingThumbnailIsNotReadAgain_whenThePhotosChange() =
      runTest(main.dispatcher) {
        seed("a_0", minutesAgo = 60)
        val asked = mutableListOf<String>()
        val offline =
            object : PhotoRepository by photos {
              override suspend fun readThumbnail(photo: Photo): PhotoBytesResult {
                asked += photo.id
                return PhotoBytesResult.NetworkError
              }
            }
        network.online = false
        val vm = viewModel(offline)

        seed("b_0", minutesAgo = 5)
        runCurrent()

        assertEquals(AlbumThumbnail.Missing, thumbnailOf(vm, "a_0"))
        assertEquals(listOf("a_0", "b_0"), asked)
      }

  @Test
  fun aListenerThatFailsAfterAListing_keepsTheThumbnailsRead_forRetry() =
      runTest(main.dispatcher) {
        val photo = seed("a_0", minutesAgo = 60)
        val listings = MutableSharedFlow<AlbumPhotos>(replay = 1)
        val failing =
            object : PhotoRepository by photos {
              override fun observePhotos(eventId: String): Flow<AlbumPhotos> = listings
            }
        listings.emit(AlbumPhotos.Photos(listOf(photo), fromCache = false))
        val vm = viewModel(failing)
        val states = mutableListOf<AlbumUiState>()
        backgroundScope.launch { vm.uiState.collect { states += it } }
        runCurrent()
        assertTrue(thumbnailOf(vm, "a_0") is AlbumThumbnail.Shown)

        listings.emit(AlbumPhotos.Error)
        runCurrent()
        assertEquals(AlbumUiState.Failed, vm.uiState.value)
        listings.emit(AlbumPhotos.Photos(listOf(photo), fromCache = false))
        vm.retry()
        runCurrent()

        val afterRetry = states.dropWhile { it != AlbumUiState.Failed }.drop(1)
        assertTrue(afterRetry.isNotEmpty())
        assertTrue(
            afterRetry.all { state ->
              (state as AlbumUiState.Loaded).tiles.all { it.thumbnail is AlbumThumbnail.Shown }
            }
        )
      }

  // Adding photos (#388). The clock is 3 hours after the start: adding is open until Fri 11 Dec.

  private val firstUri = mockk<Uri>()
  private val secondUri = mockk<Uri>()

  /** The album of a student who checked in, with Add photos open. */
  private fun TestScope.checkedIn(): AlbumViewModel {
    checkIns.seedCheckIn(EVENT, STUDENT, eventStart)
    return viewModel()
  }

  private fun adding(vm: AlbumViewModel) = loaded(vm).adding

  @Test
  fun aStudentWhoCheckedIn_canAddUpTo10Photos_until7DaysAfterTheEvent() =
      runTest(main.dispatcher) {
        val vm = checkedIn()

        assertEquals(AddPhotos.Open(10, LocalDate.of(2026, 12, 11), 0), adding(vm))
        assertEquals(emptyList<UploadTile>(), loaded(vm).uploads)
      }

  @Test
  fun aStudentWhoDidntCheckIn_cantAdd_butAnOrganizerCan() =
      runTest(main.dispatcher) {
        assertEquals(AddPhotos.Hidden, adding(viewModel()))

        events.remove(EVENT)
        events.seed(
            validEvent("Balélec warm-up", eventStart, eventStart.plusSeconds(7_200))
                .copy(id = EVENT, organizerIds = listOf(STUDENT))
        )
        assertEquals(AddPhotos.Open(10, LocalDate.of(2026, 12, 11), 0), adding(viewModel()))
      }

  @Test
  fun addPhotos_opensThePickerForThePhotosLeft_andAddsThemInOrder() =
      runTest(main.dispatcher) {
        seed("${STUDENT}_0", minutesAgo = 20, uploader = STUDENT)
        val vm = checkedIn()

        vm.addPhotos()
        assertEquals(AlbumPick.Photos(9), vm.pick.value)

        vm.pickerOpened()
        vm.onPicked(listOf(firstUri, secondUri))
        runCurrent()

        assertEquals(null, vm.pick.value)
        assertEquals(listOf(firstUri, secondUri), preparer.prepared)
        assertEquals(PhotoStatus.READY, photos.photoOf(EVENT, "${STUDENT}_1")?.status)
        assertEquals(PhotoStatus.READY, photos.photoOf(EVENT, "${STUDENT}_2")?.status)
        assertEquals(AddPhotos.Open(7, LocalDate.of(2026, 12, 11), 0), adding(vm))
      }

  @Test
  fun aCancelledPicker_addsNothing_andAnAnswerWithNoPickerOpenIsIgnored() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        // No picker open: an answer is ignored.
        vm.onPicked(listOf(firstUri))
        runCurrent()
        assertEquals(emptyList<Uri>(), preparer.prepared)

        vm.addPhotos()
        vm.pickerOpened()
        vm.onPicked(emptyList())
        runCurrent()

        assertEquals(null, vm.pick.value)
        assertEquals(emptyList<Uri>(), preparer.prepared)
      }

  @Test
  fun morePhotosThanLeft_onlyThoseLeftAreAdded() =
      runTest(main.dispatcher) {
        (0 until 9).forEach { seed("${STUDENT}_$it", minutesAgo = 20L + it, uploader = STUDENT) }
        val vm = checkedIn()

        vm.addPhotos()
        vm.pickerOpened()
        vm.onPicked(listOf(firstUri, secondUri))
        runCurrent()

        assertEquals(listOf(firstUri), preparer.prepared)
        assertEquals(AddPhotos.Open(0, LocalDate.of(2026, 12, 11), 0), adding(vm))
        // At the limit, the button does nothing.
        vm.addPhotos()
        assertEquals(null, vm.pick.value)
      }

  @Test
  fun whileSending_theBarCountsThem_theTilesShowProgress_andAddPhotosWaits() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        photos.uploadGate = CompletableDeferred()
        vm.addPhotos()
        vm.pickerOpened()
        vm.onPicked(listOf(firstUri, secondUri))
        runCurrent()

        assertEquals(AddPhotos.Open(8, LocalDate.of(2026, 12, 11), 2), adding(vm))
        assertEquals(2, loaded(vm).uploads.count { it is UploadTile.Sending })
        vm.addPhotos()
        assertEquals(null, vm.pick.value)

        photos.uploadGate!!.complete(Unit)
        runCurrent()
        assertEquals(emptyList<UploadTile>(), loaded(vm).uploads)
        assertEquals(2, loaded(vm).tiles.size)
      }

  @Test
  fun offline_addPhotosSaysSo_andTryAgainOnceOnlineOpensThePicker() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        network.online = false
        runCurrent()

        vm.addPhotos()
        assertEquals(AlbumNotice.Offline, vm.notice.value)
        assertEquals(null, vm.pick.value)
        vm.tryAgain()
        assertEquals(AlbumNotice.Offline, vm.notice.value)

        network.online = true
        runCurrent()
        vm.tryAgain()
        assertEquals(null, vm.notice.value)
        assertEquals(AlbumPick.Photos(10), vm.pick.value)
      }

  @Test
  fun aFailedUpload_showsRetry_whichSendsItAgainInItsSlot() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        photos.failAfterDocument = true
        vm.addPhotos()
        vm.pickerOpened()
        vm.onPicked(listOf(firstUri))
        runCurrent()
        val failed = loaded(vm).uploads.single() as UploadTile.Failed
        // Its document holds a slot, so it isn't counted twice.
        assertEquals(AddPhotos.Open(9, LocalDate.of(2026, 12, 11), 0), adding(vm))

        photos.failAfterDocument = false
        vm.retryUpload(failed)
        runCurrent()

        assertEquals(PhotoStatus.READY, photos.photoOf(EVENT, "${STUDENT}_0")?.status)
        assertEquals(emptyList<UploadTile>(), loaded(vm).uploads)
      }

  @Test
  fun aPhotoLeftUploading_isRetriedByPickingItAgain_inItsOwnSlot() =
      runTest(main.dispatcher) {
        val left = seed("${STUDENT}_3", minutesAgo = 20, PhotoStatus.UPLOADING, uploader = STUDENT)
        val vm = checkedIn()
        val tile = loaded(vm).uploads.single()
        assertEquals(UploadTile.Lost(left), tile)

        vm.retryUpload(tile)
        assertEquals(AlbumPick.Again(left), vm.pick.value)
        vm.pickerOpened()
        assertEquals(null, vm.pick.value)
        vm.onPicked(listOf(secondUri))
        runCurrent()

        assertEquals(listOf(secondUri), preparer.prepared)
        assertEquals(PhotoStatus.READY, photos.photoOf(EVENT, "${STUDENT}_3")?.status)
        assertEquals(null, photos.photoOf(EVENT, "${STUDENT}_0"))
      }

  @Test
  fun offline_retryOnAFailedUpload_saysSo_andTryAgainRetriesIt() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        photos.uploadFailure = UploadPhotoResult.NetworkError
        vm.addPhotos()
        vm.pickerOpened()
        vm.onPicked(listOf(firstUri))
        runCurrent()
        photos.uploadFailure = null
        network.online = false
        runCurrent()

        vm.retryUpload(loaded(vm).uploads.single())
        runCurrent()
        assertEquals(AlbumNotice.Offline, vm.notice.value)
        assertTrue(loaded(vm).uploads.single() is UploadTile.Failed)

        network.online = true
        runCurrent()
        vm.tryAgain()
        runCurrent()
        assertEquals(emptyList<UploadTile>(), loaded(vm).uploads)
      }

  @Test
  fun photosThatCouldntBeAdded_showANotice_forAFewSeconds() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        preparer.result = PreparePhotoResult.Unreadable
        vm.addPhotos()
        vm.pickerOpened()
        vm.onPicked(listOf(firstUri, secondUri))
        runCurrent()

        assertEquals(AlbumNotice.NotAdded(2), vm.notice.value)
        assertEquals(emptyList<UploadTile>(), loaded(vm).uploads)
        advanceTimeBy(AlbumViewModel.NOTICE_MILLIS - 1)
        runCurrent()
        assertEquals(AlbumNotice.NotAdded(2), vm.notice.value)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(null, vm.notice.value)
      }

  @Test
  fun dismissNotice_closesIt_andTryAgainThenDoesNothing() =
      runTest(main.dispatcher) {
        val vm = checkedIn()
        network.online = false
        runCurrent()
        vm.addPhotos()

        vm.dismissNotice()
        network.online = true
        runCurrent()
        vm.tryAgain()

        assertEquals(null, vm.notice.value)
        assertEquals(null, vm.pick.value)
      }

  private companion object {
    const val EVENT = "event-1"
    const val STUDENT = "student-1"
  }
}
