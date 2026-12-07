// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (wrote this test, #232).
package com.polysocial.model.group

import com.google.firebase.firestore.FirebaseFirestore
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.snapshotNetworkMonitor
import io.mockk.mockk
import javax.inject.Provider
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupModuleTest {

  @Test
  fun theApp_storesGroupsInFirestore() {
    val offline = snapshotNetworkMonitor { false }

    val repository =
        GroupModule.groupRepository(
            Provider { mockk<FirebaseFirestore>() },
            FakeAuthRepository(),
            offline,
        )

    assertTrue(repository is FirestoreGroupRepository)
  }
}
