// Contributors: Claude (Opus 5.5, Anthropic) (the shared offline check's tests, #527); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.model.firebase

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreException.Code
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class FirestoreOfflineTest {
  private fun failure(code: Code) = FirebaseFirestoreException(code.name, code)

  @Test
  fun anUnreachableOrSlowServer_isOffline_andNoOtherCodeIs() {
    // OK is never a failure: Firestore refuses to build an exception with it.
    val offline = Code.entries.filter { it != Code.OK && failure(it).isOffline() }

    assertEquals(listOf(Code.DEADLINE_EXCEEDED, Code.UNAVAILABLE), offline.sortedBy { it.name })
  }

  @Test
  fun noFailure_orOneThatIsntFirestores_isntOffline() {
    assertFalse((null as Exception?).isOffline())
    assertFalse(FirebaseNetworkException("network").isOffline())
    assertFalse(IllegalStateException("closed").isOffline())
  }
}
