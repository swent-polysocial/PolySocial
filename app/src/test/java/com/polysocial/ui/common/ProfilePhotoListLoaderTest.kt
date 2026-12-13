// Contributors: Claude
package com.polysocial.ui.common

import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.PublicProfile
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Which photo each row of a list shows, and when it reads one (#666). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfilePhotoListLoaderTest {
  private val first = Instant.parse("2026-12-01T10:00:00Z")
  private val second = Instant.parse("2026-12-05T10:00:00Z")
  private val lea = PublicProfile("lea", "Léa Sample", "IN", "BA3", photoUpdatedAt = first)
  private val tom = PublicProfile("tom", "Tom Sample", "SC", "BA2", photoUpdatedAt = first)
  private val photos =
      FakeProfilePhotoRepository("me").apply {
        this.photos["lea"] = byteArrayOf(1, 2, 3)
        this.photos["tom"] = byteArrayOf(7)
      }

  private fun TestScope.loader() = ProfilePhotoListLoader(photos, backgroundScope)

  private fun ProfilePhotoListLoader.photoOf(uid: String) = this.photos.value[uid]?.jpeg

  @Test
  fun eachStudentsPhoto_isReadOnce_andShownUnderTheirOwnUid() = runTest {
    val loader = loader()

    loader.show(listOf(lea, tom))
    runCurrent()
    loader.show(listOf(lea, tom), retryFailed = true)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photoOf("lea"))
    assertArrayEquals(byteArrayOf(7), loader.photoOf("tom"))
    assertEquals(listOf("lea" to first, "tom" to first), photos.reads)
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun aStudentWithoutAPhoto_showsTheInitials_andIsForgottenOnce() = runTest {
    val loader = loader()

    loader.show(listOf(lea.copy(photoUpdatedAt = null), tom))
    loader.show(listOf(lea.copy(photoUpdatedAt = null), tom), retryFailed = true)
    runCurrent()

    assertNull(loader.photoOf("lea"))
    assertArrayEquals(byteArrayOf(7), loader.photoOf("tom"))
    assertEquals(listOf("tom" to first), photos.reads)
    assertEquals(listOf("lea"), photos.forgotten)
  }

  @Test
  fun aGoneStudent_isForgottenOnce_withoutAnyRead() = runTest {
    val loader = loader()

    loader.show(listOf(tom), gone = listOf("lea"))
    loader.show(listOf(tom), gone = listOf("lea"), retryFailed = true)
    runCurrent()

    assertNull(loader.photoOf("lea"))
    assertEquals(listOf("tom" to first), photos.reads)
    assertEquals(listOf("lea"), photos.forgotten)
  }

  @Test
  fun aStudentBothListedAndGone_isShownFromTheirProfile() = runTest {
    val loader = loader()

    loader.show(listOf(lea), gone = listOf("lea"))
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photoOf("lea"))
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun aFailedRead_showsTheInitials_andIsReadAgainOnlyWhenTheListLoadsAgain() = runTest {
    val loader = loader()
    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    loader.show(listOf(lea, tom))
    runCurrent()
    assertNull(loader.photoOf("lea"))
    assertArrayEquals(byteArrayOf(7), loader.photoOf("tom"))

    photos.readFailures.clear()
    loader.show(listOf(lea, tom))
    runCurrent()
    assertNull(loader.photoOf("lea"))
    assertEquals(listOf("lea" to first, "tom" to first), photos.reads)

    loader.show(listOf(lea, tom), retryFailed = true)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photoOf("lea"))
    assertEquals(listOf("lea" to first, "tom" to first, "lea" to first), photos.reads)
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun anUnexpectedFailure_isReadAgainToo() = runTest {
    val loader = loader()
    photos.readFailures["lea"] = ProfilePhotoResult.UnexpectedError
    loader.show(listOf(lea))
    runCurrent()

    photos.readFailures.clear()
    loader.show(listOf(lea), retryFailed = true)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photoOf("lea"))
  }

  @Test
  fun aPhotoRemovedSinceTheProfileWasRead_showsTheInitials_andIsNotReadAgain() = runTest {
    val loader = loader()
    photos.photos.remove("lea")

    loader.show(listOf(lea))
    runCurrent()
    loader.show(listOf(lea), retryFailed = true)
    runCurrent()

    assertNull(loader.photoOf("lea"))
    assertEquals(listOf("lea" to first), photos.reads)
  }

  @Test
  fun aReadStillRunning_isNotStartedAgain() = runTest {
    val loader = loader()
    val slow = CompletableDeferred<Unit>()
    photos.readGates["lea"] = slow

    loader.show(listOf(lea))
    runCurrent()
    loader.show(listOf(lea), retryFailed = true)
    runCurrent()
    assertNull(loader.photoOf("lea"))

    slow.complete(Unit)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photoOf("lea"))
    assertEquals(listOf("lea" to first), photos.reads)
  }

  @Test
  fun aNewVersionAfterAFailedRead_isReadOnceWhileItLoads() = runTest {
    val loader = loader()
    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    loader.show(listOf(lea))
    runCurrent()

    photos.readFailures.clear()
    photos.photos["lea"] = byteArrayOf(4, 5)
    val slow = CompletableDeferred<Unit>()
    photos.readGates["lea"] = slow
    loader.show(listOf(lea.copy(photoUpdatedAt = second)))
    runCurrent()
    loader.show(listOf(lea.copy(photoUpdatedAt = second)), retryFailed = true)
    runCurrent()
    slow.complete(Unit)
    runCurrent()

    assertArrayEquals(byteArrayOf(4, 5), loader.photoOf("lea"))
    assertEquals(listOf("lea" to first, "lea" to second), photos.reads)
  }

  @Test
  fun aFailedReadThenNoPhoto_isForgottenOnce_evenWhenTheListLoadsAgain() = runTest {
    val loader = loader()
    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    loader.show(listOf(lea))
    runCurrent()

    loader.show(listOf(lea.copy(photoUpdatedAt = null)))
    loader.show(listOf(lea.copy(photoUpdatedAt = null)), retryFailed = true)
    runCurrent()

    assertNull(loader.photoOf("lea"))
    assertEquals(listOf("lea"), photos.forgotten)
    assertEquals(listOf("lea" to first), photos.reads)
  }

  @Test
  fun aNewVersion_keepsThePreviousPhotoUntilItArrives_thenReplacesIt() = runTest {
    val loader = loader()
    loader.show(listOf(lea, tom))
    runCurrent()
    val previous = loader.photos.value["lea"]

    photos.photos["lea"] = byteArrayOf(4, 5)
    loader.show(listOf(lea.copy(photoUpdatedAt = second), tom))
    assertSame(previous, loader.photos.value["lea"])
    runCurrent()

    assertArrayEquals(byteArrayOf(4, 5), loader.photoOf("lea"))
    assertArrayEquals(byteArrayOf(7), loader.photoOf("tom"))
    assertEquals(listOf("lea" to first, "tom" to first, "lea" to second), photos.reads)
  }

  @Test
  fun aNewVersionThatFailsToRead_showsTheInitials_notTheOlderPhoto() = runTest {
    val loader = loader()
    loader.show(listOf(lea))
    runCurrent()

    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    loader.show(listOf(lea.copy(photoUpdatedAt = second)))
    runCurrent()

    assertNull(loader.photoOf("lea"))
  }

  @Test
  fun aRemovedPhoto_showsTheInitialsAtOnce_andIsForgotten() = runTest {
    val loader = loader()
    loader.show(listOf(lea, tom))
    runCurrent()

    loader.show(listOf(lea.copy(photoUpdatedAt = null), tom))

    assertNull(loader.photoOf("lea"))
    assertArrayEquals(byteArrayOf(7), loader.photoOf("tom"))
    runCurrent()
    assertEquals(listOf("lea"), photos.forgotten)
  }

  @Test
  fun aStudentNoLongerShown_losesTheirPhoto_withoutForgettingIt() = runTest {
    val loader = loader()
    loader.show(listOf(lea, tom))
    runCurrent()

    loader.show(listOf(tom))
    runCurrent()

    assertEquals(setOf("tom"), loader.photos.value.keys)
    assertEquals(emptyList<String>(), photos.forgotten)

    loader.show(listOf(lea, tom))
    runCurrent()
    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photoOf("lea"))
  }

  @Test
  fun aLateReadOfAStudentNoLongerShown_neverShows() = runTest {
    val loader = loader()
    val slow = CompletableDeferred<Unit>()
    photos.readGates["lea"] = slow
    loader.show(listOf(lea, tom))
    runCurrent()

    loader.show(listOf(tom))
    slow.complete(Unit)
    runCurrent()

    assertEquals(setOf("tom"), loader.photos.value.keys)
    assertArrayEquals(byteArrayOf(7), loader.photoOf("tom"))
  }

  @Test
  fun anOlderVersionAnsweringLate_neverReplacesTheNewerOne() = runTest {
    val loader = loader()
    val slow = CompletableDeferred<Unit>()
    photos.readGates["lea"] = slow
    loader.show(listOf(lea))
    runCurrent()

    photos.readGates.remove("lea")
    photos.photos["lea"] = byteArrayOf(4, 5)
    loader.show(listOf(lea.copy(photoUpdatedAt = second)))
    runCurrent()
    val newer = loader.photos.value["lea"]
    // Had the older read gone on, it would now fail and drop the newer photo.
    photos.readFailures["lea"] = ProfilePhotoResult.NetworkError
    slow.complete(Unit)
    runCurrent()

    assertSame(newer, loader.photos.value["lea"])
    assertArrayEquals(byteArrayOf(4, 5), loader.photoOf("lea"))
  }

  @Test
  fun aClosedScreensReads_stop_andNeverShow() = runTest {
    val screen = TestScope(testScheduler)
    val loader = ProfilePhotoListLoader(photos, screen)
    val slow = CompletableDeferred<Unit>()
    photos.readGates["lea"] = slow
    loader.show(listOf(lea))
    runCurrent()

    screen.cancel()
    slow.complete(Unit)
    runCurrent()

    assertEquals(emptyMap<String, ShownPhoto>(), loader.photos.value)
  }
}
