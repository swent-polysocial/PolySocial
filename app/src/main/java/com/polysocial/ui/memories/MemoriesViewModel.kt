// Contributors: Claude (Opus 5.5, Anthropic) (the Memories screen's states, written test-first,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the Retry note when some albums fail to load, from
// Lucas Pinto Ricardo's #682 review); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.memories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.MemoriesRepository
import com.polysocial.model.photo.MemoriesResult
import com.polysocial.ui.event.album.AlbumThumbnail
import com.polysocial.ui.event.album.AlbumTile
import com.polysocial.ui.event.album.AlbumViewModel
import com.polysocial.ui.event.album.ThumbnailReads
import com.polysocial.ui.event.album.thumbnailOf
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * One event in Memories (Figma section 33): its [title], the [date] it started and its photos'
 * [tiles], the newest first. The chevron opens the album of [eventId].
 */
data class MemoriesEvent(
    val eventId: String,
    val title: String,
    val date: LocalDate,
    val tiles: List<AlbumTile>,
)

/** What the Memories screen shows (Figma section 33). */
sealed interface MemoriesUiState {
  /** "Memories · loading": nothing to show yet. */
  data object Loading : MemoriesUiState

  /**
   * "Memories · photos": the [events] with photos, the latest first, or none ("Memories · empty").
   * [offline] when they come from this phone's cache and the device is offline (the banner of
   * "Memories · offline"). [partlyFailed] when some albums or events failed to load, so some photos
   * may be missing: the note of "Memories · some couldn't load", whose Retry calls
   * [MemoriesViewModel.retry].
   */
  data class Loaded(
      val events: List<MemoriesEvent>,
      val offline: Boolean,
      val partlyFailed: Boolean = false,
  ) : MemoriesUiState

  /**
   * "Memories · couldn't load": the events couldn't be read, every album failed to load, or nothing
   * came within [MemoriesViewModel.LOAD_TIMEOUT_MILLIS]. Try again calls [MemoriesViewModel.retry].
   */
  data object Failed : MemoriesUiState
}

/**
 * Memories (#394): the photos of the student's past events, as [MemoriesRepository] lists them, so
 * a photo added or deleted appears or goes by itself. Each thumbnail is read through
 * [ThumbnailReads], like the album's (this phone's cache first, a few at a time, read once).
 *
 * Like the album, a first listing that hasn't come after [LOAD_TIMEOUT_MILLIS] shows
 * [MemoriesUiState.Failed], which only a listing replaces. An empty listing that is still
 * incomplete, or comes from the cache while the device is online (a first visit's empty cache), is
 * still loading; offline, it is the empty state. An empty listing where something failed to load is
 * [MemoriesUiState.Failed], never "No memories yet"; with photos, they are shown with a Retry note.
 * Once a listing was shown, the screen shows it again at once when it comes back or retries, until
 * the new read answers; from then on only the new read's photos are shown, so a photo deleted
 * meanwhile never comes back, and if it found none because a read failed, it is Failed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MemoriesViewModel
@Inject
constructor(
    private val memories: MemoriesRepository,
    reader: CachedPhotoReader,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : ViewModel() {
  private val attempts = MutableStateFlow(0)
  // A read that finished for a photo deleted meanwhile prunes the cache again.
  private val thumbnails =
      ThumbnailReads(viewModelScope, reader, AlbumViewModel.PARALLEL_READS) {
        memories.pruneCache()
      }

  /** The last listing, so the screen comes back without loading again. */
  private var lastListing: MemoriesResult.Memories? = null

  val uiState: StateFlow<MemoriesUiState> =
      attempts
          .flatMapLatest { screen() }
          .stateIn(
              viewModelScope,
              SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
              MemoriesUiState.Loading,
          )

  /** Try again: reads the memories again, and the thumbnails that couldn't be read while online. */
  fun retry() {
    thumbnails.retryMissing()
    attempts.value++
  }

  /**
   * [content], or [MemoriesUiState.Failed] when it has been loading for [LOAD_TIMEOUT_MILLIS];
   * after that, only a listing replaces it. Loading again once a listing was shown starts a new
   * wait.
   */
  private fun screen(): Flow<MemoriesUiState> = channelFlow {
    var timedOut = false
    fun startTimeout() = launch {
      delay(LOAD_TIMEOUT_MILLIS)
      timedOut = true
      send(MemoriesUiState.Failed)
    }
    var timeout: Job = startTimeout()
    content().collect { state ->
      if (state is MemoriesUiState.Loaded) timedOut = false
      if (state !is MemoriesUiState.Loading) timeout.cancel()
      else if (!timeout.isActive && !timedOut) timeout = startTimeout()
      if (state !is MemoriesUiState.Loading || !timedOut) send(state)
    }
  }

  private fun content(): Flow<MemoriesUiState> =
      combine(
              memories
                  .observeMemories()
                  // A new read that hasn't answered yet doesn't hide the last listing (Try
                  // again, or the screen coming back). Once it has answered, its listing is
                  // shown as is, even if a read failed: a photo its album no longer has never
                  // comes back from the last listing.
                  .map { result ->
                    if (result is MemoriesResult.Memories && result.waitsForAnAnswer())
                        lastListing?.copy(failed = result.failed) ?: result
                    else result
                  }
                  .onEach {
                    if (it is MemoriesResult.Memories && !it.waitsForAnAnswer())
                        lastListing = it.takeUnless { listing -> listing.couldntLoad() }
                  }
                  .onStart<MemoriesResult?> { emit(lastListing) },
              network.observeOnline().distinctUntilChanged(),
              ::Snapshot,
          )
          .onEach { snapshot ->
            val listing = snapshot.result as? MemoriesResult.Memories ?: return@onEach
            thumbnails.show(listing.events.flatMap { it.photos }, snapshot.online)
          }
          .combine(thumbnails.thumbnails, ::stateOf)
          .distinctUntilChanged()

  /** A listing with nothing to show yet because a read hasn't answered. */
  private fun MemoriesResult.Memories.waitsForAnAnswer() = events.isEmpty() && !complete

  /** A listing with nothing to show because a read failed: "Couldn't load", not "No memories". */
  private fun MemoriesResult.Memories.couldntLoad() = events.isEmpty() && complete && failed

  private data class Snapshot(val result: MemoriesResult?, val online: Boolean)

  private fun stateOf(
      snapshot: Snapshot,
      thumbnails: Map<Pair<String, String>, AlbumThumbnail>,
  ): MemoriesUiState =
      when (val result = snapshot.result) {
        null -> MemoriesUiState.Loading
        MemoriesResult.Error -> MemoriesUiState.Failed
        is MemoriesResult.Memories ->
            if (result.couldntLoad()) MemoriesUiState.Failed
            else if (
                result.events.isEmpty() &&
                    (!result.complete || (result.fromCache && snapshot.online))
            )
                MemoriesUiState.Loading
            else
                MemoriesUiState.Loaded(
                    events =
                        result.events.map { memories ->
                          MemoriesEvent(
                              eventId = memories.event.id,
                              title = memories.event.title,
                              date = memories.event.startTime.atZone(clock.zone).toLocalDate(),
                              tiles =
                                  memories.photos.map {
                                    AlbumTile(it, thumbnailOf(thumbnails, it))
                                  },
                          )
                        },
                    offline = result.fromCache && !snapshot.online,
                    partlyFailed = result.failed,
                )
      }

  companion object {
    /** How long the first listing may take before Memories says it couldn't load, as the album. */
    const val LOAD_TIMEOUT_MILLIS = AlbumViewModel.LOAD_TIMEOUT_MILLIS

    private const val STOP_TIMEOUT_MILLIS = 5_000L
  }
}
