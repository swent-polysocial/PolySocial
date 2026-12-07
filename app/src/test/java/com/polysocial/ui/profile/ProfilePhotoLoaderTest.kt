// Contributors: Claude
package com.polysocial.ui.profile

import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.PublicProfile
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Which photo a profile screen shows, and when it reads one (#453). */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfilePhotoLoaderTest {
  private val first = Instant.parse("2026-12-01T10:00:00Z")
  private val second = Instant.parse("2026-12-05T10:00:00Z")
  private val lea = PublicProfile("lea", "Léa Martin", "IN", "BA3", photoUpdatedAt = first)
  private val photos =
      FakeProfilePhotoRepository("me").apply {
        this.photos["lea"] = byteArrayOf(1, 2, 3)
        this.photos["tom"] = byteArrayOf(7)
      }

  private fun TestScope.loader() = ProfilePhotoLoader(photos, backgroundScope)

  @Test
  fun aProfileWithoutAPhoto_showsTheInitials_withoutReading() = runTest {
    val loader = loader()

    loader.show(lea.copy(photoUpdatedAt = null))
    runCurrent()

    assertNull(loader.photo.value)
    assertEquals(emptyList<Pair<String, Instant>>(), photos.reads)
  }

  @Test
  fun aProfileWithoutAPhoto_forgetsTheirCachedCopy_once() = runTest {
    val loader = loader()

    loader.show(lea.copy(photoUpdatedAt = null))
    loader.show(lea.copy(photoUpdatedAt = null))
    runCurrent()

    assertEquals(listOf("lea"), photos.forgotten)
  }

  @Test
  fun aProfileWithAPhoto_readsThatVersion_once() = runTest {
    val loader = loader()

    loader.show(lea)
    runCurrent()
    loader.show(lea)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photo.value?.jpeg)
    assertEquals(listOf("lea" to first), photos.reads)
    assertEquals(emptyList<String>(), photos.forgotten)
  }

  @Test
  fun aFailedRead_showsTheInitials_andShowingAgainReadsAgain() = runTest {
    val loader = loader()
    photos.readFailure = ProfilePhotoResult.NetworkError

    loader.show(lea)
    runCurrent()
    assertNull(loader.photo.value)

    photos.readFailure = null
    loader.show(lea)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photo.value?.jpeg)
    assertEquals(listOf("lea" to first, "lea" to first), photos.reads)
  }

  @Test
  fun anUnexpectedFailure_isReadAgainToo() = runTest {
    val loader = loader()
    photos.readFailure = ProfilePhotoResult.UnexpectedError
    loader.show(lea)
    runCurrent()

    photos.readFailure = null
    loader.show(lea)
    runCurrent()

    assertArrayEquals(byteArrayOf(1, 2, 3), loader.photo.value?.jpeg)
  }

  @Test
  fun aPhotoRemovedSinceTheProfileWasRead_showsTheInitials_andIsNotReadAgain() = runTest {
    val loader = loader()
    photos.photos.remove("lea")

    loader.show(lea)
    runCurrent()
    loader.show(lea)
    runCurrent()

    assertNull(loader.photo.value)
    assertEquals(listOf("lea" to first), photos.reads)
  }

  @Test
  fun aNewVersion_keepsThePreviousPhotoUntilItArrives() = runTest {
    val loader = loader()
    loader.show(lea)
    runCurrent()
    val previous = loader.photo.value

    photos.photos["lea"] = byteArrayOf(4, 5)
    loader.show(lea.copy(photoUpdatedAt = second))
    assertSame(previous, loader.photo.value)
    runCurrent()

    assertArrayEquals(byteArrayOf(4, 5), loader.photo.value?.jpeg)
    assertEquals(listOf("lea" to first, "lea" to second), photos.reads)
  }

  @Test
  fun aNewVersionWhoseFileIsGone_showsTheInitials_notTheOlderPhoto() = runTest {
    val loader = loader()
    loader.show(lea)
    runCurrent()

    photos.photos.remove("lea")
    loader.show(lea.copy(photoUpdatedAt = second))
    runCurrent()

    assertNull(loader.photo.value)
  }

  @Test
  fun aNewVersionThatFailsToRead_showsTheInitials_notTheOlderPhoto() = runTest {
    val loader = loader()
    loader.show(lea)
    runCurrent()

    photos.readFailure = ProfilePhotoResult.NetworkError
    loader.show(lea.copy(photoUpdatedAt = second))
    runCurrent()

    assertNull(loader.photo.value)
  }

  @Test
  fun aRemovedPhoto_showsTheInitialsAtOnce() = runTest {
    val loader = loader()
    loader.show(lea)
    runCurrent()

    loader.show(lea.copy(photoUpdatedAt = null))

    assertNull(loader.photo.value)
    runCurrent()
    assertEquals(listOf("lea"), photos.forgotten)
  }

  @Test
  fun aStudentWhoseProfileIsGone_showsTheInitials_andForgetsTheirPhoto() = runTest {
    val loader = loader()
    loader.show(lea)
    runCurrent()

    loader.gone("lea")

    assertNull(loader.photo.value)
    runCurrent()
    assertEquals(listOf("lea"), photos.forgotten)
    assertEquals(listOf("lea" to first), photos.reads)
  }

  @Test
  fun anotherStudent_neverShowsThePreviousStudentsPhoto() = runTest {
    val loader = loader()
    loader.show(lea)
    runCurrent()

    loader.show(PublicProfile("tom", "Tom Rossi", "IN", "BA3", photoUpdatedAt = first))
    assertNull(loader.photo.value)
    runCurrent()

    assertArrayEquals(byteArrayOf(7), loader.photo.value?.jpeg)
  }

  @Test
  fun anOlderReadAnsweringLate_neverReplacesTheNewerOne() = runTest {
    val loader = loader()
    val slow = CompletableDeferred<Unit>()
    photos.readGate = slow
    loader.show(lea)
    runCurrent()

    photos.readGate = null
    photos.photos["tom"] = byteArrayOf(9)
    loader.show(PublicProfile("tom", "Tom Rossi", "IN", "BA3", photoUpdatedAt = second))
    runCurrent()
    slow.complete(Unit)
    runCurrent()

    assertArrayEquals(byteArrayOf(9), loader.photo.value?.jpeg)
  }
}
