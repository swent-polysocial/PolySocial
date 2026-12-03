// Contributors: Claude (Opus 5.5, Anthropic) (the album's photo cache, #424, from #421's design);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest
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
  /** The cached [file] of [photo], or null when it isn't cached or can't be read. */
  suspend fun read(photo: Photo, file: PhotoFile): ByteArray?

  /** Caches [bytes] as [photo]'s [file]; false when it couldn't be written. */
  suspend fun store(photo: Photo, file: PhotoFile, bytes: ByteArray): Boolean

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
 * a file is never read half-written, and a failed write deletes it. Android may also delete the
 * cache folder when storage runs low.
 *
 * @param writeFile writes a temporary file; a test makes it fail halfway.
 */
@Singleton
class FilePhotoCache(
    private val root: File,
    private val writeFile: (File, ByteArray) -> Unit = File::writeBytes,
) : PhotoCache {
  @Inject constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, FOLDER))

  override suspend fun read(photo: Photo, file: PhotoFile): ByteArray? =
      withContext(Dispatchers.IO) {
        try {
          fileOf(photo, file).takeIf { it.isFile }?.readBytes()
        } catch (e: IOException) {
          null
        }
      }

  override suspend fun store(photo: Photo, file: PhotoFile, bytes: ByteArray): Boolean =
      withContext(Dispatchers.IO) {
        val folder = folderOf(photo.eventId)
        val target = fileOf(photo, file)
        var temporary: File? = null
        try {
          if (!folder.isDirectory && !folder.mkdirs()) return@withContext false
          // Assigned before writing, so a write that fails halfway still deletes the partial file.
          temporary = File.createTempFile("photo", ".tmp", folder)
          writeFile(temporary, bytes)
          temporary.renameTo(target)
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
        val listed = folderOf(eventId).listFiles().orEmpty().filter { it.name !in kept }
        val expired =
            root
                .listFiles()
                .orEmpty()
                .flatMap { it.listFiles().orEmpty().toList() }
                .filter { expiryOf(it)?.let { expiry -> expiry <= now.epochSecond } ?: false }
        (listed + expired).distinct().map { it.delete() || !it.exists() }.all { it }
      }

  override suspend fun clear() =
      withContext(Dispatchers.IO) {
        if (!root.deleteRecursively()) throw IOException("Could not clear the photo cache")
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
 * returned as it is and caches nothing.
 */
class CachedPhotoReader
@Inject
constructor(private val repository: PhotoRepository, private val cache: PhotoCache) {
  suspend fun thumbnail(photo: Photo): PhotoBytesResult = read(photo, PhotoFile.THUMBNAIL)

  suspend fun fullPhoto(photo: Photo): PhotoBytesResult = read(photo, PhotoFile.FULL)

  private suspend fun read(photo: Photo, file: PhotoFile): PhotoBytesResult {
    cache.read(photo, file)?.let {
      return PhotoBytesResult.Bytes(it)
    }
    val result =
        when (file) {
          PhotoFile.THUMBNAIL -> repository.readThumbnail(photo)
          PhotoFile.FULL -> repository.readFullPhoto(photo)
        }
    if (result is PhotoBytesResult.Bytes) cache.store(photo, file, result.bytes)
    return result
  }
}
