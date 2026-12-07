// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (wrote this test, #424); Konstantinos Perdikeas
// (directed, reviewed and owns it).
package com.polysocial.model.photo

import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.EVENTS_COLLECTION
import com.polysocial.model.network.snapshotNetworkMonitor
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Clock
import javax.inject.Provider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoModuleTest {
  private val online = snapshotNetworkMonitor { true }

  @Test
  fun theApp_storesPhotosInFirestoreAndStorage() = runTest {
    val repository =
        PhotoModule.photoRepository(
            Provider { mockk<FirebaseFirestore>() },
            Provider { mockk<FirebaseStorage>() },
            FakeAuthRepository(),
            online,
            Clock.systemUTC(),
        )

    assertTrue(repository is FirestorePhotoRepository)
    // Its dependencies are the ones given: nobody signed in comes from the auth passed in.
    assertEquals(DeletePhotoResult.NotSignedIn, repository.delete(photo()))
  }

  @Test
  fun anExistingRepositoryUsesTheReplacementDatabaseAfterLogout() = runTest {
    // Logout replaces the Firestore instance (#156); a singleton repository must follow it.
    val old = mockk<FirebaseFirestore>()
    val fresh = mockk<FirebaseFirestore>()
    every { old.collection(EVENTS_COLLECTION) } throws IllegalStateException("terminated")
    every { fresh.collection(EVENTS_COLLECTION) } throws IllegalStateException("not seeded")
    var current = old
    val repository =
        PhotoModule.photoRepository(
            Provider { current },
            Provider { mockk<FirebaseStorage>() },
            FakeAuthRepository(AuthUser("u1", "u1@epfl.ch", true)),
            online,
            Clock.systemUTC(),
        )
    repository.delete(photo())

    current = fresh
    repository.delete(photo())

    verify(exactly = 1) { old.collection(EVENTS_COLLECTION) }
    verify(exactly = 1) { fresh.collection(EVENTS_COLLECTION) }
  }

  private fun photo() =
      Photo(
          "e1",
          "u1_0",
          "u1",
          "AbCdEfGhIjKlMnOpQr_-09",
          PhotoStatus.READY,
          null,
          java.time.Instant.EPOCH,
      )
}
