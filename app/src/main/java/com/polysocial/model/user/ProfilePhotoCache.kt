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
 * from the old one's file, and caching it removes the student's older version. It keeps the photos
 * of the [MAX_CACHED_PROFILE_PHOTOS] students shown most recently: a photo's file is stamped with
 * the time it was last shown (cached or read from the cache), and caching a photo deletes the
 * students shown least recently beyond that number. Like the album's photos, its files are kept by
 * a [CacheFolder]: cleared with the session's Firestore cache (logout, account deletion, another
 * account), and a read the cleanup overtook stores nothing.
 *
 * @param now the current time in milliseconds, stamped on a photo when it is shown.
 * @param writeFile writes a temporary file; a test makes it fail halfway.
 */
@Singleton
class ProfilePhotoCache(
    root: File,
    private val now: () -> Long = System::currentTimeMillis,
    writeFile: (File, ByteArray) -> Unit = File::writeBytes,
) {
  @Inject constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, FOLDER))

  private val files = CacheFolder(root, writeFile)

  /**
   * The current session: each [clear] starts a new one, even when it fails, so a download the old
   * account started can't be cached once the cleanup has begun.
   */
  val session: Long
    get() = files.session

  /**
   * The cached photo of the student [uid] at [updatedAt], or null when it isn't cached. A photo
   * found is stamped as shown now, so it is kept longer.
   */
  suspend fun read(uid: String, updatedAt: Instant): ByteArray? {
    val file = fileOf(uid, updatedAt)
    return files.read(file)?.also { withContext(Dispatchers.IO) { file.setLastModified(now()) } }
  }

  /**
   * Caches [jpeg] as the photo of the student [uid] at [updatedAt], read in [session], stamped as
   * shown now; then removes their other versions and the students shown least recently beyond
   * [MAX_CACHED_PROFILE_PHOTOS], in turn with the other stores, so none loses a file it is writing.
   * False when it couldn't be written or the cache was cleared since [session] began, and then
   * nothing is removed.
   */
  suspend fun store(uid: String, updatedAt: Instant, jpeg: ByteArray, session: Long): Boolean {
    val file = fileOf(uid, updatedAt)
    return files.store(file, jpeg, session) {
      file.setLastModified(now())
      val folder = files.folderOf(uid)
      folder.listFiles { other -> other != file }?.forEach { it.delete() }
      deleteLeastRecentlyShown(keep = folder)
    }
  }

  /**
   * Deletes the folders of the students shown least recently, so that [keep] (the student just
   * cached) and the [MAX_CACHED_PROFILE_PHOTOS] - 1 others shown most recently remain. [keep] stays
   * even if the device's clock went back. Accepted side effect: after the clock goes back with a
   * full cache, the students shown since are stamped older than those shown before, so each is
   * deleted first once another student is cached, until the clock catches up; it only costs
   * downloads.
   */
  private fun deleteLeastRecentlyShown(keep: File) {
    val others = files.root.listFiles { folder -> folder.isDirectory && folder != keep } ?: return
    others
        .map { folder -> folder to (folder.listFiles()?.maxOfOrNull { it.lastModified() } ?: 0L) }
        .sortedByDescending { (_, lastShown) -> lastShown }
        .drop(MAX_CACHED_PROFILE_PHOTOS - 1)
        .forEach { (folder, _) -> folder.deleteRecursively() }
  }

  /**
   * Deletes every cached version of the student [uid]'s photo, and only theirs, in the same
   * [session]; false when a file couldn't be deleted. A download of theirs still running may cache
   * its version again; it goes with the next [forget], their next version, or [clear].
   */
  suspend fun forget(uid: String): Boolean = files.delete(uid)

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

/**
 * How many students' profile photos a device keeps: those of the 100 shown most recently, at most
 * 500 KB each, so about 50 MB at most (decided by the Sprint 9 PO on 2026-12-08, #453).
 */
internal const val MAX_CACHED_PROFILE_PHOTOS = 100
