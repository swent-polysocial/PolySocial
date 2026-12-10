// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude Opus 5.5 (wrote this test, #121).
// Contributors: Claude (Opus 5.5, Anthropic) (passes the clock, #414); Ayoub Fechtane (directed,
// reviewed and owns it).
package com.polysocial.model.registration

import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.snapshotNetworkMonitor
import io.mockk.mockk
import java.time.Clock
import javax.inject.Provider
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationModuleTest {

  @Test
  fun theApp_storesRegistrationsInFirestore() {
    val offline = snapshotNetworkMonitor { false }

    val repository =
        RegistrationModule.registrationRepository(
            Provider { mockk<FirebaseFirestore>() },
            FakeAuthRepository(),
            offline,
            Clock.systemUTC(),
        )

    assertTrue(repository is FirestoreRegistrationRepository)
  }
}
