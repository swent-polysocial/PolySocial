// Contributors: Claude
package com.polysocial.model.user

import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfilePhotoCacheTest {
  @get:Rule val folder = TemporaryFolder()

  private val first = Instant.parse("2026-12-07T10:00:00.123456Z")
  private val root by lazy { File(folder.root, "profile_photos") }
  private val cache by lazy { ProfilePhotoCache(root) }

  /** Stores in the cache's current session, as a read that started now would. */
  private suspend fun store(uid: String, updatedAt: Instant, jpeg: ByteArray) =
      cache.store(uid, updatedAt, jpeg, cache.session)

  @Test
  fun aStoredPhoto_isReadBack_onlyForItsStudentAndTime() = runTest {
    assertTrue(store("u1", first, byteArrayOf(1, 2)))

    assertArrayEquals(byteArrayOf(1, 2), cache.read("u1", first))
    assertNull(cache.read("u2", first))
    // Firestore keeps microseconds: a photo changed within the same second is another version.
    assertNull(cache.read("u1", first.plusNanos(1_000)))
  }

  @Test
  fun aNewVersion_replacesTheStudentsOlderOne_andNoOtherStudents() = runTest {
    store("u1", first, byteArrayOf(1))
    store("u2", first, byteArrayOf(2))

    assertTrue(store("u1", first.plusSeconds(60), byteArrayOf(3)))

    assertArrayEquals(byteArrayOf(3), cache.read("u1", first.plusSeconds(60)))
    assertNull(cache.read("u1", first))
    assertArrayEquals(byteArrayOf(2), cache.read("u2", first))
  }

  @Test
  fun aNewVersionThatCantBeWritten_isReported_andKeepsTheOlderOne() = runTest {
    store("u1", first, byteArrayOf(1))
    // Some of the photo's bytes reach the disk, then the write fails, like a full disk.
    val failing =
        ProfilePhotoCache(root) { file, bytes ->
          file.writeBytes(bytes.copyOf(1))
          throw IOException("disk full")
        }

    assertFalse(failing.store("u1", first.plusSeconds(60), byteArrayOf(3, 4), failing.session))

    assertNull(failing.read("u1", first.plusSeconds(60)))
    assertArrayEquals(byteArrayOf(1), failing.read("u1", first))
  }

  @Test
  fun clear_deletesEverything_andAStoreFromBeforeItStoresNothing() = runTest {
    store("u1", first, byteArrayOf(1))
    val before = cache.session

    cache.clear()

    assertFalse(root.exists())
    assertNull(cache.read("u1", first))
    // A download the old session started finishes after the cleanup: it can't recreate the cache.
    assertFalse(cache.store("u2", first, byteArrayOf(2), before))
    assertFalse(root.exists())
    assertTrue(store("u2", first, byteArrayOf(3)))
    assertArrayEquals(byteArrayOf(3), cache.read("u2", first))
  }
}
