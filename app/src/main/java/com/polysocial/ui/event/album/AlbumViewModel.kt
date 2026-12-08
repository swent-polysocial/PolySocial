// Contributors: Claude (Opus 5.5, Anthropic) (the album screen's states, written test-first, #426);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (an empty cached listing, from Lucas Pinto Ricardo's
// #618 review); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a new wait after a failed one, from Lucas Pinto
// Ricardo's #618 review); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (adding photos: the bar, the upload tiles, the notices
// and the picker, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.isExactEpflEmail
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.CheckInStatus
import com.polysocial.model.checkin.CheckInWindow
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.EventResult
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.LocalUpload
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoCache
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.PhotoUploads
import com.polysocial.ui.event.detail.EventDetailViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** A tile's thumbnail (Figma "Album / Photo tile"). */
sealed interface AlbumThumbnail {
  /** It is being read: the grey "Loading" tile. */
  data object Loading : AlbumThumbnail

  /** Its JPEG [bytes]. Not a data class: two arrays are equal only if they are the same one. */
  class Shown(val bytes: ByteArray) : AlbumThumbnail

  /**
   * It couldn't be read: offline, it is not saved on this device ("Not saved" tile); online, a
   * failed download shows the placeholder.
   */
  data object Missing : AlbumThumbnail
}

/** One photo of the grid and its [thumbnail]. */
data class AlbumTile(val photo: Photo, val thumbnail: AlbumThumbnail)

/** What the album screen shows (Figma section 26). */
sealed interface AlbumUiState {
  /** Frame 03: the album is being read; [title] is the event's once it is known. */
  data class Loading(val title: String?) : AlbumUiState

  /**
   * Frames 02, 04 and 05: the album's [tiles], newest first, maybe none (empty). [title] and [date]
   * are the event's, null while it can't be read. [wereThere] for a student who checked in (the
   * "You were there" pill), [offline] when the photos come from this phone's cache and the device
   * is offline (the banner). [adding] is the Add photos bar, and [uploads] the user's photos not
   * ready yet, shown before the others (#388).
   */
  data class Loaded(
      val title: String?,
      val date: LocalDate?,
      val wereThere: Boolean,
      val tiles: List<AlbumTile>,
      val offline: Boolean,
      val adding: AddPhotos = AddPhotos.Hidden,
      val uploads: List<UploadTile> = emptyList(),
  ) : AlbumUiState

  /**
   * Frame 06: the album couldn't be read, or nothing came within
   * [AlbumViewModel.LOAD_TIMEOUT_MILLIS].
   */
  data object Failed : AlbumUiState
}

/**
 * The album of the event in the navigation arguments (#426): its `ready` photos as
 * [PhotoRepository.observePhotos] lists them, so a photo someone adds or deletes appears or goes by
 * itself. Each thumbnail is read through [CachedPhotoReader] (this phone's cache first),
 * [PARALLEL_READS] at a time, and kept while the screen comes back, so it is read once. One that
 * couldn't be read is read again only while online, when the device comes back online, the photos
 * listed change, or on [retry], never at each listener event.
 *
 * Like the event detail (#194), a first listing that hasn't come after [LOAD_TIMEOUT_MILLIS] shows
 * [AlbumUiState.Failed], which only a listing replaces, never a return to loading. Once a listing
 * has come, the screen shows it again at once when it comes back or retries. Each listing from the
 * server tells [PhotoCache.keepOnly] which files to keep, again after a read that finished for a
 * photo no longer listed, so nothing deleted stays cached.
 *
 * An organizer, or a student who checked in, adds photos (#388) through [PhotoUploads], which keeps
 * sending them after the screen is left: [addPhotos] asks the screen for the picker ([pick]), which
 * opens it once ([pickerOpened]) and answers [onPicked]. Offline, nothing is sent and [notice] says
 * so, with Try again ([tryAgain]). The user's photos not ready yet show as
 * [AlbumUiState.Loaded.uploads] with their progress, or Retry ([retryUpload]); one left `uploading`
 * by a closed app is finished with the photo picked again, in its own slot. Photos that couldn't be
 * added show a notice for [NOTICE_MILLIS].
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlbumViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val events: EventRepository,
    private val photos: PhotoRepository,
    private val reader: CachedPhotoReader,
    private val cache: PhotoCache,
    private val uploads: PhotoUploads,
    private val checkIns: CheckInRepository,
    private val auth: AuthRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : ViewModel() {
  private val eventId = savedStateHandle.get<String>(EventDetailViewModel.EVENT_ID_ARG).orEmpty()
  private val attempts = MutableStateFlow(0)

  /** The thumbnails read or being read, by photo and upload ([keyOf]). */
  private val thumbnails = MutableStateFlow<Map<Pair<String, String>, AlbumThumbnail>>(emptyMap())
  private val reads = Semaphore(PARALLEL_READS)

  // The last values seen, so the screen comes back without loading again (Back from a photo,
  // the app in the background for more than STOP_TIMEOUT_MILLIS, or Retry).
  private var lastListing: AlbumPhotos.Photos? = null
  private var lastHeader: Header? = null
  private var lastWereThere = false

  /** The last server listing, to prune the cache again after a read it overtook. */
  private var serverListing: List<Photo>? = null

  /** What the last [readThumbnails] saw, to read a missing thumbnail again only when it changes. */
  private var lastReady: List<Photo>? = null
  private var lastOnline = false
  private var retryMissing = false

  /** Whether the device was online at the last listing, for [addPhotos] and [retryUpload]. */
  private var online = true

  /** What Try again repeats: the last action stopped because the phone was offline. */
  private var stopped: (() -> Unit)? = null
  private var noticeTimer: Job? = null

  private val notices = MutableStateFlow<AlbumNotice?>(null)
  private val picks = MutableStateFlow<AlbumPick?>(null)
  private var opened: AlbumPick? = null

  /** The notice above the bar, or null. */
  val notice: StateFlow<AlbumNotice?> = notices.asStateFlow()

  /** The photo picker the screen should open, then call [pickerOpened], or null. */
  val pick: StateFlow<AlbumPick?> = picks.asStateFlow()

  val uiState: StateFlow<AlbumUiState> =
      attempts
          .flatMapLatest { album() }
          .stateIn(
              viewModelScope,
              SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
              AlbumUiState.Loading(null),
          )

  init {
    viewModelScope.launch {
      uploads.notAdded.collect { if (it.eventId == eventId) show(AlbumNotice.NotAdded(it.count)) }
    }
  }

  /** Retry: reads the album again, and the thumbnails that couldn't be read while online. */
  fun retry() {
    retryMissing = true
    attempts.value++
  }

  /** Add photos: opens the picker for the photos left, or says the phone is offline. */
  fun addPhotos() {
    val adding = (uiState.value as? AlbumUiState.Loaded)?.adding as? AddPhotos.Open ?: return
    if (adding.uploading > 0 || adding.left == 0) return
    whenOnline(::addPhotos) { picks.value = AlbumPick.Photos(adding.left) }
  }

  /** Retry on [tile]: sends it again, or picks its photo again when this phone lost it. */
  fun retryUpload(tile: UploadTile) {
    when (tile) {
      is UploadTile.Sending -> Unit
      is UploadTile.Failed -> whenOnline({ retryUpload(tile) }) { uploads.retry(tile.id) }
      is UploadTile.Lost ->
          whenOnline({ retryUpload(tile) }) { picks.value = AlbumPick.Again(tile.photo) }
    }
  }

  /** The screen opened the picker [pick] asked for; its answer goes to [onPicked]. */
  fun pickerOpened() {
    opened = picks.value
    picks.value = null
  }

  /** The picker's answer: adds the photos picked, at most those left; none when cancelled. */
  fun onPicked(uris: List<Uri>) {
    val pick = opened ?: return
    opened = null
    when (pick) {
      is AlbumPick.Photos -> {
        val left = ((uiState.value as? AlbumUiState.Loaded)?.adding as? AddPhotos.Open)?.left ?: 0
        val picked = uris.take(minOf(pick.max, left))
        if (picked.isNotEmpty()) uploads.add(eventId, picked)
      }
      is AlbumPick.Again -> uris.firstOrNull()?.let { uploads.finish(pick.lost, it) }
    }
  }

  /** Try again on the offline notice: repeats what it stopped. */
  fun tryAgain() {
    val action = stopped ?: return
    dismissNotice()
    action()
  }

  /** Closes the notice. */
  fun dismissNotice() {
    noticeTimer?.cancel()
    stopped = null
    notices.value = null
  }

  private fun whenOnline(again: () -> Unit, action: () -> Unit) {
    if (online) {
      dismissNotice()
      action()
    } else {
      show(AlbumNotice.Offline)
      stopped = again
    }
  }

  private fun show(notice: AlbumNotice) {
    noticeTimer?.cancel()
    stopped = null
    notices.value = notice
    // The offline notice stays for its Try again; the other has no action, so it goes by itself.
    if (notice is AlbumNotice.NotAdded) {
      noticeTimer = viewModelScope.launch {
        delay(NOTICE_MILLIS)
        notices.value = null
      }
    }
  }

  /**
   * [content], or [AlbumUiState.Failed] when it has been loading for [LOAD_TIMEOUT_MILLIS]; after
   * that, only a listing replaces it, so a late title can't bring back a loading screen without
   * Retry. Loading again once a listing was shown (an empty cached listing once back online) starts
   * a new wait, whether or not an earlier one had failed.
   */
  private fun album(): Flow<AlbumUiState> = channelFlow {
    var timedOut = false
    fun startTimeout() = launch {
      delay(LOAD_TIMEOUT_MILLIS)
      timedOut = true
      send(AlbumUiState.Failed)
    }
    var timeout: Job = startTimeout()
    content().collect { state ->
      // A listing shown ends an earlier failure: loading again later (back online) is a new wait,
      // even after the first one had already failed (Lucas's review of #618).
      if (state is AlbumUiState.Loaded) timedOut = false
      if (state !is AlbumUiState.Loading) timeout.cancel()
      else if (!timeout.isActive && !timedOut) timeout = startTimeout()
      if (state !is AlbumUiState.Loading || !timedOut) send(state)
    }
  }

  private fun content(): Flow<AlbumUiState> =
      combine(
              photos
                  .observePhotos(eventId)
                  .onEach(::keepOnlyListed)
                  .onEach { if (it is AlbumPhotos.Photos) lastListing = it }
                  .onStart<AlbumPhotos?> { emit(lastListing) },
              header().onEach { lastHeader = it }.onStart { emit(lastHeader) },
              wereThere().onEach { lastWereThere = it }.onStart { emit(lastWereThere) },
              network.observeOnline().distinctUntilChanged(),
              uploads.uploads.map { all ->
                all.filter { it.eventId == eventId && it.uploaderId == auth.currentUser()?.uid }
              },
              ::Snapshot,
          )
          .onEach { online = it.online }
          .onEach(::readThumbnails)
          .combine(thumbnails, ::stateOf)
          .distinctUntilChanged()

  /** What the screen shows, before the thumbnails. [album] is null until the first listing. */
  private data class Snapshot(
      val album: AlbumPhotos?,
      val header: Header?,
      val wereThere: Boolean,
      val online: Boolean,
      val local: List<LocalUpload>,
  ) {
    val ready: List<Photo>
      get() =
          (album as? AlbumPhotos.Photos)
              ?.photos
              ?.filter { it.status == PhotoStatus.READY }
              .orEmpty()
  }

  /**
   * The event's [title] and [date], and what adding photos needs: whether the user organizes it.
   */
  private data class Header(
      val title: String,
      val date: LocalDate,
      val startTime: Instant,
      val window: CheckInWindow,
      val organizer: Boolean,
  )

  private fun header(): Flow<Header?> =
      events.getEvent(eventId).map { result ->
        (result as? EventResult.Found)?.event?.let {
          Header(
              it.title,
              it.startTime.atZone(clock.zone).toLocalDate(),
              it.startTime,
              checkInWindow(it),
              auth.currentUser()?.uid?.let { uid -> uid in it.organizerIds } == true,
          )
        }
      }

  /** Whether the signed-in student checked in; an association never does. */
  private fun wereThere(): Flow<Boolean> {
    val user = auth.currentUser()
    if (user == null || !isExactEpflEmail(user.email)) return flowOf(false)
    return checkIns.observeCheckIn(eventId, user.uid).map { it is CheckInStatus.CheckedIn }
  }

  private suspend fun keepOnlyListed(album: AlbumPhotos) {
    // Only the server's listing is complete: the cache's may lack photos added meanwhile. A file
    // that couldn't be removed is removed at a later listing, or once its photo expires.
    if (album is AlbumPhotos.Photos && !album.fromCache) {
      serverListing = album.photos
      cache.keepOnly(eventId, album.photos, clock.instant())
    }
  }

  /**
   * Starts reading each listed thumbnail not read yet, and, while online, those missing when the
   * device came back online, the photos listed changed, or after [retry]. Only a listing prunes the
   * thumbnails: before it, or when it fails, the ones read are kept.
   */
  private fun readThumbnails(snapshot: Snapshot) {
    if (snapshot.album !is AlbumPhotos.Photos) return
    val listed = snapshot.ready
    val keys = listed.map(::keyOf).toSet()
    val rereadMissing = snapshot.online && (retryMissing || !lastOnline || listed != lastReady)
    retryMissing = false
    lastOnline = snapshot.online
    lastReady = listed
    val toRead = mutableListOf<Photo>()
    thumbnails.update { current ->
      toRead.clear()
      val kept = current.filterKeys { it in keys }.toMutableMap()
      for (photo in listed) {
        val thumbnail = kept[keyOf(photo)]
        if (thumbnail == null || (thumbnail is AlbumThumbnail.Missing && rereadMissing)) {
          kept[keyOf(photo)] = AlbumThumbnail.Loading
          toRead += photo
        }
      }
      kept
    }
    for (photo in toRead) viewModelScope.launch { read(photo) }
  }

  private suspend fun read(photo: Photo) {
    val result = reads.withPermit { reader.thumbnail(photo) }
    val thumbnail =
        if (result is PhotoBytesResult.Bytes) AlbumThumbnail.Shown(result.bytes)
        else AlbumThumbnail.Missing
    var stillListed = false
    thumbnails.update {
      stillListed = keyOf(photo) in it
      if (stillListed) it + (keyOf(photo) to thumbnail) else it
    }
    // Deleted while it was read: the listing that removed it may have pruned the cache before this
    // read stored its thumbnail, so prune it again.
    if (!stillListed) serverListing?.let { cache.keepOnly(eventId, it, clock.instant()) }
  }

  private fun stateOf(
      snapshot: Snapshot,
      thumbnails: Map<Pair<String, String>, AlbumThumbnail>,
  ): AlbumUiState =
      when (val album = snapshot.album) {
        null -> AlbumUiState.Loading(snapshot.header?.title)
        AlbumPhotos.Error -> AlbumUiState.Failed
        is AlbumPhotos.Photos ->
            // A first visit can get an empty listing from an empty cache before the server's:
            // online, keep waiting for it; offline, the screen says nothing is saved here (#618
            // review).
            if (album.fromCache && snapshot.online && snapshot.ready.isEmpty())
                AlbumUiState.Loading(snapshot.header?.title)
            else
                AlbumUiState.Loaded(
                    title = snapshot.header?.title,
                    date = snapshot.header?.date,
                    wereThere = snapshot.wereThere,
                    tiles =
                        snapshot.ready.map {
                          AlbumTile(it, thumbnails[keyOf(it)] ?: AlbumThumbnail.Loading)
                        },
                    offline = album.fromCache && !snapshot.online,
                    adding = addingOf(snapshot, album.photos),
                    uploads = uploadTilesOf(auth.currentUser()?.uid, album.photos, snapshot.local),
                )
      }

  private fun addingOf(snapshot: Snapshot, listed: List<Photo>): AddPhotos {
    val header = snapshot.header ?: return AddPhotos.Hidden
    return addPhotosOf(
        canAdd = header.organizer || snapshot.wereThere,
        uid = auth.currentUser()?.uid,
        startTime = header.startTime,
        window = header.window,
        photos = listed,
        local = snapshot.local,
        now = clock.instant(),
        zone = clock.zone,
    )
  }

  private fun keyOf(photo: Photo) = photo.id to photo.uploadId

  companion object {
    /** How long the first listing may take before the album says it couldn't load (#194). */
    const val LOAD_TIMEOUT_MILLIS = 10_000L

    /** How many thumbnails are read at once. */
    const val PARALLEL_READS = 4

    /** How long the notice that photos couldn't be added stays (it has no action). */
    const val NOTICE_MILLIS = 4_000L

    private const val STOP_TIMEOUT_MILLIS = 5_000L
  }
}
