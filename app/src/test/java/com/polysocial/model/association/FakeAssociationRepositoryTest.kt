// Contributors: OpenAI Codex (GPT-6.2 Sol, high; association listener lifecycle tests, #386).
package com.polysocial.model.association

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FakeAssociationRepositoryTest {
  private val found =
      AssociationResult.Found(
          Association("club1", "Test Club", AssociationType.CLUB, "A fictional club for tests.")
      )

  @Test
  fun terminalResultsCompleteTheListenerAndRequireAResubscription() = runTest {
    for (failure in
        listOf(
            AssociationResult.NetworkError,
            AssociationResult.UnexpectedError,
            AssociationResult.NotFound,
        )) {
      val repository = FakeAssociationRepository(found)
      val observations = mutableListOf<AssociationObservation>()
      val listener = backgroundScope.launch {
        repository.observeAssociation("club1").collect { observations += it }
      }
      runCurrent()

      if (failure == AssociationResult.NotFound) {
        repository.publishAssociation(failure, fromCache = false, endsCollection = true)
      } else {
        repository.getAssociationResult = failure
      }
      runCurrent()
      assertTrue("The listener should complete after $failure", listener.isCompleted)

      repository.publishAssociation(found, fromCache = true)
      runCurrent()
      assertEquals(
          listOf(AssociationObservation(found), AssociationObservation(failure)),
          observations,
      )
      assertEquals(
          AssociationObservation(found, fromCache = true),
          repository.observeAssociation("club1").first(),
      )
    }
  }

  @Test
  fun missingAndUnreadableSnapshotsCanBeFollowedByAUsableSnapshot() = runTest {
    val repository = FakeAssociationRepository()
    val observations = mutableListOf<AssociationObservation>()
    val listener = backgroundScope.launch {
      repository.observeAssociation("club1").collect { observations += it }
    }
    runCurrent()

    repository.publishAssociation(
        AssociationResult.UnexpectedError,
        fromCache = true,
        endsCollection = false,
    )
    runCurrent()
    repository.publishAssociation(found, fromCache = false)
    runCurrent()

    assertFalse(listener.isCompleted)
    assertEquals(
        listOf(
            AssociationObservation(AssociationResult.NotFound),
            AssociationObservation(AssociationResult.UnexpectedError, fromCache = true),
            AssociationObservation(found),
        ),
        observations,
    )
  }
}
