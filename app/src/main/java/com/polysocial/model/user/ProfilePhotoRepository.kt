// Contributors: Claude
package com.polysocial.model.user

import java.time.Instant

/**
 * The longest side of a profile photo, in pixels (#366, Architecture Diagram 3.9): the app resizes
 * a picked photo to it before uploading.
 */
const val PROFILE_PHOTO_MAX_SIDE = 512

/** A profile photo's largest size in bytes, 500 KB, as the Storage rules allow. */
const val PROFILE_PHOTO_MAX_BYTES = 500 * 1024

/** Outcome of [ProfilePhotoRepository.setPhoto]. */
sealed interface SetProfilePhotoResult {
  /** The photo is stored, and both profiles' [UserProfile.photoUpdatedAt] are the server's time. */
  data object Saved : SetProfilePhotoResult

  /** The photo is empty or larger than [PROFILE_PHOTO_MAX_BYTES]. Nothing was sent. */
  data object Invalid : SetProfilePhotoResult

  /**
   * The device is offline or lost the connection. Nothing was queued; the photo may already be
   * stored without the new time, and trying again finishes it.
   */
  data object NetworkError : SetProfilePhotoResult

  /**
   * Any other failure: nobody signed in, an account the rules refuse (one without a public profile
   * yet, a deleted one, an association), or a failed write.
   */
  data object UnexpectedError : SetProfilePhotoResult
}

/** Outcome of [ProfilePhotoRepository.removePhoto]. */
sealed interface RemoveProfilePhotoResult {
  /** The photo is gone, and so is [UserProfile.photoUpdatedAt] from both profiles. */
  data object Removed : RemoveProfilePhotoResult

  /**
   * The device is offline or lost the connection. Nothing was queued; the photo may already be
   * deleted with the time still there, and trying again finishes it.
   */
  data object NetworkError : RemoveProfilePhotoResult

  /** Any other failure, including nobody signed in. */
  data object UnexpectedError : RemoveProfilePhotoResult
}

/** Outcome of [ProfilePhotoRepository.readPhoto]. */
sealed interface ProfilePhotoResult {
  /** The photo, as the JPEG its owner uploaded. Decode it defensively: the rules can't check it. */
  class Photo(val jpeg: ByteArray) : ProfilePhotoResult

  /** The student has no photo now: it was removed after their profile was read. Show initials. */
  data object NoPhoto : ProfilePhotoResult

  /** The device is offline and this version of the photo isn't cached. */
  data object NetworkError : ProfilePhotoResult

  /** Any other failure, including a read the rules refuse (an association, nobody signed in). */
  data object UnexpectedError : ProfilePhotoResult
}

/**
 * A student's optional profile photo (#453, decided in #366, Architecture Diagram 3.9): one JPEG,
 * `profilePhotos/{uid}.jpg` in Cloud Storage, at most [PROFILE_PHOTO_MAX_SIDE] pixels and
 * [PROFILE_PHOTO_MAX_BYTES], re-encoded on the phone so it carries no EXIF data. Its time,
 * [UserProfile.photoUpdatedAt] and its copy [PublicProfile.photoUpdatedAt], tells other devices
 * which version they hold. It is always visible to students, on a private profile too, and never to
 * associations.
 *
 * Writes are refused offline ([SetProfilePhotoResult.NetworkError]), never queued, like the other
 * profile edits.
 *
 * [SetProfilePhotoResult.Saved] and [RemoveProfilePhotoResult.Removed] carry no time, since the
 * server sets it: the new [UserProfile.photoUpdatedAt] reaches callers with the profile (observe
 * it, or read it again), and [readPhoto] with that time then fetches the new file, as the cache
 * holds each version under its time. An implementation may also cache the uploaded photo once it
 * knows its time.
 */
interface ProfilePhotoRepository {
  /**
   * Makes [jpeg] the signed-in student's profile photo, replacing any previous one: checks it, then
   * who is signed in, then the connection; uploads it, then sets [UserProfile.photoUpdatedAt] to
   * the server's time in `users/{uid}` and `publicProfiles/{uid}` in one transaction. The Storage
   * rules accept the file only while the student's own `users/{uid}` exists and isn't an
   * association's, and their account isn't being deleted; the time also needs their public profile.
   */
  suspend fun setPhoto(jpeg: ByteArray): SetProfilePhotoResult

  /**
   * Deletes the signed-in student's profile photo, then removes [UserProfile.photoUpdatedAt] from
   * both profiles in one transaction. The file goes first, so a photo the student removed is never
   * left readable; a missing file counts as deleted, so trying again after a failure finishes it.
   * Once the file is deleted, this device's cached copy is deleted too.
   */
  suspend fun removePhoto(): RemoveProfilePhotoResult

  /**
   * The photo of the student [uid] whose profile says it changed at [updatedAt]: from the device's
   * cache when it holds that version, otherwise read through the Storage rules (never through a
   * download URL) and cached, replacing the student's older version. The cache is cleared with the
   * session (#198), and bounded: it keeps the photos of the 100 students shown most recently and
   * deletes the least recently shown first (decided by the Sprint 9 PO on 2026-12-08, #453). Show
   * the initials for a null [PublicProfile.photoUpdatedAt] without calling this, and call
   * [forgetPhoto] instead. A [ProfilePhotoResult.NoPhoto] also deletes the student's cached
   * versions.
   */
  suspend fun readPhoto(uid: String, updatedAt: Instant): ProfilePhotoResult

  /**
   * Deletes this device's cached copy of the student [uid]'s photo, if any: call it when their
   * profile shows no photo, or can't be found any more, so a photo they removed doesn't stay on
   * this phone until the session ends (decided by the Sprint 9 PO, #453). Best effort, and never
   * fails: a file that can't be deleted now is deleted with the session.
   */
  suspend fun forgetPhoto(uid: String)
}
