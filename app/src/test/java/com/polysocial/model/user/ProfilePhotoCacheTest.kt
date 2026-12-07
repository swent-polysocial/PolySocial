// Contributors: Claude
package com.polysocial.model.user

import com.polysocial.model.photo.awaitCacheFolderLock
import java.io.File
import java.io.IOException
import java.time.Instant
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
  private var ticks = 0L
  /** A clock a second later each time it is read, so every photo shown gets its own time. */
  private val clock = { Instant.parse("2026-12-08T10:00:00Z").toEpochMilli() + ++ticks * 1_000 }
  private val cache by lazy { ProfilePhotoCache(root, clock) }

  /** Stores in the cache's current session, as a read that started now would. */
  private suspend fun store(uid: String, updatedAt: Instant, jpeg: ByteArray) =
      cache.store(uid, updatedAt, jpeg, cache.session)

  /** The students `u0`, `u1`, … `u<count - 1>`. */
  private fun students(count: Int) = List(count) { "u$it" }

  /** Caches a photo of each of [uids], one after the other. */
  private suspend fun storeEach(uids: List<String>) = uids.forEach {
    assertTrue(store(it, first, byteArrayOf(1)))
  }

  /** Checks the photo of each of [uids] is cached, which also marks them as shown. */
  private suspend fun assertCached(uids: List<String>) = uids.forEach {
    assertArrayEquals(it, byteArrayOf(1), cache.read(it, first))
  }

  /** How many students have a folder in the cache. */
  private fun cachedStudents() = root.listFiles()?.size ?: 0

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

  @Test
  fun upToTheLimit_everyStudentsPhotoIsKept() = runTest {
    storeEach(students(MAX_CACHED_PROFILE_PHOTOS))

    assertEquals(MAX_CACHED_PROFILE_PHOTOS, cachedStudents())
    assertCached(students(MAX_CACHED_PROFILE_PHOTOS))
  }

  @Test
  fun oneStudentMore_deletesTheStudentShownLeastRecently() = runTest {
    storeEach(students(MAX_CACHED_PROFILE_PHOTOS + 1))

    assertEquals(MAX_CACHED_PROFILE_PHOTOS, cachedStudents())
    assertNull(cache.read("u0", first))
    assertCached(students(MAX_CACHED_PROFILE_PHOTOS + 1).drop(1))
  }

  @Test
  fun aStudentCachedAfterTheClockWentBack_isKept() = runTest {
    storeEach(students(MAX_CACHED_PROFILE_PHOTOS))
    // The device's clock is set back a day: the next photo is stamped older than every other.
    ticks -= 86_400

    assertTrue(store("new", first, byteArrayOf(2)))

    assertEquals(MAX_CACHED_PROFILE_PHOTOS, cachedStudents())
    assertArrayEquals(byteArrayOf(2), cache.read("new", first))
    assertNull(cache.read("u0", first))
  }

  @Test
  fun aPhotoReadFromTheCache_countsAsShown_andIsKeptLonger() = runTest {
    storeEach(students(MAX_CACHED_PROFILE_PHOTOS))
    assertCached(listOf("u0"))

    assertTrue(store("new", first, byteArrayOf(2)))

    assertEquals(MAX_CACHED_PROFILE_PHOTOS, cachedStudents())
    assertNull(cache.read("u1", first))
    assertCached(listOf("u0"))
  }

  @Test
  fun aWriteThatFails_deletesNoOtherStudent() = runTest {
    storeEach(students(MAX_CACHED_PROFILE_PHOTOS))
    val failing = ProfilePhotoCache(root, clock) { _, _ -> throw IOException("disk full") }

    assertFalse(failing.store("new", first, byteArrayOf(2), failing.session))

    assertNull(cache.read("new", first))
    assertCached(students(MAX_CACHED_PROFILE_PHOTOS))
  }

  @Test
  fun aStoreFromBeforeAClear_deletesNoStudentCachedSince() = runTest {
    val before = cache.session
    cache.clear()
    storeEach(students(MAX_CACHED_PROFILE_PHOTOS))

    assertFalse(cache.store("new", first, byteArrayOf(2), before))

    assertEquals(MAX_CACHED_PROFILE_PHOTOS, cachedStudents())
    assertCached(students(MAX_CACHED_PROFILE_PHOTOS))
  }

  @Test
  fun anotherStoreOfTheStudent_waitsUntilTheFirstHasCleanedUp() = runBlocking {
    val later = first.plusSeconds(60)
    var second: Thread? = null
    var secondStored: Boolean? = null
    lateinit var slow: ProfilePhotoCache
    // The first store reads the clock as it stamps its photo, before it deletes the student's
    // other files and the students shown least recently. A store of their next version starts then:
    // it must wait, or the first store would delete the file it writes.
    slow =
        ProfilePhotoCache(
            root,
            now = {
              if (second == null) {
                val session = slow.session
                second =
                    thread(isDaemon = true) {
                      secondStored = runBlocking {
                        slow.store("u1", later, byteArrayOf(2), session)
                      }
                    }
                awaitCacheFolderLock("store", second!!, "The second store didn't wait")
              }
              clock()
            },
        )

    assertTrue(slow.store("u1", first, byteArrayOf(1), slow.session))
    second!!.join()

    assertEquals(true, secondStored)
    assertArrayEquals(byteArrayOf(2), slow.read("u1", later))
    assertNull(slow.read("u1", first))
  }

  @Test
  fun forget_deletesOnlyThatStudentsPhotos_andKeepsTheSession() = runTest {
    store("u1", first, byteArrayOf(1))
    store("u2", first, byteArrayOf(2))
    val session = cache.session

    assertTrue(cache.forget("u1"))

    assertNull(cache.read("u1", first))
    assertArrayEquals(byteArrayOf(2), cache.read("u2", first))
    // Not a cleanup: a read that started before still caches its photo.
    assertTrue(cache.store("u2", first.plusSeconds(60), byteArrayOf(3), session))
    assertArrayEquals(byteArrayOf(3), cache.read("u2", first.plusSeconds(60)))
  }

  @Test
  fun forget_withNothingCached_orTwice_isFine() = runTest {
    assertTrue(cache.forget("u1"))
    store("u1", first, byteArrayOf(1))

    assertTrue(cache.forget("u1"))
    assertTrue(cache.forget("u1"))
    assertNull(cache.read("u1", first))
  }
}
