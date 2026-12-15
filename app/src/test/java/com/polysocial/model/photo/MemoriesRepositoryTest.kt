// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, test-first, #394); Konstantinos
// Perdikeas (directed, reviewed and owns them).
package com.polysocial.model.photo

import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.Event
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.EventResult
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.registration.ChosenEventsRepository
import com.polysocial.model.registration.FakeRegistrationRepository
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Memories (#394): the photos of the student's past events, from their chosen events and each
 * event's album, at a fixed time ([NOW]), with fake repositories.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MemoriesRepositoryTest {
  private val registrations = FakeRegistrationRepository(currentUid = STUDENT)
  private val events = GatedEvents(FakeEventRepository(currentUid = STUDENT, now = NOW))
  private val photos = RecordingPhotos(FakePhotoRepository(currentUid = STUDENT, now = NOW))
  private val cache = FakePhotoCache()
  private val clock = Clock.fixed(NOW, ZoneOffset.UTC)
  private val repository =
      MemoriesRepository(ChosenEventsRepository(registrations, events), photos, cache, clock)

  /** A public event [id] that started [startedAgo] before [NOW] and lasted [length]. */
  private fun event(id: String, startedAgo: Duration, length: Duration? = Duration.ofHours(3)) =
      validEvent(title = "Event $id", startTime = NOW - startedAgo, endTime = null)
          .copy(id = id, endTime = length?.let { NOW - startedAgo + it })

  /** Seeds [chosen] as stored events the student registered for. */
  private fun choose(vararg chosen: Event) {
    events.delegate.seed(*chosen)
    chosen.forEach { registrations.seedRegistration(it.id, STUDENT) }
  }

  /** A ready photo of [event], added [addedAgo] before [NOW], kept as the album keeps it. */
  private fun photo(
      event: Event,
      slot: Int,
      addedAgo: Duration,
      uploader: String = OTHER,
      status: PhotoStatus = PhotoStatus.READY,
  ) =
      Photo(
          eventId = event.id,
          id = photoId(uploader, slot),
          uploaderId = uploader,
          uploadId = "upload-$slot",
          status = status,
          createdAt = NOW - addedAgo,
          expiresAt = checkInWindow(event).expiresAt,
      )

  private fun seed(vararg seeded: Photo) = seeded.forEach { photos.delegate.seedPhoto(it) }

  private fun TestScope.collect(): Pair<MutableList<MemoriesResult>, Job> {
    val results = mutableListOf<MemoriesResult>()
    val job =
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
          repository.observeMemories().collect { results += it }
        }
    runCurrent()
    return results to job
  }

  private fun MutableList<MemoriesResult>.lastMemories() = last() as MemoriesResult.Memories

  private fun MemoriesResult.Memories.ids() = events.map { it.event.id }

  @Test
  fun listsThePastEventsWithPhotos_newestEventFirst_newestPhotoFirst() = runTest {
    val older = event("older", startedAgo = Duration.ofDays(9))
    val newer = event("newer", startedAgo = Duration.ofDays(2))
    choose(older, newer)
    seed(
        photo(older, 0, addedAgo = Duration.ofDays(8)),
        photo(newer, 0, addedAgo = Duration.ofDays(2)),
        photo(newer, 1, addedAgo = Duration.ofDays(1)),
    )

    val memories = collect().first.lastMemories()

    assertEquals(listOf("newer", "older"), memories.ids())
    assertEquals(listOf("${OTHER}_1", "${OTHER}_0"), memories.events[0].photos.map { it.id })
    assertEquals(listOf("${OTHER}_0"), memories.events[1].photos.map { it.id })
    assertTrue(memories.complete)
    assertFalse(memories.fromCache)
  }

  @Test
  fun skipsUpcomingAndLiveEvents_withoutReadingTheirAlbums() = runTest {
    val upcoming = event("upcoming", startedAgo = Duration.ofHours(-5))
    val live = event("live", startedAgo = Duration.ofHours(1))
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(upcoming, live, past)
    // Photos are added from 30 minutes before the start, so a live event can have some already.
    seed(photo(live, 0, Duration.ofMinutes(30)), photo(past, 0, Duration.ofHours(20)))

    val memories = collect().first.lastMemories()

    assertEquals(listOf("past"), memories.ids())
    assertEquals(setOf("past"), photos.observed)
  }

  @Test
  fun anEventWithoutAnEndIsPastOnceItsStartHasPassed() = runTest {
    val noEnd = event("no-end", startedAgo = Duration.ofMinutes(1), length = null)
    choose(noEnd)
    seed(photo(noEnd, 0, Duration.ofMinutes(10)))

    assertEquals(listOf("no-end"), collect().first.lastMemories().ids())
  }

  @Test
  fun skipsAnEventWhosePhotosHaveExpired_withoutReadingItsAlbum() = runTest {
    // Its check-in window closed more than 30 days ago: the TTL deletes its photos and check-ins.
    val expired = event("expired", startedAgo = Duration.ofDays(31))
    val kept = event("kept", startedAgo = Duration.ofDays(29))
    choose(expired, kept)
    seed(photo(kept, 0, Duration.ofDays(29)))

    val memories = collect().first.lastMemories()

    assertEquals(listOf("kept"), memories.ids())
    assertEquals(setOf("kept"), photos.observed)
  }

  @Test
  fun skipsAnEventWhoseAlbumIsEmptyOrCantBeRead() = runTest {
    val empty = event("empty", startedAgo = Duration.ofDays(1))
    val refused = event("refused", startedAgo = Duration.ofDays(2))
    val shown = event("shown", startedAgo = Duration.ofDays(3))
    choose(empty, refused, shown)
    photos.refused += "refused"
    seed(photo(refused, 0, Duration.ofDays(2)), photo(shown, 0, Duration.ofDays(3)))

    val memories = collect().first.lastMemories()

    assertEquals(listOf("shown"), memories.ids())
    assertTrue(memories.complete)
    // No longer readable is not a failure: reading it again won't help (#682 review).
    assertFalse(memories.failed)
  }

  @Test
  fun anAlbumThatFailsToLoad_keepsTheOthers_andIsFailed() = runTest {
    val failing = event("failing", startedAgo = Duration.ofDays(1))
    val shown = event("shown", startedAgo = Duration.ofDays(2))
    choose(failing, shown)
    photos.failing += "failing"
    seed(photo(failing, 0, Duration.ofDays(1)), photo(shown, 0, Duration.ofDays(2)))

    val memories = collect().first.lastMemories()

    assertEquals(listOf("shown"), memories.ids())
    assertTrue(memories.complete)
    assertTrue(memories.failed)
  }

  @Test
  fun everyAlbumFailingToLoad_isFailed_withNothingListed() = runTest {
    val first = event("first", startedAgo = Duration.ofDays(1))
    val second = event("second", startedAgo = Duration.ofDays(2))
    choose(first, second)
    photos.failing += setOf("first", "second")
    seed(photo(first, 0, Duration.ofDays(1)), photo(second, 0, Duration.ofDays(2)))

    val memories = collect().first.lastMemories()

    assertEquals(emptyList<String>(), memories.ids())
    assertTrue(memories.complete)
    assertTrue(memories.failed)
  }

  @Test
  fun isNotFailed_whenEveryAlbumLoads() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    seed(photo(past, 0, Duration.ofHours(20)))

    assertFalse(collect().first.lastMemories().failed)
  }

  @Test
  fun showsOnlyReadyPhotos_notTheStudentsOwnStillUploading() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    seed(
        photo(past, 0, Duration.ofHours(20), uploader = STUDENT, status = PhotoStatus.UPLOADING),
        photo(past, 1, Duration.ofHours(21), uploader = STUDENT),
    )

    val memories = collect().first.lastMemories()

    assertEquals(listOf("${STUDENT}_1"), memories.events.single().photos.map { it.id })
  }

  @Test
  fun anEventWithOnlyAnUploadingPhotoIsSkipped() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    seed(photo(past, 0, Duration.ofHours(20), uploader = STUDENT, status = PhotoStatus.UPLOADING))

    assertEquals(emptyList<String>(), collect().first.lastMemories().ids())
  }

  @Test
  fun aPrivateEventTheStudentOrganizesIsIncluded() = runTest {
    val private =
        event("private", startedAgo = Duration.ofDays(1))
            .copy(isPrivate = true, organizerIds = listOf(STUDENT), allowedUids = listOf(STUDENT))
    events.delegate.seed(private)
    seed(photo(private, 0, Duration.ofHours(20)))

    assertEquals(listOf("private"), collect().first.lastMemories().ids())
  }

  @Test
  fun isFailed_whenOneOfTheChosenEventsReadsFails() = runTest {
    // The registrations can't be read; the private events the student organizes still can.
    val private =
        event("private", startedAgo = Duration.ofDays(1))
            .copy(isPrivate = true, organizerIds = listOf(STUDENT), allowedUids = listOf(STUDENT))
    events.delegate.seed(private)
    seed(photo(private, 0, Duration.ofHours(20)))
    registrations.readFailure = true

    val memories = collect().first.lastMemories()

    assertEquals(listOf("private"), memories.ids())
    assertTrue(memories.failed)
  }

  @Test
  fun aServerListing_removesTheCachedThumbnailsOfPhotosNoLongerInIt() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    val kept = photo(past, 0, Duration.ofHours(20))
    val deleted = photo(past, 1, Duration.ofHours(19))
    seed(kept)
    cache.store(kept, PhotoFile.THUMBNAIL, byteArrayOf(1), cache.session)
    cache.store(deleted, PhotoFile.THUMBNAIL, byteArrayOf(2), cache.session)

    collect()

    assertTrue(cache.contains(kept, PhotoFile.THUMBNAIL))
    assertFalse(cache.contains(deleted, PhotoFile.THUMBNAIL))
  }

  @Test
  fun aListingFromTheCache_removesNothing() = runTest {
    // The cache's listing may lack photos added meanwhile, so only the server's prunes.
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    val listed = photo(past, 0, Duration.ofHours(20))
    val notListed = photo(past, 1, Duration.ofHours(19))
    seed(listed)
    photos.delegate.fromCache = true
    cache.store(notListed, PhotoFile.THUMBNAIL, byteArrayOf(2), cache.session)

    collect()

    assertTrue(cache.contains(notListed, PhotoFile.THUMBNAIL))
  }

  @Test
  fun pruneCache_removesAThumbnailStoredAfterItsPhotoLeftTheListing() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    val listed = photo(past, 0, Duration.ofHours(20))
    seed(listed)
    collect()
    // A read that started before the photo was deleted stores its thumbnail after the listing.
    val late = photo(past, 1, Duration.ofHours(19))
    cache.store(late, PhotoFile.THUMBNAIL, byteArrayOf(2), cache.session)

    repository.pruneCache()

    assertFalse(cache.contains(late, PhotoFile.THUMBNAIL))
  }

  @Test
  fun isAnErrorWhenTheChosenEventsCantBeRead() = runTest {
    registrations.readFailure = true
    events.delegate.privateEventsFailure = true
    events.delegate.organizedPublicEventsFailure = true

    assertEquals(MemoriesResult.Error, collect().first.last())
  }

  @Test
  fun isNotCompleteWhileAnAlbumHasNotAnswered() = runTest {
    val slow = event("slow", startedAgo = Duration.ofDays(1))
    val fast = event("fast", startedAgo = Duration.ofDays(2))
    choose(slow, fast)
    seed(photo(slow, 0, Duration.ofHours(20)), photo(fast, 0, Duration.ofDays(2)))
    photos.gated += "slow"

    val results = collect().first
    val waiting = results.lastMemories()
    assertEquals(listOf("fast"), waiting.ids())
    assertFalse(waiting.complete)

    photos.open("slow")
    runCurrent()
    val done = results.lastMemories()
    assertEquals(listOf("slow", "fast"), done.ids())
    assertTrue(done.complete)
  }

  @Test
  fun isNotCompleteWhileAChosenEventHasNotAnswered() = runTest {
    val slow = event("slow", startedAgo = Duration.ofDays(1))
    choose(slow)
    seed(photo(slow, 0, Duration.ofHours(20)))
    events.gated += "slow"

    val results = collect().first
    assertFalse(results.lastMemories().complete)

    events.open("slow")
    runCurrent()
    assertTrue(results.lastMemories().complete)
    assertEquals(listOf("slow"), results.lastMemories().ids())
  }

  @Test
  fun isFromTheCacheWhenAnAlbumIs() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    seed(photo(past, 0, Duration.ofHours(20)))
    photos.delegate.fromCache = true

    assertTrue(collect().first.lastMemories().fromCache)
  }

  @Test
  fun isFromTheCacheWhenTheChosenEventsAre() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    seed(photo(past, 0, Duration.ofHours(20)))
    registrations.readFromCache = true

    assertTrue(collect().first.lastMemories().fromCache)
  }

  @Test
  fun followsAPhotoAddedLater_andAnEventNoLongerChosen() = runTest {
    val first = event("first", startedAgo = Duration.ofDays(1))
    val second = event("second", startedAgo = Duration.ofDays(2))
    choose(first, second)
    seed(photo(second, 0, Duration.ofDays(2)))
    val results = collect().first
    assertEquals(listOf("second"), results.lastMemories().ids())

    seed(photo(first, 0, Duration.ofHours(1)))
    runCurrent()
    assertEquals(listOf("first", "second"), results.lastMemories().ids())

    registrations.cancel("second")
    runCurrent()
    assertEquals(listOf("first"), results.lastMemories().ids())
    assertEquals(setOf("first"), photos.active)
  }

  @Test
  fun stopsEveryAlbumListenerWhenCollectionIsCancelled() = runTest {
    val past = event("past", startedAgo = Duration.ofDays(1))
    choose(past)
    seed(photo(past, 0, Duration.ofHours(20)))
    val (_, job) = collect()
    assertEquals(setOf("past"), photos.active)

    job.cancel()
    runCurrent()

    assertEquals(emptySet<String>(), photos.active)
  }

  /**
   * [delegate]'s albums, recording which events were [observed] and are [active], refusing the
   * [refused] ones ([AlbumPhotos.NotAllowed]), failing to read the [failing] ones
   * ([AlbumPhotos.Error]), and holding back the [gated] ones until [open].
   */
  private class RecordingPhotos(val delegate: FakePhotoRepository) : PhotoRepository by delegate {
    val observed = mutableSetOf<String>()
    val active = mutableSetOf<String>()
    val refused = mutableSetOf<String>()
    val failing = mutableSetOf<String>()
    val gated = mutableSetOf<String>()
    private val opened = MutableStateFlow<Set<String>>(emptySet())

    fun open(eventId: String) {
      opened.value += eventId
    }

    override fun observePhotos(eventId: String): Flow<AlbumPhotos> {
      observed += eventId
      if (eventId in refused) return flowOf(AlbumPhotos.NotAllowed)
      if (eventId in failing) return flowOf(AlbumPhotos.Error)
      return flow {
        active += eventId
        try {
          if (eventId in gated) opened.first { eventId in it }
          emitAll(delegate.observePhotos(eventId))
        } finally {
          active -= eventId
        }
      }
    }
  }

  /** [delegate]'s events, holding back [getEvent] of the [gated] ones until [open]. */
  private class GatedEvents(val delegate: FakeEventRepository) : EventRepository by delegate {
    val gated = mutableSetOf<String>()
    private val opened = MutableStateFlow<Set<String>>(emptySet())

    fun open(id: String) {
      opened.value += id
    }

    override fun getEvent(id: String): Flow<EventResult> = flow {
      if (id in gated) opened.first { id in it }
      emitAll(delegate.getEvent(id))
    }
  }

  private companion object {
    val NOW: Instant = Instant.parse("2026-12-15T12:00:00Z")
    const val STUDENT = "student-uid"
    const val OTHER = "other-uid"
  }
}
