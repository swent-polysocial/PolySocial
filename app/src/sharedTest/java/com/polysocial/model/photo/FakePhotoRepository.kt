// Contributors: Claude (Opus 5.5, Anthropic) (wrote this fake for tests, #424); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (upload reports its pending photo, and resumes an
// unconfirmed create, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read, #394);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.polysocial.model.firebase.newRandomToken
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * In-memory [PhotoRepository] for tests, following its contracts: [upload] checks the signed-in
 * user, then the files' limits, then [uploadFailure], then a free slot; a stored photo gets [now]
 * as its time and expires [PHOTO_LIFETIME] later. Like the other fakes, it doesn't check who may
 * see an album: set [observeFailure] (or [observeError]), [uploadFailure], [readFailure] or
 * [deleteFailure] for what the rules or the network refuse. Like the real repository, a stale
 * photo, whose slot now holds another upload (a different upload ID), never reads, finishes or
 * deletes the replacement. An upload reports its progress as 0 once the document is written, then
 * after the thumbnail, then 1.
 *
 * @property currentUid the signed-in student, or null when nobody is signed in.
 * @property now the time the fake uses as the server's, and to hide expired photos.
 */
class FakePhotoRepository(
    var currentUid: String? = "test-student",
    var now: Instant = Instant.EPOCH,
) : PhotoRepository {
  /** The stored photos, by event ID and photo ID. */
  private val photos = MutableStateFlow<Map<Pair<String, String>, Photo>>(emptyMap())

  /** The stored files, by event ID and photo ID. */
  private val files = mutableMapOf<Pair<String, String>, PreparedPhoto>()

  /** When true, [observePhotos] emits [AlbumPhotos.NotAllowed], like a refused read. */
  var observeFailure = false

  /** When true, [observePhotos] emits [AlbumPhotos.Error], like a read that failed (#394). */
  var observeError = false

  /** The `fromCache` flag [observePhotos] reports, to simulate being offline. */
  var fromCache = false

  /** When set, [upload] and [retryUpload] return this before writing anything. */
  var uploadFailure: UploadPhotoResult? = null

  /**
   * When true, [upload] writes the document but not the files, and returns
   * [UploadPhotoResult.NetworkError]: the photo stays `uploading`, like a lost connection.
   */
  var failAfterDocument = false

  /**
   * When true, [upload] writes the document but its answer is lost: it returns
   * [UploadPhotoResult.NetworkError] without calling `onCreated`, as when the create and the read
   * that would confirm it both fail. Only `resumeUploadId` finds that photo again.
   */
  var loseCreateAnswer = false

  /** When set, [upload] and [retryUpload] wait for it before writing, like a slow connection. */
  var uploadGate: CompletableDeferred<Unit>? = null

  /** When set, [readThumbnail] and [readFullPhoto] wait for it before reading, like a download. */
  var readGate: CompletableDeferred<Unit>? = null

  /** When set, [readThumbnail] and [readFullPhoto] return this instead of reading. */
  var readFailure: PhotoBytesResult? = null

  /** When set, [delete] returns this instead of deleting. */
  var deleteFailure: DeletePhotoResult? = null

  /** How many files [readThumbnail] and [readFullPhoto] have read, to check a cache. */
  var reads = 0
    private set

  /** Stores [photo] with [stored] files (none for a pending upload), like another student's. */
  fun seedPhoto(photo: Photo, stored: PreparedPhoto? = null) {
    photos.value += (photo.eventId to photo.id) to photo
    if (stored != null) files[photo.eventId to photo.id] = stored
    else files -= photo.eventId to photo.id
  }

  /** The stored photo [photoId] of [eventId], or null. */
  fun photoOf(eventId: String, photoId: String): Photo? = photos.value[eventId to photoId]

  /** The stored files of the photo [photoId] of [eventId], or null. */
  fun filesOf(eventId: String, photoId: String): PreparedPhoto? = files[eventId to photoId]

  override fun observePhotos(eventId: String): Flow<AlbumPhotos> {
    val uid = currentUid
    if (uid == null || eventId.isBlank() || observeFailure) return flowOf(AlbumPhotos.NotAllowed)
    if (observeError) return flowOf(AlbumPhotos.Error)
    return photos
        .map { stored ->
          val album = stored.values.filter { it.eventId == eventId }
          AlbumPhotos.Photos(
              albumOf(
                  ready = album.filter { it.status == PhotoStatus.READY },
                  own = album.filter { it.uploaderId == uid },
                  now = now,
              ),
              fromCache,
          )
        }
        .distinctUntilChanged()
  }

  override suspend fun upload(
      eventId: String,
      photo: PreparedPhoto,
      resumeUploadId: String?,
      onStart: (uploadId: String) -> Unit,
      onCreated: (Photo) -> Unit,
      onProgress: (Float) -> Unit,
  ): UploadPhotoResult {
    val uid = currentUid ?: return UploadPhotoResult.NotSignedIn
    if (!photo.fitsLimits) return UploadPhotoResult.InvalidPhoto
    uploadFailure?.let {
      return it
    }
    uploadGate?.await()
    val own = photos.value.values.filter { it.eventId == eventId }
    val resumed = own.find {
      it.uploaderId == uid && resumeUploadId != null && it.uploadId == resumeUploadId
    }
    if (resumed != null) {
      if (resumed.status == PhotoStatus.UPLOADING) {
        onCreated(resumed)
        onProgress(0f)
        finish(resumed, photo, onProgress)
      }
      return UploadPhotoResult.Uploaded(resumed.id)
    }
    val slot = freeSlot(uid, own) ?: return UploadPhotoResult.LimitReached
    val pending =
        Photo(
            eventId,
            photoId(uid, slot),
            uid,
            newRandomToken(),
            PhotoStatus.UPLOADING,
            now,
            now + PHOTO_LIFETIME,
        )
    onStart(pending.uploadId)
    seedPhoto(pending)
    if (loseCreateAnswer) return UploadPhotoResult.NetworkError
    onCreated(pending)
    onProgress(0f)
    if (failAfterDocument) return UploadPhotoResult.NetworkError
    finish(pending, photo, onProgress)
    return UploadPhotoResult.Uploaded(pending.id)
  }

  /** Stores [photo]'s files for [pending] and marks it ready, reporting the files' progress. */
  private fun finish(pending: Photo, photo: PreparedPhoto, onProgress: (Float) -> Unit) {
    onProgress(photo.thumbnail.size.toFloat() / (photo.thumbnail.size + photo.full.size))
    seedPhoto(pending.copy(status = PhotoStatus.READY), photo)
    onProgress(1f)
  }

  override suspend fun retryUpload(
      pending: Photo,
      photo: PreparedPhoto,
      onProgress: (Float) -> Unit,
  ): UploadPhotoResult {
    val uid = currentUid ?: return UploadPhotoResult.NotSignedIn
    if (!photo.fitsLimits) return UploadPhotoResult.InvalidPhoto
    // Like the real repository: someone else's photo is refused before it is looked for.
    if (pending.uploaderId != uid) return UploadPhotoResult.NotAllowed
    uploadFailure?.let {
      return it
    }
    uploadGate?.await()
    val stored = current(pending) ?: return UploadPhotoResult.NotFound
    if (stored.status == PhotoStatus.UPLOADING) {
      onProgress(0f)
      finish(stored, photo, onProgress)
    }
    return UploadPhotoResult.Uploaded(stored.id)
  }

  override suspend fun readThumbnail(photo: Photo): PhotoBytesResult = read(photo) { it.thumbnail }

  override suspend fun readFullPhoto(photo: Photo): PhotoBytesResult = read(photo) { it.full }

  private suspend fun read(photo: Photo, file: (PreparedPhoto) -> ByteArray): PhotoBytesResult {
    readFailure?.let {
      return it
    }
    readGate?.await()
    reads++
    if (current(photo) == null) return PhotoBytesResult.NotFound
    val stored = filesOf(photo.eventId, photo.id) ?: return PhotoBytesResult.NotFound
    return PhotoBytesResult.Bytes(file(stored))
  }

  /** The stored photo in [photo]'s slot if it is still [photo]'s upload, or null. */
  private fun current(photo: Photo): Photo? =
      photoOf(photo.eventId, photo.id)?.takeIf { it.uploadId == photo.uploadId }

  override suspend fun delete(photo: Photo): DeletePhotoResult {
    val uid = currentUid ?: return DeletePhotoResult.NotSignedIn
    // Like the real repository: someone else's photo is refused before it is looked for.
    if (photo.uploaderId != uid) return DeletePhotoResult.NotAllowed
    deleteFailure?.let {
      return it
    }
    if (current(photo) == null) return DeletePhotoResult.Deleted
    photos.value -= photo.eventId to photo.id
    files -= photo.eventId to photo.id
    return DeletePhotoResult.Deleted
  }

  companion object {
    /** How long a stored photo lasts in the fake: the album's 30 days after the check-in window. */
    val PHOTO_LIFETIME: Duration = Duration.ofDays(30)
  }
}
