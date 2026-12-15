// Contributors: Claude (Opus 5.5, Anthropic) (Memories' events and photos, written test-first,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (an album that failed to load told apart from one the
// student can no longer read, from Lucas Pinto Ricardo's #682 review); Konstantinos Perdikeas
// (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.Event
import com.polysocial.model.event.isPast
import com.polysocial.model.registration.ChosenEventsRepository
import com.polysocial.model.registration.ChosenEventsResult
import java.time.Clock
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One past event in Memories (#394): the [event] and its ready [photos], the newest first. */
data class EventMemories(val event: Event, val photos: List<Photo>)

/** What [MemoriesRepository.observeMemories] emits. */
sealed interface MemoriesResult {
  /**
   * The student's memories so far.
   *
   * @property events the past events whose album has ready photos the student can see, the latest
   *   start first (then by ID, so the order is stable). An event whose album is empty, can't be
   *   read or failed to load is left out.
   * @property fromCache true when the chosen events or an album come from Firestore's offline
   *   cache, so they may be out of date.
   * @property complete false while the chosen events or an album haven't answered yet, so an event
   *   may still be missing.
   * @property failed true when an album failed to load ([AlbumPhotos.Error]) or one of the chosen
   *   events' reads failed, so an event with photos may be missing and reading again (Try again)
   *   may bring it. An album the student may no longer read ([AlbumPhotos.NotAllowed]) is not a
   *   failure: it is left out like an empty one.
   */
  data class Memories(
      val events: List<EventMemories>,
      val fromCache: Boolean,
      val complete: Boolean,
      val failed: Boolean,
  ) : MemoriesResult

  /** The chosen events can't be read: nobody is signed in, or both of their queries failed. */
  data object Error : MemoriesResult
}

/**
 * Whether [event] can have photos in Memories at [now]: it is past ([isPast]) and its photos aren't
 * deleted yet. An album's photos expire with its check-ins, 30 days after the check-in window
 * ([checkInWindow]'s `expiresAt`), so Memories covers the last 30 days (decided for #394).
 */
fun hasMemoriesAt(event: Event, now: Instant): Boolean =
    event.isPast(now) && now.isBefore(checkInWindow(event).expiresAt)

/**
 * The photos of the signed-in student's past events, for Memories (#394): their chosen events
 * ([ChosenEventsRepository]: the events they registered for and the private ones they may read)
 * that [hasMemoriesAt] now, each with its album as [PhotoRepository.observePhotos] lists it.
 *
 * It adds no access: the album's Security Rules already decide who sees its photos (the students
 * who checked in and the organizers), so an event the student went to without checking in, or can
 * no longer read, has an album the rules refuse ([AlbumPhotos.NotAllowed]) and is left out like an
 * empty one. An album that failed to load for another reason ([AlbumPhotos.Error]) is left out too,
 * but the result is `failed`, so the screen offers Try again (a new collection) instead of letting
 * the event look deleted. Only `ready` photos are shown, never the student's own still being added.
 *
 * Like the album screen, each album listing from the server tells [PhotoCache.keepOnly] which
 * thumbnails to keep, so a photo deleted, or an album the student can no longer see, leaves no
 * thumbnail that Memories cached; [pruneCache] does it again after a read the listing overtook.
 */
class MemoriesRepository
@Inject
constructor(
    private val chosen: ChosenEventsRepository,
    private val photos: PhotoRepository,
    private val cache: PhotoCache,
    private val clock: Clock,
) {
  /** Each album's last listing from the server, by event, for [pruneCache]. */
  private val serverListings = ConcurrentHashMap<String, List<Photo>>()

  /**
   * Keeps again, of each album listed from the server, only its listed photos' cached files: a
   * thumbnail read that finished after its photo left the listing may have stored it after the
   * listing pruned the cache. A file that can't be removed is removed at a later listing.
   */
  suspend fun pruneCache() {
    val now = clock.instant()
    serverListings.forEach { (eventId, listed) -> cache.keepOnly(eventId, listed, now) }
  }

  /**
   * Observes the student's memories.
   *
   * It emits a [MemoriesResult.Memories] once the chosen events answer, then on every change: an
   * album's photo added or deleted, an event chosen or no longer chosen. Each event that
   * [hasMemoriesAt] has one album listener, kept while it stays chosen; whether an event is past is
   * checked each time the chosen events change, so one that ends while this is collected appears at
   * their next change. Offline, everything comes from the cache (`fromCache`). If the chosen events
   * can't be read, the flow emits [MemoriesResult.Error] and ends; if only some of their reads
   * fail, or an album fails to load, the result is `failed`, so a screen offers Try again instead
   * of saying there are no memories. A slow collector gets only the latest result. Cancelling the
   * collection stops every listener.
   */
  fun observeMemories(): Flow<MemoriesResult> = channelFlow {
    val state = MemoriesState()
    val listeners = mutableMapOf<String, Job>()
    val lock = Mutex()
    chosen.observeChosenEvents().collect { result ->
      lock.withLock {
        when (result) {
          ChosenEventsResult.Error -> {
            listeners.values.forEach { it.cancel() }
            listeners.clear()
            // A listener that already holds the lock's turn then finds no event to record.
            state.events(emptyList(), fromCache = false, answered = false, failed = false)
            send(MemoriesResult.Error)
          }
          is ChosenEventsResult.Events -> {
            val now = clock.instant()
            val past = result.events.filter { hasMemoriesAt(it, now) }
            val ids = past.map { it.id }.toSet()
            (listeners - ids).values.forEach { it.cancel() }
            listeners.keys.retainAll(ids)
            state.events(
                past,
                fromCache = result.fromCache,
                answered = !result.waiting && result.pendingIds.isEmpty(),
                failed = result.failed,
            )
            (ids - listeners.keys).forEach { id ->
              listeners[id] = launch {
                photos.observePhotos(id).collect { album ->
                  if (album is AlbumPhotos.Photos && !album.fromCache) {
                    // Only the server's listing is complete: the cache's may lack photos added
                    // meanwhile, as on the album screen.
                    serverListings[id] = album.photos
                    cache.keepOnly(id, album.photos, clock.instant())
                  }
                  lock.withLock { if (state.album(id, album)) send(state.result()) }
                }
              }
            }
            send(state.result())
          }
        }
      }
    }
  }
      .conflate()
      .distinctUntilChanged()
}

/** What [MemoriesRepository] knows so far: the past chosen events and each one's last album. */
private class MemoriesState {
  private var events: List<Event> = emptyList()
  private var eventsFromCache = false
  private var eventsAnswered = false
  private var eventsFailed = false
  private val albums = mutableMapOf<String, AlbumPhotos>()

  fun events(past: List<Event>, fromCache: Boolean, answered: Boolean, failed: Boolean) {
    events = past
    eventsFromCache = fromCache
    eventsAnswered = answered
    eventsFailed = failed
    albums.keys.retainAll(past.map { it.id }.toSet())
  }

  /**
   * Records [album] for the event [id]. Returns false, recording nothing, if [id] is no longer one
   * of the events (a listener cancelled while it waited for the lock).
   */
  fun album(id: String, album: AlbumPhotos): Boolean {
    if (events.none { it.id == id }) return false
    albums[id] = album
    return true
  }

  fun result(): MemoriesResult.Memories {
    val shown =
        events
            .mapNotNull { event ->
              val ready =
                  (albums[event.id] as? AlbumPhotos.Photos)?.photos?.filter {
                    it.status == PhotoStatus.READY
                  }
              if (ready.isNullOrEmpty()) null else EventMemories(event, ready)
            }
            .sortedWith(
                compareByDescending<EventMemories> { it.event.startTime }.thenBy { it.event.id }
            )
    return MemoriesResult.Memories(
        events = shown,
        fromCache =
            eventsFromCache || albums.values.any { it is AlbumPhotos.Photos && it.fromCache },
        complete = eventsAnswered && events.all { it.id in albums },
        failed = eventsFailed || albums.values.any { it == AlbumPhotos.Error },
    )
  }
}
