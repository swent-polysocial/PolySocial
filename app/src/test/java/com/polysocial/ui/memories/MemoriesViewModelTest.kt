// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, test-first, #394); Konstantinos
// Perdikeas (directed, reviewed and owns them).
package com.polysocial.ui.memories

import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.Event
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.FakePhotoCache
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.MemoriesRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoFile
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PreparedPhoto
import com.polysocial.model.photo.photoId
import com.polysocial.model.registration.ChosenEventsRepository
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.registration.MyRegistrationsResult
import com.polysocial.model.registration.RegistrationRepository
import com.polysocial.ui.event.album.AlbumThumbnail
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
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
 * The Memories screen's states (#394), with the real [MemoriesRepository] over fake repositories
 * and a clock that follows the test's virtual time, from Tue 15 Dec 2026 12:00 UTC.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoriesViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val start = Instant.parse("2026-12-15T12:00:00Z")
  private val clock =
      object : Clock() {
        override fun instant(): Instant = start.plusMillis(main.dispatcher.scheduler.currentTime)

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId) = this
      }
  private val registrations = GatedRegistrations(FakeRegistrationRepository(currentUid = STUDENT))
  private val events = FakeEventRepository(currentUid = STUDENT, now = start)
  private val photos = FakePhotoRepository(currentUid = STUDENT, now = start)
  private val cache = FakePhotoCache()
  private val network = FakeNetworkMonitor(online = true)

  private fun TestScope.viewModel(repository: PhotoRepository = photos): MemoriesViewModel {
    val vm =
        MemoriesViewModel(
            MemoriesRepository(
                ChosenEventsRepository(registrations, events),
                repository,
                cache,
                clock,
            ),
            CachedPhotoReader(repository, cache, clock),
            network,
            clock,
        )
    backgroundScope.launch { vm.uiState.collect {} }
    runCurrent()
    return vm
  }

  /** A past event [id] the student registered for, that started [daysAgo] days ago at 19:00. */
  private fun went(id: String, title: String, daysAgo: Long): Event {
    val startTime = Instant.parse("2026-12-15T19:00:00Z") - Duration.ofDays(daysAgo)
    val event =
        validEvent(title = title, startTime = startTime, endTime = startTime + Duration.ofHours(3))
            .copy(id = id)
    events.seed(event)
    registrations.delegate.seedRegistration(id, STUDENT)
    return event
  }

  /** A ready photo of [event], [hoursAgo] old, with its thumbnail's bytes [thumb]. */
  private fun seed(event: Event, slot: Int, hoursAgo: Long, thumb: Byte = 1): Photo {
    val photo =
        Photo(
            event.id,
            photoId("someone", slot),
            "someone",
            "upload-$slot",
            PhotoStatus.READY,
            start - Duration.ofHours(hoursAgo),
            checkInWindow(event).expiresAt,
        )
    photos.seedPhoto(photo, PreparedPhoto(byteArrayOf(9), byteArrayOf(thumb)))
    return photo
  }

  private fun loaded(vm: MemoriesViewModel) = vm.uiState.value as MemoriesUiState.Loaded

  @Test
  fun showsEachPastEventWithItsPhotos_latestFirst_withTheirThumbnails() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        val quiz = went("quiz", "Satellite quiz night", daysAgo = 20)
        seed(quiz, 0, hoursAgo = 400, thumb = 3)
        seed(climbing, 0, hoursAgo = 70, thumb = 1)
        seed(climbing, 1, hoursAgo = 60, thumb = 2)

        val state = loaded(viewModel())

        assertEquals(listOf("climbing", "quiz"), state.events.map { it.eventId })
        val first = state.events[0]
        assertEquals("Climbing night", first.title)
        assertEquals(LocalDate.of(2026, 12, 12), first.date)
        assertEquals(listOf("someone_1", "someone_0"), first.tiles.map { it.photo.id })
        assertArrayEquals(byteArrayOf(2), (first.tiles[0].thumbnail as AlbumThumbnail.Shown).bytes)
        assertEquals("Satellite quiz night", state.events[1].title)
        assertFalse(state.offline)
        assertFalse(state.partlyFailed)
      }

  @Test
  fun withoutPhotos_isLoadedAndEmpty() =
      runTest(main.dispatcher) {
        went("climbing", "Climbing night", daysAgo = 3)

        val state = loaded(viewModel())

        assertTrue(state.events.isEmpty())
        assertFalse(state.offline)
      }

  @Test
  fun whenTheRegistrationsCantBeRead_andNothingIsShown_itCouldntLoad() =
      runTest(main.dispatcher) {
        // Not "No memories yet": the events the student went to may be among those not read.
        went("climbing", "Climbing night", daysAgo = 3)
        registrations.delegate.readFailure = true

        assertEquals(MemoriesUiState.Failed, viewModel().uiState.value)
      }

  @Test
  fun whenSomeAlbumsFailToLoad_theOthersAreShown_withARetryNote() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        val quiz = went("quiz", "Satellite quiz night", daysAgo = 20)
        seed(climbing, 0, hoursAgo = 70)
        seed(quiz, 0, hoursAgo = 400)
        val albums = FailingAlbums(photos, failing = mutableSetOf("climbing"))

        val state = loaded(viewModel(albums))

        assertEquals(listOf("quiz"), state.events.map { it.eventId })
        assertTrue(state.partlyFailed)
      }

  @Test
  fun whenEveryAlbumFailsToLoad_itCouldntLoad_notNoMemoriesYet() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        val albums = FailingAlbums(photos, failing = mutableSetOf("climbing"))

        assertEquals(MemoriesUiState.Failed, viewModel(albums).uiState.value)
      }

  @Test
  fun anAlbumTheStudentCanNoLongerRead_isLeftOutWithoutANote() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        val quiz = went("quiz", "Satellite quiz night", daysAgo = 20)
        seed(climbing, 0, hoursAgo = 70)
        seed(quiz, 0, hoursAgo = 400)
        val albums = FailingAlbums(photos, refused = setOf("climbing"))

        val state = loaded(viewModel(albums))

        assertEquals(listOf("quiz"), state.events.map { it.eventId })
        assertFalse(state.partlyFailed)
      }

  @Test
  fun tryAgain_afterAnAlbumFailed_readsItAgain() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        val quiz = went("quiz", "Satellite quiz night", daysAgo = 20)
        seed(climbing, 0, hoursAgo = 70)
        seed(quiz, 0, hoursAgo = 400)
        val albums = FailingAlbums(photos, failing = mutableSetOf("climbing"))
        val vm = viewModel(albums)
        assertTrue(loaded(vm).partlyFailed)

        albums.failing.clear()
        vm.retry()
        runCurrent()

        assertEquals(listOf("climbing", "quiz"), loaded(vm).events.map { it.eventId })
        assertFalse(loaded(vm).partlyFailed)
      }

  @Test
  fun aTryAgainThatFailsEntirely_couldntLoad_withoutTheLastPhotos() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        val albums = FailingAlbums(photos)
        val vm = viewModel(albums)
        assertFalse(loaded(vm).partlyFailed)

        albums.failing += "climbing"
        vm.retry()
        runCurrent()

        assertEquals(MemoriesUiState.Failed, vm.uiState.value)
      }

  @Test
  fun aPhotoDeletedWhileAnotherAlbumFails_isGone_andItCouldntLoad() =
      runTest(main.dispatcher) {
        // Lucas's sequence on #682: Climbing night shows its one photo, Quiz night fails.
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        went("quiz", "Satellite quiz night", daysAgo = 20)
        val photo = seed(climbing, 0, hoursAgo = 70)
        val albums = FailingAlbums(photos, failing = mutableSetOf("quiz"))
        val vm = viewModel(albums)
        assertEquals(listOf("climbing"), loaded(vm).events.map { it.eventId })
        assertTrue(loaded(vm).partlyFailed)

        // The uploader deletes it; Climbing night's listener confirms the album is empty.
        photos.currentUid = "someone"
        photos.delete(photo)
        runCurrent()

        assertEquals(MemoriesUiState.Failed, vm.uiState.value)
        // Try again doesn't bring it back while the new read is under way.
        vm.retry()
        runCurrent()
        assertEquals(MemoriesUiState.Failed, vm.uiState.value)
      }

  @Test
  fun whenTheEventsCantBeRead_itCouldntLoad() =
      runTest(main.dispatcher) {
        registrations.delegate.readFailure = true
        events.privateEventsFailure = true
        events.organizedPublicEventsFailure = true

        assertEquals(MemoriesUiState.Failed, viewModel().uiState.value)
      }

  @Test
  fun whileTheEventsHaventAnswered_itIsLoading_thenAfterTenSeconds_itCouldntLoad() =
      runTest(main.dispatcher) {
        went("climbing", "Climbing night", daysAgo = 3)
        registrations.held = true
        val vm = viewModel()
        assertEquals(MemoriesUiState.Loading, vm.uiState.value)

        advanceTimeBy(MemoriesViewModel.LOAD_TIMEOUT_MILLIS - 1)
        runCurrent()
        assertEquals(MemoriesUiState.Loading, vm.uiState.value)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(MemoriesUiState.Failed, vm.uiState.value)
      }

  @Test
  fun tryAgain_readsTheMemoriesAgain() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        registrations.held = true
        val vm = viewModel()
        advanceTimeBy(MemoriesViewModel.LOAD_TIMEOUT_MILLIS)
        runCurrent()
        assertEquals(MemoriesUiState.Failed, vm.uiState.value)

        registrations.held = false
        vm.retry()
        runCurrent()

        assertEquals(listOf("climbing"), loaded(vm).events.map { it.eventId })
      }

  @Test
  fun aLateAnswerAfterTheTimeout_replacesCouldntLoad() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        registrations.held = true
        val vm = viewModel()
        advanceTimeBy(MemoriesViewModel.LOAD_TIMEOUT_MILLIS)
        runCurrent()

        registrations.release()
        runCurrent()

        assertEquals(listOf("climbing"), loaded(vm).events.map { it.eventId })
      }

  @Test
  fun loadingAgainAfterALateListing_startsANewWait() =
      runTest(main.dispatcher) {
        went("climbing", "Climbing night", daysAgo = 3)
        photos.fromCache = true
        network.online = false
        registrations.held = true
        val vm = viewModel()
        advanceTimeBy(MemoriesViewModel.LOAD_TIMEOUT_MILLIS)
        runCurrent()
        registrations.release()
        runCurrent()
        assertTrue(loaded(vm).events.isEmpty())

        // Back online, the empty cached listing waits for the server's again.
        network.online = true
        runCurrent()
        assertEquals(MemoriesUiState.Loading, vm.uiState.value)
        advanceTimeBy(MemoriesViewModel.LOAD_TIMEOUT_MILLIS)
        runCurrent()
        assertEquals(MemoriesUiState.Failed, vm.uiState.value)
      }

  @Test
  fun tryAgain_keepsShowingTheLastListingWhileItReads_withoutLoading() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        val vm = viewModel()
        assertEquals(1, loaded(vm).events.size)
        val shown = mutableListOf<MemoriesUiState>()
        backgroundScope.launch { vm.uiState.collect { shown += it } }
        runCurrent()

        registrations.held = true
        vm.retry()
        runCurrent()

        assertEquals(listOf("climbing"), loaded(vm).events.map { it.eventId })
        assertFalse(shown.any { it == MemoriesUiState.Loading })
      }

  @Test
  fun aLoadedScreen_staysLoadedAfterTheTimeout() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        val vm = viewModel()

        advanceTimeBy(MemoriesViewModel.LOAD_TIMEOUT_MILLIS * 2)
        runCurrent()

        assertEquals(listOf("climbing"), loaded(vm).events.map { it.eventId })
      }

  @Test
  fun photosFromTheServer_showNoBanner_evenIfTheDeviceSeemsOffline() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        network.online = false

        // The banner says the photos are the ones saved on this phone: only true from the cache.
        assertFalse(loaded(viewModel()).offline)
      }

  @Test
  fun anEmptyListingFromTheCache_whileOnline_isStillLoading() =
      runTest(main.dispatcher) {
        went("climbing", "Climbing night", daysAgo = 3)
        photos.fromCache = true

        assertEquals(MemoriesUiState.Loading, viewModel().uiState.value)
      }

  @Test
  fun anEmptyListingFromTheCache_offline_isTheEmptyStateWithTheBanner() =
      runTest(main.dispatcher) {
        went("climbing", "Climbing night", daysAgo = 3)
        photos.fromCache = true
        network.online = false

        val state = loaded(viewModel())

        assertTrue(state.events.isEmpty())
        assertTrue(state.offline)
      }

  @Test
  fun photosFromTheCache_offline_showTheBanner_andOnlineDont() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        photos.fromCache = true
        network.online = false
        val vm = viewModel()
        assertTrue(loaded(vm).offline)

        network.online = true
        runCurrent()

        assertFalse(loaded(vm).offline)
      }

  @Test
  fun aThumbnailThatCouldntBeRead_isMissing_andReadAgainBackOnline() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70, thumb = 5)
        photos.readFailure = PhotoBytesResult.NetworkError
        network.online = false
        val vm = viewModel()
        assertEquals(AlbumThumbnail.Missing, loaded(vm).events.single().tiles.single().thumbnail)

        photos.readFailure = null
        network.online = true
        runCurrent()

        val thumbnail = loaded(vm).events.single().tiles.single().thumbnail
        assertArrayEquals(byteArrayOf(5), (thumbnail as AlbumThumbnail.Shown).bytes)
      }

  @Test
  fun tryAgain_readsAMissingThumbnailAgain() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70, thumb = 5)
        photos.readFailure = PhotoBytesResult.UnexpectedError
        val vm = viewModel()
        assertEquals(AlbumThumbnail.Missing, loaded(vm).events.single().tiles.single().thumbnail)

        photos.readFailure = null
        vm.retry()
        runCurrent()

        assertTrue(loaded(vm).events.single().tiles.single().thumbnail is AlbumThumbnail.Shown)
      }

  @Test
  fun aPhotoDeletedWhileItsThumbnailIsRead_isNeitherShownNorKeptOnThePhone() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        val photo = seed(climbing, 0, hoursAgo = 70)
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
        assertEquals(AlbumThumbnail.Loading, loaded(vm).events.single().tiles.single().thumbnail)

        photos.currentUid = "someone"
        photos.delete(photo)
        runCurrent()
        gate.complete(Unit)
        runCurrent()

        assertTrue(loaded(vm).events.isEmpty())
        assertFalse(cache.contains(photo, PhotoFile.THUMBNAIL))
      }

  @Test
  fun aPhotoAddedLater_appearsByItself() =
      runTest(main.dispatcher) {
        val climbing = went("climbing", "Climbing night", daysAgo = 3)
        seed(climbing, 0, hoursAgo = 70)
        val vm = viewModel()

        seed(climbing, 1, hoursAgo = 1)
        runCurrent()

        assertEquals(
            listOf("someone_1", "someone_0"),
            loaded(vm).events.single().tiles.map { it.photo.id },
        )
      }

  /**
   * [delegate]'s albums, where the [failing] ones fail to load ([AlbumPhotos.Error]) and the
   * [refused] ones are no longer readable ([AlbumPhotos.NotAllowed]).
   */
  private class FailingAlbums(
      val delegate: PhotoRepository,
      val failing: MutableSet<String> = mutableSetOf(),
      val refused: Set<String> = emptySet(),
  ) : PhotoRepository by delegate {
    override fun observePhotos(eventId: String): Flow<AlbumPhotos> =
        when (eventId) {
          in refused -> flowOf(AlbumPhotos.NotAllowed)
          in failing -> flowOf(AlbumPhotos.Error)
          else -> delegate.observePhotos(eventId)
        }
  }

  /** [delegate]'s registrations, held back while [held] (set before collecting) until [release]. */
  private class GatedRegistrations(val delegate: FakeRegistrationRepository) :
      RegistrationRepository by delegate {
    var held = false
    private val released = MutableStateFlow(false)

    fun release() {
      released.value = true
    }

    override fun observeMyRegistrations(): Flow<MyRegistrationsResult> {
      val wait = held
      return flow {
        if (wait) released.first { it }
        emitAll(delegate.observeMyRegistrations())
      }
    }
  }

  private companion object {
    const val STUDENT = "student-uid"
  }
}
