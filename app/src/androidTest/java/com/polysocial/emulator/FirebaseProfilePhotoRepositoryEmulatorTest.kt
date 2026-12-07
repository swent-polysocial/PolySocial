// Contributors: Claude
package com.polysocial.emulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.user.CreateProfileResult
import com.polysocial.model.user.EnsurePublicProfileResult
import com.polysocial.model.user.FirebaseProfilePhotoRepository
import com.polysocial.model.user.FirestorePublicProfileRepository
import com.polysocial.model.user.FirestoreUserProfileRepository
import com.polysocial.model.user.ProfilePhotoCache
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.RemoveProfilePhotoResult
import com.polysocial.model.user.SetProfilePhotoResult
import com.polysocial.model.user.USERS_COLLECTION
import com.polysocial.model.user.UserProfile
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Tests [FirebaseProfilePhotoRepository] against the Firestore, Storage and Auth emulators, so its
 * file, its transactions and #453's rules (Storage, and `photoUpdatedAt` in both profiles) all run
 * for real. The rules' other cases (another student's file, a deleted account's token, the size and
 * type limits) are covered by firebase/storage/storage.rules.test.js.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class FirebaseProfilePhotoRepositoryEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator(withStorage = true)
  @get:Rule val folder = TemporaryFolder()

  private val first = ByteArray(2_000) { 1 }
  private val second = ByteArray(3_000) { 2 }

  private val profiles by lazy { FirestoreUserProfileRepository(emulator.firestore) }

  /** A repository with its own cache, as each student's phone has. */
  private fun repository() =
      FirebaseProfilePhotoRepository(
          { emulator.firestore },
          { emulator.storage },
          EmulatorSignedInUser(emulator),
          AlwaysOnline,
          ProfilePhotoCache(folder.newFolder()),
      )

  /** Signs a student in with [email] and saves their profile, public copy included. */
  private suspend fun studentWithProfile(email: String): String {
    val uid = emulator.signInVerifiedUser(email).uid
    assertEquals(CreateProfileResult.Created, profiles.createProfile(student(uid, email)))
    return uid
  }

  /** The photo time of `users/[uid]`, read by its signed-in owner. */
  private suspend fun privateTime(uid: String): Instant? =
      (profiles.getProfile(uid) as ProfileResult.Found).profile.photoUpdatedAt

  /** The photo time of `publicProfiles/[uid]`, as other students read it. */
  private suspend fun publicTime(uid: String): Instant? =
      (FirestorePublicProfileRepository(emulator.firestore).getPublicProfile(uid)
              as PublicProfileResult.Found)
          .profile
          .photoUpdatedAt

  private fun ProfilePhotoResult.jpeg(): ByteArray {
    assertTrue("Expected a photo, got $this", this is ProfilePhotoResult.Photo)
    return (this as ProfilePhotoResult.Photo).jpeg
  }

  @Test
  fun aPhoto_isStoredWithTheSameServerTimeInBothProfiles_andAnotherStudentReadsIt() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)

    assertEquals(SetProfilePhotoResult.Saved, repository().setPhoto(first))

    assertTrue(emulator.existsInStorageAsAdmin("profilePhotos/$owner.jpg"))
    val time = privateTime(owner)
    assertNotNull(time)
    assertEquals(time, publicTime(owner))
    studentWithProfile(READER_EMAIL)
    assertArrayEquals(first, repository().readPhoto(owner, time!!).jpeg())
  }

  @Test
  fun aNewPhoto_getsANewTime_andAReaderWhoCachedTheOldOneGetsTheNewOne() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    val ownerPhone = repository()
    ownerPhone.setPhoto(first)
    val firstTime = privateTime(owner)!!
    // Another student reads the first photo, on their phone.
    studentWithProfile(READER_EMAIL)
    val readerPhone = repository()
    assertArrayEquals(first, readerPhone.readPhoto(owner, firstTime).jpeg())

    emulator.auth.signInWithEmailAndPassword(OWNER_EMAIL, FirebaseEmulator.TEST_PASSWORD).await()
    assertEquals(SetProfilePhotoResult.Saved, ownerPhone.setPhoto(second))
    val secondTime = privateTime(owner)!!
    assertTrue(secondTime.isAfter(firstTime))
    assertEquals(secondTime, publicTime(owner))

    emulator.auth.signInWithEmailAndPassword(READER_EMAIL, FirebaseEmulator.TEST_PASSWORD).await()
    assertArrayEquals(second, readerPhone.readPhoto(owner, secondTime).jpeg())
  }

  @Test
  fun removingThePhoto_deletesTheFile_andTheTimeFromBothProfiles() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    val repository = repository()
    repository.setPhoto(first)
    val time = privateTime(owner)!!

    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())

    assertFalse(emulator.existsInStorageAsAdmin("profilePhotos/$owner.jpg"))
    assertNull(privateTime(owner))
    assertNull(publicTime(owner))
    // A phone that read the profile before the removal finds no photo.
    studentWithProfile(READER_EMAIL)
    assertEquals(ProfilePhotoResult.NoPhoto, repository().readPhoto(owner, time))
  }

  @Test
  fun aStudentWithoutAPublicProfileYet_getsNoTime_untilTheyHaveOne_thenTryingAgainSaves() =
      runBlocking {
        // A profile saved before #229: users/{uid} only, which app start completes.
        val uid = emulator.signInVerifiedUser(OWNER_EMAIL).uid
        emulator.createAsAdmin(
            USERS_COLLECTION,
            uid,
            mapOf(
                "uid" to uid,
                "email" to OWNER_EMAIL,
                "displayName" to "Test Student",
                "section" to "IN",
                "year" to "BA3",
                "accountType" to "student",
            ),
        )
        val repository = repository()

        assertEquals(SetProfilePhotoResult.UnexpectedError, repository.setPhoto(first))
        assertNull(privateTime(uid))

        assertEquals(EnsurePublicProfileResult.Created, profiles.ensurePublicProfile(uid))
        assertEquals(SetProfilePhotoResult.Saved, repository.setPhoto(first))
        assertNotNull(privateTime(uid))
        assertEquals(privateTime(uid), publicTime(uid))
      }

  @Test
  fun anAssociation_cantReadAStudentsPhoto() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    repository().setPhoto(first)
    val time = privateTime(owner)!!
    val association = emulator.signInVerifiedUser("photo.association@example.com").uid
    emulator.createAsAdmin(
        USERS_COLLECTION,
        association,
        mapOf(
            "uid" to association,
            "email" to "photo.association@example.com",
            "displayName" to "",
            "accountType" to "association",
            "isAssociationVerified" to true,
        ),
    )

    assertEquals(ProfilePhotoResult.UnexpectedError, repository().readPhoto(owner, time))
  }

  private companion object {
    /** Fictional accounts: no real user data in tests. */
    const val OWNER_EMAIL = "photo.owner@epfl.ch"
    const val READER_EMAIL = "photo.reader@epfl.ch"

    fun student(uid: String, email: String) =
        UserProfile(
            uid = uid,
            email = email,
            displayName = "Test Student",
            section = "IN",
            year = "BA3",
        )
  }
}
