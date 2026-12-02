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
  ) = Photo(eventId, id, "u1", uploadId, PhotoStatus.READY, now, Instant.MAX)

  @Test
  fun theCache_storesPerUpload_keepsOnlyTheListedPhotos_andClears() = runTest {
    assertTrue(cache.store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1)))
    cache.store(photo("u1_1"), PhotoFile.FULL, byteArrayOf(2))
    cache.store(photo("u1_1", eventId = "e2"), PhotoFile.FULL, byteArrayOf(3))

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
  fun theCache_fails_asItIsTold() = runTest {
    cache.failWrites = true
    assertFalse(cache.store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1)))
    cache.failWrites = false
    cache.store(photo("u1_0"), PhotoFile.FULL, byteArrayOf(1))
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
