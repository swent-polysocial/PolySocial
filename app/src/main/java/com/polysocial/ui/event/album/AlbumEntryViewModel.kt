// Contributors: Claude (Opus 5.5, Anthropic) (the album's entry on the event detail and manage
// event, written test-first, #426); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the row before the listing, from Lucas Pinto
// Ricardo's #628 review); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (an unconfirmed check-in as before, #638 review);
// Ayoub Fechtane (directed and owns it).
package com.polysocial.ui.event.album

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.CheckInStatus
import com.polysocial.model.checkin.CheckInWindow
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.ui.event.checkin.CheckInAvailability
import com.polysocial.ui.event.checkin.checkInAvailability
import com.polysocial.ui.event.detail.EventDetailViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** Who opens an event's detail, as far as its album is concerned (#421). */
sealed interface AlbumViewer {
  /** An organizer of the event: a student organizer, or the association on manage event. */
  data object Organizer : AlbumViewer

  /** The registered student [uid], who sees the album once checked in during [window]. */
  data class Attendee(val uid: String, val window: CheckInWindow) : AlbumViewer
}

/** The album row on the event detail and manage event (Figma section 26, frames 01, 18, 19, 22). */
sealed interface AlbumEntry {
  /**
   * The row that opens the album. [photoCount] is its number of photos, or null when it couldn't be
   * read; [wereThere] for a student who checked in, rather than an organizer.
   */
  data class Open(val photoCount: Int?, val wereThere: Boolean) : AlbumEntry

  /** Frame 19: a registered student who hasn't checked in yet, during the check-in window. */
  data object Locked : AlbumEntry
}

/**
 * The album's entry on the event detail and manage event (#426), for those #421 lets see the album:
 * the organizers always, and a registered student once checked in. While the check-in window is
 * open, a registered student who hasn't checked in sees it locked, and it opens Check in; nobody
 * else sees it. The count is the album's `ready` photos, as everyone sees them.
 *
 * A separate ViewModel on the detail's back stack entry, so the detail's own only gains who is
 * viewing ([EventDetailViewModel.albumViewer]), and only those who may read the album listen to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlbumEntryViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val photos: PhotoRepository,
    private val checkIns: CheckInRepository,
    private val clock: Clock,
) : ViewModel() {
  private val eventId = savedStateHandle.get<String>(EventDetailViewModel.EVENT_ID_ARG).orEmpty()

  /** The row for [viewer] as it changes, or null when there is none. */
  fun entry(viewer: Flow<AlbumViewer?>): Flow<AlbumEntry?> =
      viewer
          .distinctUntilChanged()
          .flatMapLatest { current ->
            when (current) {
              null -> flowOf(null)
              AlbumViewer.Organizer -> open(wereThere = false)
              is AlbumViewer.Attendee -> attendee(current)
            }
          }
          .distinctUntilChanged()

  private fun attendee(viewer: AlbumViewer.Attendee): Flow<AlbumEntry?> =
      checkIns
          .observeCheckIn(eventId, viewer.uid)
          // Only whether they checked in matters, not when.
          .distinctUntilChanged { old, new -> old::class == new::class }
          .flatMapLatest { status -> attendeeEntry(status, viewer.window) }

  /** The row for a registered student whose check-in is [status], during [window]. */
  private fun attendeeEntry(status: CheckInStatus, window: CheckInWindow): Flow<AlbumEntry?> =
      when (status) {
        is CheckInStatus.CheckedIn -> open(wereThere = true)
        // An absence the server hasn't confirmed yet is treated as one, as before Unknown existed.
        CheckInStatus.NotCheckedIn,
        CheckInStatus.Unknown ->
            checkInAvailability(window, clock).map {
              if (it == CheckInAvailability.OPEN) AlbumEntry.Locked else null
            }
        // A check-in that can't be read hides the row: the album would refuse it too.
        CheckInStatus.Error -> flowOf(null)
      }

  /**
   * The open row: at once without a count, so a confirmed check-in unlocks it before the album is
   * listed, then with the count once known (#628 review).
   */
  private fun open(wereThere: Boolean): Flow<AlbumEntry> =
      photos
          .observePhotos(eventId)
          .map { AlbumEntry.Open(countOf(it), wereThere) }
          .onStart { emit(AlbumEntry.Open(photoCount = null, wereThere)) }

  /**
   * The album's ready photos, or null while unknown: it can't be read, or the cache's listing is
   * empty, which an empty offline cache would give for an album that has photos.
   */
  private fun countOf(album: AlbumPhotos): Int? {
    val listing = album as? AlbumPhotos.Photos ?: return null
    val ready = listing.photos.count { it.status == PhotoStatus.READY }
    return if (listing.fromCache && ready == 0) null else ready
  }
}
