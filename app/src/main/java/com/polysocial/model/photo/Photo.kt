// Contributors: Claude (Opus 5.5, Anthropic) (the album photo model, written test-first, #424, from
// #421's design); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (when photos can be added, #388); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.time.Duration
import java.time.Instant

/**
 * How many photos one student adds to one event's album (#421): their slots `<uid>_0` to `<uid>_9`
 * ([photoId]). The Security Rules accept only these IDs, so this needs no counter.
 */
const val MAX_PHOTOS_PER_STUDENT = 10

/**
 * Photos can be added from this long before an event's start (#388): the same window as the
 * Security Rules' `inAddingWindow`, which decide; the app only shows it.
 */
val PHOTOS_OPEN_BEFORE_START: Duration = Duration.ofMinutes(30)

/** Photos can be added until this long after the event's check-in window closes (#388). */
val PHOTOS_CLOSE_AFTER_WINDOW: Duration = Duration.ofDays(7)

/** The longest side of a full photo, in pixels, after resizing on the phone (#421). */
const val FULL_PHOTO_MAX_SIDE = 1600

/** The longest side of a thumbnail, in pixels (#421). */
const val THUMBNAIL_MAX_SIDE = 400

/** The largest full photo the Storage rules accept, in bytes: 1 MB (#423). */
const val FULL_PHOTO_MAX_BYTES = 1024 * 1024

/** The largest thumbnail the Storage rules accept, in bytes: 100 KB (#423). */
const val THUMBNAIL_MAX_BYTES = 100 * 1024

/** Where a photo is in its upload (#421, Architecture Diagram 3.12). */
enum class PhotoStatus {
  /** Its document exists, its files may not yet. Only its uploader sees it, with Retry. */
  UPLOADING,

  /** Its files were uploaded: everyone who may see the album sees it. */
  READY,
}

/**
 * One photo of the album of the event [eventId], as `events/{eventId}/photos/{id}` stores it
 * (#421). Its files are `albums/{eventId}/{id}/{uploadId}/full.jpg` and `thumb.jpg`, so a photo
 * added again in a freed slot, with a new [uploadId], never shares the old one's files.
 *
 * @property id the uploader's slot, [photoId] of [uploaderId].
 * @property uploadId the random ID of this upload ([com.polysocial.model.firebase.newRandomToken]),
 *   kept by a Retry.
 * @property createdAt the server's time of the upload, or null while a photo just added on this
 *   phone waits for it.
 * @property expiresAt when the album's TTL policy deletes it: 30 days after the check-in window.
 */
data class Photo(
    val eventId: String,
    val id: String,
    val uploaderId: String,
    val uploadId: String,
    val status: PhotoStatus,
    val createdAt: Instant?,
    val expiresAt: Instant,
)

/**
 * A photo prepared on the phone to be uploaded: the [full] photo and its [thumbnail], both JPEG
 * without EXIF data (#421). Not a data class: two arrays are equal only if they are the same one.
 */
class PreparedPhoto(val full: ByteArray, val thumbnail: ByteArray) {
  /** Whether both files are non-empty and within the sizes the Storage rules accept. */
  val fitsLimits: Boolean
    get() =
        full.isNotEmpty() &&
            full.size <= FULL_PHOTO_MAX_BYTES &&
            thumbnail.isNotEmpty() &&
            thumbnail.size <= THUMBNAIL_MAX_BYTES
}

/** The ID of the photo in [slot] (0 to 9) of the student [uid]: `<uid>_<slot>`. */
fun photoId(uid: String, slot: Int): String = "${uid}_$slot"

/** The slot of [photoId] when it is one of [uid]'s ten, or null. */
fun slotOf(photoId: String, uid: String): Int? =
    (0 until MAX_PHOTOS_PER_STUDENT).firstOrNull { photoId(uid, it) == photoId }

/** The slots of [uid] that their [photos] use: a photo in one of their slots that they uploaded. */
private fun usedSlots(uid: String, photos: List<Photo>): Set<Int> =
    photos.filter { it.uploaderId == uid }.mapNotNull { slotOf(it.id, uid) }.toSet()

/**
 * The first of [uid]'s slots that none of their [photos] uses, or null when all ten do. A pending
 * upload holds its slot; deleting a photo frees it.
 */
fun freeSlot(uid: String, photos: List<Photo>): Int? {
  val used = usedSlots(uid, photos)
  return (0 until MAX_PHOTOS_PER_STUDENT).firstOrNull { it !in used }
}

/**
 * How many more photos [uid] can add, given their [photos]: what the photo picker allows. A
 * malformed document, which the album never lists, still holds its slot on the server, so in that
 * rare case an upload can end in [UploadPhotoResult.LimitReached] sooner.
 */
fun slotsLeft(uid: String, photos: List<Photo>): Int =
    MAX_PHOTOS_PER_STUDENT - usedSlots(uid, photos).size

/**
 * The album as the app shows it at [now], from its two queries (the rules refuse any other list):
 * the [ready] photos, and the student's [own] in any status. A photo in both is shown once, as the
 * [own] query has it, since it is this phone's latest write. Photos whose [Photo.expiresAt] has
 * passed are hidden, as the TTL policy can take about a day to delete them. The newest come first,
 * and a photo still waiting for the server's time on top; equal times are ordered by ID.
 */
fun albumOf(ready: List<Photo>, own: List<Photo>, now: Instant): List<Photo> =
    (own + ready)
        .distinctBy { it.id }
        .filter { it.expiresAt.isAfter(now) }
        .sortedWith(
            compareBy<Photo> { it.createdAt != null }
                .thenByDescending { it.createdAt }
                .thenBy { it.id }
        )
