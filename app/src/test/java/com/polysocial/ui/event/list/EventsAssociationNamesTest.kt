// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; current verification tests, #386).
// Contributors: Claude (wrote these tests, #128; additional tests from a test audit and a
// review, #128).
package com.polysocial.ui.event.list

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.AssociationResult
import com.polysocial.model.association.EventAssociationIdentity
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.TEST_NOW
import com.polysocial.model.event.validEvent
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.ui.event.CLUB_NAME
import com.polysocial.ui.event.CLUB_UID
import com.polysocial.ui.event.NamesFixture
import com.polysocial.ui.event.associationEvent
import com.polysocial.ui.event.club
import com.polysocial.ui.event.studentEvent
import com.polysocial.ui.event.verifiedClubIdentities
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Duration
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * The Events tab reads the name of each association whose events it lists, once, through the shared
 * association names (#128).
 */
class EventsAssociationNamesTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val repository = FakeEventRepository()
  private val clock = Clock.fixed(TEST_NOW, ZoneId.of("Europe/Zurich"))
  private val online = snapshotNetworkMonitor { true }

  private val party =
      associationEvent(validEvent(title = "Party", startTime = TEST_NOW.plusSeconds(3600)))
          .copy(id = "party")
  private val concert =
      associationEvent(validEvent(title = "Concert", startTime = TEST_NOW.plus(Duration.ofDays(1))))
          .copy(id = "concert")
  private val studySession = studentEvent(validEvent(title = "Study session")).copy(id = "study")

  private fun viewModel(fixture: NamesFixture) =
      EventsViewModel(
          repository,
          online,
          FakeLocationService(permissionGranted = true),
          clock,
          SavedStateHandle(),
          fixture.names,
      )

  private fun runPending() = mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

  @Test
  fun anAssociationsEvents_getItsName_readOnceForAllItsCards() {
    val fixture = NamesFixture()
    repository.seed(party, concert, studySession)
    val vm = viewModel(fixture)
    runPending()

    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
    assertTrue(vm.uiState.value.list is EventsListState.Events)
  }

  @Test
  fun aStudentsEvent_readsNoAssociation() {
    val fixture = NamesFixture()
    repository.seed(studySession)
    val vm = viewModel(fixture)
    runPending()

    assertTrue(vm.uiState.value.associationIdentities.isEmpty())
    assertTrue(fixture.associations.requestedUids.isEmpty())
  }

  @Test
  fun aNameThatCantBeRead_isLeftOut_andTheEventsStillShow() {
    for (failure in
        listOf(
            AssociationResult.NetworkError,
            AssociationResult.NotFound,
            AssociationResult.UnexpectedError,
        )) {
      val fixture = NamesFixture(failure)
      repository.seed(party)
      val vm = viewModel(fixture)
      runPending()

      val expected =
          if (failure == AssociationResult.NetworkError) null
          else EventAssociationIdentity.Unavailable
      assertEquals("After $failure", expected, vm.uiState.value.associationIdentities[CLUB_UID])
      val list = vm.uiState.value.list as EventsListState.Events
      assertTrue(list.sections.flatMap { it.events }.any { it.id == "party" })
      repository.events.clear()
    }
  }

  @Test
  fun aNameThatCantBeRead_isNotReadAgainOnEveryChangeOfTheCachedList() {
    // Offline, the list changes from the cache: asking again would fail the same way.
    val fixture = NamesFixture(AssociationResult.NetworkError)
    repository.readFromCache = true
    repository.seed(party)
    val vm = viewModel(fixture)
    runPending()

    repository.seed(concert)
    runPending()
    vm.setSearch("Con")
    runPending()

    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
  }

  @Test
  fun offlineIdentityIsRevalidatedOnReconnectWithoutWaitingForEvents() {
    val fixture = NamesFixture(AssociationResult.NetworkError)
    fixture.network.online = false
    repository.readFromCache = true
    repository.seed(party)
    val vm = viewModel(fixture)
    runPending()
    assertEquals(
        EventAssociationIdentity.Offline(),
        vm.uiState.value.associationIdentities[CLUB_UID],
    )

    fixture.associations.getAssociationResult = AssociationResult.Found(club())
    fixture.network.online = true
    runPending()
    assertEquals(
        EventAssociationIdentity.Verified(CLUB_NAME),
        vm.uiState.value.associationIdentities[CLUB_UID],
    )

    // A later cached result leaves the verified read in place.
    repository.seed(studySession)
    runPending()
    assertEquals(listOf(CLUB_UID, CLUB_UID), fixture.associations.requestedUids)
  }

  @Test
  fun theNames_stayWhenTheSearchAndFiltersChange() {
    val fixture = NamesFixture()
    repository.seed(party, concert)
    val vm = viewModel(fixture)
    runPending()

    vm.setSearch("Concert")
    vm.clearSearchAndFilters()
    runPending()

    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
  }

  @Test
  fun anAssociationThatAppearsLater_isReadThen() {
    val fixture = NamesFixture()
    repository.seed(studySession)
    val vm = viewModel(fixture)
    runPending()
    assertTrue(fixture.associations.requestedUids.isEmpty())

    repository.seed(party)
    runPending()

    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
  }

  @Test
  fun theListRecoversAfterAnEventReadError() {
    val fixture = NamesFixture()
    repository.readFailure = true
    val vm = viewModel(fixture)
    runPending()
    assertEquals(EventsListState.Error, vm.uiState.value.list)
    assertTrue(vm.uiState.value.associationIdentities.isEmpty())

    repository.readFailure = false
    repository.seed(party)
    vm.retry()
    runPending()

    assertTrue(vm.uiState.value.list is EventsListState.Events)
    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
  }
}
