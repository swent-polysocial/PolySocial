// Contributors: Claude (Opus 5.5, Anthropic) (the album's photo cache, #424, from #421's design);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (pruning under the store's lock, from Lucas Pinto
// Ricardo's #618 review); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Which of a photo's two files. */
enum class PhotoFile {
  THUMBNAIL,
  FULL,
}

/**
 * The album's photos kept on the device (#421, Architecture Diagram 3.12), so the album shows the
 * thumbnails and photos already opened offline. Each file belongs to one upload (its upload ID), so
 * a photo added again in a freed slot is never shown from the old one's file. Nothing in it
 * outlives the photo: a listing removes the files of the photos gone from it, files of expired
 * photos are removed too, and the session's cleanup (logout, account deletion, another account)
 * deletes all of it with the Firestore cache.
 */
interface PhotoCache {
  /**
   * The current session: each [clear] starts a new one, even when it fails, so a download the old
   * account started can't put its photo back once the cleanup has begun (#581 review).
   */
  val session: Long

  /** The cached [file] of [photo], or null when it isn't cached or can't be read. */
  suspend fun read(photo: Photo, file: PhotoFile): ByteArray?

  /**
   * Caches [bytes] as [photo]'s [file], read in [session]; false when it couldn't be written or the
   * cache was cleared since [session] began.
   */
  suspend fun store(photo: Photo, file: PhotoFile, bytes: ByteArray, session: Long): Boolean

  /**
   * Keeps, of the event [eventId]'s files, only those of [photos] (its album as just listed), and
   * removes every event's files of photos expired at [now]. False when a file couldn't be removed.
   */
  suspend fun keepOnly(eventId: String, photos: Collection<Photo>, now: Instant): Boolean

  /**
   * Deletes every cached file. Throws an [IOException] when it can't, so the session's cleanup
   * fails.
   */
  suspend fun clear()
}

/**
 * [PhotoCache] in the app's cache folder, `album_photos/<event>/<photo>.<upload
 * ID>.<expiry>.<file>`, where `<event>` is the event ID's SHA-256 (any ID makes a valid folder
 * name) and `<expiry>` the photo's expiry in epoch seconds. Writes go to a temporary file first, so
 * a file is never read half-written, and a failed write deletes it. [store], [keepOnly] and [clear]
 * take turns, so a store of an old session can't recreate the folder after [clear] deleted it, and
 * a listing can't delete a file being stored. Android may also delete the cache folder when storage
 * runs low.
 *
 * @param writeFile writes a temporary file; a test makes it fail halfway.
 */
@Singleton
class FilePhotoCache(
    private val root: File,
    private val writeFile: (File, ByteArray) -> Unit = File::writeBytes,
) : PhotoCache {
  @Inject constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, FOLDER))

  /** Guards [current] and orders [store], [keepOnly] and [clear]. */
  private val lock = Any()
  private var current = 0L

  override val session: Long
    get() = synchronized(lock) { current }

  override suspend fun read(photo: Photo, file: PhotoFile): ByteArray? =
      withContext(Dispatchers.IO) {
        try {
          fileOf(photo, file).takeIf { it.isFile }?.readBytes()
        } catch (e: IOException) {
          null
        }
      }

  override suspend fun store(
      photo: Photo,
      file: PhotoFile,
      bytes: ByteArray,
      session: Long,
  ): Boolean =
      withContext(Dispatchers.IO) {
        synchronized(lock) { session == current && write(photo, file, bytes) }
      }

  private fun write(photo: Photo, file: PhotoFile, bytes: ByteArray): Boolean {
    val folder = folderOf(photo.eventId)
    var temporary: File? = null
    return try {
      if (!folder.isDirectory && !folder.mkdirs()) return false
      // Assigned before writing, so a write that fails halfway still deletes the partial file.
      temporary = File.createTempFile("photo", ".tmp", folder)
      writeFile(temporary, bytes)
      temporary.renameTo(fileOf(photo, file))
    } catch (e: IOException) {
      false
    } finally {
      temporary?.takeIf { it.exists() }?.delete()
    }
  }

  override suspend fun keepOnly(eventId: String, photos: Collection<Photo>, now: Instant): Boolean =
      withContext(Dispatchers.IO) {
        val kept =
            photos.flatMap { photo -> PhotoFile.entries.map { fileOf(photo, it).name } }.toSet()
        // Under the lock, so a store's temporary file isn't taken for a photo gone (#618 review).
        synchronized(lock) {
          val listed = folderOf(eventId).listFiles().orEmpty().filter { it.name !in kept }
          val expired =
              root
                  .listFiles()
                  .orEmpty()
                  .flatMap { it.listFiles().orEmpty().toList() }
                  .filter { expiryOf(it)?.let { expiry -> expiry <= now.epochSecond } ?: false }
          (listed + expired).distinct().map { it.delete() || !it.exists() }.all { it }
        }
      }

  override suspend fun clear() =
      withContext(Dispatchers.IO) {
        synchronized(lock) {
          current++
          if (!root.deleteRecursively()) throw IOException("Could not clear the photo cache")
        }
      }

  private fun folderOf(eventId: String) = File(root, sha256(eventId))

  private fun fileOf(photo: Photo, file: PhotoFile) =
      File(
          folderOf(photo.eventId),
          "${photo.id}.${photo.uploadId}.${photo.expiresAt.epochSecond}.${file.name.lowercase()}",
      )

  /** The expiry in a cached file's name, or null for any other file. */
  private fun expiryOf(file: File): Long? = file.name.split('.').getOrNull(2)?.toLongOrNull()

  private fun sha256(value: String): String =
      MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") {
        "%02x".format(it)
      }

  private companion object {
    const val FOLDER = "album_photos"
  }
}

/**
 * Reads a photo's files from [cache] first, then through [repository], caching what it reads, so
 * the album shows them offline. A file read through the rules is cached; a refusal or failure is
 * returned as it is and caches nothing. An expired photo is [PhotoBytesResult.NotFound] from its
 * expiry on, even cached or offline, since the album's TTL deletes it. A read the session's cleanup
 * overtook (logout, another account) is [PhotoBytesResult.NotAllowed] and caches nothing, so the
 * next account never sees the previous one's photos.
 */
class CachedPhotoReader
@Inject
constructor(
    private val repository: PhotoRepository,
    private val cache: PhotoCache,
    private val clock: Clock,
) {
  suspend fun thumbnail(photo: Photo): PhotoBytesResult = read(photo, PhotoFile.THUMBNAIL)

  suspend fun fullPhoto(photo: Photo): PhotoBytesResult = read(photo, PhotoFile.FULL)

  private suspend fun read(photo: Photo, file: PhotoFile): PhotoBytesResult {
    if (!clock.instant().isBefore(photo.expiresAt)) return PhotoBytesResult.NotFound
    val session = cache.session
    val cached = cache.read(photo, file)
    val result =
        if (cached != null) PhotoBytesResult.Bytes(cached)
        else
            fetch(photo, file).also {
              if (it is PhotoBytesResult.Bytes) cache.store(photo, file, it.bytes, session)
            }
    return if (cache.session == session) result else PhotoBytesResult.NotAllowed
  }

  private suspend fun fetch(photo: Photo, file: PhotoFile): PhotoBytesResult =
      when (file) {
        PhotoFile.THUMBNAIL -> repository.readThumbnail(photo)
        PhotoFile.FULL -> repository.readFullPhoto(photo)
      }
}
