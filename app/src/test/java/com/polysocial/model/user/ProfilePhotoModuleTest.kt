// Contributors: Claude
package com.polysocial.model.user

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.NetworkMonitor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import javax.inject.Provider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfilePhotoModuleTest {
  @get:Rule val folder = TemporaryFolder()

  private val online =
      object : NetworkMonitor {
        override fun isOnline() = true
      }

  private fun cache() = ProfilePhotoCache(File(folder.root, "profile_photos"))

  @Test
  fun theApp_storesProfilePhotosInStorageAndFirestore_withTheGivenSignIn() = runTest {
    val repository =
        ProfilePhotoModule.profilePhotoRepository(
            Provider { mockk<FirebaseFirestore>() },
            Provider { mockk<FirebaseStorage>() },
            FakeAuthRepository(),
            online,
            cache(),
        )

    assertTrue(repository is FirebaseProfilePhotoRepository)
    // Its dependencies are the ones given: nobody signed in comes from the auth passed in.
    assertEquals(SetProfilePhotoResult.UnexpectedError, repository.setPhoto(byteArrayOf(1)))
  }

  @Test
  fun anExistingRepository_usesTheReplacementDatabaseAfterLogout() = runTest {
    // Logout replaces the Firestore instance (#156); a singleton repository must follow it.
    val old = mockk<FirebaseFirestore>()
    val fresh = mockk<FirebaseFirestore>()
    every { old.collection(USERS_COLLECTION) } throws IllegalStateException("terminated")
    every { fresh.collection(USERS_COLLECTION) } throws IllegalStateException("not seeded")
    val storage = mockk<FirebaseStorage>()
    every { storage.reference.child("profilePhotos/u1.jpg").delete() } returns Tasks.forResult(null)
    var current = old
    val repository =
        ProfilePhotoModule.profilePhotoRepository(
            Provider { current },
            Provider { storage },
            FakeAuthRepository(AuthUser("u1", "u1@epfl.ch", true)),
            online,
            cache(),
        )
    repository.removePhoto()

    current = fresh
    repository.removePhoto()

    verify(exactly = 1) { old.collection(USERS_COLLECTION) }
    verify(exactly = 1) { fresh.collection(USERS_COLLECTION) }
  }

  @Test
  fun theApp_preparesProfilePhotosOnTheDevice() {
    val preparer = AndroidProfilePhotoPreparer(ApplicationProvider.getApplicationContext<Context>())

    assertTrue(ProfilePhotoModule.profilePhotoPreparer(preparer) === preparer)
  }
}
