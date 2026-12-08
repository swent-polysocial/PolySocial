// Contributors: Claude (Opus 5.5, Anthropic) (the photo cache's tests, #424; a listing during a
// write, #618 review);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FilePhotoCacheTest {
  @get:Rule val folder = TemporaryFolder()

  private val now = Instant.parse("2026-12-02T18:00:00Z")
  private val root by lazy { File(folder.root, "album_photos") }
  private val cache by lazy { FilePhotoCache(root) }

  /** Stores in the cache's current session, as a read that started now would. */
  private suspend fun store(photo: Photo, file: PhotoFile, bytes: ByteArray) =
      cache.store(photo, file, bytes, cache.session)

  private fun photo(
      id: String = "u1_0",
      eventId: String = "e1",
      uploadId: String = "AbCdEfGhIjKlMnOpQr_-09",
      expiresAt: Instant = now + Duration.ofDays(30),
  ) = Photo(eventId, id, id.substringBeforeLast('_'), uploadId, PhotoStatus.READY, now, expiresAt)

  @Test
  fun aStoredFile_isReadBack_andEachFileIsSeparate() = runTest {
    assertTrue(store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1, 2)))
    assertTrue(store(photo(), PhotoFile.FULL, byteArrayOf(3)))

    assertArrayEquals(byteArrayOf(1, 2), cache.read(photo(), PhotoFile.THUMBNAIL))
    assertArrayEquals(byteArrayOf(3), cache.read(photo(), PhotoFile.FULL))
    assertTrue(store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(9)))
    assertArrayEquals(byteArrayOf(9), cache.read(photo(), PhotoFile.THUMBNAIL))
  }

  @Test
  fun aFileNotCached_orAnotherUploadInTheSameSlot_isAMiss() = runTest {
    assertNull(cache.read(photo(), PhotoFile.THUMBNAIL))
    store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1))

    assertNull(cache.read(photo(uploadId = "ZZCdEfGhIjKlMnOpQr_-09"), PhotoFile.THUMBNAIL))
    assertNull(cache.read(photo(eventId = "e2"), PhotoFile.THUMBNAIL))
  }

  @Test
  fun anyEventId_makesAValidFolder() = runTest {
    for (eventId in listOf("a/b", "..", "é vent", "x".repeat(300))) {
      assertTrue(eventId, store(photo(eventId = eventId), PhotoFile.FULL, byteArrayOf(5)))
      assertArrayEquals(byteArrayOf(5), cache.read(photo(eventId = eventId), PhotoFile.FULL))
    }
    // Nothing is written outside the cache's folder.
    assertTrue(folder.root.listFiles()!!.all { it == root })
  }

  @Test
  fun aFileThatCantBeWritten_isReported() = runTest {
    // A file where the folder should be: nothing can be created under it.
    root.parentFile!!.mkdirs()
    root.writeText("not a folder")

    assertFalse(store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1)))
    assertNull(cache.read(photo(), PhotoFile.THUMBNAIL))
  }

  @Test
  fun aFolderThatRefusesNewFiles_isReported_andKeepsWhatItHas() = runTest {
    assertTrue(store(photo("u1_0"), PhotoFile.THUMBNAIL, byteArrayOf(1)))
    val eventFolder = root.listFiles()!!.single()
    // A read-only folder: no temporary file can be created in it.
    eventFolder.setWritable(false)
    try {
      assertFalse(store(photo("u1_1"), PhotoFile.THUMBNAIL, byteArrayOf(2)))
      assertNull(cache.read(photo("u1_1"), PhotoFile.THUMBNAIL))
      assertArrayEquals(byteArrayOf(1), cache.read(photo("u1_0"), PhotoFile.THUMBNAIL))
    } finally {
      eventFolder.setWritable(true)
    }
  }

  @Test
  fun aFileThatCantBeReplaced_isReported_andLeavesNoTemporaryFile() = runTest {
    store(photo(), PhotoFile.FULL, byteArrayOf(1))
    val target = root.listFiles()!!.single().listFiles()!!.single()
    // A folder with a file in it where the photo's file goes: renaming onto it fails.
    target.delete()
    File(target, "inside").apply { parentFile!!.mkdirs() }.writeText("x")

    assertFalse(store(photo(), PhotoFile.FULL, byteArrayOf(2)))
    assertNull(cache.read(photo(), PhotoFile.FULL))
    assertEquals(listOf(target.name), target.parentFile!!.list()!!.toList())
  }

  @Test
  fun aWriteThatFailsHalfway_isReported_andLeavesNoPartialFile() = runTest {
    // Some of the photo's bytes reach the disk, then the write fails, like a full disk.
    val failing =
        FilePhotoCache(root) { file, bytes ->
          file.writeBytes(bytes.copyOf(1))
          throw IOException("disk full")
        }

    assertFalse(failing.store(photo(), PhotoFile.FULL, byteArrayOf(1, 2, 3), failing.session))
    assertNull(failing.read(photo(), PhotoFile.FULL))
    assertEquals(emptyList<String>(), root.listFiles()!!.single().list()!!.toList())
  }

  @Test
  fun aListingDuringAWrite_keepsThePhotoItStillLists() = runTest {
    // A live listing prunes the cache while a thumbnail of a photo it still lists is half stored
    // (#618 review). Without a shared lock, it deletes the temporary file before its rename.
    val pruned = CountDownLatch(1)
    lateinit var racing: FilePhotoCache
    val listing =
        thread(start = false) {
          runBlocking { racing.keepOnly("e1", listOf(photo()), now) }
          pruned.countDown()
        }
    racing =
        FilePhotoCache(root) { file, bytes ->
          file.writeBytes(bytes)
          listing.start()
          // Gives the prune a second to run now; with the shared lock it waits for this store.
          pruned.await(1, TimeUnit.SECONDS)
        }

    assertTrue(racing.store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(7), racing.session))
    listing.join()
    assertArrayEquals(byteArrayOf(7), racing.read(photo(), PhotoFile.THUMBNAIL))
  }

  @Test
  fun aStoreFromBeforeAClear_storesNothing_andTheNextSessionStores() = runTest {
    val before = cache.session

    cache.clear()

    // A download the old session started finishes after the cleanup: it can't recreate the cache.
    assertFalse(cache.store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1), before))
    assertFalse(root.exists())
    assertTrue(store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(2)))
    assertArrayEquals(byteArrayOf(2), cache.read(photo(), PhotoFile.THUMBNAIL))
  }

  @Test
  fun aClearDuringAStore_waitsForIt_thenDeletesWhatItWrote() = runTest {
    val writing = CountDownLatch(1)
    val finish = CountDownLatch(1)
    // A write that holds on, halfway, until the test lets it finish.
    val slow =
        FilePhotoCache(root) { file, bytes ->
          writing.countDown()
          finish.await()
          file.writeBytes(bytes)
        }
    var stored: Boolean? = null
    val store =
        thread(isDaemon = true) {
          stored = runBlocking { slow.store(photo(), PhotoFile.FULL, byteArrayOf(1), slow.session) }
        }
    writing.await()

    val clear = thread(isDaemon = true) { runBlocking { slow.clear() } }
    try {
      // The clear waits for the store: it can't delete half of it, and the store can't put its
      // file back once the clear has deleted the folder.
      awaitCacheFolderLock("clear", clear, "The clear didn't wait for the store")
    } finally {
      finish.countDown()
    }
    store.join()
    clear.join()

    assertEquals(true, stored)
    assertFalse(root.exists())
  }

  @Test
  fun keepOnly_leavesAnotherEventsFilesItCantDate() = runTest {
    store(photo(eventId = "e2"), PhotoFile.THUMBNAIL, byteArrayOf(1))
    val otherEvent = root.listFiles()!!.single()
    val stray = File(otherEvent, "notes.txt").apply { writeText("x") }

    assertTrue(cache.keepOnly("e1", emptyList(), now))
    assertTrue(stray.exists())
    assertArrayEquals(byteArrayOf(1), cache.read(photo(eventId = "e2"), PhotoFile.THUMBNAIL))
  }

  @Test
  fun keepOnly_thatCantDeleteAFile_reportsIt() = runTest {
    store(photo("u1_0"), PhotoFile.THUMBNAIL, byteArrayOf(1))
    val eventFolder = root.listFiles()!!.single()
    // A read-only folder: its files can't be deleted.
    eventFolder.setWritable(false)
    try {
      assertFalse(cache.keepOnly("e1", emptyList(), now))
    } finally {
      eventFolder.setWritable(true)
    }
  }

  @Test
  fun aCachedFileThatCantBeRead_isAMiss() = runTest {
    store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1))
    val file = root.listFiles()!!.single().listFiles()!!.single()
    file.setReadable(false)
    try {
      assertNull(cache.read(photo(), PhotoFile.THUMBNAIL))
    } finally {
      file.setReadable(true)
    }
  }

  @Test
  fun keepOnly_removesTheEventsPhotosGoneFromTheAlbum_andNoOtherEvents() = runTest {
    val kept = photo("u1_0")
    val gone = photo("u2_0")
    val otherEvent = photo("u2_0", eventId = "e2")
    for (p in listOf(kept, gone, otherEvent)) {
      store(p, PhotoFile.THUMBNAIL, byteArrayOf(1))
      store(p, PhotoFile.FULL, byteArrayOf(2))
    }

    assertTrue(cache.keepOnly("e1", listOf(kept), now))

    assertArrayEquals(byteArrayOf(1), cache.read(kept, PhotoFile.THUMBNAIL))
    assertArrayEquals(byteArrayOf(2), cache.read(kept, PhotoFile.FULL))
    assertNull(cache.read(gone, PhotoFile.THUMBNAIL))
    assertNull(cache.read(gone, PhotoFile.FULL))
    assertArrayEquals(byteArrayOf(1), cache.read(otherEvent, PhotoFile.THUMBNAIL))
  }

  @Test
  fun keepOnly_removesEveryEventsExpiredPhotos_fromTheMomentTheyExpire() = runTest {
    val expired = photo("u1_0", eventId = "old", expiresAt = now)
    val stillValid = photo("u1_1", eventId = "old", expiresAt = now + Duration.ofSeconds(1))
    store(expired, PhotoFile.THUMBNAIL, byteArrayOf(1))
    store(stillValid, PhotoFile.THUMBNAIL, byteArrayOf(1))

    assertTrue(cache.keepOnly("e1", emptyList(), now))

    assertNull(cache.read(expired, PhotoFile.THUMBNAIL))
    assertArrayEquals(byteArrayOf(1), cache.read(stillValid, PhotoFile.THUMBNAIL))
  }

  @Test
  fun keepOnly_withNothingCached_isFine() = runTest {
    assertTrue(cache.keepOnly("e1", listOf(photo()), now))
  }

  @Test
  fun clear_deletesEverything() = runTest {
    store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1))
    store(photo(eventId = "e2"), PhotoFile.FULL, byteArrayOf(1))

    cache.clear()

    assertFalse(root.exists())
    assertNull(cache.read(photo(), PhotoFile.THUMBNAIL))
    // Clearing an empty cache is fine, and it can be used again.
    cache.clear()
    assertTrue(store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1)))
  }

  @Test
  fun clear_thatCantDelete_throws() = runTest {
    store(photo(), PhotoFile.THUMBNAIL, byteArrayOf(1))
    val eventFolder = root.listFiles()!!.single()
    // A read-only folder: its files can't be deleted.
    eventFolder.setWritable(false)
    val before = cache.session
    try {
      cache.clear()
      fail("clear should throw")
    } catch (expected: IOException) {
      // The session's cleanup reports it.
    } finally {
      eventFolder.setWritable(true)
    }
    // The cleanup failed, yet the old session's downloads still store nothing.
    assertFalse(cache.store(photo("u1_1"), PhotoFile.THUMBNAIL, byteArrayOf(2), before))
    assertNull(cache.read(photo("u1_1"), PhotoFile.THUMBNAIL))
  }
}
