// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared verification tests, #386).
// Contributors: Claude (the original shared name tests, #128).
package com.polysocial.model.association

import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.network.NetworkMonitor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CachedAssociationNamesTest {
  private val club = Association("club1", "Test Club", AssociationType.CLUB, "A fictional club.")
  private val found = AssociationResult.Found(club)
  private val associations = FakeAssociationRepository(found)
  private val user = AuthUser("student1", "test.student@epfl.ch", true)
  private val auth = FakeAuthRepository(user)
  private val network = FakeNetworkMonitor()

  private var networkSubscriptions = 0
  private val countedNetwork =
      object : NetworkMonitor by network {
        override fun observeOnline() = network.observeOnline().onStart { networkSubscriptions++ }
      }

  private fun TestScope.names(repo: AssociationRepository = associations) =
      CachedAssociationNames(repo, auth, countedNetwork, backgroundScope)

  private fun TestScope.collect(names: AssociationNames, vararg uids: String) =
      mutableListOf<Map<String, EventAssociationIdentity>>().also { answers ->
        backgroundScope.launch { names.observe(uids.toSet()).collect { answers += it } }
        runCurrent()
      }

  @Test
  fun theSameAssociationHasOneListenerUntilTheLastSubscriberLeaves() = runTest {
    var started = 0
    var stopped = 0
    val repo =
        object : AssociationRepository by associations {
          override fun observeAssociation(uid: String) = flow {
            started++
            try {
              associations.observeAssociation(uid).collect { emit(it) }
            } finally {
              stopped++
            }
          }
        }
    val names = names(repo)
    val first = backgroundScope.launch { names.observe(setOf("club1")).collect {} }
    val second = backgroundScope.launch { names.observe(setOf("club1")).collect {} }
    runCurrent()
    assertEquals(1, started)

    first.cancel()
    runCurrent()
    assertEquals(0, stopped)
    second.cancel()
    runCurrent()
    assertEquals(1, stopped)
  }

  @Test
  fun aCachedNameIsNotProofOnlineAndARevocationClearsItEvenOffline() = runTest {
    associations.publishAssociation(found, fromCache = true)
    val answers = collect(names(), "club1")
    assertTrue(answers.last().isEmpty())

    associations.getAssociationResult = found
    runCurrent()
    assertEquals(EventAssociationIdentity.Verified(club.name), answers.last()["club1"])

    associations.publishAssociation(AssociationResult.NotFound, false, endsCollection = true)
    runCurrent()
    assertEquals(EventAssociationIdentity.Unavailable, answers.last()["club1"])

    associations.publishAssociation(found, fromCache = true)
    network.online = false
    runCurrent()
    assertEquals(EventAssociationIdentity.Unavailable, answers.last()["club1"])

    associations.getAssociationResult = found
    network.online = true
    runCurrent()
    assertEquals(EventAssociationIdentity.Verified(club.name), answers.last()["club1"])
  }

  @Test
  fun offlineUsesTheCachedNameWhenAvailableAndTheEventFlagOtherwise() = runTest {
    network.online = false
    associations.publishAssociation(found, fromCache = true)
    val answers = collect(names(), "club1")
    assertEquals(EventAssociationIdentity.Offline(club.name), answers.last()["club1"])

    associations.getAssociationResult = AssociationResult.NetworkError
    runCurrent()
    assertEquals(EventAssociationIdentity.Offline(), answers.last()["club1"])
  }

  @Test
  fun unexpectedAndMalformedServerAnswersCannotShowTheBadge() = runTest {
    val answers = collect(names(), "club1")
    associations.getAssociationResult = AssociationResult.Found(club.copy(name = " "))
    runCurrent()
    assertEquals(EventAssociationIdentity.Unavailable, answers.last()["club1"])

    associations.getAssociationResult = found
    runCurrent()
    assertEquals(EventAssociationIdentity.Verified(club.name), answers.last()["club1"])
    associations.getAssociationResult = AssociationResult.UnexpectedError
    runCurrent()
    assertEquals(EventAssociationIdentity.Unavailable, answers.last()["club1"])
  }

  @Test
  fun aSlowAssociationDoesNotHoldUpAnotherPublisher() = runTest {
    val gate = CompletableDeferred<Unit>()
    val repo =
        object : AssociationRepository by associations {
          override fun observeAssociation(uid: String) = flow {
            if (uid == "slow") gate.await()
            emit(AssociationObservation(found))
          }
        }
    val answers = collect(names(repo), "club1", "slow")
    assertEquals(mapOf("club1" to EventAssociationIdentity.Verified(club.name)), answers.last())

    gate.complete(Unit)
    runCurrent()
    assertEquals(setOf("club1", "slow"), answers.last().keys)
    assertEquals(1, networkSubscriptions)
  }

  @Test
  fun aLiveObservationCannotPublishAnIdentityFromAnotherAccount() = runTest {
    val names = names()
    val old = collect(names, "club1")
    assertEquals(EventAssociationIdentity.Verified(club.name), old.last()["club1"])
    auth.user = user.copy(uid = "student2")
    associations.getAssociationResult = AssociationResult.Found(club.copy(name = "New Name"))
    runCurrent()
    assertTrue(old.last().isEmpty())

    val current = collect(names, "club1")
    assertEquals(EventAssociationIdentity.Verified("New Name"), current.last()["club1"])
    assertTrue(old.last().isEmpty())

    auth.logOut()
    assertTrue(names.observe(setOf("club1")).first().isEmpty())
  }
}
