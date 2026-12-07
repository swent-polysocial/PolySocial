// Contributors: Claude
package com.polysocial.model.user

import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Transaction
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageReference
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.uploadJpeg
import java.time.Instant
import kotlinx.coroutines.tasks.await

/**
 * The Storage path of the student [uid]'s profile photo (#453), as the Storage rules and
 * `deleteAccount` name it.
 */
internal fun profilePhotoPath(uid: String) = "profilePhotos/$uid.jpg"

/**
 * [ProfilePhotoRepository] on Cloud Storage and Firestore (#453, Architecture Diagram 3.9).
 *
 * The file is written, deleted and read with the Storage SDK through the Storage rules, never with
 * a download URL; the app's [FirebaseStorage] bounds the SDK's retries
 * (`FirebaseModule.storage()`), so a lost connection ends in a network error. The times are written
 * in a Firestore transaction, which runs only against the server, so nothing is queued offline.
 *
 * An upload replaces the file only once it is complete. If the time then can't be written (any
 * failure), the new file is served under the old time until the student tries again: a phone that
 * cached the old version keeps showing it, and one that didn't downloads the new file and caches it
 * under the old time. If the time can't be removed after the file was deleted, a phone without a
 * cached copy gets [ProfilePhotoResult.NoPhoto]. Trying again finishes either change; each step is
 * idempotent, so a lost answer retried does no harm.
 *
 * @param cache keeps the latest version of the photos of the students shown most recently on this
 *   device.
 */
class FirebaseProfilePhotoRepository(
    private val database: () -> FirebaseFirestore,
    private val files: () -> FirebaseStorage,
    private val auth: AuthRepository,
    private val network: NetworkMonitor,
    private val cache: ProfilePhotoCache,
) : ProfilePhotoRepository {

  private fun file(uid: String): StorageReference = files().reference.child(profilePhotoPath(uid))

  override suspend fun setPhoto(jpeg: ByteArray): SetProfilePhotoResult {
    if (jpeg.isEmpty() || jpeg.size > PROFILE_PHOTO_MAX_BYTES) return SetProfilePhotoResult.Invalid
    val uid = auth.currentUser()?.uid ?: return SetProfilePhotoResult.UnexpectedError
    if (!network.isOnline()) return SetProfilePhotoResult.NetworkError
    return reportFailures(
        SetProfilePhotoResult.NetworkError,
        SetProfilePhotoResult.UnexpectedError,
    ) {
      file(uid).uploadJpeg(jpeg)
      val db = database()
      // The server's time, the same in both profiles: they are written in one commit.
      db.runTransaction { it.writePhotoTime(db, uid, FieldValue.serverTimestamp()) }.await()
      SetProfilePhotoResult.Saved
    }
  }

  /**
   * Deletes the file, then removes the time when `users/{uid}` still holds one: a student who
   * uploaded a file but never got a time (no public profile yet) has nothing else to remove.
   */
  override suspend fun removePhoto(): RemoveProfilePhotoResult {
    val uid = auth.currentUser()?.uid ?: return RemoveProfilePhotoResult.UnexpectedError
    if (!network.isOnline()) return RemoveProfilePhotoResult.NetworkError
    return reportFailures(
        RemoveProfilePhotoResult.NetworkError,
        RemoveProfilePhotoResult.UnexpectedError,
    ) {
      try {
        file(uid).delete().await()
      } catch (e: StorageException) {
        // Already deleted, by an earlier attempt whose time removal failed.
        if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw e
      }
      // The photo is gone even if the time can't be removed now: this phone forgets it too.
      cache.forget(uid)
      val db = database()
      val profile = db.collection(USERS_COLLECTION).document(uid)
      db.runTransaction { transaction ->
            if (transaction.get(profile).contains(PHOTO_UPDATED_AT_FIELD)) {
              transaction.writePhotoTime(db, uid, FieldValue.delete())
            }
          }
          .await()
      RemoveProfilePhotoResult.Removed
    }
  }

  /**
   * Reads the version cached for [updatedAt], else the file (when online), which is then cached. A
   * read the session's cleanup overtook (logout, another account) is
   * [ProfilePhotoResult.UnexpectedError] and caches nothing, so the next account never sees what
   * the previous one read (#581 review).
   */
  override suspend fun readPhoto(uid: String, updatedAt: Instant): ProfilePhotoResult {
    if (auth.currentUser() == null) return ProfilePhotoResult.UnexpectedError
    val session = cache.session
    val result =
        cache.read(uid, updatedAt)?.let { ProfilePhotoResult.Photo(it) }
            ?: download(uid, updatedAt, session)
    return if (cache.session == session) result else ProfilePhotoResult.UnexpectedError
  }

  /**
   * Reads [uid]'s file, at most [PROFILE_PHOTO_MAX_BYTES] long (the rules' limit, so a larger file
   * is a failure, never a large allocation), and caches it as the version of [updatedAt]. A missing
   * file is [ProfilePhotoResult.NoPhoto]: the student removed it after their profile was read, so
   * any older version cached is deleted too.
   */
  private suspend fun download(uid: String, updatedAt: Instant, session: Long): ProfilePhotoResult {
    if (!network.isOnline()) return ProfilePhotoResult.NetworkError
    return reportFailures(ProfilePhotoResult.NetworkError, ProfilePhotoResult.UnexpectedError) {
      try {
        val jpeg = file(uid).getBytes(PROFILE_PHOTO_MAX_BYTES.toLong()).await()
        // A file that can't be cached is still shown; the next read downloads it again.
        cache.store(uid, updatedAt, jpeg, session)
        ProfilePhotoResult.Photo(jpeg)
      } catch (e: StorageException) {
        if (e.errorCode != StorageException.ERROR_OBJECT_NOT_FOUND) throw e
        cache.forget(uid)
        ProfilePhotoResult.NoPhoto
      }
    }
  }

  override suspend fun forgetPhoto(uid: String) {
    cache.forget(uid)
  }

  /**
   * Writes [time] (the server's time, or a deletion) as the photo time of [uid]'s `users/{uid}` and
   * `publicProfiles/{uid}`: the rules accept the two only together and equal. A missing profile
   * fails the commit.
   */
  private fun Transaction.writePhotoTime(db: FirebaseFirestore, uid: String, time: FieldValue) {
    update(db.collection(USERS_COLLECTION).document(uid), PHOTO_UPDATED_AT_FIELD, time)
    update(db.collection(PUBLIC_PROFILES_COLLECTION).document(uid), PHOTO_UPDATED_AT_FIELD, time)
  }
}
