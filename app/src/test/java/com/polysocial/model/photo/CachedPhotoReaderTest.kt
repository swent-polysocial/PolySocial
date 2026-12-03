// Contributors: Claude (Opus 5.5, Anthropic) (the cached photo reader's tests, #424);
// Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.photo

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachedPhotoReaderTest {
  private val now = Instant.parse("2026-12-02T18:00:00Z")
  private val repository = FakePhotoRepository(currentUid = "u1", now = now)
  private val cache = FakePhotoCache()
  private val reader = CachedPhotoReader(repository, cache, Clock.fixed(now, ZoneOffset.UTC))
  private val files = PreparedPhoto(byteArrayOf(1, 2), byteArrayOf(3))
  private val photo =
      Photo(
          "e1",
          "u2_0",
          "u2",
          "AbCdEfGhIjKlMnOpQr_-09",
          PhotoStatus.READY,
          now,
          now + Duration.ofDays(30),
      )

  @Test
  fun aFileReadThroughTheRules_isCached_andReadFromTheCacheNextTime() = runTest {
    repository.seedPhoto(photo, files)

    assertArrayEquals(byteArrayOf(3), (reader.thumbnail(photo) as PhotoBytesResult.Bytes).bytes)
    assertArrayEquals(byteArrayOf(1, 2), (reader.fullPhoto(photo) as PhotoBytesResult.Bytes).bytes)
    assertEquals(2, repository.reads)

    // Offline: the cache answers, the repository isn't asked again.
    repository.readFailure = PhotoBytesResult.NetworkError
    assertArrayEquals(byteArrayOf(3), (reader.thumbnail(photo) as PhotoBytesResult.Bytes).bytes)
    assertArrayEquals(byteArrayOf(1, 2), (reader.fullPhoto(photo) as PhotoBytesResult.Bytes).bytes)
    assertEquals(2, repository.reads)
  }

  @Test
  fun aFailedRead_isReturned_andCachesNothing() = runTest {
    repository.readFailure = PhotoBytesResult.NotAllowed

    assertEquals(PhotoBytesResult.NotAllowed, reader.thumbnail(photo))
    assertFalse(cache.contains(photo, PhotoFile.THUMBNAIL))
    repository.readFailure = null
    assertEquals(PhotoBytesResult.NotFound, reader.fullPhoto(photo))
    assertFalse(cache.contains(photo, PhotoFile.FULL))
  }

  @Test
  fun aFileThatCantBeCached_isStillShown() = runTest {
    repository.seedPhoto(photo, files)
    cache.failWrites = true

    assertTrue(reader.thumbnail(photo) is PhotoBytesResult.Bytes)
    assertFalse(cache.contains(photo, PhotoFile.THUMBNAIL))
  }

  @Test
  fun aThumbnailCached_isNotTheFullPhoto() = runTest {
    repository.seedPhoto(photo, files)
    reader.thumbnail(photo)

    assertTrue(cache.contains(photo, PhotoFile.THUMBNAIL))
    assertFalse(cache.contains(photo, PhotoFile.FULL))
  }

  @Test
  fun anExpiredPhoto_isNotFound_evenCachedOrOffline_untilItsLastSecond() = runTest {
    val expired = photo.copy(expiresAt = now)
    val lastSecond = photo.copy(id = "u2_1", expiresAt = now.plusSeconds(1))
    for (p in listOf(expired, lastSecond)) {
      repository.seedPhoto(p, files)
      cache.store(p, PhotoFile.THUMBNAIL, byteArrayOf(9), cache.session)
    }

    // Its album was deleted by the TTL: neither the cache nor the network shows it.
    assertEquals(PhotoBytesResult.NotFound, reader.thumbnail(expired))
    assertEquals(PhotoBytesResult.NotFound, reader.fullPhoto(expired))
    assertEquals(0, repository.reads)
    assertArrayEquals(
        byteArrayOf(9),
        (reader.thumbnail(lastSecond) as PhotoBytesResult.Bytes).bytes,
    )
  }

  @Test
  fun aDownloadThatFinishesAfterTheSessionIsCleared_isNeitherShownNorCached() =
      runTest(UnconfinedTestDispatcher()) {
        repository.seedPhoto(photo, files)
        val gate = CompletableDeferred<Unit>()
        repository.readGate = gate

        val result = async { reader.thumbnail(photo) }
        cache.clear() // Logout while the download is paused.
        gate.complete(Unit)

        assertEquals(PhotoBytesResult.NotAllowed, result.await())
        assertFalse(cache.contains(photo, PhotoFile.THUMBNAIL))
        // The next session reads and caches it again.
        assertTrue(reader.thumbnail(photo) is PhotoBytesResult.Bytes)
        assertTrue(cache.contains(photo, PhotoFile.THUMBNAIL))
      }
}
