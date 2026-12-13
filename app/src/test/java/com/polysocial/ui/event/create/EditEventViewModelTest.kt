// Contributors: Claude (wrote these tests of Edit event, #131; the repository's errors, #131
// review; the organizer's repositories, #134).
// Contributors: Claude (Opus 5.5, Anthropic) (the co-organizer repositories, #370).
// Contributors: Claude (Opus 5.5, Anthropic) (the warning for a capacity below the number going,
// #407).
// Contributors: Claude (Sonnet 5.5, Anthropic) (an edit keeps the event's sections, #369).
package com.polysocial.ui.event.create

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.EventValidationError
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.UpdateEventResult
import com.polysocial.model.event.withCreator
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** [CreateEventViewModel] editing an existing event (#131), against a [FakeEventRepository]. */
class EditEventViewModelTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val repository = FakeEventRepository(currentUid = "organizer", now = FORM_NOW)

  /** The event being edited: [completeForm]'s, organized by the signed-in user. */
  private val stored =
      completeForm()
          .toEvent(ZURICH)!!
          .withCreator("organizer", isVerifiedAssociation = false)
          .copy(id = "event-1")

  private fun editing(id: String = "event-1") =
      CreateEventViewModel(
          repository,
          Clock.fixed(FORM_NOW, ZURICH),
          SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to id)),
          FakeAuthRepository(),
          FakeUserProfileRepository(),
          FakeAssociationRepository(),
          FakeRegistrationRepository(),
          FakePublicProfileRepository(),
      )

  private fun runPending() = mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle()

  private fun CreateEventViewModel.state() = uiState.value

  @Test
  fun theForm_isFilledInWithTheEventOnceItIsRead() {
    repository.seed(stored)
    val viewModel = editing()

    assertEquals(CreateEventStatus.Loading, viewModel.state().status)
    assertTrue(viewModel.state().isEditing)
    // Nothing can be changed or sent before the form is filled in.
    viewModel.onTitleChange("Too early")
    viewModel.onSubmit()
    runPending()

    assertEquals(completeForm(), viewModel.state().form)
    assertEquals(CreateEventStatus.Editing, viewModel.state().status)
    assertTrue(viewModel.state().visibleErrors.isEmpty())
    assertTrue(viewModel.state().canSubmit)
    assertTrue(repository.updateRequests.isEmpty())
  }

  @Test
  fun anEventThatCannotBeRead_isUnavailable() {
    // Deleted (or not allowed), then offline and never read.
    assertEquals(
        CreateEventStatus.Unavailable,
        editing("missing").also { runPending() }.state().status,
    )

    repository.readFromCache = true
    assertEquals(CreateEventStatus.Unavailable, editing().also { runPending() }.state().status)
  }

  @Test
  fun saving_sendsTheChangesToTheEventAndIsSaved() {
    repository.seed(stored)
    val viewModel = editing()
    runPending()

    viewModel.onTitleChange("Exam review")
    viewModel.onSubmit()
    assertEquals(CreateEventStatus.Saving, viewModel.state().status)
    runPending()

    assertEquals(CreateEventStatus.Saved, viewModel.state().status)
    // Once saved, the form is closing: nothing changes or is sent again.
    viewModel.onTitleChange("Too late")
    viewModel.onSubmit()
    runPending()
    assertEquals("Exam review", viewModel.state().form.title)
    assertEquals("event-1", repository.updateRequests.single().id)
    assertEquals("Exam review", repository.events.single().title)
    assertEquals(stored.startTime, repository.events.single().startTime)
  }

  @Test
  fun savingAnUnrelatedChange_keepsTheSectionsOfAPublicEvent() {
    val restricted = stored.copy(isPrivate = false, allowedSections = listOf("IN", "SC"))
    repository.seed(restricted)
    val viewModel = editing()
    runPending()

    viewModel.onTitleChange("Exam review")
    viewModel.onSubmit()
    runPending()

    assertEquals(CreateEventStatus.Saved, viewModel.state().status)
    assertEquals(false, repository.sectionsEditedRequests.single())
    // The repository preserves the stored sections when nothing was explicitly picked.
    assertEquals(listOf("IN", "SC"), repository.events.single().allowedSections)
  }

  @Test
  fun savingAnExplicitSectionChange_writesTheNewAudience() {
    val restricted = stored.copy(isPrivate = false, allowedSections = listOf("IN"))
    repository.seed(restricted)
    val viewModel = editing()
    runPending()

    viewModel.onSectionToggle("MA")
    viewModel.onSubmit()
    runPending()

    assertEquals(CreateEventStatus.Saved, viewModel.state().status)
    assertEquals(true, repository.sectionsEditedRequests.single())
    assertEquals(listOf("IN", "MA"), repository.events.single().allowedSections)
  }

  @Test
  fun revertedSectionToggles_keepTheSectionsStoredByACoOrganizer() {
    // The event is visible to every section when the form opens; a co-organizer narrows it to IN
    // meanwhile. The organizer toggles IN on and off (ending back at the empty selection) and
    // saves an unrelated title change; the stored IN restriction must stay.
    val openToAll = stored.copy(isPrivate = false, allowedSections = emptyList())
    repository.seed(openToAll)
    val viewModel = editing()
    runPending()
    // The co-organizer's narrowing happens meanwhile, directly in the repository.
    repository.events[0] = openToAll.copy(allowedSections = listOf("IN"))

    viewModel.onSectionToggle("IN")
    viewModel.onSectionToggle("IN")
    viewModel.onTitleChange("Exam review")
    viewModel.onSubmit()
    runPending()

    assertEquals(CreateEventStatus.Saved, viewModel.state().status)
    assertEquals(false, repository.sectionsEditedRequests.single())
    // The repository preserves the co-organizer's IN restriction on an unrelated edit.
    assertEquals(listOf("IN"), repository.events.single().allowedSections)
  }

  @Test
  fun aCapacityBelowTheNumberGoing_warns_andStillSaves() {
    repository.seed(stored.copy(capacity = 20, attendeeCount = 12))
    val viewModel = editing()
    runPending()
    assertNull(viewModel.state().capacityWarning)

    viewModel.onCapacityChange("8")
    assertEquals(CapacityWarning(going = 12, capacity = 8), viewModel.state().capacityWarning)
    // A warning, not an error.
    assertTrue(viewModel.state().visibleErrors.isEmpty())
    assertTrue(viewModel.state().canSubmit)

    viewModel.onSubmit()
    runPending()

    assertEquals(CreateEventStatus.Saved, viewModel.state().status)
    assertEquals(8, repository.events.single().capacity)
    assertEquals(12, repository.events.single().attendeeCount)
  }

  @Test
  fun anEventAlreadyOverItsCapacity_warnsAsSoonAsItOpens() {
    repository.seed(stored.copy(capacity = 8, attendeeCount = 12))

    val viewModel = editing().also { runPending() }

    assertEquals(CapacityWarning(going = 12, capacity = 8), viewModel.state().capacityWarning)
  }

  @Test
  fun theWarningGoes_withEnoughPlaces_noLimit_orAnInvalidCapacity() {
    repository.seed(stored.copy(capacity = 8, attendeeCount = 12))
    val viewModel = editing().also { runPending() }

    viewModel.onCapacityChange("12")
    assertNull(viewModel.state().capacityWarning)

    viewModel.onCapacityChange("")
    assertNull(viewModel.state().capacityWarning)

    // Only "Enter at least 2 people" then, not both messages.
    viewModel.onCapacityChange("1")
    assertNull(viewModel.state().capacityWarning)
    assertEquals(setOf(CreateEventFormError.CAPACITY_TOO_SMALL), viewModel.state().visibleErrors)
  }

  @Test
  fun anEventNobodyIsGoingTo_neverWarns() {
    repository.seed(stored.copy(capacity = 20, attendeeCount = 0))
    val viewModel = editing().also { runPending() }

    viewModel.onCapacityChange("2")

    assertNull(viewModel.state().capacityWarning)
  }

  @Test
  fun anEventThatHasStarted_canBeEditedButNotMovedIntoThePast() {
    // Wednesday 7 October, 11:00: an hour before FORM_NOW.
    val started =
        completeForm()
            .copy(date = LocalDate.of(2026, 10, 7), startTime = LocalTime.of(11, 0))
            .toEvent(ZURICH)!!
            .withCreator("organizer", isVerifiedAssociation = false)
            .copy(id = "event-1")
    repository.seed(started)
    val viewModel = editing()
    runPending()

    viewModel.onStartTimePick(LocalTime.of(10, 0))
    assertEquals(setOf(CreateEventFormError.START_IN_PAST), viewModel.state().visibleErrors)

    viewModel.onStartTimePick(LocalTime.of(11, 0))
    viewModel.onTitleChange("Study together, room CE 1")
    viewModel.onSubmit()
    runPending()

    assertEquals(CreateEventStatus.Saved, viewModel.state().status)
    assertEquals("Study together, room CE 1", repository.events.single().title)
  }

  @Test
  fun savingOffline_keepsTheChangesAndOffersTryAgain() {
    repository.seed(stored)
    val viewModel = editing()
    runPending()
    repository.updateFailure = UpdateEventResult.NetworkError

    viewModel.onTitleChange("Exam review")
    viewModel.onSubmit()
    runPending()

    assertEquals(
        CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.OFFLINE),
        viewModel.state().status,
    )
    assertEquals("Exam review", viewModel.state().form.title)
    assertTrue(viewModel.state().canSubmit)
    assertEquals(stored, repository.events.single())
  }

  @Test
  fun aSaveTheRepositoryRefuses_isNeverReportedAsSaved() {
    repository.seed(stored)
    for (refusal in
        listOf(
            UpdateEventResult.NotOrganizer,
            UpdateEventResult.NotFound,
            UpdateEventResult.UnexpectedError,
        )) {
      val viewModel = editing()
      runPending()
      repository.updateFailure = refusal

      viewModel.onSubmit()
      runPending()

      assertEquals(
          "$refusal",
          CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.UNEXPECTED),
          viewModel.state().status,
      )
    }
  }

  @Test
  fun anUpdateTheRepositoryFindsInvalid_showsTheErrors() {
    repository.seed(stored)
    val viewModel = editing()
    runPending()
    repository.updateFailure = UpdateEventResult.Invalid(listOf(EventValidationError.START_IN_PAST))

    viewModel.onSubmit()
    runPending()

    // The form found nothing wrong, so only the repository's error explains the refusal.
    assertEquals(CreateEventStatus.Editing, viewModel.state().status)
    assertEquals(setOf(CreateEventFormError.START_IN_PAST), viewModel.state().visibleErrors)
    assertFalse(viewModel.state().canSubmit)
    assertEquals(stored, repository.events.single())

    // Changing the form hides it until the next save.
    viewModel.onTitleChange("Exam review")
    assertTrue(viewModel.state().visibleErrors.isEmpty())
    assertTrue(viewModel.state().canSubmit)
  }

  @Test
  fun hasUnsavedChanges_isFalseAfterLoad_tracksFieldAndOrganizerEdits_andClearsWhenReverted() {
    repository.seed(stored.copy(organizerIds = listOf("organizer", "co-org")))
    val viewModel = editing()
    runPending()

    assertFalse(viewModel.state().hasUnsavedChanges)

    viewModel.onTitleChange("Updated title")
    assertTrue(viewModel.state().hasUnsavedChanges)

    viewModel.onTitleChange(stored.title)
    assertFalse(viewModel.state().hasUnsavedChanges)

    viewModel.onRemoveOrganizer("co-org")
    assertTrue(viewModel.state().hasUnsavedChanges)
  }
}
