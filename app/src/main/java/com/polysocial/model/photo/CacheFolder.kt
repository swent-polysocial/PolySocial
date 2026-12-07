// Contributors: Claude (Opus 5.5, Anthropic) (the album's photo cache, #424, from #421's design);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (listing while no store runs, from Lucas Pinto
// Ricardo's #618 review); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A folder of the app's cache, [root], whose files belong to the signed-in account's session:
 * shared by the album's photos ([FilePhotoCache], #424) and the profile photos (#453). Files are
 * written whole (to a temporary file first, so a file is never read half-written, and a failed
 * write deletes it), read back, and all deleted by [clear] with the session's Firestore cache.
 * [store], [clear] and [whileNoStore] take turns, so a store of an old session can't recreate the
 * folder after [clear] deleted it, and a listing can't delete a file being stored. Android may also
 * delete the cache folder when storage runs low.
 *
 * @param writeFile writes a temporary file; a test makes it fail halfway.
 */
internal class CacheFolder(
    val root: File,
    private val writeFile: (File, ByteArray) -> Unit = File::writeBytes,
) {
  /** Guards [current] and orders [store], [clear] and [whileNoStore]. */
  private val lock = Any()
  private var current = 0L

  /**
   * The current session: each [clear] starts a new one, even when it fails, so a download the old
   * account started can't put its file back once the cleanup has begun (#581 review).
   */
  val session: Long
    get() = synchronized(lock) { current }

  /** The folder of [key] under [root], named by its SHA-256, so any key makes a valid name. */
  fun folderOf(key: String): File = File(root, sha256(key))

  /** The bytes of [file], or null when it isn't cached or can't be read. */
  suspend fun read(file: File): ByteArray? =
      withContext(Dispatchers.IO) {
        try {
          file.takeIf { it.isFile }?.readBytes()
        } catch (e: IOException) {
          null
        }
      }

  /**
   * Writes [bytes] to [file], a file in one of [root]'s folders, read in [session], then runs
   * [afterWrite] still in turn with the other stores and [clear], so it can delete other files
   * without losing one a store is writing; false when it couldn't be written or [clear] ran since
   * [session] began, and then [afterWrite] doesn't run.
   */
  suspend fun store(
      file: File,
      bytes: ByteArray,
      session: Long,
      afterWrite: () -> Unit = {},
  ): Boolean =
      withContext(Dispatchers.IO) {
        synchronized(lock) {
          val written = session == current && write(file, bytes)
          if (written) afterWrite()
          written
        }
      }

  private fun write(file: File, bytes: ByteArray): Boolean {
    val folder = file.parentFile ?: return false
    var temporary: File? = null
    return try {
      if (!folder.isDirectory && !folder.mkdirs()) return false
      // Assigned before writing, so a write that fails halfway still deletes the partial file.
      temporary = File.createTempFile("photo", ".tmp", folder)
      writeFile(temporary, bytes)
      temporary.renameTo(file)
    } catch (e: IOException) {
      false
    } finally {
      temporary?.takeIf { it.exists() }?.delete()
    }
  }

  /**
   * Runs [action], which lists or deletes files, while no [store] or [clear] runs: a store's
   * temporary file is then never seen, so it can't be taken for a stale file (#618 review).
   */
  fun <T> whileNoStore(action: () -> T): T = synchronized(lock, action)

  /**
   * Deletes the folder of [key] and its files, in the same [session], so other keys' stores go on;
   * false when some file couldn't be deleted. A store of [key] still running afterwards can write
   * its file again: [store] and this take turns, but don't cancel each other.
   */
  suspend fun delete(key: String): Boolean =
      withContext(Dispatchers.IO) { synchronized(lock) { folderOf(key).deleteRecursively() } }

  /** Deletes every file and starts a new [session]. Throws an [IOException] when it can't. */
  suspend fun clear() =
      withContext(Dispatchers.IO) {
        synchronized(lock) {
          current++
          if (!root.deleteRecursively()) throw IOException("Could not clear ${root.name}")
        }
      }

  private fun sha256(value: String): String =
      MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") {
        "%02x".format(it)
      }
}
