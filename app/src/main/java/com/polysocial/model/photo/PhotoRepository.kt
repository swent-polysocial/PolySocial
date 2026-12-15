// Contributors: Claude (Opus 5.5, Anthropic) (the album photo repository contract, #424, from
// #421's design); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (upload reports its pending photo, and resumes an
// unconfirmed create, #388); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (a refused album told apart from a failed read, from
// Lucas Pinto Ricardo's #682 review, #394); Konstantinos Perdikeas (directed, reviewed and owns
// it).
package com.polysocial.model.photo

import kotlinx.coroutines.flow.Flow

/** What [PhotoRepository.observePhotos] emits. */
sealed interface AlbumPhotos {
  /**
   * The album as [albumOf] shows it: everyone's ready photos and the student's own in any status.
   * [fromCache] when it comes from the offline cache, so it may be out of date.
   */
  data class Photos(val photos: List<Photo>, val fromCache: Boolean) : AlbumPhotos

  /**
   * The student may not read the album: nobody is signed in, an invalid ID, or the Security Rules
   * refuse it (not, or no longer, among the people who were there). Reading it again won't help.
   */
  data object NotAllowed : AlbumPhotos

  /** The read failed for another reason: reading it again may work (#394 review). */
  data object Error : AlbumPhotos
}

/** Outcome of [PhotoRepository.upload] and [PhotoRepository.retryUpload]. */
sealed interface UploadPhotoResult {
  /** The photo [photoId] is `ready`: everyone who may see the album sees it. */
  data class Uploaded(val photoId: String) : UploadPhotoResult

  /** No user is signed in. Nothing was written. */
  data object NotSignedIn : UploadPhotoResult

  /** The prepared files are empty or larger than the rules accept. Nothing was written. */
  data object InvalidPhoto : UploadPhotoResult

  /** The student already has [MAX_PHOTOS_PER_STUDENT] photos here. Nothing was written. */
  data object LimitReached : UploadPhotoResult

  /**
   * The photo no longer exists as this upload: it was deleted, or a new photo took its slot, before
   * [PhotoRepository.retryUpload] or while the files uploaded. The new photo is untouched.
   */
  data object NotFound : UploadPhotoResult

  /**
   * The Security Rules refuse it: the student isn't (or no longer is) among the people who were
   * there, adding has closed (7 days after the check-in window), the account is being deleted, or
   * the photo is someone else's. Nothing more is written.
   */
  data object NotAllowed : UploadPhotoResult

  /**
   * The device is offline, or the connection failed during the upload. Offline, nothing was written
   * or queued. If the photo's document was already written, it stays `uploading`, seen only by the
   * student, and [PhotoRepository.retryUpload] finishes it.
   */
  data object NetworkError : UploadPhotoResult

  /** Any other failure. A document already written stays `uploading`, as for [NetworkError]. */
  data object UnexpectedError : UploadPhotoResult
}

/** Outcome of [PhotoRepository.readThumbnail] and [PhotoRepository.readFullPhoto]. */
sealed interface PhotoBytesResult {
  /** The file's JPEG [bytes]. Not a data class: two arrays are equal only if they are the same. */
  class Bytes(val bytes: ByteArray) : PhotoBytesResult

  /** The file doesn't exist: the photo is still uploading, or was deleted. */
  data object NotFound : PhotoBytesResult

  /** The Security Rules refuse it: the student isn't, or no longer is, allowed to see the album. */
  data object NotAllowed : PhotoBytesResult

  /** The device is offline or the connection failed. */
  data object NetworkError : PhotoBytesResult

  /** Any other failure. */
  data object UnexpectedError : PhotoBytesResult
}

/** Outcome of [PhotoRepository.delete]. */
sealed interface DeletePhotoResult {
  /** The photo's document is gone, now or already before; its files follow (#425). */
  data object Deleted : DeletePhotoResult

  /** No user is signed in. Nothing was deleted. */
  data object NotSignedIn : DeletePhotoResult

  /** The photo is someone else's: only its uploader deletes it. Nothing was deleted. */
  data object NotAllowed : DeletePhotoResult

  /** The device is offline. Nothing was deleted or queued. */
  data object NetworkError : DeletePhotoResult

  /** Any other failure. Nothing was deleted. */
  data object UnexpectedError : DeletePhotoResult
}

/**
 * The photos of an event's album (#421, Architecture Diagram 3.12). Each photo is a Firestore
 * document `events/{eventId}/photos/{photoId}`, which the Security Rules check to decide who adds
 * it, and two Cloud Storage files, read only through the rules: never a download URL, which would
 * work for anyone who has it. The people who were there (students who checked in, and the event's
 * organizers) see the album and add up to [MAX_PHOTOS_PER_STUDENT] photos each; only its uploader
 * sees a photo before it is `ready`. Nothing about a photo or its uploader is logged.
 */
interface PhotoRepository {
  /**
   * Observes the album of the event [eventId]: everyone's `ready` photos and the signed-in
   * student's own in any status ([albumOf]), merged from two listeners, since the rules refuse a
   * list that could return someone else's pending photo.
   *
   * The flow emits on every change, including from the offline cache while the device is offline. A
   * slow collector gets only the latest album. It ends after an [AlbumPhotos.NotAllowed] or an
   * [AlbumPhotos.Error], which is always delivered first. Cancelling the collection stops
   * listening.
   */
  fun observePhotos(eventId: String): Flow<AlbumPhotos>

  /**
   * Adds [photo] to the album of the event [eventId], in the signed-in student's first free slot as
   * the server has their documents (like [freeSlot], a malformed one holding its slot too), with a
   * new random upload ID. A lost answer never adds the photo twice: the upload ID tells this
   * upload's own document from another's.
   *
   * A missing user is [UploadPhotoResult.NotSignedIn], files outside the limits
   * [UploadPhotoResult.InvalidPhoto], and an offline device [UploadPhotoResult.NetworkError], all
   * before anything is written. Then, in this order: the document (`uploading`), the thumbnail, the
   * full photo, and `ready`. The upload's retries are bounded, so a lost connection ends in
   * [UploadPhotoResult.NetworkError] instead of waiting for minutes.
   *
   * [onStart] gets the upload ID once, before the document's create, which may be applied even when
   * its answer is lost. Passed back as [resumeUploadId], a later call first looks for the student's
   * own document holding it: one still `uploading` is finished like [retryUpload] does (through
   * [onCreated]), one already `ready` is [UploadPhotoResult.Uploaded] without writing, so Retry
   * never takes a second slot for it (Lucas's review). When no document holds it, the photo is
   * added as new, with a new upload ID: reusing one could put its files where a deleted photo's
   * clean-up is deleting them.
   *
   * [onCreated] gets the photo once its document is written (`uploading`, without its server time
   * yet), once, so a failure after that can be finished by [retryUpload] in the same slot (#388).
   * It is never called when nothing is written.
   *
   * [onProgress] gets the share of the two files' bytes sent so far, from 0 to 1, never decreasing,
   * for #388's progress on each photo: 0 once the document is written, and 1 only once both files
   * are stored. It is never called for a refusal before anything is written.
   */
  suspend fun upload(
      eventId: String,
      photo: PreparedPhoto,
      resumeUploadId: String? = null,
      onStart: (uploadId: String) -> Unit = {},
      onCreated: (Photo) -> Unit = {},
      onProgress: (Float) -> Unit = {},
  ): UploadPhotoResult

  /**
   * Finishes the signed-in student's [pending] upload with [photo]: the same document and upload
   * ID, so the files land where the first attempt's did and the photo is never added twice. Someone
   * else's photo is [UploadPhotoResult.NotAllowed] before anything is read; already `ready` is
   * [UploadPhotoResult.Uploaded] without writing again, and a document that no longer exists
   * [UploadPhotoResult.NotFound]. So is a stale [pending]: its slot now holds another upload (a
   * different upload ID), which is never written to.
   *
   * [onProgress] reports the files' upload as for [upload], from 0 when they start; it isn't called
   * when nothing is written.
   */
  suspend fun retryUpload(
      pending: Photo,
      photo: PreparedPhoto,
      onProgress: (Float) -> Unit = {},
  ): UploadPhotoResult

  /**
   * Reads [photo]'s thumbnail from Cloud Storage, through the Security Rules. A stale [photo],
   * whose slot now holds another upload, is [PhotoBytesResult.NotFound]: its files are its own
   * upload ID's, never the replacement's.
   */
  suspend fun readThumbnail(photo: Photo): PhotoBytesResult

  /** Reads [photo]'s full photo, as [readThumbnail] does. */
  suspend fun readFullPhoto(photo: Photo): PhotoBytesResult

  /**
   * Deletes the signed-in student's own [photo]: its document, which frees its slot. The
   * `deletePhotoFiles` function then deletes its files (#425); no client deletes a file. Refused
   * offline ([DeletePhotoResult.NetworkError]) rather than queued. A stale [photo], whose slot now
   * holds another upload, is already [DeletePhotoResult.Deleted]: the replacement stays.
   */
  suspend fun delete(photo: Photo): DeletePhotoResult
}
