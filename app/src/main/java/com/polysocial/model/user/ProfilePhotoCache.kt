// Contributors: Claude
package com.polysocial.model.user

import android.content.Context
import com.polysocial.model.photo.CacheFolder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The profile photos read on this device (#453, Architecture Diagram 3.9), so a photo shows offline
 * and is downloaded once per version: `profile_photos/<student>/<time>.jpg` in the app's cache
 * folder, where `<student>` is the student's UID's SHA-256 (any UID makes a valid folder name) and
 * `<time>` their [PublicProfile.photoUpdatedAt]. A new photo has a new time, so it is never shown
 * from the old one's file, and caching it removes the student's older version. Like the album's
 * photos, its files are kept by a [CacheFolder]: cleared with the session's Firestore cache
 * (logout, account deletion, another account), and a read the cleanup overtook stores nothing.
 *
 * @param writeFile writes a temporary file; a test makes it fail halfway.
 */
@Singleton
class ProfilePhotoCache(root: File, writeFile: (File, ByteArray) -> Unit = File::writeBytes) {
  @Inject constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, FOLDER))

  private val files = CacheFolder(root, writeFile)

  /**
   * The current session: each [clear] starts a new one, even when it fails, so a download the old
   * account started can't be cached once the cleanup has begun.
   */
  val session: Long
    get() = files.session

  /** The cached photo of the student [uid] at [updatedAt], or null when it isn't cached. */
  suspend fun read(uid: String, updatedAt: Instant): ByteArray? = files.read(fileOf(uid, updatedAt))

  /**
   * Caches [jpeg] as the photo of the student [uid] at [updatedAt], read in [session], and removes
   * their other versions. False when it couldn't be written or the cache was cleared since
   * [session] began.
   */
  suspend fun store(uid: String, updatedAt: Instant, jpeg: ByteArray, session: Long): Boolean {
    val file = fileOf(uid, updatedAt)
    if (!files.store(file, jpeg, session)) return false
    withContext(Dispatchers.IO) {
      file.parentFile?.listFiles { other -> other != file }?.forEach { it.delete() }
    }
    return true
  }

  /**
   * Deletes every cached photo. Throws an [java.io.IOException] when it can't, so the session's
   * cleanup fails.
   */
  suspend fun clear() = files.clear()

  private fun fileOf(uid: String, updatedAt: Instant) =
      File(files.folderOf(uid), "${updatedAt.epochSecond}.${updatedAt.nano}.jpg")

  private companion object {
    const val FOLDER = "profile_photos"
  }
}
