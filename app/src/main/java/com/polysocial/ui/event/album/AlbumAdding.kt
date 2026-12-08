// Contributors: Claude (Opus 5.5, Anthropic) (the Add photos bar's state and the upload tiles,
// #388, from Figma section 26); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.album

import com.polysocial.model.checkin.CheckInWindow
import com.polysocial.model.photo.LocalUpload
import com.polysocial.model.photo.PHOTOS_CLOSE_AFTER_WINDOW
import com.polysocial.model.photo.PHOTOS_OPEN_BEFORE_START
import com.polysocial.model.photo.Photo
import com.polysocial.model.photo.PhotoStatus
import com.polysocial.model.photo.slotsLeft
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The album's "Add photos" bar (Figma section 26, frames 02, 04, 07 to 09 and 21). */
sealed interface AddPhotos {
  /** No bar: the user isn't one of those who add photos. */
  data object Hidden : AddPhotos

  /**
   * Frame 25: adding opens at [opensAt], the user's local time, [PHOTOS_OPEN_BEFORE_START] before
   * the start. Only an organizer can see it: a student can't check in before then either.
   */
  data class NotYet(val opensAt: LocalDateTime) : AddPhotos

  /**
   * Adding is open [until] that day (included): [left] more photos, and [uploading] being sent. The
   * button picks photos only when nothing is being sent and some are left.
   */
  data class Open(val left: Int, val until: LocalDate, val uploading: Int) : AddPhotos

  /** Frame 09: adding closed on [closedOn], and the album is deleted on [deletedOn]. */
  data class Closed(val closedOn: LocalDate, val deletedOn: LocalDate) : AddPhotos
}

/** A tile for a photo of this user that isn't ready yet (frames 07 and 08). */
sealed interface UploadTile {
  /** Being sent: [progress] from 0 to 1. */
  data class Sending(val id: Long, val progress: Float) : UploadTile

  /** Stopped, with its picture still on this phone: Retry sends it again. */
  data class Failed(val id: Long) : UploadTile

  /**
   * Left `uploading` with no picture on this phone (the app was closed while sending): Retry picks
   * the photo again, to finish [photo] in its own slot.
   */
  data class Lost(val photo: Photo) : UploadTile
}

/** A notice above the bar (frames 10 and 24). */
sealed interface AlbumNotice {
  /** Frame 10: nothing was sent, since the phone is offline; Try again. */
  data object Offline : AlbumNotice

  /** Frame 24: [count] picked photos couldn't be added (unreadable, or refused). */
  data class NotAdded(val count: Int) : AlbumNotice
}

/** The photo picker the screen opens. */
sealed interface AlbumPick {
  /** Up to [max] photos to add. */
  data class Photos(val max: Int) : AlbumPick

  /** One photo, to finish the [lost] upload. */
  data class Again(val lost: Photo) : AlbumPick
}

/**
 * The bar for [uid], who [canAdd] (an organizer, or a student who checked in), at [now], for an
 * event starting at [startTime] with the check-in [window]. [photos] is the album's listing (the
 * user's own photos in any status hold their slots) and [local] this user's photos being added for
 * this event on this phone, of which those without a document will each take a slot too.
 */
internal fun addPhotosOf(
    canAdd: Boolean,
    uid: String?,
    startTime: Instant,
    window: CheckInWindow,
    photos: List<Photo>,
    local: List<LocalUpload>,
    now: Instant,
    zone: ZoneId,
): AddPhotos {
  if (!canAdd || uid == null) return AddPhotos.Hidden
  val opensAt = startTime - PHOTOS_OPEN_BEFORE_START
  if (now.isBefore(opensAt)) return AddPhotos.NotYet(opensAt.atZone(zone).toLocalDateTime())
  val closesAt = window.closesAt + PHOTOS_CLOSE_AFTER_WINDOW
  val lastDay = closesAt.atZone(zone).toLocalDate()
  if (!now.isBefore(closesAt)) {
    return AddPhotos.Closed(lastDay, window.expiresAt.atZone(zone).toLocalDate())
  }
  val withoutSlot = local.count { it.pending == null }
  return AddPhotos.Open(
      left = (slotsLeft(uid, photos) - withoutSlot).coerceAtLeast(0),
      until = lastDay,
      uploading = local.count { !it.failed },
  )
}

/**
 * The tiles of [uid]'s photos not ready yet: [local] ones first, in the order picked, then those
 * left `uploading` in [photos] that no local upload finishes. While a local upload hasn't written
 * its document yet, none is shown as left, since the listing can show that document first.
 */
internal fun uploadTilesOf(
    uid: String?,
    photos: List<Photo>,
    local: List<LocalUpload>,
): List<UploadTile> {
  val sending = local.map {
    if (it.failed) UploadTile.Failed(it.id) else UploadTile.Sending(it.id, it.progress)
  }
  if (uid == null || local.any { !it.failed && it.pending == null }) return sending
  val finishing = local.mapNotNull { it.pending?.id }.toSet()
  val lost =
      photos
          .filter {
            it.uploaderId == uid && it.status == PhotoStatus.UPLOADING && it.id !in finishing
          }
          .map(UploadTile::Lost)
  return sending + lost
}
