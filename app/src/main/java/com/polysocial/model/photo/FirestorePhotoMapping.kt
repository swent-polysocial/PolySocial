// Contributors: Claude (Opus 5.5, Anthropic) (the album photo's Firestore and Storage mapping,
// written test-first, #424); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.storage.StorageException
import com.polysocial.model.event.toTimestamp
import java.io.IOException
import java.time.Instant

/** Subcollection of `events/{eventId}` holding its album's photos (#421). */
const val PHOTOS_COLLECTION = "photos"

/** The Storage folder of every album's files: `albums/{eventId}/{photoId}/{uploadId}/…`. */
const val ALBUMS_FOLDER = "albums"

internal const val UPLOADER_ID_FIELD = "uploaderId"
internal const val UPLOAD_ID_FIELD = "uploadId"
internal const val CREATED_AT_FIELD = "createdAt"
internal const val STATUS_FIELD = "status"
internal const val EXPIRES_AT_FIELD = "expiresAt"

/** The stored `status` of a photo whose files may not be uploaded yet. */
internal const val UPLOADING_STATUS = "uploading"

/** The stored `status` of a photo everyone in the album sees. */
internal const val READY_STATUS = "ready"

private const val THUMBNAIL_FILE = "thumb.jpg"
private const val FULL_PHOTO_FILE = "full.jpg"

/** What the Storage rules accept as an upload ID, so a malformed one never builds a path. */
private val UPLOAD_ID_FORMAT = Regex("[A-Za-z0-9_-]{22}")

/**
 * The photo [id] of the event [eventId] read from its document's [data], or null when the document
 * doesn't hold a valid photo: a missing or wrong-typed field, an unknown status or an upload ID the
 * rules would refuse. A null `createdAt` is a time the server hasn't set yet.
 */
fun photoFromFirestore(eventId: String, id: String, data: Map<String, Any?>): Photo? {
  val uploaderId = (data[UPLOADER_ID_FIELD] as? String)?.takeIf { it.isNotEmpty() } ?: return null
  val uploadId =
      (data[UPLOAD_ID_FIELD] as? String)?.takeIf { UPLOAD_ID_FORMAT.matches(it) } ?: return null
  val status =
      when (data[STATUS_FIELD]) {
        UPLOADING_STATUS -> PhotoStatus.UPLOADING
        READY_STATUS -> PhotoStatus.READY
        else -> return null
      }
  val expiresAt = (data[EXPIRES_AT_FIELD] as? Timestamp)?.toInstant() ?: return null
  val createdAt =
      when (val stored = data[CREATED_AT_FIELD]) {
        null -> null
        is Timestamp -> stored.toInstant()
        else -> return null
      }
  return Photo(eventId, id, uploaderId, uploadId, status, createdAt, expiresAt)
}

/**
 * A new photo's document, exactly as the Security Rules require it: the uploader, the upload ID,
 * the server's time, `uploading`, and [expiresAt], the check-in window's end + 30 days.
 */
internal fun newPhotoFirestoreMap(uid: String, uploadId: String, expiresAt: Instant) =
    mapOf<String, Any>(
        UPLOADER_ID_FIELD to uid,
        UPLOAD_ID_FIELD to uploadId,
        CREATED_AT_FIELD to FieldValue.serverTimestamp(),
        STATUS_FIELD to UPLOADING_STATUS,
        EXPIRES_AT_FIELD to expiresAt.toTimestamp(),
    )

/** The Storage path of the thumbnail of the photo [photoId]'s upload [uploadId]. */
internal fun thumbnailPath(eventId: String, photoId: String, uploadId: String) =
    "$ALBUMS_FOLDER/$eventId/$photoId/$uploadId/$THUMBNAIL_FILE"

/** The Storage path of the full photo of the photo [photoId]'s upload [uploadId]. */
internal fun fullPhotoPath(eventId: String, photoId: String, uploadId: String) =
    "$ALBUMS_FOLDER/$eventId/$photoId/$uploadId/$FULL_PHOTO_FILE"

/** How a [StorageException] maps onto the album's and the profile photo's (#453) results. */
internal enum class StorageFailure {
  NOT_ALLOWED,
  NOT_FOUND,
  NETWORK,
  UNEXPECTED,
}

/**
 * Classifies [e]: the rules' refusal (signed out or not allowed), a missing file, a network failure
 * (Storage's retries ran out, or the connection failed), or anything else.
 */
internal fun storageFailureOf(e: StorageException): StorageFailure =
    when (e.errorCode) {
      StorageException.ERROR_NOT_AUTHORIZED,
      StorageException.ERROR_NOT_AUTHENTICATED -> StorageFailure.NOT_ALLOWED
      StorageException.ERROR_OBJECT_NOT_FOUND -> StorageFailure.NOT_FOUND
      StorageException.ERROR_RETRY_LIMIT_EXCEEDED -> StorageFailure.NETWORK
      else -> if (e.cause is IOException) StorageFailure.NETWORK else StorageFailure.UNEXPECTED
    }
