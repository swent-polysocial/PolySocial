// Contributors: Claude (wrote these tests; the location picker's selection, #111; saving the
// place name, #112); Mohamed Khellaf (reviewed). Claude (the ViewModel's navigation arguments,
// #131; the repository's errors, #131 review; the organizer's repositories, #134).
// Contributors: Claude (Opus 5.5, Anthropic) (the co-organizer repositories, #370).
package com.polysocial.ui.event.create

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.CreateEventResult
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.MAX_DESCRIPTION_LENGTH
import com.polysocial.model.geocoding.FakeGeocodingService
import com.polysocial.model.geocoding.Place
import com.polysocial.model.geocoding.ReverseGeocodeResult
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CreateEventViewModelTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val repository = FakeEventRepository(now = FORM_NOW)
  // Lazy, so it's created after mainDispatcherRule has set the test dispatcher: the ViewModel
  // starts reading its organizer when it is created (#134).
  private val viewModel by lazy {
    CreateEventViewModel(
        repository,
        Clock.fixed(FORM_NOW, ZURICH),
        SavedStateHandle(),
        FakeAuthRepository(),
        FakeUserProfileRepository(),
        FakeAssociationRepository(),
        FakeRegistrationRepository(),
        FakePublicProfileRepository(),
    )
  }

  private fun state() = viewModel.uiState.value

  private fun fillCompleteForm() {
    val form = completeForm()
    viewModel.onTitleChange(form.title)
    viewModel.onDescriptionChange(form.description)
    viewModel.onCategorySelect(form.category!!)
    viewModel.onDatePick(form.date!!)
    viewModel.onStartTimePick(form.startTime!!)
    viewModel.onEndTimePick(form.endTime)
    viewModel.onLocationPick(form.location!!)
    viewModel.onCapacityChange(form.capacityText)
  }

  @Test
  fun initialState_isAnEmptyPrivateFormWithNoCategoryAndNoErrors() {
    assertEquals(CreateEventForm(), state().form)
    assertEquals(LocalDate.of(2026, 10, 7), state().today)
    assertTrue(state().visibleErrors.isEmpty())
    assertTrue(state().canSubmit)
    assertEquals(CreateEventStatus.Editing, state().status)
  }

  @Test
  fun anError_showsOnlyOnceItsFieldWasChanged() {
    viewModel.onTitleChange("x")
    viewModel.onTitleChange("")

    assertEquals(setOf(CreateEventFormError.MISSING_TITLE), state().visibleErrors)
  }

  @Test
  fun aPastStartTime_showsItsErrorBeforeTheRestOfTheFormIsFilled() {
    viewModel.onDatePick(LocalDate.of(2026, 10, 7))
    viewModel.onStartTimePick(LocalTime.of(10, 0))

    assertEquals(setOf(CreateEventFormError.START_IN_PAST), state().visibleErrors)
  }

  @Test
  fun submittingAnIncompleteForm_showsEveryErrorAndSendsNothing() = runTest {
    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals(
        setOf(
            CreateEventFormError.MISSING_TITLE,
            CreateEventFormError.MISSING_CATEGORY,
            CreateEventFormError.MISSING_DATE,
            CreateEventFormError.MISSING_LOCATION,
        ),
        state().visibleErrors,
    )
    assertFalse(state().canSubmit)
    assertTrue(repository.events.isEmpty())
  }

  @Test
  fun fixingTheErrors_enablesSubmitAgain() {
    viewModel.onSubmit()
    fillCompleteForm()

    assertTrue(state().visibleErrors.isEmpty())
    assertTrue(state().canSubmit)
  }

  @Test
  fun submittingACompleteForm_createsTheMappedEventAndShowsTheConfirmation() = runTest {
    fillCompleteForm()
    viewModel.onCategorySelect(EventCategory.PARTY)
    viewModel.onVisibilityChange(false)

    viewModel.onSubmit()
    assertEquals(CreateEventStatus.Saving, state().status)
    assertFalse(state().canSubmit)
    advanceUntilIdle()

    val saved = repository.events.single()
    assertEquals("Study together", saved.title)
    assertEquals("Exercise sheet 4", saved.description)
    assertEquals(EventCategory.PARTY, saved.category)
    assertEquals(ROLEX.coordinates, saved.location)
    assertEquals(Instant.parse("2026-10-10T12:00:00Z"), saved.startTime)
    assertEquals(Instant.parse("2026-10-10T14:00:00Z"), saved.endTime)
    assertEquals(8, saved.capacity)
    assertFalse(saved.isPrivate)
    assertEquals(
        CreateEventStatus.Created("event-1", "Study together", isPrivate = false),
        state().status,
    )
  }

  @Test
  fun descriptionAndCapacityErrors_showOnceThoseFieldsChange() {
    viewModel.onDescriptionChange("a".repeat(MAX_DESCRIPTION_LENGTH + 1))
    viewModel.onCapacityChange("1")

    assertEquals(
        setOf(CreateEventFormError.DESCRIPTION_TOO_LONG, CreateEventFormError.CAPACITY_TOO_SMALL),
        state().visibleErrors,
    )
  }

  @Test
  fun aSecondSubmitWhileSaving_isIgnored() = runTest {
    fillCompleteForm()

    viewModel.onSubmit()
    viewModel.onSubmit()
    advanceUntilIdle()
    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals(1, repository.events.size)
  }

  @Test
  fun editsAreIgnoredWhileSaving() = runTest {
    fillCompleteForm()
    viewModel.onSubmit()

    viewModel.onTitleChange("Changed")
    advanceUntilIdle()

    assertEquals("Study together", repository.events.single().title)
  }

  @Test
  fun offline_keepsTheFormAndLetsTheOrganizerTryAgain() = runTest {
    fillCompleteForm()
    repository.failure = CreateEventResult.NetworkError

    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals(
        CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.OFFLINE),
        state().status,
    )
    assertEquals(completeForm(), state().form)
    assertTrue(state().canSubmit)

    repository.failure = null
    viewModel.onSubmit()
    advanceUntilIdle()

    assertTrue(state().status is CreateEventStatus.Created)
  }

  @Test
  fun otherFailures_showTheUnexpectedError() = runTest {
    fillCompleteForm()
    repository.failure = CreateEventResult.UnexpectedError

    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals(
        CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.UNEXPECTED),
        state().status,
    )
  }

  @Test
  fun editingAfterAFailure_goesBackToEditing() = runTest {
    fillCompleteForm()
    repository.failure = CreateEventResult.NetworkError
    viewModel.onSubmit()
    advanceUntilIdle()

    viewModel.onTitleChange("New title")

    assertEquals(CreateEventStatus.Editing, state().status)
  }

  @Test
  fun aRejectionFromTheRepository_returnsToTheForm() = runTest {
    fillCompleteForm()
    repository.now = Instant.parse("2026-10-11T00:00:00Z")

    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals(CreateEventStatus.Editing, state().status)
    assertEquals(setOf(CreateEventFormError.START_IN_PAST), state().visibleErrors)
    assertTrue(repository.events.isEmpty())
  }

  @Test
  fun anEndBeforeTheStart_isSavedOnTheNextDay() = runTest {
    fillCompleteForm()
    viewModel.onStartTimePick(LocalTime.of(22, 0))
    viewModel.onEndTimePick(LocalTime.of(2, 0))

    assertTrue(state().form.endsNextDay)
    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals(Instant.parse("2026-10-11T00:00:00Z"), repository.events.single().endTime)
  }

  @Test
  fun aPickedPlace_keepsItsAddress() {
    val place = PickedLocation(Coordinates(46.52, 6.57), "Rolex Learning Center", "1015 Lausanne")

    viewModel.onLocationPick(place)

    assertEquals(place, state().form.location)
  }

  @Test
  fun confirmingThePicker_returnsThePinsCoordinatesToTheForm() = runTest {
    val pin = Coordinates(46.5100, 6.6000)
    val geocoding =
        FakeGeocodingService(
            reverseResult = ReverseGeocodeResult.Found(Place("Some street", "1003 Lausanne", pin))
        )
    val picker = LocationPickerViewModel(geocoding, FakeLocationService())
    picker.open(null)
    picker.onPinMove(pin)
    advanceUntilIdle()

    viewModel.onLocationPick(picker.selection("Dropped pin"))

    assertEquals(PickedLocation(pin, "Some street", "1003 Lausanne"), state().form.location)
    assertTrue(CreateEventFormError.MISSING_LOCATION !in state().form.errors(FORM_NOW, ZURICH))
  }

  @Test
  fun submitting_savesThePickedPlaceName() = runTest {
    fillCompleteForm()
    viewModel.onLocationPick(PickedLocation(ROLEX.coordinates, " Satellite, EPFL "))

    viewModel.onSubmit()
    advanceUntilIdle()

    assertEquals("Satellite, EPFL", repository.events.single().locationName)
  }

  @Test
  fun hasUnsavedChanges_tracksFormEditsAndRevertingToBlank() {
    assertFalse(state().hasUnsavedChanges)

    viewModel.onTitleChange("Study night")
    assertTrue(state().hasUnsavedChanges)

    viewModel.onTitleChange("")
    assertFalse(state().hasUnsavedChanges)

    viewModel.onVisibilityChange(isPrivate = false)
    assertTrue(state().hasUnsavedChanges)

    viewModel.onVisibilityChange(isPrivate = true)
    assertFalse(state().hasUnsavedChanges)
  }
}
