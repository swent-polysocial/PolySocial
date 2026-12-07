// Contributors: Claude
package com.polysocial.emulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.firebase.storage.StorageException
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.photo.uploadJpeg
import com.polysocial.model.user.CreateProfileResult
import com.polysocial.model.user.EnsurePublicProfileResult
import com.polysocial.model.user.FirebaseProfilePhotoRepository
import com.polysocial.model.user.FirestorePublicProfileRepository
import com.polysocial.model.user.FirestoreUserProfileRepository
import com.polysocial.model.user.PROFILE_PHOTO_MAX_BYTES
import com.polysocial.model.user.ProfilePhotoCache
import com.polysocial.model.user.ProfilePhotoResult
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.RemoveProfilePhotoResult
import com.polysocial.model.user.SetProfilePhotoResult
import com.polysocial.model.user.USERS_COLLECTION
import com.polysocial.model.user.UserProfile
import com.polysocial.model.user.profilePhotoPath
import java.io.File
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Tests [FirebaseProfilePhotoRepository] against the Firestore, Storage and Auth emulators, so its
 * file, its transactions and #453's rules (Storage, and `photoUpdatedAt` in both profiles) all run
 * for real. The app's own upload also meets the rules' refusals that matter to it (another
 * student's file, an association, an account being deleted, a file over the size limit); every case
 * of the rules is in firebase/storage/storage.rules.test.js.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class FirebaseProfilePhotoRepositoryEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator(withStorage = true)
  @get:Rule val folder = TemporaryFolder()

  private val first = ByteArray(2_000) { 1 }
  private val second = ByteArray(3_000) { 2 }

  private val profiles by lazy { FirestoreUserProfileRepository(emulator.firestore) }

  /** A repository with its own cache, as each student's phone has, or the phone's [cache]. */
  private fun repository(cache: File = folder.newFolder(), network: NetworkMonitor = AlwaysOnline) =
      FirebaseProfilePhotoRepository(
          { emulator.firestore },
          { emulator.storage },
          EmulatorSignedInUser(emulator),
          network,
          ProfilePhotoCache(cache),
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

  /**
   * Runs [write], the app's own upload or deletion, and fails unless the Storage rules refuse it.
   */
  private suspend fun assertRefused(write: suspend () -> Unit) {
    try {
      write()
      fail("The Storage rules accepted the write")
    } catch (e: StorageException) {
      assertEquals(StorageException.ERROR_NOT_AUTHORIZED, e.errorCode)
    }
  }

  @Test
  fun aPhotoOfTheAppsLimit_isSavedAndRead_andOneByteMoreIsRefusedByTheRules() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    val largest = ByteArray(PROFILE_PHOTO_MAX_BYTES) { 3 }

    assertEquals(SetProfilePhotoResult.Saved, repository().setPhoto(largest))
    // The app never sends a larger one (Invalid); the rules refuse it anyway, and keep the photo.
    assertRefused {
      emulator.storage.reference
          .child(profilePhotoPath(owner))
          .uploadJpeg(ByteArray(PROFILE_PHOTO_MAX_BYTES + 1))
    }

    val time = privateTime(owner)!!
    studentWithProfile(READER_EMAIL)
    assertArrayEquals(largest, repository().readPhoto(owner, time).jpeg())
  }

  @Test
  fun aFileOverTheLimit_isAFailure_neitherShownNorCached() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    // Only an administrator could store one: the rules refuse it from the app.
    emulator.uploadAsAdmin(profilePhotoPath(owner), ByteArray(PROFILE_PHOTO_MAX_BYTES + 1))
    studentWithProfile(READER_EMAIL)
    val cache = folder.newFolder()
    val time = Instant.parse("2026-12-07T10:00:00.123456Z")

    assertEquals(ProfilePhotoResult.UnexpectedError, repository(cache).readPhoto(owner, time))
    assertNull(ProfilePhotoCache(cache).read(owner, time))
  }

  @Test
  fun anotherStudentsPhoto_cantBeReplacedOrDeleted() = runBlocking {
    emulator.uploadAsAdmin(profilePhotoPath(OTHER_UID), first)
    studentWithProfile(OWNER_EMAIL)
    val file = emulator.storage.reference.child(profilePhotoPath(OTHER_UID))

    assertRefused { file.uploadJpeg(second) }
    assertRefused { file.delete().await() }
    assertTrue(emulator.existsInStorageAsAdmin(profilePhotoPath(OTHER_UID)))
  }

  @Test
  fun anAssociation_cantSetAPhoto_evenWithAnEpflEmail() = runBlocking {
    val association = emulator.signInVerifiedUser(EPFL_ASSOCIATION_EMAIL).uid
    emulator.createAsAdmin(
        USERS_COLLECTION,
        association,
        mapOf(
            "uid" to association,
            "email" to EPFL_ASSOCIATION_EMAIL,
            "displayName" to "",
            "accountType" to "association",
            "isAssociationVerified" to true,
        ),
    )

    assertEquals(SetProfilePhotoResult.UnexpectedError, repository().setPhoto(first))
    assertFalse(emulator.existsInStorageAsAdmin(profilePhotoPath(association)))
  }

  @Test
  fun aStudentWhoseAccountIsBeingDeleted_cantSetAPhoto() = runBlocking {
    val uid = studentWithProfile(OWNER_EMAIL)
    // deleteAccount's first step; the student's ID token stays valid for up to an hour.
    emulator.createAsAdmin("deletedAccounts", uid, emptyMap())

    assertEquals(SetProfilePhotoResult.UnexpectedError, repository().setPhoto(first))
    assertFalse(emulator.existsInStorageAsAdmin(profilePhotoPath(uid)))
  }

  @Test
  fun aRemovalTriedAgain_isRemovedAgain() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    val repository = repository()
    repository.setPhoto(first)
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())

    // As after a removal whose answer was lost: the file is gone, which counts as deleted.
    assertEquals(RemoveProfilePhotoResult.Removed, repository.removePhoto())
    assertFalse(emulator.existsInStorageAsAdmin(profilePhotoPath(owner)))
    assertNull(privateTime(owner))
    assertNull(publicTime(owner))
  }

  @Test
  fun aPhotoReadOnce_showsOffline_underItsTimeReadAgainFromFirestore() = runBlocking {
    val owner = studentWithProfile(OWNER_EMAIL)
    repository().setPhoto(first)
    studentWithProfile(READER_EMAIL)
    val readerPhone = folder.newFolder()
    assertArrayEquals(first, repository(readerPhone).readPhoto(owner, publicTime(owner)!!).jpeg())

    // Firestore keeps the time to the microsecond, so reading it again names the cached version.
    val offline = repository(readerPhone, FakeNetworkMonitor(online = false))
    assertArrayEquals(first, offline.readPhoto(owner, publicTime(owner)!!).jpeg())
  }

  private companion object {
    /** Fictional accounts: no real user data in tests. */
    const val OWNER_EMAIL = "photo.owner@epfl.ch"
    const val READER_EMAIL = "photo.reader@epfl.ch"
    const val EPFL_ASSOCIATION_EMAIL = "photo.association@epfl.ch"

    /** A student who never signs in here. */
    const val OTHER_UID = "another-student"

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
