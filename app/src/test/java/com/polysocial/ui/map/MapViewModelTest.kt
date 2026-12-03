// Contributors: OpenAI Codex (GPT-6.2 Sol, high, wired saved state into map tests).
// Contributors: OpenAI Codex (map stream, day labels, selection and privacy regression tests
// for #50; optional location test dependency and lifecycle-safe setup for #51).
// Contributors: Claude (the association names dependency, #128).
// Contributors: Claude (Opus 5.5, Anthropic) (a change of section followed live, #552).
package com.polysocial.ui.map

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationNames
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.map.MapEventResult
import com.polysocial.model.map.MapEventSource
import com.polysocial.model.map.RepositoryMapEventSource
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class MapViewModelTest {
  @get:Rule val mainDispatcherRule = MainDispatcherRule()
  private val result = MutableSharedFlow<MapEventResult>(replay = 1)
  private lateinit var vm: MapViewModel
  private val event = validEvent().copy(id = "one")

  @Before
  fun setUp() {
    vm =
        MapViewModel(
            MapEventSource { result },
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
  }

  private fun emit(value: MapEventResult) {
    result.tryEmit(value)
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
  }

  @Test
  fun loadingThenPublicEventsShowsEachRecordAndSelection() {
    assertEquals(MapUiState(), vm.uiState.value)
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(MapContentStatus.LOADING, vm.uiState.value.status)
    emit(MapEventResult.Events(listOf(event, event.copy(id = "two", title = "Culture session"))))
    assertEquals(2, vm.uiState.value.events.size)
    assertEquals(MapContentStatus.READY, vm.uiState.value.status)
    vm.selectEvent("two")
    assertEquals("Culture session", vm.uiState.value.selectedEvent?.title)
    vm.closePreview()
    assertNull(vm.uiState.value.selectedEvent)
  }

  @Test
  fun emptyResultEndsLoading() {
    emit(MapEventResult.Events(emptyList()))
    assertEquals(MapContentStatus.EMPTY, vm.uiState.value.status)
  }

  @Test
  fun retryingEventsKeepsCameraRendererAndSelectedCachedEvent() {
    emit(MapEventResult.Events(listOf(event)))
    vm.selectEvent(event.id)
    vm.onRenderStatus(MapRenderStatus.READY)
    emit(MapEventResult.Error)
    vm.retry()
    assertEquals(0, vm.uiState.value.renderGeneration)
    assertEquals(MapRenderStatus.READY, vm.uiState.value.renderStatus)
    assertEquals(listOf(event), vm.uiState.value.events)
    assertEquals(event, vm.uiState.value.selectedEvent)
  }

  @Test
  fun tonightUsesZurichDateAndUpdatesWithSelectedEvent() {
    val now = Instant.parse("2026-10-08T22:30:00Z")
    val model =
        MapViewModel(
            MapEventSource { result },
            FakeLocationService(),
            Clock.fixed(now, ZoneOffset.UTC),
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    val tonight = event.copy(startTime = Instant.parse("2026-10-09T18:00:00Z"))
    val tomorrow = event.copy(id = "tomorrow", startTime = Instant.parse("2026-10-10T18:00:00Z"))
    emit(MapEventResult.Events(listOf(tonight, tomorrow)))
    model.selectEvent(event.id)
    assertEquals(true, model.uiState.value.selectedEventIsTonight)
    model.selectEvent(tomorrow.id)
    assertEquals(false, model.uiState.value.selectedEventIsTonight)
    emit(MapEventResult.Events(listOf(tomorrow.copy(startTime = tonight.startTime))))
    assertEquals(true, model.uiState.value.selectedEventIsTonight)
    emit(
        MapEventResult.Events(
            listOf(tomorrow.copy(startTime = Instant.parse("2026-10-09T10:00:00Z")))
        )
    )
    assertEquals(false, model.uiState.value.selectedEventIsTonight)
  }

  @Test
  fun todayUsesZurichDateBeforeEveningAndRefreshesWithSelection() {
    val now = Instant.parse("2026-10-08T22:30:00Z")
    val model =
        MapViewModel(
            MapEventSource { result },
            FakeLocationService(),
            Clock.fixed(now, ZoneOffset.UTC),
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    val morning = event.copy(startTime = Instant.parse("2026-10-09T08:00:00Z"))
    val tomorrow = morning.copy(id = "tomorrow", startTime = Instant.parse("2026-10-10T08:00:00Z"))
    emit(MapEventResult.Events(listOf(morning, tomorrow)))
    model.selectEvent(morning.id)
    assertEquals(true, model.uiState.value.selectedEventIsToday)
    assertEquals(false, model.uiState.value.selectedEventIsTonight)
    emit(
        MapEventResult.Events(
            listOf(morning.copy(startTime = Instant.parse("2026-10-09T15:59:00Z")), tomorrow)
        )
    )
    assertEquals(true, model.uiState.value.selectedEventIsToday)
    assertEquals(false, model.uiState.value.selectedEventIsTonight)
    emit(
        MapEventResult.Events(
            listOf(morning.copy(startTime = Instant.parse("2026-10-09T16:00:00Z")), tomorrow)
        )
    )
    assertEquals(true, model.uiState.value.selectedEventIsToday)
    assertEquals(true, model.uiState.value.selectedEventIsTonight)
    model.selectEvent(tomorrow.id)
    assertEquals(false, model.uiState.value.selectedEventIsToday)
    emit(MapEventResult.Events(listOf(tomorrow.copy(startTime = morning.startTime))))
    assertEquals(true, model.uiState.value.selectedEventIsToday)
    emit(MapEventResult.Events(emptyList()))
    assertEquals(false, model.uiState.value.selectedEventIsToday)
    assertEquals(false, model.uiState.value.selectedEventIsTonight)
  }

  @Test
  fun privateEventsAndMalformedCoordinatesNeverReachMap() {
    val rejected =
        listOf(
            event.copy(isPrivate = true),
            event.copy(id = ""),
            event.copy(id = "latNaN", location = Coordinates(Double.NaN, 6.5)),
            event.copy(id = "latInfinity", location = Coordinates(Double.POSITIVE_INFINITY, 6.5)),
            event.copy(id = "latRange", location = Coordinates(91.0, 6.5)),
            event.copy(id = "latSouth", location = Coordinates(-91.0, 6.5)),
            event.copy(id = "lonNaN", location = Coordinates(46.5, Double.NaN)),
            event.copy(id = "lonInfinity", location = Coordinates(46.5, Double.NEGATIVE_INFINITY)),
            event.copy(id = "lonRange", location = Coordinates(46.5, -181.0)),
            event.copy(id = "lonEast", location = Coordinates(46.5, 181.0)),
        )
    emit(MapEventResult.Events(rejected))
    assertEquals(emptyList<Any>(), vm.uiState.value.events)
    assertEquals(MapContentStatus.EMPTY, vm.uiState.value.status)
    vm.selectEvent("latRange")
    assertNull(vm.uiState.value.selectedEvent)
  }

  @Test
  fun duplicateIdsAreOneMarkerAndBoundaryCoordinatesAreValid() {
    val bounds = event.copy(location = Coordinates(-90.0, 180.0))
    assertEquals(listOf(bounds), mapEvents(listOf(bounds, bounds.copy(title = "duplicate"))))
  }

  @Test
  fun eventUpdatesRefreshPreviewAndRemovalClosesIt() {
    emit(MapEventResult.Events(listOf(event)))
    vm.selectEvent(event.id)
    emit(MapEventResult.Events(listOf(event.copy(title = "Updated"))))
    assertEquals("Updated", vm.uiState.value.selectedEvent?.title)
    emit(MapEventResult.Events(emptyList()))
    assertNull(vm.uiState.value.selectedEvent)
  }

  @Test
  fun errorsRetainCachedMarkersAndRetryRestartsBothSourceAndRenderer() {
    emit(MapEventResult.Events(listOf(event)))
    vm.selectEvent(event.id)
    emit(MapEventResult.Error)
    vm.onRenderStatus(MapRenderStatus.ERROR)
    assertEquals(listOf(event), vm.uiState.value.events)
    assertEquals(event, vm.uiState.value.selectedEvent)
    assertEquals(MapContentStatus.ERROR, vm.uiState.value.status)
    assertEquals(MapRenderStatus.ERROR, vm.uiState.value.renderStatus)
    vm.retry()
    assertEquals(MapContentStatus.LOADING, vm.uiState.value.status)
    assertEquals(MapRenderStatus.LOADING, vm.uiState.value.renderStatus)
    assertEquals(1, vm.uiState.value.renderGeneration)
    emit(MapEventResult.Events(listOf(event)))
    vm.onRenderStatus(MapRenderStatus.READY)
    assertEquals(MapRenderStatus.READY, vm.uiState.value.renderStatus)
    assertEquals(MapContentStatus.READY, vm.uiState.value.status)
  }

  @Test
  fun thrownSourceAndFlowFailuresSurfaceWithoutCrashing() {
    val factoryFailure =
        MapViewModel(
            MapEventSource { error("test failure") },
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    val flowFailure =
        MapViewModel(
            MapEventSource { flow { error("test failure") } },
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(MapContentStatus.ERROR, factoryFailure.uiState.value.status)
    assertEquals(MapContentStatus.ERROR, flowFailure.uiState.value.status)
  }

  @Test
  fun defaultBindingNeverManufacturesAnEmptySuccess() =
      kotlinx.coroutines.test.runTest {
        val repository = FakeEventRepository().apply { readFailure = true }
        assertEquals(
            MapEventResult.Error,
            RepositoryMapEventSource(repository).observeEvents().first(),
        )
      }

  @Test
  fun aChangeOfSection_showsTheNewSectionsEvents_withoutANewViewModel() {
    // A student in MA, then in IN: the map must follow without a restart (#552).
    val repository =
        FakeEventRepository().apply {
          viewerSection = "MA"
          seed(
              event.copy(id = "in-only", allowedSections = listOf("IN")),
              event.copy(id = "ma-only", allowedSections = listOf("MA")),
              event.copy(id = "everyone"),
          )
        }
    val map =
        MapViewModel(
            RepositoryMapEventSource(repository),
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    fun shown() = map.uiState.value.events.map { it.id }.toSet()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(setOf("ma-only", "everyone"), shown())

    repository.viewerSection = "IN"
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

    assertEquals(setOf("in-only", "everyone"), shown())
  }

  @Test
  fun retryCancelsPreviousSourceCollection() {
    var active = 0
    var starts = 0
    val source = MapEventSource {
      flow {
        starts++
        active++
        try {
          emit(MapEventResult.Error)
          kotlinx.coroutines.awaitCancellation()
        } finally {
          active--
        }
      }
    }
    val model =
        MapViewModel(
            source,
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    model.retry()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(2, starts)
    assertEquals(1, active)
  }

  @Test
  fun retryingRendererKeepsTheHealthyEventListenerAndPreview() {
    var starts = 0
    var cancellations = 0
    val model =
        MapViewModel(
            MapEventSource {
              flow {
                starts++
                try {
                  emitAll(result)
                } finally {
                  cancellations++
                }
              }
            },
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    emit(MapEventResult.Events(listOf(event)))
    model.selectEvent(event.id)
    model.onRenderStatus(MapRenderStatus.ERROR)
    model.retry()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(1, starts)
    assertEquals(0, cancellations)
    assertEquals(MapContentStatus.READY, model.uiState.value.status)
    assertEquals(event, model.uiState.value.selectedEvent)
    assertEquals(MapRenderStatus.LOADING, model.uiState.value.renderStatus)
    assertEquals(1, model.uiState.value.renderGeneration)
    emit(MapEventResult.Events(listOf(event.copy(title = "Live update during renderer retry"))))
    assertEquals("Live update during renderer retry", model.uiState.value.selectedEvent?.title)
  }

  @Test
  fun rendererRetryWhileEventsAreLoadingDoesNotRestartTheirCollection() {
    var starts = 0
    val model =
        MapViewModel(
            MapEventSource {
              flow {
                starts++
                kotlinx.coroutines.awaitCancellation()
              }
            },
            FakeLocationService(),
            MAP_TEST_CLOCK,
            FakeAssociationNames(),
            savedState = SavedStateHandle(),
        )
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    model.onRenderStatus(MapRenderStatus.ERROR)
    model.retry()
    mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()
    assertEquals(1, starts)
    assertEquals(MapContentStatus.LOADING, model.uiState.value.status)
    assertEquals(MapRenderStatus.LOADING, model.uiState.value.renderStatus)
  }
}
