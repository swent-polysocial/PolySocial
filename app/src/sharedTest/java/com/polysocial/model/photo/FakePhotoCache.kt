// Contributors: Claude (Opus 5.5, Anthropic) (wrote this fake for tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.io.IOException
import java.time.Instant

/**
 * In-memory [PhotoCache] for tests, following its contract: each [clear], even a failed one,
 * starts a new [session] whose older stores cache nothing. [failWrites] makes [store] return
 * false, and [failClear] makes [clear] throw, like a full or broken disk.
 */
class FakePhotoCache : PhotoCache {
  /** The cached files, by photo, upload and file. */
  private val files = mutableMapOf<Triple<String, String, PhotoFile>, ByteArray>()

  override var session = 0L
    private set

  /** When true, [store] caches nothing and returns false. */
  var failWrites = false

  /** When true, [clear] throws an [IOException] and keeps everything. */
  var failClear = false

  /** How many times [clear] succeeded. */
  var clears = 0
    private set

  private fun keyOf(photo: Photo, file: PhotoFile) =
      Triple("${photo.eventId}/${photo.id}", photo.uploadId, file)

  /** Whether [photo]'s [file] is cached. */
  fun contains(photo: Photo, file: PhotoFile) = keyOf(photo, file) in files

  override suspend fun read(photo: Photo, file: PhotoFile): ByteArray? = files[keyOf(photo, file)]

  override suspend fun store(
      photo: Photo,
      file: PhotoFile,
      bytes: ByteArray,
      session: Long,
  ): Boolean {
    if (failWrites || session != this.session) return false
    files[keyOf(photo, file)] = bytes
    return true
  }

  override suspend fun keepOnly(eventId: String, photos: Collection<Photo>, now: Instant): Boolean {
    val kept = photos.flatMap { photo -> PhotoFile.entries.map { keyOf(photo, it) } }.toSet()
    files.keys.removeAll { it.first.startsWith("$eventId/") && it !in kept }
    return true
  }

  override suspend fun clear() {
    session++
    if (failClear) throw IOException("fake disk failure")
    files.clear()
    clears++
  }
}
