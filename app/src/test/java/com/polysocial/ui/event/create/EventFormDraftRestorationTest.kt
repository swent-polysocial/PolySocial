// Contributors: OpenAI Codex (tested saved-state recreation and its discard flag, #691).
package com.polysocial.ui.event.create

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationRepository
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.withCreator
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.FakeUserProfileRepository
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.time.Clock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EventFormDraftRestorationTest {
  @get:Rule val main = MainDispatcherRule()

  private val repository = FakeEventRepository(currentUid = "organizer", now = FORM_NOW)
  private val stored =
      completeForm()
          .toEvent(ZURICH)!!
          .withCreator("organizer", isVerifiedAssociation = false)
          .copy(id = "event-1")

  @Test
  fun creationRestoresEveryFieldWithoutSubmitting() {
    val handle = SavedStateHandle()
    val original = open(handle)
    val expected =
        completeForm()
            .copy(
                location = ROLEX.copy(address = "Route Cantonale", isNamed = false),
                capacityText = "17",
                isPrivate = false,
                allowedSections = setOf("IN", "SC"),
            )
    original.fill(expected)

    val restored = open(handle.recreated()).uiState.value

    assertEquals(expected, restored.form)
    assertEquals(CreateEventStatus.Editing, restored.status)
    assertTrue(restored.hasUnsavedChanges)
    assertTrue(repository.events.isEmpty())
  }

  @Test
  fun editReappliesOnlyChangedFieldsAndTheCoOrganizerRemoval() {
    val originalEvent = stored.copy(organizerIds = listOf("organizer", "other"))
    repository.seed(originalEvent)
    val handle = editHandle(originalEvent.id)
    open(handle).apply {
      onTitleChange("My unsaved title")
      onEndTimePick(null)
      onRemoveOrganizer("other")
    }
    val latest = originalEvent.copy(description = "Updated elsewhere", capacity = 30)
    repository.remove(originalEvent.id)
    repository.seed(latest)

    val restored = open(handle.recreated())
    val form = restored.uiState.value.form
    assertEquals(
        latest.toForm(ZURICH).copy(title = "My unsaved title", endTime = null),
        form,
    )
    assertEquals(
        listOf("organizer"),
        restored.uiState.value.coOrganizers!!.organizers.map { it.uid },
    )
    assertTrue(restored.uiState.value.hasUnsavedChanges)
    assertTrue(repository.updateRequests.isEmpty())

    restored.onSubmit()
    runPending()
    val saved = repository.events.single()
    assertEquals(form.title, saved.title)
    assertEquals(latest.description, saved.description)
    assertEquals(latest.capacity, saved.capacity)
    assertEquals(listOf("organizer"), saved.organizerIds)
  }

  @Test
  fun restoredEditUsesServerFieldsEvenWhenCacheAnswersFirst() {
    repository.seed(stored)
    val handle = editHandle(stored.id)
    open(handle).onTitleChange("My unsaved title")
    repository.readFromCache = true
    val restored = open(handle.recreated(), wait = false)
    main.dispatcher.scheduler.runCurrent()

    assertEquals(CreateEventStatus.Loading, restored.uiState.value.status)
    repository.readFromCache = false
    repository.remove(stored.id)
    repository.seed(stored.copy(description = "Updated elsewhere"))
    runPending()

    assertEquals("My unsaved title", restored.uiState.value.form.title)
    assertEquals("Updated elsewhere", restored.uiState.value.form.description)
  }

  @Test
  fun restoredEditFallsBackToCacheWhenTheServerDoesNotAnswer() {
    repository.seed(stored)
    val handle = editHandle(stored.id)
    open(handle).onTitleChange("My unsaved title")
    repository.readFromCache = true

    assertEquals("My unsaved title", open(handle.recreated()).uiState.value.form.title)
    assertTrue(repository.updateRequests.isEmpty())
  }

  @Test
  fun savingARestoredCachedEditKeepsChangesMadeBeforeReconnect() {
    repository.seed(stored)
    val handle = editHandle(stored.id)
    open(handle).onTitleChange("My unsaved title")
    repository.readFromCache = true
    val restored = open(handle.recreated())
    assertEquals(stored.description, restored.uiState.value.form.description)

    repository.readFromCache = false
    repository.remove(stored.id)
    repository.seed(stored.copy(description = "Updated elsewhere"))
    restored.onSubmit()
    runPending()

    assertEquals(CreateEventStatus.Saved, restored.uiState.value.status)
    assertEquals("My unsaved title", repository.events.single().title)
    assertEquals("Updated elsewhere", repository.events.single().description)
  }

  @Test
  fun anotherAccountDoesNotSeeTheDraft() {
    val handle = SavedStateHandle()
    open(handle).onTitleChange("My unsaved title")
    val recreated = handle.recreated()

    assertEquals(CreateEventForm(), open(recreated, uid = "another").uiState.value.form)
    assertEquals(CreateEventForm(), open(recreated).uiState.value.form)
  }

  @Test
  fun anotherEventDoesNotInheritTheEdits() {
    val otherEvent = stored.copy(id = "event-2", title = "Second event")
    repository.seed(stored, otherEvent)
    val handle = editHandle(stored.id)
    open(handle).onTitleChange("My unsaved title")
    val otherHandle = handle.recreated()
    otherHandle[EventDetailViewModel.EVENT_ID_ARG] = otherEvent.id

    assertEquals(otherEvent.toForm(ZURICH), open(otherHandle).uiState.value.form)
  }

  @Test
  fun discardingRemovesTheDraft() {
    val handle = SavedStateHandle()
    open(handle).apply {
      onTitleChange("My unsaved title")
      discardDraft()
    }

    assertEquals(CreateEventForm(), open(handle.recreated()).uiState.value.form)
  }

  @Test
  fun successfulSaveDoesNotRestoreTheDraftOrRepeatTheWrite() {
    val handle = SavedStateHandle()
    open(handle).apply {
      fill(completeForm())
      onSubmit()
    }
    runPending()

    assertEquals(CreateEventForm(), open(handle.recreated()).uiState.value.form)
    assertEquals(1, repository.events.size)
  }

  private fun editHandle(id: String) =
      SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to id))

  private fun open(handle: SavedStateHandle, uid: String = "organizer", wait: Boolean = true) =
      CreateEventViewModel(
              repository,
              Clock.fixed(FORM_NOW, ZURICH),
              handle,
              FakeAuthRepository(AuthUser(uid, "$uid@epfl.ch", true)),
              FakeUserProfileRepository(),
              FakeAssociationRepository(),
              FakeRegistrationRepository(),
              FakePublicProfileRepository(),
          )
          .also { if (wait) runPending() }

  private fun runPending() = main.dispatcher.scheduler.advanceUntilIdle()

  private fun CreateEventViewModel.fill(form: CreateEventForm) {
    onTitleChange(form.title)
    onDescriptionChange(form.description)
    onCategorySelect(form.category!!)
    onDatePick(form.date!!)
    onStartTimePick(form.startTime!!)
    onEndTimePick(form.endTime)
    onLocationPick(form.location!!)
    onCapacityChange(form.capacityText)
    onVisibilityChange(form.isPrivate)
    form.allowedSections.forEach(::onSectionToggle)
  }

  /** Round-trip the entries to check that no in-memory form object is needed for restoration. */
  private fun SavedStateHandle.recreated(): SavedStateHandle {
    val buffer = ByteArrayOutputStream()
    ObjectOutputStream(buffer).use { stream ->
      stream.writeObject(HashMap(keys().associateWith { get<Any?>(it) }))
    }
    val restored =
        ObjectInputStream(ByteArrayInputStream(buffer.toByteArray())).use {
          it.readObject() as Map<*, *>
        }
    return SavedStateHandle(restored.entries.associate { (key, value) -> key as String to value })
  }
}
