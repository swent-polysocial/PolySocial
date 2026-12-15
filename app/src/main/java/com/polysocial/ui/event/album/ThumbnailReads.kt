// Contributors: Claude (Opus 5.5, Anthropic) (moved the album's thumbnail reads here, unchanged, to
// share them with Memories, #394); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import com.polysocial.model.photo.CachedPhotoReader
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoBytesResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * The thumbnails a screen shows (the album, #426, and Memories, #394), each read once through
 * [CachedPhotoReader] (this phone's cache first), at most [parallel] at a time, in [scope], and
 * kept by photo and upload ([keyOf]) while the screen lives. One that couldn't be read is read
 * again only while online: when the device comes back online, the photos shown change, or after
 * [retryMissing].
 *
 * @param onReadUnlisted called when a read finishes for a photo no longer shown, so the screen can
 *   prune the cache again: the listing that removed the photo may have pruned it before this read
 *   stored the thumbnail.
 */
class ThumbnailReads(
    private val scope: CoroutineScope,
    private val reader: CachedPhotoReader,
    parallel: Int,
    private val onReadUnlisted: suspend () -> Unit = {},
) {
  private val reads = Semaphore(parallel)
  private val current = MutableStateFlow<Map<Pair<String, String>, AlbumThumbnail>>(emptyMap())

  /** The thumbnails read or being read, by photo and upload ([keyOf]). */
  val thumbnails: StateFlow<Map<Pair<String, String>, AlbumThumbnail>> = current.asStateFlow()

  /** What the last [show] saw, to read a missing thumbnail again only when it changes. */
  private var lastShown: List<Photo>? = null
  private var lastOnline = false
  private var retryMissing = false

  /** The next [show] reads again, while online, the thumbnails that couldn't be read (Retry). */
  fun retryMissing() {
    retryMissing = true
  }

  /**
   * Starts reading each of [photos] not read yet, and, while [online], those missing when the
   * device came back online, the photos shown changed, or after [retryMissing]. The thumbnails of
   * photos no longer shown are dropped: call it only with a complete listing, so a failed read of
   * the listing keeps the ones read.
   */
  fun show(photos: List<Photo>, online: Boolean) {
    val keys = photos.map(::keyOf).toSet()
    val rereadMissing = online && (retryMissing || !lastOnline || photos != lastShown)
    retryMissing = false
    lastOnline = online
    lastShown = photos
    val toRead = mutableListOf<Photo>()
    current.update { thumbnails ->
      toRead.clear()
      val kept = thumbnails.filterKeys { it in keys }.toMutableMap()
      for (photo in photos) {
        val thumbnail = kept[keyOf(photo)]
        if (thumbnail == null || (thumbnail is AlbumThumbnail.Missing && rereadMissing)) {
          kept[keyOf(photo)] = AlbumThumbnail.Loading
          toRead += photo
        }
      }
      kept
    }
    for (photo in toRead) scope.launch { read(photo) }
  }

  private suspend fun read(photo: Photo) {
    val result = reads.withPermit { reader.thumbnail(photo) }
    val thumbnail =
        if (result is PhotoBytesResult.Bytes) AlbumThumbnail.Shown(result.bytes)
        else AlbumThumbnail.Missing
    var stillListed = false
    current.update {
      stillListed = keyOf(photo) in it
      if (stillListed) it + (keyOf(photo) to thumbnail) else it
    }
    if (!stillListed) onReadUnlisted()
  }

  companion object {
    /** A thumbnail's key: its photo and upload, so a reused slot never shows the old photo. */
    fun keyOf(photo: Photo): Pair<String, String> = photo.id to photo.uploadId
  }
}

/** [photo]'s thumbnail in [thumbnails], [AlbumThumbnail.Loading] until its read starts. */
fun thumbnailOf(
    thumbnails: Map<Pair<String, String>, AlbumThumbnail>,
    photo: Photo,
): AlbumThumbnail = thumbnails[ThumbnailReads.keyOf(photo)] ?: AlbumThumbnail.Loading
