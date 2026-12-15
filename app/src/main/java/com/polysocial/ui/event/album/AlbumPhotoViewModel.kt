// Contributors: Claude (Opus 5.5, Anthropic) (the full-screen photo and its Delete, written
// test-first, #426; Delete bound to its upload and bounded reads, after Lucas's review);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read,
// #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.auth.isExactEpflEmail
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.AlbumPhotos
import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.DeletePhotoResult
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import com.polysocial.model.photo.PhotoRepository
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfilesResult
import com.polysocial.ui.event.detail.EventDetailViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDateTime
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** A full-screen photo's picture. */
sealed interface PhotoImage {
  /** It is being read: Figma's photo placeholder meanwhile. */
  data object Loading : PhotoImage

  /** Its JPEG [bytes]. Not a data class: two arrays are equal only if they are the same one. */
  class Shown(val bytes: ByteArray) : PhotoImage

  /**
   * It couldn't be read: offline, it isn't saved on this device (frame 17); online, a failed
   * download shows the placeholder, as in the grid.
   */
  data object Missing : PhotoImage
}

/** Whose photo it is, as its header says. */
sealed interface PhotoUploader {
  /** The viewer's own photo: "You", with Delete (frame 14). */
  data object You : PhotoUploader

  /** Another student's photo, with their [name] (frame 13). */
  data class Named(val name: String) : PhotoUploader

  /**
   * The time alone (frame 20): an association never reads students' profiles, and a student sees
   * this while the uploader's public profile can't be read.
   */
  data object Unnamed : PhotoUploader
}

/** One photo of the full-screen pager. [takenAt] is its upload time on this phone's clock. */
data class PhotoPage(
    val photo: Photo,
    val uploader: PhotoUploader,
    val takenAt: LocalDateTime?,
    val image: PhotoImage,
)

/**
 * The [photo] being deleted, and where its deletion stands (frames 15 and 16). It is that upload
 * (its ID **and** upload ID): a new photo added in the same slot meanwhile is another photo, which
 * Delete never touches.
 */
data class PhotoDeletion(val photo: Photo, val stage: Stage) {
  enum class Stage {
    /** The confirmation sheet is open. */
    CONFIRMING,
    DELETING,

    /** Refused offline: "You're offline. Nothing changed.", with Try again. */
    OFFLINE,

    /** Any other failure: "Couldn't delete the photo.", with Try again. */
    FAILED,
  }
}

/** What the full-screen photo shows (Figma section 26, frames 13 to 17 and 20). */
sealed interface AlbumPhotoUiState {
  /** The album hasn't been listed yet. */
  data object Loading : AlbumPhotoUiState

  /**
   * The album's [pages], newest first like the grid, showing the one at [index]. [offline] when the
   * device is offline (a picture missing then isn't saved on it). [deletion] while Delete is asked,
   * running or failed.
   */
  data class Viewing(
      val pages: List<PhotoPage>,
      val index: Int,
      val offline: Boolean,
      val deletion: PhotoDeletion?,
  ) : AlbumPhotoUiState

  /**
   * Nothing to show: the photo opened is gone (deleted, or never listed), the album emptied, it
   * can't be read, or nothing came within [AlbumPhotoViewModel.LOAD_TIMEOUT_MILLIS]. The screen
   * goes back to the album, which shows why.
   */
  data object Closed : AlbumPhotoUiState
}

/**
 * The photo in the navigation arguments, full screen (#426), among the album's other `ready`
 * photos, which a swipe moves between ([select]). It follows [PhotoRepository.observePhotos]: a
 * photo someone deletes goes by itself, and the pager then shows its neighbour. Each picture is
 * read once through [CachedPhotoReader] (this phone's cache first), only for the photo shown and
 * its two neighbours, and kept only for those, so swiping through a big album doesn't keep every
 * photo in memory. One that couldn't be read is read again when the device comes back online.
 *
 * Uploaders' names come from their public profiles, for a student only: an association never reads
 * students' profiles, so it sees the time alone (#422, frame 20). The viewer's own photos say "You"
 * and have Delete, which asks first and keeps the photo, with Try again, when it is refused offline
 * or fails. The question and Try again are about the upload asked for: once it is gone, even if a
 * new photo took its slot, they close (Lucas's review).
 *
 * At most [MAX_PARALLEL_READS] pictures download at once, and a download still waiting for its turn
 * is skipped once its page is no longer near the photo shown, so fast swipes on a slow connection
 * don't pile up downloads (Lucas's review).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class AlbumPhotoViewModel
@Inject
constructor(
    savedStateHandle: SavedStateHandle,
    private val photos: PhotoRepository,
    private val reader: CachedPhotoReader,
    private val profiles: PublicProfileRepository,
    private val auth: AuthRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : ViewModel() {
  private val eventId = savedStateHandle.get<String>(EventDetailViewModel.EVENT_ID_ARG).orEmpty()
  private val selected = MutableStateFlow(savedStateHandle.get<String>(PHOTO_ID_ARG).orEmpty())
  private val viewer = auth.currentUser()

  /** The pictures read or being read, by photo and upload ([keyOf]). */
  private val images = MutableStateFlow<Map<Pair<String, String>, PhotoImage>>(emptyMap())
  private val deletion = MutableStateFlow<PhotoDeletion?>(null)
  private var lastIndex = 0
  private var lastOnline = true

  val uiState: StateFlow<AlbumPhotoUiState> =
      viewing()
          .stateIn(
              viewModelScope,
              SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
              AlbumPhotoUiState.Loading,
          )

  /** A swipe settled on the photo [photoId]. */
  fun select(photoId: String) {
    selected.value = photoId
  }

  /**
   * Asks to delete the viewer's own [photo], as its page shows it, replacing a failure's notice.
   */
  fun askDelete(photo: Photo) {
    deletion.update {
      if (it?.stage == PhotoDeletion.Stage.DELETING) it
      else PhotoDeletion(photo, PhotoDeletion.Stage.CONFIRMING)
    }
  }

  /** Closes the confirmation or the failure's notice, keeping the photo. Ignored while deleting. */
  fun closeDelete() {
    deletion.update { if (it?.stage == PhotoDeletion.Stage.DELETING) it else null }
  }

  /**
   * Deletes the confirmed or failed photo: once deleted, the listing removes it; offline or any
   * other failure keeps it, to try again. A cancelled call puts it back as it was.
   */
  fun confirmDelete() {
    val asked = deletion.value ?: return
    if (asked.stage == PhotoDeletion.Stage.DELETING) return
    val photo = listed.value.firstOrNull { it.isSameUpload(asked.photo) }
    if (photo == null) {
      // Gone meanwhile (deleted elsewhere, maybe replaced in its slot): nothing left to delete.
      deletion.compareAndSet(asked, null)
      return
    }
    val pending = asked.copy(stage = PhotoDeletion.Stage.DELETING)
    if (!deletion.compareAndSet(asked, pending)) return
    viewModelScope.launch {
      val result =
          try {
            photos.delete(photo)
          } catch (cancelled: CancellationException) {
            deletion.compareAndSet(pending, asked)
            throw cancelled
          } catch (_: Exception) {
            DeletePhotoResult.UnexpectedError
          }
      val next =
          when (result) {
            DeletePhotoResult.Deleted -> null
            DeletePhotoResult.NetworkError -> pending.copy(stage = PhotoDeletion.Stage.OFFLINE)
            DeletePhotoResult.NotSignedIn,
            DeletePhotoResult.NotAllowed,
            DeletePhotoResult.UnexpectedError -> pending.copy(stage = PhotoDeletion.Stage.FAILED)
          }
      deletion.compareAndSet(pending, next)
    }
  }

  /** The ready photos last listed, for [confirmDelete]. */
  private val listed = MutableStateFlow<List<Photo>>(emptyList())

  private fun viewing(): Flow<AlbumPhotoUiState> = channelFlow {
    val timeout = launch {
      delay(LOAD_TIMEOUT_MILLIS)
      send(AlbumPhotoUiState.Closed)
    }
    combine(
            album(),
            names(),
            network.observeOnline().distinctUntilChanged(),
            selected,
            ::Snapshot,
        )
        .onEach(::readNeighbours)
        .combine(images) { snapshot, images -> snapshot to images }
        .combine(deletion) { (snapshot, images), deletion -> stateOf(snapshot, images, deletion) }
        .distinctUntilChanged()
        .collect { state ->
          if (state != null) {
            timeout.cancel()
            send(state)
          }
        }
  }

  /** The album's ready photos as listed, or null before the first listing. */
  private fun album(): Flow<Listing?> =
      photos
          .observePhotos(eventId)
          .map<AlbumPhotos, Listing?> { album ->
            when (album) {
              AlbumPhotos.NotAllowed,
              AlbumPhotos.Error -> Listing.Unreadable
              is AlbumPhotos.Photos ->
                  Listing.Ready(
                      album.photos.filter { it.status == PhotoStatus.READY },
                      album.fromCache,
                  )
            }
          }
          .onEach { if (it is Listing.Ready) listed.value = it.photos }
          .onStart { emit(null) }

  private sealed interface Listing {
    data class Ready(val photos: List<Photo>, val fromCache: Boolean) : Listing

    data object Unreadable : Listing
  }

  /** The uploaders' names by UID, for a student; none for an association or while unreadable. */
  private fun names(): Flow<Map<String, String>> {
    val user = viewer ?: return flowOf(emptyMap())
    if (!isExactEpflEmail(user.email)) return flowOf(emptyMap())
    return listed
        .map { ready -> ready.map { it.uploaderId }.filter { it != user.uid }.toSet() }
        .distinctUntilChanged()
        .mapLatest { uids ->
          if (uids.isEmpty()) emptyMap()
          else
              when (val result = profiles.getPublicProfiles(uids)) {
                is PublicProfilesResult.Found -> result.profiles.mapValues { it.value.displayName }
                PublicProfilesResult.NetworkError,
                PublicProfilesResult.UnexpectedError -> emptyMap()
              }
        }
        .onStart { emit(emptyMap()) }
  }

  private data class Snapshot(
      val listing: Listing?,
      val names: Map<String, String>,
      val online: Boolean,
      val selected: String,
  )

  /**
   * The page the pager shows: the selected photo, or, once it is gone, the photo now in its place
   * (the next older one, or the last). Null with no photo.
   */
  private fun indexOf(ready: List<Photo>, selected: String): Int? {
    if (ready.isEmpty()) return null
    val index = ready.indexOfFirst { it.id == selected }
    return if (index >= 0) index else lastIndex.coerceAtMost(ready.lastIndex)
  }

  /**
   * Reads the pictures of the photo shown and its neighbours not read yet, and, once back online,
   * those missing; forgets the others.
   */
  private fun readNeighbours(snapshot: Snapshot) {
    val ready = (snapshot.listing as? Listing.Ready)?.photos ?: return
    val index = indexOf(ready, snapshot.selected) ?: return
    val window = ready.subList((index - 1).coerceAtLeast(0), (index + 2).coerceAtMost(ready.size))
    val keys = window.map(::keyOf).toSet()
    val backOnline = snapshot.online && !lastOnline
    lastOnline = snapshot.online
    val toRead = mutableListOf<Photo>()
    images.update { current ->
      toRead.clear()
      val kept = current.filterKeys { it in keys }.toMutableMap()
      for (photo in window) {
        val image = kept[keyOf(photo)]
        if (image == null || (image is PhotoImage.Missing && backOnline)) {
          kept[keyOf(photo)] = PhotoImage.Loading
          toRead += photo
        }
      }
      kept
    }
    for (photo in toRead) {
      // Already waiting for its turn or downloading: that read fills it in.
      if (queued.add(keyOf(photo))) viewModelScope.launch { read(photo) }
    }
  }

  private suspend fun read(photo: Photo) {
    val image =
        try {
          reads.withPermit {
            // Swiped far away while waiting for its turn: no longer needed, so not downloaded.
            if (keyOf(photo) !in images.value) return
            val result = reader.fullPhoto(photo)
            if (result is PhotoBytesResult.Bytes) PhotoImage.Shown(result.bytes)
            else PhotoImage.Missing
          }
        } finally {
          queued.remove(keyOf(photo))
        }
    // Only while it is still among the pages kept: one swiped far away meanwhile is forgotten.
    images.update { if (keyOf(photo) in it) it + (keyOf(photo) to image) else it }
  }

  private fun stateOf(
      snapshot: Snapshot,
      images: Map<Pair<String, String>, PhotoImage>,
      deletion: PhotoDeletion?,
  ): AlbumPhotoUiState? =
      when (val listing = snapshot.listing) {
        null -> null
        Listing.Unreadable -> AlbumPhotoUiState.Closed
        is Listing.Ready -> {
          val opened = listing.photos.any { it.id == snapshot.selected }
          val index = indexOf(listing.photos, snapshot.selected)
          when {
            // Before the opened photo was shown, a cached listing online may lack it (added
            // meanwhile): wait for the server's. Absent from it, it was deleted before it opened.
            !shown && !opened && listing.fromCache && snapshot.online -> null
            (!shown && !opened) || index == null -> AlbumPhotoUiState.Closed
            else -> viewingOf(listing.photos, index, snapshot, images, deletion)
          }
        }
      }

  private fun viewingOf(
      ready: List<Photo>,
      index: Int,
      snapshot: Snapshot,
      images: Map<Pair<String, String>, PhotoImage>,
      deletion: PhotoDeletion?,
  ): AlbumPhotoUiState.Viewing {
    shown = true
    lastIndex = index
    return AlbumPhotoUiState.Viewing(
        pages =
            ready.map {
              PhotoPage(
                  photo = it,
                  uploader = uploaderOf(it, snapshot.names),
                  takenAt = it.createdAt?.atZone(clock.zone)?.toLocalDateTime(),
                  image = images[keyOf(it)] ?: PhotoImage.Loading,
              )
            },
        index = index,
        offline = !snapshot.online,
        // A deletion of a photo gone meanwhile has nothing left to show.
        deletion = deletion?.takeIf { d -> ready.any { it.isSameUpload(d.photo) } },
    )
  }

  /** Whether a photo has been shown: from then on, a photo gone shows its neighbour. */
  private var shown = false

  private fun uploaderOf(photo: Photo, names: Map<String, String>): PhotoUploader =
      when {
        photo.uploaderId == viewer?.uid -> PhotoUploader.You
        else -> names[photo.uploaderId]?.let(PhotoUploader::Named) ?: PhotoUploader.Unnamed
      }

  private fun keyOf(photo: Photo) = photo.id to photo.uploadId

  private fun Photo.isSameUpload(other: Photo) = keyOf(this) == keyOf(other)

  /** Bounds the downloads running at once. */
  private val reads = Semaphore(MAX_PARALLEL_READS)

  /** The pictures ([keyOf]) waiting for their turn or downloading, each read once. */
  private val queued = mutableSetOf<Pair<String, String>>()

  companion object {
    /** The navigation argument holding the photo opened. */
    const val PHOTO_ID_ARG = "photoId"

    /** How long the album's first listing may take before the screen goes back to the album. */
    const val LOAD_TIMEOUT_MILLIS = 10_000L

    /** The most pictures downloading at once: the photo shown and its two neighbours. */
    const val MAX_PARALLEL_READS = 3

    private const val STOP_TIMEOUT_MILLIS = 5_000L
  }
}

/** The page shown. */
val AlbumPhotoUiState.Viewing.current: PhotoPage
  get() = pages[index]
