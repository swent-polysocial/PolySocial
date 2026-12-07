// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; updated the test location service for #469 under
// Lucas Pinto Ricardo’s supervision and approval).
// Contributors: OpenAI Codex (rationale-aware results and review regressions, #278).
// Contributors: OpenAI Codex (dismissal-aware location permission handling and tests, #278).
// Contributors: Claude (wrote these tests, #105; search, filters and distance, #115; the
// association names dependency, #128).
package com.polysocial.ui.event.list

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationNames
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.TEST_NOW
import com.polysocial.model.event.validEvent
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.location.LocationResult
import com.polysocial.model.location.LocationService
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EventsViewModelTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val repository = FakeEventRepository()
  private val clock = Clock.fixed(TEST_NOW, ZoneId.of("Europe/Zurich"))
  private val today = LocalDate.of(2026, 1, 1)

  // Starts at 13:00 in Lausanne, so these start later today and tomorrow there.
  private val laterToday = validEvent(title = "Later today", startTime = TEST_NOW.plusSeconds(3600))
  private val tomorrow =
      validEvent(title = "Tomorrow", startTime = TEST_NOW.plus(Duration.ofDays(1)))

  private val location = FakeLocationService(permissionGranted = true)

  private var online = true
  private val network = snapshotNetworkMonitor { online }

  private fun createViewModel(savedState: SavedStateHandle = SavedStateHandle()) =
      EventsViewModel(repository, network, location, clock, savedState, FakeAssociationNames())

  private fun runPending() = mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

  private fun EventsViewModel.state() = uiState.value.list

  @Test
  fun beforeTheFirstResult_isLoading() {
    repository.seed(tomorrow)

    val viewModel = createViewModel()

    assertEquals(EventsListState.Loading, viewModel.state())
  }

  @Test
  fun upcomingEvents_areShownGroupedByDay() {
    repository.seed(tomorrow, laterToday)

    val viewModel = createViewModel()
    runPending()

    assertEquals(
        EventsListState.Events(
            listOf(
                EventDaySection(today, listOf(laterToday)),
                EventDaySection(today.plusDays(1), listOf(tomorrow)),
            ),
            today = today,
            isOffline = false,
        ),
        viewModel.state(),
    )
  }

  @Test
  fun noUpcomingEvents_isEmpty() {
    val viewModel = createViewModel()
    runPending()

    assertEquals(EventsListState.Empty(isOffline = false), viewModel.state())
  }

  @Test
  fun eventsFromTheOfflineCache_areMarkedOffline() {
    online = false
    repository.readFromCache = true
    repository.seed(tomorrow)

    val viewModel = createViewModel()
    runPending()

    assertEquals(
        EventsListState.Events(
            listOf(EventDaySection(today.plusDays(1), listOf(tomorrow))),
            today = today,
            isOffline = true,
        ),
        viewModel.state(),
    )
  }

  @Test
  fun anEmptyOfflineCache_isEmptyAndMarkedOffline() {
    online = false
    repository.readFromCache = true

    val viewModel = createViewModel()
    runPending()

    assertEquals(EventsListState.Empty(isOffline = true), viewModel.state())
  }

  // Firestore's first snapshot comes from the cache even online, until the server answers.
  @Test
  fun cachedEventsWhileOnline_areNotMarkedOffline() {
    repository.readFromCache = true
    repository.seed(tomorrow)

    val viewModel = createViewModel()
    runPending()

    assertEquals(
        EventsListState.Events(
            listOf(EventDaySection(today.plusDays(1), listOf(tomorrow))),
            today = today,
            isOffline = false,
        ),
        viewModel.state(),
    )
  }

  @Test
  fun anEmptyCacheWhileOnline_isNotMarkedOffline() {
    repository.readFromCache = true

    val viewModel = createViewModel()
    runPending()

    assertEquals(EventsListState.Empty(isOffline = false), viewModel.state())
  }

  @Test
  fun theList_followsChangesToTheEvents() {
    val viewModel = createViewModel()
    runPending()

    repository.seed(tomorrow)
    runPending()

    assertEquals(
        EventsListState.Events(
            listOf(EventDaySection(today.plusDays(1), listOf(tomorrow))),
            today = today,
            isOffline = false,
        ),
        viewModel.state(),
    )
  }

  @Test
  fun aFailedLoad_isAnError() {
    repository.readFailure = true

    val viewModel = createViewModel()
    runPending()

    assertEquals(EventsListState.Error, viewModel.state())
  }

  @Test
  fun retryAfterAnError_loadsTheEventsAgain() {
    repository.readFailure = true
    repository.seed(tomorrow)
    val viewModel = createViewModel()
    runPending()

    repository.readFailure = false
    viewModel.retry()

    assertEquals(EventsListState.Loading, viewModel.state())
    runPending()
    assertEquals(
        EventsListState.Events(
            listOf(EventDaySection(today.plusDays(1), listOf(tomorrow))),
            today = today,
            isOffline = false,
        ),
        viewModel.state(),
    )
  }

  @Test
  fun retryWhenThereIsNoError_changesNothing() {
    repository.seed(tomorrow)
    val viewModel = createViewModel()
    runPending()
    val loaded = viewModel.state()

    viewModel.retry()

    assertEquals(loaded, viewModel.state())
  }

  // ---- Search and filters ----

  // Thursday 1 January 2026 is today; Sunday ends the week.
  private val party =
      validEvent(title = "Balélec warm-up", startTime = TEST_NOW.plusSeconds(2 * 3600))
          .copy(id = "party", category = EventCategory.PARTY)
  private val sunday =
      validEvent(title = "Sunday climbing", startTime = TEST_NOW.plus(Duration.ofDays(3)))
          .copy(id = "sunday", category = EventCategory.SPORTS)
  private val monday =
      validEvent(title = "Monday study", startTime = TEST_NOW.plus(Duration.ofDays(4)))
          .copy(id = "monday")

  private fun EventsViewModel.shownTitles() =
      (state() as EventsListState.Events).sections.flatMap { section ->
        section.events.map { it.title }
      }

  private fun loadedViewModel(savedState: SavedStateHandle = SavedStateHandle()): EventsViewModel {
    repository.seed(laterToday, party, sunday, monday)
    return createViewModel(savedState).also { runPending() }
  }

  @Test
  fun aSearch_narrowsTheList_andClearingItRestoresIt() {
    val viewModel = loadedViewModel()

    viewModel.setSearch("CLIMB")

    assertEquals("CLIMB", viewModel.uiState.value.selection.search)
    assertEquals(listOf("Sunday climbing"), viewModel.shownTitles())

    viewModel.setSearch("")

    assertEquals(
        listOf("Later today", "Balélec warm-up", "Sunday climbing", "Monday study"),
        viewModel.shownTitles(),
    )
  }

  @Test
  fun aCategory_keepsOnlyItsEvents_andTogglingItAgainRemovesIt() {
    val viewModel = loadedViewModel()

    viewModel.toggleCategory(EventCategory.PARTY)
    viewModel.toggleCategory(EventCategory.SPORTS)

    assertEquals(
        setOf(EventCategory.PARTY, EventCategory.SPORTS),
        viewModel.uiState.value.selection.categories,
    )
    assertEquals(listOf("Balélec warm-up", "Sunday climbing"), viewModel.shownTitles())

    viewModel.toggleCategory(EventCategory.PARTY)

    assertEquals(listOf("Sunday climbing"), viewModel.shownTitles())
  }

  @Test
  fun today_keepsOnlyTodaysEvents() {
    val viewModel = loadedViewModel()

    viewModel.selectDate(DateChoice.Today)

    assertEquals(listOf("Later today", "Balélec warm-up"), viewModel.shownTitles())
  }

  @Test
  fun thisWeek_runsUntilSunday() {
    val viewModel = loadedViewModel()

    viewModel.selectDate(DateChoice.ThisWeek)

    assertEquals(
        listOf("Later today", "Balélec warm-up", "Sunday climbing"),
        viewModel.shownTitles(),
    )
  }

  @Test
  fun aPickedDay_keepsOnlyThatDay() {
    val viewModel = loadedViewModel()

    viewModel.selectDate(DateChoice.Day(today.plusDays(3)))

    assertEquals(listOf("Sunday climbing"), viewModel.shownTitles())
  }

  @Test
  fun aPickedDay_survivesTheViewModelBeingRecreated() {
    val savedState = SavedStateHandle()
    loadedViewModel(savedState).selectDate(DateChoice.Day(today.plusDays(4)))

    val second = createViewModel(savedState)
    runPending()

    assertEquals(DateChoice.Day(today.plusDays(4)), second.uiState.value.selection.date)
    assertEquals(listOf("Monday study"), second.shownTitles())
  }

  @Test
  fun noMatchingEvent_isNoMatch_andKeepsTheOfflineFlag() {
    online = false
    repository.readFromCache = true
    val viewModel = loadedViewModel()

    viewModel.setSearch("hackathon")

    assertEquals(EventsListState.NoMatch(isOffline = true), viewModel.state())
  }

  @Test
  fun noUpcomingEvents_staysEmpty_evenWithAFilter() {
    val viewModel = createViewModel()
    runPending()

    viewModel.toggleCategory(EventCategory.PARTY)

    assertEquals(EventsListState.Empty(isOffline = false), viewModel.state())
  }

  @Test
  fun clearingTheSearchAndFilters_showsEveryEventAgain() {
    val viewModel = loadedViewModel()
    viewModel.setSearch("study")
    viewModel.toggleCategory(EventCategory.PARTY)
    viewModel.selectDate(DateChoice.Today)
    assertEquals(EventsListState.NoMatch(isOffline = false), viewModel.state())

    viewModel.clearSearchAndFilters()

    assertEquals(EventSelection(), viewModel.uiState.value.selection)
    assertEquals(4, viewModel.shownTitles().size)
  }

  @Test
  fun clearingTheFilters_keepsTheSearch() {
    val viewModel = loadedViewModel()
    viewModel.setSearch("i")
    viewModel.toggleCategory(EventCategory.SPORTS)
    viewModel.selectDate(DateChoice.Today)
    viewModel.selectDistance(500)

    viewModel.clearFilters()

    assertEquals(EventSelection(search = "i"), viewModel.uiState.value.selection)
    assertEquals(listOf("Sunday climbing"), viewModel.shownTitles())
  }

  @Test
  fun theSelection_survivesTheViewModelBeingRecreated() {
    val savedState = SavedStateHandle()
    val first = loadedViewModel(savedState)
    first.setSearch("s")
    first.toggleCategory(EventCategory.SPORTS)
    first.selectDate(DateChoice.ThisWeek)

    val second = createViewModel(savedState)
    runPending()

    assertEquals(
        EventSelection("s", setOf(EventCategory.SPORTS), DateChoice.ThisWeek),
        second.uiState.value.selection,
    )
    assertEquals(listOf("Sunday climbing"), second.shownTitles())
  }

  @Test
  fun anUnknownSavedValue_isIgnored() {
    val savedState =
        SavedStateHandle(
            mapOf(
                "events_categories" to arrayListOf("PARTY", "CONCERT"),
                "events_date" to "NEXT_YEAR",
                "events_distance" to 750,
            )
        )

    val viewModel = loadedViewModel(savedState)

    assertEquals(
        EventSelection(categories = setOf(EventCategory.PARTY)),
        viewModel.uiState.value.selection,
    )
  }

  @Test
  fun eventsThatArriveLater_areFilteredToo() {
    val viewModel = createViewModel()
    runPending()
    viewModel.toggleCategory(EventCategory.SPORTS)

    repository.seed(party, sunday)
    runPending()

    assertEquals(listOf("Sunday climbing"), viewModel.shownTitles())
  }

  @Test
  fun aSelectionWhileLoading_isKept_andAppliedOnceTheEventsArrive() {
    repository.seed(party, sunday)
    val viewModel = createViewModel()

    viewModel.toggleCategory(EventCategory.PARTY)

    assertEquals(EventsListState.Loading, viewModel.state())
    runPending()
    assertEquals(listOf("Balélec warm-up"), viewModel.shownTitles())
  }

  @Test
  fun aSelectionAfterAnError_keepsTheError_andRetryAppliesIt() {
    repository.readFailure = true
    repository.seed(party, sunday)
    val viewModel = createViewModel()
    runPending()

    viewModel.toggleCategory(EventCategory.SPORTS)

    assertEquals(EventsListState.Error, viewModel.state())
    repository.readFailure = false
    viewModel.retry()
    runPending()
    assertEquals(listOf("Sunday climbing"), viewModel.shownTitles())
  }

  // ---- Distance ----

  /** The student and every event above are at the Rolex Learning Center. */
  private val rolex = Coordinates(latitude = 46.5191, longitude = 6.5668)
  /** About 4.8 km from the Rolex. */
  private val inTown =
      validEvent(title = "Flon apéro", startTime = TEST_NOW.plus(Duration.ofDays(1)))
          .copy(id = "inTown", location = Coordinates(latitude = 46.5210, longitude = 6.6290))

  private fun EventsViewModel.location() = uiState.value.location

  private fun nearAndFarViewModel(
      savedState: SavedStateHandle = SavedStateHandle()
  ): EventsViewModel {
    repository.seed(laterToday, inTown)
    return createViewModel(savedState).also { runPending() }
  }

  @Test
  fun theLocation_isNotRead_untilADistanceIsPicked() {
    location.result = LocationResult.Available(rolex)

    val viewModel = nearAndFarViewModel()

    assertEquals(EventsLocationState.NotRead, viewModel.location())
    assertEquals(0, location.requestCount)
  }

  @Test
  fun aDistance_readsTheLocationOnce_andKeepsTheEventsThatClose() {
    location.result = LocationResult.Available(rolex)
    val viewModel = nearAndFarViewModel()

    viewModel.selectDistance(2_000)

    // Until the location arrives, the distance isn't applied.
    assertEquals(EventsLocationState.Locating, viewModel.location())
    assertEquals(listOf("Later today", "Flon apéro"), viewModel.shownTitles())
    runPending()
    assertEquals(EventsLocationState.Available(rolex), viewModel.location())
    assertEquals(listOf("Later today"), viewModel.shownTitles())

    viewModel.selectDistance(500)
    viewModel.selectDistance(null)
    runPending()
    assertEquals(1, location.requestCount)
    assertEquals(listOf("Later today", "Flon apéro"), viewModel.shownTitles())
  }

  @Test
  fun withoutThePermission_theLocationIsOff_andNoDistanceCanBePicked() {
    location.permissionGranted = false
    val viewModel = nearAndFarViewModel()

    viewModel.selectDistance(1_000)
    runPending()

    assertEquals(EventsLocationState.Off, viewModel.location())
    assertEquals(null, viewModel.uiState.value.selection.maxDistanceMeters)
    assertEquals(0, location.requestCount)
  }

  @Test
  fun noFix_turnsTheLocationOff_andDropsTheDistance() {
    location.result = LocationResult.Unavailable
    val savedState = SavedStateHandle()
    val viewModel = nearAndFarViewModel(savedState)

    viewModel.selectDistance(1_000)
    runPending()

    assertEquals(EventsLocationState.Off, viewModel.location())
    assertEquals(EventSelection(), viewModel.uiState.value.selection)
    assertEquals(null, savedState.get<Int>("events_distance"))
    assertEquals(listOf("Later today", "Flon apéro"), viewModel.shownTitles())
  }

  @Test
  fun aFailingLocationRead_turnsTheLocationOff() {
    val failing =
        object : LocationService {
          override fun hasPermission() = true

          override fun shouldRequestPermission() = false

          override fun markPermissionRequested() = Unit

          override fun wasPermissionDenied() = false

          override fun recordPermissionResult(granted: Boolean?, showRationale: Boolean) = Unit

          override suspend fun currentLocation(): LocationResult =
              throw IllegalStateException("No provider")

          override suspend fun currentPreciseLocation() = error("Unexpected precise location read")
        }
    repository.seed(laterToday, inTown)
    val viewModel =
        EventsViewModel(
            repository,
            network,
            failing,
            clock,
            SavedStateHandle(),
            FakeAssociationNames(),
        )
    runPending()

    viewModel.selectDistance(1_000)
    runPending()

    assertEquals(EventsLocationState.Off, viewModel.location())
    assertEquals(null, viewModel.uiState.value.selection.maxDistanceMeters)
  }

  @Test
  fun pickingAnyDistanceWhileLocating_cancelsTheRead() {
    location.result = LocationResult.Available(rolex)
    val viewModel = nearAndFarViewModel()

    viewModel.selectDistance(1_000)
    viewModel.selectDistance(null)
    runPending()

    assertEquals(EventsLocationState.NotRead, viewModel.location())
    assertEquals(0, location.requestCount)
  }

  @Test
  fun aDistance_survivesTheViewModelBeingRecreated_andReadsTheLocationAgain() {
    location.result = LocationResult.Available(rolex)
    val savedState = SavedStateHandle()
    nearAndFarViewModel(savedState).selectDistance(1_000)
    runPending()

    val second = createViewModel(savedState)
    runPending()

    assertEquals(1_000, second.uiState.value.selection.maxDistanceMeters)
    assertEquals(EventsLocationState.Available(rolex), second.location())
    assertEquals(listOf("Later today"), second.shownTitles())
    assertEquals(2, location.requestCount)
  }

  // ---- Turn on ----

  @Test
  fun turnOn_withThePermission_readsTheLocationAgain() {
    location.result = LocationResult.Unavailable
    val viewModel = nearAndFarViewModel()
    viewModel.selectDistance(1_000)
    runPending()
    assertEquals(EventsLocationState.Off, viewModel.location())

    location.result = LocationResult.Available(rolex)
    val action = viewModel.turnOnLocation(showRationale = false)
    runPending()

    assertEquals(LocationAction.NONE, action)
    assertEquals(EventsLocationState.Available(rolex), viewModel.location())
    assertEquals(2, location.requestCount)
  }

  @Test
  fun turnOn_withoutThePermission_asksForIt_theFirstTime() {
    location.permissionGranted = false
    val viewModel = nearAndFarViewModel()

    assertEquals(LocationAction.REQUEST_PERMISSION, viewModel.turnOnLocation(showRationale = false))
    assertTrue(location.permissionRequested)
  }

  @Test
  fun turnOn_afterARefusal_asksAgainOnlyIfAndroidStillCan() {
    location.permissionGranted = false
    location.markPermissionRequested()
    location.recordPermissionResult(false, showRationale = true)
    val viewModel = nearAndFarViewModel()

    assertEquals(LocationAction.REQUEST_PERMISSION, viewModel.turnOnLocation(showRationale = true))
    assertEquals(LocationAction.OPEN_SETTINGS, viewModel.turnOnLocation(showRationale = false))
    assertEquals(0, location.requestCount)
  }

  @Test
  fun aGrantedPermission_turnsTheDistanceFiltersBackOn_withoutReadingYet() {
    location.permissionGranted = false
    val viewModel = nearAndFarViewModel()
    viewModel.onPermissionResult(
        granted = location.permissionGranted,
        showRationale = !location.permissionGranted,
    )
    assertEquals(EventsLocationState.Off, viewModel.location())

    location.permissionGranted = true
    viewModel.onPermissionResult(
        granted = location.permissionGranted,
        showRationale = !location.permissionGranted,
    )

    assertEquals(EventsLocationState.NotRead, viewModel.location())
    assertEquals(0, location.requestCount)
  }

  @Test
  fun anExistingPlatformRefusal_isRememberedWithoutEarlierLocalHistory() {
    location.permissionGranted = false
    val viewModel = nearAndFarViewModel()
    assertEquals(LocationAction.REQUEST_PERMISSION, viewModel.turnOnLocation(showRationale = true))
    viewModel.onPermissionResult(granted = false, showRationale = false)
    assertEquals(LocationAction.OPEN_SETTINGS, viewModel.turnOnLocation(showRationale = false))
  }

  @Test
  fun settingsGrantClearsAnEarlierRefusalBeforeRevocation() {
    location.permissionGranted = false
    location.recordPermissionResult(false, showRationale = true)
    val viewModel = nearAndFarViewModel()
    location.permissionGranted = true
    viewModel.onResume()
    location.permissionGranted = false
    viewModel.onResume()
    assertEquals(LocationAction.REQUEST_PERMISSION, viewModel.turnOnLocation(showRationale = false))
  }

  @Test
  fun aPermissionRevokedWhileAway_turnsTheLocationOff_andDropsTheDistance() {
    location.result = LocationResult.Available(rolex)
    val viewModel = nearAndFarViewModel()
    viewModel.selectDistance(1_000)
    runPending()

    location.permissionGranted = false
    viewModel.onResume()

    assertEquals(EventsLocationState.Off, viewModel.location())
    assertEquals(null, viewModel.uiState.value.selection.maxDistanceMeters)
    assertEquals(listOf("Later today", "Flon apéro"), viewModel.shownTitles())
  }

  @Test
  fun resumingWithNothingChanged_keepsTheLocation() {
    location.result = LocationResult.Available(rolex)
    val viewModel = nearAndFarViewModel()
    viewModel.selectDistance(1_000)
    runPending()

    viewModel.onResume()

    assertEquals(EventsLocationState.Available(rolex), viewModel.location())
    assertEquals(1, location.requestCount)
  }

  // ---- Foreground only ----

  @Test
  fun pausingWhileLocating_cancelsTheRead_andResumingReadsAgain() {
    location.result = LocationResult.Available(rolex)
    val viewModel = nearAndFarViewModel()
    viewModel.selectDistance(2_000)

    viewModel.onPause()
    runPending()

    assertEquals(EventsLocationState.NotRead, viewModel.location())
    assertEquals(2_000, viewModel.uiState.value.selection.maxDistanceMeters)
    assertEquals(0, location.requestCount)

    viewModel.onResume()
    runPending()

    assertEquals(EventsLocationState.Available(rolex), viewModel.location())
    assertEquals(listOf("Later today"), viewModel.shownTitles())
    assertEquals(1, location.requestCount)
  }

  @Test
  fun pausingOnceTheLocationIsRead_keepsIt() {
    location.result = LocationResult.Available(rolex)
    val viewModel = nearAndFarViewModel()
    viewModel.selectDistance(2_000)
    runPending()

    viewModel.onPause()
    viewModel.onResume()
    runPending()

    assertEquals(EventsLocationState.Available(rolex), viewModel.location())
    assertEquals(1, location.requestCount)
  }
}
