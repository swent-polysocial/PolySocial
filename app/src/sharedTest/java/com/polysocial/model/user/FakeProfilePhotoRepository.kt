// Contributors: Claude
package com.polysocial.model.user

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred

/**
 * In-memory [ProfilePhotoRepository] for tests. It follows the [ProfilePhotoRepository] contract
 * and checks in the order the real repository must: the photo's size, then the signed-in student,
 * then [setFailure], [removeFailure] or [readFailure] (like an offline device or a refused write).
 * Set [readGate] to keep [readPhoto] suspended until the test completes it, like a slow download.
 * [readFailures] and [readGates] do the same for one student, for a screen that lists several.
 *
 * It doesn't change any profile: a screen test that shows a new photo time also sets
 * [UserProfile.photoUpdatedAt] in its [FakeUserProfileRepository], or
 * [PublicProfile.photoUpdatedAt] in its [FakePublicProfileRepository].
 *
 * @property currentUid the signed-in student, or null when nobody is signed in.
 */
class FakeProfilePhotoRepository(var currentUid: String? = "test-student") :
    ProfilePhotoRepository {
  /** The stored photos, by their student's UID. */
  val photos: MutableMap<String, ByteArray> = mutableMapOf()

  /** When set, [setPhoto] returns this result instead of storing, like a failed upload. */
  var setFailure: SetProfilePhotoResult? = null

  /** When set, [removePhoto] returns this result instead of deleting, like a failed delete. */
  var removeFailure: RemoveProfilePhotoResult? = null

  /** When set, [readPhoto] returns this result instead of reading, like a failed read. */
  var readFailure: ProfilePhotoResult? = null

  /** When set, [readPhoto] waits for it before answering. */
  var readGate: CompletableDeferred<Unit>? = null

  /** Like [readFailure], for the student whose UID is the key only; it wins over [readFailure]. */
  val readFailures: MutableMap<String, ProfilePhotoResult> = mutableMapOf()

  /** Like [readGate], for the student whose UID is the key only. */
  val readGates: MutableMap<String, CompletableDeferred<Unit>> = mutableMapOf()

  /** The photos passed to [setPhoto], in call order. */
  val setPhotos = mutableListOf<ByteArray>()

  /** The student and time of each [readPhoto] call, in call order. */
  val reads = mutableListOf<Pair<String, Instant>>()

  /** The students passed to [forgetPhoto], in call order. */
  val forgotten = mutableListOf<String>()

  override suspend fun setPhoto(jpeg: ByteArray): SetProfilePhotoResult {
    setPhotos += jpeg
    if (jpeg.isEmpty() || jpeg.size > PROFILE_PHOTO_MAX_BYTES) return SetProfilePhotoResult.Invalid
    val uid = currentUid ?: return SetProfilePhotoResult.UnexpectedError
    setFailure?.let {
      return it
    }
    photos[uid] = jpeg
    return SetProfilePhotoResult.Saved
  }

  override suspend fun removePhoto(): RemoveProfilePhotoResult {
    val uid = currentUid ?: return RemoveProfilePhotoResult.UnexpectedError
    removeFailure?.let {
      return it
    }
    photos.remove(uid)
    return RemoveProfilePhotoResult.Removed
  }

  override suspend fun readPhoto(uid: String, updatedAt: Instant): ProfilePhotoResult {
    reads += uid to updatedAt
    readGate?.await()
    readGates[uid]?.await()
    if (currentUid == null) return ProfilePhotoResult.UnexpectedError
    (readFailures[uid] ?: readFailure)?.let {
      return it
    }
    return photos[uid]?.let { ProfilePhotoResult.Photo(it) } ?: ProfilePhotoResult.NoPhoto
  }

  /** Records [uid]: this fake keeps no device cache. */
  override suspend fun forgetPhoto(uid: String) {
    forgotten += uid
  }
}
