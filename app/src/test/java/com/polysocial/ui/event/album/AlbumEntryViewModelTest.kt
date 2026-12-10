// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, test-first, #426; the row before
// the listing, from Lucas Pinto Ricardo's #628 review); Konstantinos Perdikeas (directed, reviewed
// and owns them).
// Contributors: Claude (Opus 5.5, Anthropic) (an unconfirmed check-in, #638 review); Ayoub
// Fechtane (directed and owns it).
package com.polysocial.ui.event.album

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.checkin.CheckInWindow
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.FakePhotoRepository
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * The album's row (#426) with fake repositories and a clock that follows the test's virtual time,
 * from 18:00 UTC, before the check-in window of an event from 19:00 to 21:00 (18:30 to 21:00).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AlbumEntryViewModelTest {
  @get:Rule val main = MainDispatcherRule()

  private val start = Instant.parse("2026-12-04T18:00:00Z")
  private val clock =
      object : Clock() {
        override fun instant(): Instant = start.plusMillis(main.dispatcher.scheduler.currentTime)

        override fun getZone(): ZoneId = ZoneOffset.UTC

        override fun withZone(zone: ZoneId) = this
      }
  private val window =
      CheckInWindow(Instant.parse("2026-12-04T18:30:00Z"), Instant.parse("2026-12-04T21:00:00Z"))
  private val photos = FakePhotoRepository(currentUid = STUDENT, now = start)
  private val checkIns = FakeCheckInRepository(currentUid = STUDENT)
  private val viewer = MutableStateFlow<AlbumViewer?>(null)
  private var entry: AlbumEntry? = null

  private fun TestScope.observe(repository: PhotoRepository = photos) {
    val vm =
        AlbumEntryViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to EVENT)),
            repository,
            checkIns,
            clock,
        )
    backgroundScope.launch { vm.entry(viewer).collect { entry = it } }
    runCurrent()
  }

  private fun photo(
      id: String,
      status: PhotoStatus = PhotoStatus.READY,
      event: String = EVENT,
      uploader: String = "someone",
  ) = Photo(event, id, uploader, "upload-$id", status, start, start.plusSeconds(86_400))

  private val attendee = AlbumViewer.Attendee(STUDENT, window)

  @Test
  fun nobody_seesNoRow() =
      runTest(main.dispatcher) {
        photos.seedPhoto(photo("a_0"))
        observe()

        assertNull(entry)
      }

  @Test
  fun anOrganizer_seesTheRow_withTheReadyPhotosOfThisEvent_withoutWereThere() =
      runTest(main.dispatcher) {
        photos.seedPhoto(photo("a_0"))
        photos.seedPhoto(photo("b_0"))
        // The viewer's own upload is listed while it runs, but isn't counted until it's ready.
        photos.seedPhoto(photo("c_0", PhotoStatus.UPLOADING, uploader = STUDENT))
        photos.seedPhoto(photo("d_0", event = "other-event"))
        viewer.value = AlbumViewer.Organizer
        observe()

        assertEquals(AlbumEntry.Open(photoCount = 2, wereThere = false), entry)
      }

  @Test
  fun theCount_followsPhotosAddedAndDeleted() =
      runTest(main.dispatcher) {
        viewer.value = AlbumViewer.Organizer
        observe()
        assertEquals(AlbumEntry.Open(0, false), entry)

        photos.seedPhoto(photo("a_0"))
        runCurrent()

        assertEquals(AlbumEntry.Open(1, false), entry)
      }

  @Test
  fun anAlbumThatCantBeRead_keepsTheRow_withoutACount() =
      runTest(main.dispatcher) {
        photos.observeFailure = true
        viewer.value = AlbumViewer.Organizer
        observe()

        assertEquals(AlbumEntry.Open(photoCount = null, wereThere = false), entry)
      }

  @Test
  fun aStudentWhoCheckedIn_seesTheRow_withWereThere() =
      runTest(main.dispatcher) {
        photos.seedPhoto(photo("a_0"))
        checkIns.seedCheckIn(EVENT, STUDENT, start)
        viewer.value = attendee
        observe()

        assertEquals(AlbumEntry.Open(photoCount = 1, wereThere = true), entry)
      }

  @Test
  fun aStudentNotCheckedIn_seesNoRowBeforeTheWindow_thenTheLockedRow_thenNoneOnceItCloses() =
      runTest(main.dispatcher) {
        viewer.value = attendee
        observe()
        assertNull(entry)

        advanceTimeBy(30 * 60_000L)
        runCurrent()
        assertEquals(AlbumEntry.Locked, entry)

        advanceTimeBy(150 * 60_000L)
        runCurrent()
        assertNull(entry)
      }

  @Test
  fun checkingIn_unlocksTheRow() =
      runTest(main.dispatcher) {
        advanceTimeBy(40 * 60_000L)
        viewer.value = attendee
        observe()
        assertEquals(AlbumEntry.Locked, entry)

        checkIns.seedCheckIn(EVENT, STUDENT, clock.instant())
        runCurrent()

        assertEquals(AlbumEntry.Open(photoCount = 0, wereThere = true), entry)
      }

  /** The album's listings as the test emits them, like a Firestore listener. */
  private fun scripted(listings: MutableSharedFlow<AlbumPhotos>) =
      object : PhotoRepository by photos {
        override fun observePhotos(eventId: String): Flow<AlbumPhotos> = listings
      }

  @Test
  fun checkingIn_opensTheRowAtOnce_beforeThePhotosAreListed() =
      runTest(main.dispatcher) {
        // The listing hasn't answered yet (#628 review): the row mustn't stay locked meanwhile,
        // or a tap would open Check in again.
        val listings = MutableSharedFlow<AlbumPhotos>()
        advanceTimeBy(40 * 60_000L)
        viewer.value = attendee
        observe(scripted(listings))
        assertEquals(AlbumEntry.Locked, entry)

        checkIns.seedCheckIn(EVENT, STUDENT, clock.instant())
        runCurrent()
        assertEquals(AlbumEntry.Open(photoCount = null, wereThere = true), entry)

        listings.emit(AlbumPhotos.Photos(listOf(photo("a_0")), fromCache = false))
        runCurrent()
        assertEquals(AlbumEntry.Open(photoCount = 1, wereThere = true), entry)
      }

  @Test
  fun anEmptyCachedListing_hasNoCount_untilTheServerConfirmsIt() =
      runTest(main.dispatcher) {
        // An empty offline cache says nothing about the album: no "0 photos" (#628 review).
        val listings = MutableSharedFlow<AlbumPhotos>()
        viewer.value = AlbumViewer.Organizer
        observe(scripted(listings))
        assertEquals(AlbumEntry.Open(photoCount = null, wereThere = false), entry)

        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = true))
        runCurrent()
        assertEquals(AlbumEntry.Open(photoCount = null, wereThere = false), entry)

        listings.emit(AlbumPhotos.Photos(listOf(photo("a_0")), fromCache = true))
        runCurrent()
        assertEquals(AlbumEntry.Open(photoCount = 1, wereThere = false), entry)

        listings.emit(AlbumPhotos.Photos(emptyList(), fromCache = false))
        runCurrent()
        assertEquals(AlbumEntry.Open(photoCount = 0, wereThere = false), entry)
      }

  @Test
  fun aCheckInMissingOnlyFromTheCache_showsTheLockedRow_likeNoCheckIn() =
      runTest(main.dispatcher) {
        advanceTimeBy(40 * 60_000L)
        checkIns.unconfirmedUids += STUDENT
        viewer.value = attendee
        observe()

        assertEquals(AlbumEntry.Locked, entry)
      }

  @Test
  fun aCheckInThatCantBeRead_hidesTheRow() =
      runTest(main.dispatcher) {
        advanceTimeBy(40 * 60_000L)
        checkIns.unreadableUids += STUDENT
        viewer.value = attendee
        observe()

        assertNull(entry)
      }

  @Test
  fun aViewerWhoStopsGoing_losesTheRow() =
      runTest(main.dispatcher) {
        checkIns.seedCheckIn(EVENT, STUDENT, start)
        viewer.value = attendee
        observe()
        assertEquals(AlbumEntry.Open(0, true), entry)

        viewer.value = null
        runCurrent()

        assertNull(entry)
      }

  private companion object {
    const val EVENT = "event-1"
    const val STUDENT = "student-1"
  }
}
