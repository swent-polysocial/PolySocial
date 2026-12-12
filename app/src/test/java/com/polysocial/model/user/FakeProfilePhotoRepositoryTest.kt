// Contributors: Claude
package com.polysocial.model.user

import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fake follows [ProfilePhotoRepository]'s contract, which the screens' tests rely on. */
@OptIn(ExperimentalCoroutinesApi::class)
class FakeProfilePhotoRepositoryTest {
  private val repository = FakeProfilePhotoRepository(currentUid = "u1")
  private val jpeg = byteArrayOf(1, 2, 3)
  private val time = Instant.ofEpochSecond(1_790_000_000)

  @Test
  fun setPhoto_storesTheSignedInStudentsPhoto_andReplacesIt() = runTest {
    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))
    val replacement = byteArrayOf(4)
    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(replacement))

    val read = repository.readPhoto("u1", time)

    assertArrayEquals(replacement, (read as ProfilePhotoResult.Photo).jpeg)
    assertEquals(listOf("u1" to time), repository.reads)
  }

  @Test
  fun setPhoto_anEmptyOrTooLargePhoto_isInvalid_beforeAnythingElse() = runTest {
    repository.currentUid = null
    repository.setFailure = SetProfilePhotoResult.NetworkError

    assertEquals(SetProfilePhotoResult.Invalid, repository.setPhoto(ByteArray(0)))
    assertEquals(
        SetProfilePhotoResult.Invalid,
        repository.setPhoto(ByteArray(PROFILE_PHOTO_MAX_BYTES + 1)),
    )
    assertTrue(repository.photos.isEmpty())
  }

  @Test
  fun setPhoto_atTheLimit_isSaved() = runTest {
    assertEquals(
        SetProfilePhotoResult.Saved,
        repository.setPhoto(ByteArray(PROFILE_PHOTO_MAX_BYTES)),
    )
  }

  @Test
  fun setPhoto_nobodySignedIn_orAFailure_storesNothing() = runTest {
    repository.currentUid = null
    assertEquals(SetProfilePhotoResult.UnexpectedError, repository.setPhoto(jpeg))

    repository.currentUid = "u1"
    repository.setFailure = SetProfilePhotoResult.NetworkError
    assertEquals(SetProfilePhotoResult.NetworkError, repository.setPhoto(jpeg))

    assertTrue(repository.photos.isEmpty())
    assertEquals(2, repository.setPhotos.size)
  }

  @Test
  fun removePhoto_removesOnlyTheSignedInStudentsPhoto() = runTest {
    repository.photos["u1"] = jpeg
    repository.photos["u2"] = jpeg

    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())

    assertEquals(ProfilePhotoResult.NoPhoto, repository.readPhoto("u1", time))
    assertTrue(repository.readPhoto("u2", time) is ProfilePhotoResult.Photo)
  }

  @Test
  fun removePhoto_nobodySignedIn_orAFailure_keepsThePhoto() = runTest {
    repository.photos["u1"] = jpeg
    repository.currentUid = null
    assertEquals(RemoveProfilePhotoResult.UnexpectedError, repository.removePhoto())

    repository.currentUid = "u1"
    repository.removeFailure = RemoveProfilePhotoResult.NetworkError
    assertEquals(RemoveProfilePhotoResult.NetworkError, repository.removePhoto())

    assertEquals(setOf("u1"), repository.photos.keys)
  }

  @Test
  fun readPhoto_aFailure_isReturned_andTheNextReadAfterItsCleared_findsThePhoto() = runTest {
    repository.photos["u2"] = jpeg
    repository.readFailure = ProfilePhotoResult.NetworkError

    assertEquals(ProfilePhotoResult.NetworkError, repository.readPhoto("u2", time))

    repository.readFailure = null
    assertTrue(repository.readPhoto("u2", time) is ProfilePhotoResult.Photo)
  }

  @Test
  fun readPhoto_aStudentsOwnFailure_failsOnlyTheirRead_andWinsOverTheGeneralOne() = runTest {
    repository.photos["u2"] = jpeg
    repository.photos["u3"] = jpeg
    repository.readFailures["u2"] = ProfilePhotoResult.UnexpectedError

    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))
    assertTrue(repository.readPhoto("u3", time) is ProfilePhotoResult.Photo)

    repository.readFailure = ProfilePhotoResult.NetworkError
    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))
    assertEquals(ProfilePhotoResult.NetworkError, repository.readPhoto("u3", time))
  }

  @Test
  fun readPhoto_aStudentsOwnGate_holdsOnlyTheirRead() = runTest {
    repository.photos["u2"] = jpeg
    repository.photos["u3"] = jpeg
    val gate = CompletableDeferred<Unit>()
    repository.readGates["u2"] = gate

    val held = async { repository.readPhoto("u2", time) }
    assertTrue(repository.readPhoto("u3", time) is ProfilePhotoResult.Photo)
    runCurrent()
    assertFalse(held.isCompleted)

    gate.complete(Unit)
    assertTrue(held.await() is ProfilePhotoResult.Photo)
  }

  // The contract checks who is signed in before the connection, so a signed-out offline device
  // gets UnexpectedError, not NetworkError.
  @Test
  fun nobodySignedIn_isAnUnexpectedError_beforeAnyFailureSwitch() = runTest {
    repository.photos["u2"] = jpeg
    repository.currentUid = null
    repository.setFailure = SetProfilePhotoResult.NetworkError
    repository.removeFailure = RemoveProfilePhotoResult.NetworkError
    repository.readFailure = ProfilePhotoResult.NetworkError

    assertEquals(SetProfilePhotoResult.UnexpectedError, repository.setPhoto(jpeg))
    assertEquals(RemoveProfilePhotoResult.UnexpectedError, repository.removePhoto())
    assertEquals(ProfilePhotoResult.UnexpectedError, repository.readPhoto("u2", time))
  }

  @Test
  fun aClearedSetOrRemoveFailure_letsTheNextAttemptFinish() = runTest {
    repository.setFailure = SetProfilePhotoResult.NetworkError
    assertEquals(SetProfilePhotoResult.NetworkError, repository.setPhoto(jpeg))
    repository.setFailure = null
    assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(jpeg))

    repository.removeFailure = RemoveProfilePhotoResult.UnexpectedError
    assertEquals(RemoveProfilePhotoResult.UnexpectedError, repository.removePhoto())
    assertTrue(repository.readPhoto("u1", time) is ProfilePhotoResult.Photo)
    repository.removeFailure = null
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())

    assertEquals(ProfilePhotoResult.NoPhoto, repository.readPhoto("u1", time))
  }

  // A missing file counts as deleted, so trying again after a failure finishes it.
  @Test
  fun removePhoto_withoutAPhoto_isRemoved() = runTest {
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())
    assertTrue(repository.photos.isEmpty())
  }

  @Test
  fun forgetPhoto_isRecorded_andChangesNoStoredPhoto() = runTest {
    repository.photos["u2"] = jpeg

    repository.forgetPhoto("u2")

    assertEquals(listOf("u2"), repository.forgotten)
    assertArrayEquals(jpeg, repository.photos["u2"])
  }
}
