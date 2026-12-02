// Contributors: OpenAI Codex (GPT-6.2 Sol, high; current verification tests, #386).
// Contributors: Claude (wrote this test, #128).
// Contributors: Claude (Opus 5.5, Anthropic) passed the detail fake groups and profiles, #233.
// Contributors: Claude Opus 5.5 (passed the new reminder scheduler fake, second PR of #123).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high, wired saved state into map tests).
package com.polysocial.ui.event

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.AssociationObservation
import com.polysocial.model.association.AssociationRepository
import com.polysocial.model.association.AssociationResult
import com.polysocial.model.association.EventAssociationIdentity
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.TEST_NOW
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.map.MapEventResult
import com.polysocial.model.map.MapEventSource
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.ui.event.detail.EventDetailUiState
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.ui.event.list.EventsViewModel
import com.polysocial.ui.map.MapViewModel
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * The Events tab, the map and the detail share one set of association names (#128): an association
 * with events on every screen is read once in all.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AssociationNamesAcrossScreensTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  @Test
  fun freshEventsRevalidateOneSharedIdentityWhileAllScreensKeepListening() = runTest {
    var serverAnswer: AssociationResult = AssociationResult.Found(club())
    val fixture = NamesFixture { associations ->
      object : AssociationRepository by associations {
        override fun observeAssociation(uid: String) = flow {
          associations.requestedUids += uid
          // Rules check approval when the listener attaches, as reproduced in #561.
          emit(AssociationObservation(serverAnswer))
          awaitCancellation()
        }
      }
    }
    val clock = Clock.fixed(TEST_NOW, ZoneId.of("Europe/Zurich"))
    val party = associationEvent(validEvent(title = "Party")).copy(id = "party")
    val events = FakeEventRepository().apply { seed(party) }
    val mapEvents = MutableStateFlow(MapEventResult.Events(listOf(party)))

    val list =
        EventsViewModel(
            events,
            fixture.network,
            FakeLocationService(permissionGranted = true),
            clock,
            SavedStateHandle(),
            fixture.names,
        )
    val map =
        MapViewModel(
            MapEventSource { mapEvents },
            FakeLocationService(),
            clock,
            fixture.names,
            savedState = SavedStateHandle(),
        )
    val detail =
        EventDetailViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to "party")),
            events,
            fixture.network,
            fixture.auth,
            clock,
            fixture.names,
            FakeRegistrationRepository(),
            FakeGroupRepository(),
            FakePublicProfileRepository(),
            FakeReminderScheduler(clock),
        )
    var detailState: EventDetailUiState = EventDetailUiState.Loading
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      detail.uiState.collect { detailState = it }
    }
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    fun assertOnEveryScreen(expected: EventAssociationIdentity) {
      assertEquals(expected, list.uiState.value.associationIdentities[CLUB_UID])
      assertEquals(expected, map.uiState.value.associationIdentities[CLUB_UID])
      assertEquals(expected, (detailState as EventDetailUiState.Loaded).associationIdentity)
    }
    assertOnEveryScreen(EventAssociationIdentity.Verified(CLUB_NAME))

    serverAnswer = AssociationResult.NotFound
    events.readFromCache = true
    events.seed(studentEvent(validEvent(title = "Study")))
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertOnEveryScreen(EventAssociationIdentity.Verified(CLUB_NAME))
    assertEquals(listOf(CLUB_UID), fixture.associations.requestedUids)

    events.readFromCache = false
    events.seed(studentEvent(validEvent(title = "Workshop")))
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertOnEveryScreen(EventAssociationIdentity.Unavailable)
    assertEquals(listOf(CLUB_UID, CLUB_UID), fixture.associations.requestedUids)

    serverAnswer = AssociationResult.Found(club())
    mapEvents.value = MapEventResult.Events(listOf(party.copy(title = "Updated party")))
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertOnEveryScreen(EventAssociationIdentity.Verified(CLUB_NAME))
    assertEquals(listOf(CLUB_UID, CLUB_UID, CLUB_UID), fixture.associations.requestedUids)
  }
}
