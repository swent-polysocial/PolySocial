// Contributors: OpenAI Codex (GPT-6.2 Sol, high; current verification tests, #386).
// Contributors: Claude (wrote these tests, #128; additional tests from a test audit and a
// review, #128).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high, wired saved state into map tests).
package com.polysocial.ui.map

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.AssociationResult
import com.polysocial.model.association.EventAssociationIdentity
import com.polysocial.model.event.validEvent
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.map.MapEventResult
import com.polysocial.model.map.MapEventSource
import com.polysocial.ui.event.CLUB_UID
import com.polysocial.ui.event.NamesFixture
import com.polysocial.ui.event.associationEvent
import com.polysocial.ui.event.studentEvent
import com.polysocial.ui.event.verifiedClubIdentities
import com.polysocial.utils.MainDispatcherRule
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The map reads the name of each association with an event on it, once (#128). */
class MapAssociationNamesTest {
  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val result = MutableSharedFlow<MapEventResult>(replay = 1)
  private val party = associationEvent(validEvent(title = "Party")).copy(id = "party")
  private val concert = associationEvent(validEvent(title = "Concert")).copy(id = "concert")
  private val study = studentEvent(validEvent(title = "Study")).copy(id = "study")

  private fun viewModel(fixture: NamesFixture) =
      MapViewModel(
          MapEventSource { result },
          FakeLocationService(),
          MAP_TEST_CLOCK,
          fixture.names,
          savedState = SavedStateHandle(),
      )

  private fun runPending() = mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

  @Test
  fun theAssociationsOnTheMap_haveTheirNames_readOncePerAssociation() {
    val fixture = NamesFixture()
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(party, concert, study)))
    runPending()

    vm.selectEvent("party")

    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
  }

  @Test
  fun onlyStudentsEvents_readNoAssociation() {
    val fixture = NamesFixture()
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(study)))
    runPending()

    assertTrue(vm.uiState.value.associationIdentities.isEmpty())
    assertTrue(fixture.associations.requestedUids.isEmpty())
  }

  @Test
  fun anUnavailableNameStaysHiddenWhenCachedEventsChange() {
    val fixture = NamesFixture(AssociationResult.NetworkError)
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(party)))
    runPending()
    result.tryEmit(MapEventResult.Events(listOf(party, concert), fromCache = true))
    runPending()

    assertTrue(vm.uiState.value.associationIdentities.isEmpty())
    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)
    assertEquals(listOf("party", "concert"), vm.uiState.value.events.map { it.id })
  }

  @Test
  fun theOpenPreviewUpdatesWhenConnectivityReturns() {
    val fixture = NamesFixture(AssociationResult.NetworkError)
    fixture.network.online = false
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(party)))
    runPending()
    vm.selectEvent("party")
    assertEquals(
        EventAssociationIdentity.Offline(),
        vm.uiState.value.associationIdentities[CLUB_UID],
    )

    fixture.associations.getAssociationResult = AssociationResult.NotFound
    fixture.network.online = true
    runPending()

    assertEquals(party, vm.uiState.value.selectedEvent)
    assertEquals(
        EventAssociationIdentity.Unavailable,
        vm.uiState.value.associationIdentities[CLUB_UID],
    )
    assertEquals(listOf(CLUB_UID, CLUB_UID), fixture.associations.requestedUids)
  }

  @Test
  fun openingAStudentsPreview_readsNoAssociation() {
    val fixture = NamesFixture()
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(study)))
    runPending()

    vm.selectEvent("study")
    runPending()

    assertTrue(fixture.associations.requestedUids.isEmpty())
  }

  @Test
  fun theNames_stayWhenThePreviewOpensAndCloses() {
    val fixture = NamesFixture()
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(party)))
    runPending()

    vm.selectEvent("party")
    vm.closePreview()
    vm.selectEvent("party")

    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
  }

  @Test
  fun aPrivateAssociationEvent_isNotOnTheMap_andItsAssociationIsNotRead() {
    val fixture = NamesFixture()
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(party.copy(isPrivate = true), study)))
    runPending()

    assertEquals(listOf("study"), vm.uiState.value.events.map { it.id })
    assertTrue(fixture.associations.requestedUids.isEmpty())
    assertTrue(vm.uiState.value.associationIdentities.isEmpty())
  }

  @Test
  fun retryRevalidatesAnAssociationWhenServerEventsReturn() {
    val fixture = NamesFixture()
    val vm = viewModel(fixture)
    result.tryEmit(MapEventResult.Events(listOf(party)))
    runPending()

    result.tryEmit(MapEventResult.Error)
    runPending()
    assertEquals(MapContentStatus.ERROR, vm.uiState.value.status)
    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)

    result.tryEmit(MapEventResult.Events(listOf(party, concert)))
    vm.retry()
    runPending()

    assertEquals(MapContentStatus.READY, vm.uiState.value.status)
    assertEquals(verifiedClubIdentities, vm.uiState.value.associationIdentities)
    assertEquals(listOf(CLUB_UID, CLUB_UID), fixture.associations.requestedUids)
  }
}
