// Contributors: Claude (Opus 5.5, Anthropic) (the photo fakes' tests, #424); Konstantinos Perdikeas
// (directed, reviewed and owns it).
package com.polysocial.model.photo

import android.net.Uri
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The fakes follow the [PhotoCache] and [PhotoPreparer] contracts the screens are tested against.
 */
@RunWith(RobolectricTestRunner::class)
class FakePhotoCacheTest {
  private val now = Instant.parse("2026-12-02T18:00:00Z")
  private val cache = FakePhotoCache()

  private fun photo(
      id: String,
      eventId: String = "e1",
      uploadId: String = "AbCdEfGhIjKlMnOpQr_-09",
      expiresAt: Instant = Instant.MAX,
  ) = Photo(eventId, id, "u1", uploadId, PhotoStatus.READY, now, expiresAt)

  private suspend fun store(photo: Photo, file: PhotoFile, bytes: ByteArray) =
      cache.store(photo, file, bytes, cache.session)

  @Test
  fun theCache_storesPerUpload_keepsOnlyTheListedPhotos_andClears() = runTest {
    assertTrue(store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1)))
    store(photo("u1_1"), PhotoFile.FULL, byteArrayOf(2))
    store(photo("u1_1", eventId = "e2"), PhotoFile.FULL, byteArrayOf(3))

    assertArrayEquals(byteArrayOf(1), cache.read(photo("u1_0"), PhotoFile.FULL))
    assertNull(cache.read(photo("u1_0", uploadId = "ZZCdEfGhIjKlMnOpQr_-09"), PhotoFile.FULL))
    assertNull(cache.read(photo("u1_0"), PhotoFile.THUMBNAIL))
    assertTrue(cache.keepOnly("e1", listOf(photo("u1_0")), now))
    assertFalse(cache.contains(photo("u1_1"), PhotoFile.FULL))
    assertTrue(cache.contains(photo("u1_1", eventId = "e2"), PhotoFile.FULL))

    cache.clear()
    assertFalse(cache.contains(photo("u1_0"), PhotoFile.FULL))
    assertEquals(1, cache.clears)
  }

  @Test
  fun keepOnly_removesEveryEventsExpiredPhotos_fromTheMomentTheyExpire() = runTest {
    val expired = photo("u1_0", eventId = "e2", expiresAt = now)
    val stillValid = photo("u1_1", eventId = "e2", expiresAt = now.plusSeconds(1))
    store(expired, PhotoFile.THUMBNAIL, byteArrayOf(1))
    store(stillValid, PhotoFile.THUMBNAIL, byteArrayOf(2))

    assertTrue(cache.keepOnly("e1", emptyList(), now))

    assertFalse(cache.contains(expired, PhotoFile.THUMBNAIL))
    assertTrue(cache.contains(stillValid, PhotoFile.THUMBNAIL))
  }

  @Test
  fun aStoreFromBeforeAClear_storesNothing_evenWhenTheClearFailed() = runTest {
    val before = cache.session
    cache.clear()
    assertFalse(cache.store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1), before))
    assertFalse(cache.contains(photo("u1_0"), PhotoFile.FULL))

    val failedSession = cache.session
    cache.failClear = true
    try {
      cache.clear()
      fail("clear should throw")
    } catch (expected: IOException) {
      assertFalse(cache.store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1), failedSession))
    }
  }

  @Test
  fun theCache_fails_asItIsTold() = runTest {
    cache.failWrites = true
    assertFalse(store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1)))
    cache.failWrites = false
    store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1))
    cache.failClear = true
    try {
      cache.clear()
      fail("clear should throw")
    } catch (expected: IOException) {
      assertTrue(cache.contains(photo("u1_0"), PhotoFile.FULL))
      assertEquals(0, cache.clears)
    }
  }

  @Test
  fun thePreparer_returnsItsResult_andRecordsWhatItWasAsked() = runTest {
    val preparer = FakePhotoPreparer()
    val uri = Uri.parse("content://media/picker/0/1")

    val prepared = preparer.prepare(uri) as PreparePhotoResult.Prepared
    assertTrue(prepared.photo.fitsLimits)
    preparer.result = PreparePhotoResult.Unreadable
    assertSame(PreparePhotoResult.Unreadable, preparer.prepare(uri))
    assertEquals(listOf(uri, uri), preparer.prepared)
  }
}
