// Contributors: Claude (drafted the Create Event ViewModel); Mohamed Khellaf (reviewed). Claude
// (editing an event, #131; the repository's errors, #131 review; the organizer row, #134).
// Contributors: Claude (Opus 5.5, Anthropic) (refused organizer changes; Edit event's organizers
// and the "Add a co-organizer" sheet, #370).
// Contributors: Claude (Opus 5.5, Anthropic) (Edit event's own organizer and the organizer read's
// timeout, #249 in #371).
// Contributors: Claude (Opus 5.5, Anthropic) (the warning for a capacity below the number going,
// #407).
// Contributors: Claude (Opus 5.5, Anthropic) (refused organizer changes explained, from #483's
// frames, #443).
// Contributors: Claude (Sonnet 5.5, Anthropic) (picking the sections an event is open to, #369).
// Contributors: Gemini 4 Neon (high; track unsaved edits for discard confirmation, #647, under
// Lucas Pinto Ricardo's supervision and approval).
// Contributors: OpenAI Codex (restored account-scoped event drafts after process recreation, #691).
package com.polysocial.ui.event.create

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.association.AssociationRepository
import com.polysocial.model.association.AssociationResult
import com.polysocial.model.auth.AuthRepository
import com.polysocial.model.event.CreateEventResult
import com.polysocial.model.event.Event
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.EventRepository
import com.polysocial.model.event.EventResult
import com.polysocial.model.event.EventValidationError
import com.polysocial.model.event.OrganizerChanges
import com.polysocial.model.event.OrganizerError
import com.polysocial.model.event.UpdateEventResult
import com.polysocial.model.registration.AttendeesResult
import com.polysocial.model.registration.RegistrationRepository
import com.polysocial.model.user.ProfileResult
import com.polysocial.model.user.PublicProfile
import com.polysocial.model.user.PublicProfileRepository
import com.polysocial.model.user.PublicProfileResult
import com.polysocial.model.user.PublicProfilesResult
import com.polysocial.model.user.SECTIONS
import com.polysocial.model.user.UserProfileRepository
import com.polysocial.ui.event.detail.EventDetailViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where the Create Event screen (or Edit event, see [CreateEventUiState.isEditing]) is in its flow.
 */
sealed interface CreateEventStatus {
  /** Edit event only: the event to edit is being read, to fill in the form. */
  data object Loading : CreateEventStatus

  data object Editing : CreateEventStatus

  data object Saving : CreateEventStatus

  /** The event was saved; the screen shows the "Event created" confirmation. */
  data class Created(val eventId: String, val title: String, val isPrivate: Boolean) :
      CreateEventStatus

  /** Edit event only: the changes were saved, so the screen closes on the updated event. */
  data object Saved : CreateEventStatus

  /**
   * Edit event only: the event can't be read (deleted, not allowed, or offline and never loaded),
   * so the screen closes and the event detail below it shows why.
   */
  data object Unavailable : CreateEventStatus

  /** Saving failed. The form keeps its input and the button becomes "Try again". */
  data class Failed(val reason: Reason) : CreateEventStatus {
    enum class Reason {
      OFFLINE,
      UNEXPECTED,
    }
  }

  /**
   * Edit event only (#443, Figma's #483 frames): the repository refused the organizer changes. The
   * block is back to the organizers as stored now, the other edits are kept, and the button stays
   * "Save changes", since saving again can succeed.
   */
  data class OrganizersRefused(val reason: Reason) : CreateEventStatus {
    enum class Reason {
      /** A student added isn't going to the event any more ([OrganizerError.NOT_REGISTERED]). */
      NOT_GOING,

      /**
       * Another organizer changed the organizers meanwhile, so the changes no longer fit
       * ([OrganizerError.TOO_MANY_ORGANIZERS]).
       */
      CHANGED,
    }
  }
}

/**
 * Who the form says organizes the event, shown at its top (#134). It is read once when the screen
 * opens, so it starts as [Loading].
 */
sealed interface Organizer {
  /** The account is still being read: the row stays empty, so no wrong organizer flashes. */
  data object Loading : Organizer

  /**
   * "Organized by you": a student, an association an admin hasn't verified yet, nobody signed in,
   * or an account whose profile or association can't be read (offline, missing), or not within
   * [CreateEventViewModel.ORGANIZER_TIMEOUT] (#249): the form works the same.
   */
  data object You : Organizer

  /** A verified association, which publishes under its [name] with the Verified badge. */
  data class Association(val name: String) : Organizer

  /**
   * Edit event, for a co-organizer: the student who created the event, by their public [name]
   * ("Organized by Léa Martin", #249), since the event is theirs, not the signed-in account's.
   */
  data class Student(val name: String) : Organizer
}

/**
 * Edit event's warning (#407, Figma's #406 frame): the [capacity] entered is below the [going]
 * students the event had when the form opened. It doesn't stop the save: nobody is removed, and the
 * event stays full until enough of them cancel.
 */
data class CapacityWarning(val going: Int, val capacity: Int)

/**
 * Everything the Create Event screen shows.
 *
 * @property visibleErrors the errors to show now: those of the fields the organizer has changed, or
 *   all of them after a submit attempt, plus those the repository refused the event for.
 * @property canSubmit whether the Create button is enabled. It is disabled while saving, and after
 *   a submit attempt until the errors it revealed are fixed.
 * @property today the first date the date picker offers.
 * @property isEditing true for Edit event, which saves changes to an existing event instead of
 *   creating one.
 * @property organizer who the form says organizes the event.
 * @property coOrganizers Edit event's organizers block (#370), or null when the form has none:
 *   creating an event, or editing an association's, which keeps its single organizer.
 * @property capacityWarning Edit event only: shown while the capacity entered is valid and below
 *   the event's `attendeeCount` as read when the form opened ([capacityBelow]); null otherwise.
 * @property hasUnsavedChanges true while the form differs from its initial state or has pending
 *   organizer edits, so closing or pressing Back asks before discarding (#647).
 */
data class CreateEventUiState(
    val today: LocalDate,
    val isEditing: Boolean = false,
    val form: CreateEventForm = CreateEventForm(),
    val visibleErrors: Set<CreateEventFormError> = emptySet(),
    val canSubmit: Boolean = true,
    val status: CreateEventStatus = CreateEventStatus.Editing,
    val organizer: Organizer = Organizer.Loading,
    val coOrganizers: CoOrganizersUiState? = null,
    val capacityWarning: CapacityWarning? = null,
    val hasUnsavedChanges: Boolean = false,
)

/**
 * Holds the Create Event form, checks it as the organizer types, and creates the event through
 * [EventRepository].
 *
 * Errors appear next to a field once it has been changed, and all at once when the organizer taps
 * Create with problems left; nothing is sent in that case. Offline and other failures keep the form
 * so the organizer can try again.
 *
 * With an [EventDetailViewModel.EVENT_ID_ARG] navigation argument, it edits that event instead
 * (#131): it reads the event once ([CreateEventStatus.Loading]) to fill in the form, then saves the
 * changes with [EventRepository.updateEvent]. Edit event opens from the event detail, which has
 * already read the event, so the read normally answers at once from Firestore's cache. A start that
 * is already past is accepted while it is the stored one (see [errors]). A capacity below the
 * number going, as read then, is allowed with a warning
 * ([CreateEventUiState.capacityWarning], #407): the count isn't read again while the form is open.
 *
 * It also reads who organizes the event (#134): a verified association sees its name, from its
 * profile ([UserProfileRepository]) and its association ([AssociationRepository]); everyone else,
 * and an account whose profile or association can't be read, sees "Organized by you". Edit event
 * shows the event's own organizer instead: a co-organizer sees the student who created it (#249).
 * The form never waits for it, and a read that takes more than [ORGANIZER_TIMEOUT] gives "Organized
 * by you".
 *
 * Editing a student's event, it also manages its organizers (#370): the block lists them with their
 * public profiles ([PublicProfileRepository]), and the "Add a co-organizer" sheet offers the
 * students going ([RegistrationRepository.getAttendeeUids]). Adding and removing only change the
 * form: they are saved with the rest of the event, as [OrganizerChanges], by Save changes. An
 * organizer who removes themselves stops managing the event once it is saved, and Edit event closes
 * as after any save. If the save is refused because of the organizers (#443), the changes are
 * dropped and the organizers read again, so the next save can succeed
 * ([CreateEventStatus.OrganizersRefused]).
 *
 * @param clock gives the current time and time zone, so tests can fix them.
 * @param savedStateHandle holds navigation arguments and the account-scoped unsaved draft. Without
 *   an event ID, the form creates an event.
 * @param auth gives the signed-in account, whose organizer row is shown.
 * @param profiles reads that account's profile, to know whether it is a verified association.
 * @param associations reads a verified association's name.
 * @param registrations lists the students going, for the "Add a co-organizer" sheet.
 * @param publicProfiles reads the organizers' and those students' names, section and year.
 */
@HiltViewModel
class CreateEventViewModel
@Inject
constructor(
    private val repository: EventRepository,
    private val clock: Clock,
    private val savedStateHandle: SavedStateHandle,
    private val auth: AuthRepository,
    private val profiles: UserProfileRepository,
    private val associations: AssociationRepository,
    private val registrations: RegistrationRepository,
    private val publicProfiles: PublicProfileRepository,
) : ViewModel() {

  /** The ID of the event being edited, or null when creating one. */
  private val editedId: String? = savedStateHandle.get<String>(EventDetailViewModel.EVENT_ID_ARG)
  private val draftOwner = auth.currentUser()?.uid

  private val _uiState =
      MutableStateFlow(
          CreateEventUiState(
              today = LocalDate.now(clock),
              isEditing = editedId != null,
              status =
                  if (editedId != null) CreateEventStatus.Loading else CreateEventStatus.Editing,
          )
      )
  val uiState: StateFlow<CreateEventUiState> = _uiState.asStateFlow()

  private val changedFields = mutableSetOf<Field>()
  private var submitAttempted = false

  /**
   * The rules the repository refused the last save for, shown until the form changes. They can
   * differ from the form's own errors: the minute may have passed, or the stored start may have
   * changed since the screen opened.
   */
  private var refused: Set<CreateEventFormError> = emptySet()

  /** The event being edited, as read when the screen opened. */
  private var stored: Event? = null
  private var restoredEditBaseline: Event? = null

  /** The form as opened (blank for Create, loaded event for Edit), to detect unsaved edits. */
  private var initialForm: CreateEventForm = CreateEventForm()

  /** The organizers added and removed in the form, saved with the rest of the event. */
  private var organizerChanges = OrganizerChanges.NONE

  /**
   * The sections the form was loaded with, kept to tell an actual picker edit from a toggle the
   * organizer reverted (#524 review): an unrelated edit after a chip was toggled on and off keeps
   * the sections stored now (which a co-organizer may have narrowed meanwhile), while a selection
   * that truly differs from this one still lands. See [EventRepository.updateEvent] and
   * [Event.withOwnershipOf].
   */
  private var loadedSections: Set<String>? = null

  /** The public profiles read so far, of the organizers and of the students going, by UID. */
  private var knownProfiles: Map<String, PublicProfile> = emptyMap()

  private var profilesLoading = false
  private var sheet: AddCoOrganizerSheet? = null

  /** The read of the students going, cancelled when the sheet closes. */
  private var sheetJob: Job? = null

  init {
    val draft = EventFormDraft.restore(savedStateHandle, draftOwner, editedId)
    // Edit event shows the event's own organizer once the event is read (#249).
    if (editedId == null) {
      if (draft != null) publish(draft.applyTo(CreateEventForm()), CreateEventStatus.Editing)
      viewModelScope.launch { showOrganizer { readOrganizer() } }
    } else {
      viewModelScope.launch { load(editedId, draft) }
    }
  }

  /**
   * Shows the organizer [read] gives, or "Organized by you" if it hasn't answered within
   * [ORGANIZER_TIMEOUT]: a hanging read would otherwise leave the row empty until Firestore notices
   * it is offline (#249).
   */
  private suspend fun showOrganizer(read: suspend () -> Organizer) {
    val organizer = withTimeoutOrNull(ORGANIZER_TIMEOUT) { read() } ?: Organizer.You
    _uiState.update { it.copy(organizer = organizer) }
  }

  /**
   * The organizer row of the edited [event] (#249): its association, its creator by public name
   * when that is another student (the signed-in account co-organizes it), or "Organized by you".
   * Any failure gives [Organizer.You], as for a new event.
   */
  private suspend fun eventOrganizer(event: Event): Organizer {
    if (event.isAssociationEvent) {
      val name =
          (associations.getAssociation(event.createdBy) as? AssociationResult.Found)
              ?.association
              ?.name
      return if (name.isNullOrBlank()) Organizer.You else Organizer.Association(name)
    }
    if (event.createdBy == auth.currentUser()?.uid) return Organizer.You
    val name =
        (publicProfiles.getPublicProfile(event.createdBy) as? PublicProfileResult.Found)
            ?.profile
            ?.displayName
    return if (name.isNullOrBlank()) Organizer.You else Organizer.Student(name)
  }

  /**
   * The signed-in account's organizer row. Only a verified association's name is read, and any
   * failure gives [Organizer.You], since the repositories report failures as results.
   */
  private suspend fun readOrganizer(): Organizer {
    val uid = auth.currentUser()?.uid ?: return Organizer.You
    val profile = (profiles.getProfile(uid) as? ProfileResult.Found)?.profile
    if (profile?.isVerifiedAssociation != true) return Organizer.You
    val name = (associations.getAssociation(uid) as? AssociationResult.Found)?.association?.name
    return if (name.isNullOrBlank()) Organizer.You else Organizer.Association(name)
  }

  private suspend fun load(id: String, draft: EventFormDraft?) {
    val result = if (draft == null) repository.getEvent(id).first() else eventForRestoredDraft(id)
    when (result) {
      is EventResult.Found -> {
        stored = result.event
        loadedSections = result.event.allowedSections.toSet()
        val loadedForm = result.event.toForm(clock.zone)
        initialForm = loadedForm
        viewModelScope.launch { showOrganizer { eventOrganizer(result.event) } }
        profilesLoading = !result.event.isAssociationEvent
        val restored = draft?.takeIf { draftOwner == auth.currentUser()?.uid }
        if (restored != null) restoredEditBaseline = loadedForm.toEvent(clock.zone)
        organizerChanges = restored?.organizers ?: OrganizerChanges.NONE
        publish(restored?.applyTo(loadedForm) ?: loadedForm, CreateEventStatus.Editing)
        if (profilesLoading)
            readOrganizerProfiles(result.event.organizerIds + organizerChanges.added)
      }
      EventResult.NotFound,
      EventResult.NotCached -> _uiState.update { it.copy(status = CreateEventStatus.Unavailable) }
    }
  }

  /** Prefer server changes when restoring edits, with the usual bounded wait for cached reads. */
  private suspend fun eventForRestoredDraft(id: String): EventResult {
    var cached: EventResult = EventResult.NotCached
    return withTimeoutOrNull(ORGANIZER_TIMEOUT) {
      repository.getEvent(id).firstOrNull { result ->
        if (result is EventResult.Found && result.fromCache) cached = result
        result == EventResult.NotFound || (result is EventResult.Found && !result.fromCache)
      }
    } ?: cached
  }

  /**
   * Reads the stored organizers' public profiles. A failure leaves them without one, so their rows
   * say the profile is unavailable; the organizers can still be changed and saved.
   */
  private suspend fun readOrganizerProfiles(uids: List<String>) {
    (publicProfiles.getPublicProfiles(uids) as? PublicProfilesResult.Found)?.let {
      knownProfiles = knownProfiles + it.profiles
    }
    profilesLoading = false
    showCoOrganizers()
  }

  /** Removes [uid] from the organizers in the form; the creator can't be removed. */
  fun onRemoveOrganizer(uid: String) {
    val event = stored ?: return
    if (_uiState.value.status.isLocked || uid == event.createdBy) return
    changeOrganizers(organizerChanges.removing(uid))
  }

  /** Opens the "Add a co-organizer" sheet and reads the students going. */
  fun onOpenAddCoOrganizer() {
    if (_uiState.value.status.isLocked || _uiState.value.coOrganizers?.canAdd != true) return
    readAddableStudents()
  }

  /** Reads the students going again, after the sheet couldn't. */
  fun onRetryAddCoOrganizer() {
    if (sheet == AddCoOrganizerSheet.Failed) readAddableStudents()
  }

  /** Adds [uid], picked in the sheet, to the organizers in the form, and closes the sheet. */
  fun onAddCoOrganizer(uid: String) {
    val students = (sheet as? AddCoOrganizerSheet.Students)?.students ?: return
    if (students.none { it.uid == uid }) return
    sheet = null
    changeOrganizers(organizerChanges.adding(uid))
  }

  fun onCloseAddCoOrganizer() {
    sheetJob?.cancel()
    sheet = null
    showCoOrganizers()
  }

  private fun readAddableStudents() {
    val eventId = editedId ?: return
    sheet = AddCoOrganizerSheet.Loading
    showCoOrganizers()
    sheetJob?.cancel()
    sheetJob = viewModelScope.launch {
      sheet = addableStudentsSheet(eventId)
      showCoOrganizers()
    }
  }

  private suspend fun addableStudentsSheet(eventId: String): AddCoOrganizerSheet {
    val attendees =
        when (val result = registrations.getAttendeeUids(eventId)) {
          is AttendeesResult.Attendees -> result.uids
          AttendeesResult.NetworkError,
          AttendeesResult.UnexpectedError -> return AddCoOrganizerSheet.Failed
        }
    val organizers = _uiState.value.coOrganizers?.organizers.orEmpty().map { it.uid }
    val candidates = attendees - organizers.toSet()
    if (candidates.isEmpty()) return AddCoOrganizerSheet.NobodyGoing
    when (val result = publicProfiles.getPublicProfiles(candidates)) {
      is PublicProfilesResult.Found -> knownProfiles = knownProfiles + result.profiles
      PublicProfilesResult.NetworkError,
      PublicProfilesResult.UnexpectedError -> return AddCoOrganizerSheet.Failed
    }
    val students = addableStudents(candidates, organizers, knownProfiles)
    return if (students.isEmpty()) AddCoOrganizerSheet.NobodyGoing
    else AddCoOrganizerSheet.Students(students)
  }

  private fun changeOrganizers(changes: OrganizerChanges) {
    organizerChanges = changes
    refused = emptySet()
    val state = _uiState.value
    val status = state.status.afterEdit()
    publish(state.form, status)
  }

  private fun showCoOrganizers() {
    _uiState.update { it.copy(coOrganizers = coOrganizersState()) }
  }

  /** The organizers block, or null when the form has none (see [CreateEventUiState]). */
  private fun coOrganizersState(): CoOrganizersUiState? {
    val event = stored?.takeUnless { it.isAssociationEvent } ?: return null
    return CoOrganizersUiState(
        organizers =
            organizerEntries(event, organizerChanges, auth.currentUser()?.uid, knownProfiles),
        profilesLoading = profilesLoading,
        sheet = sheet,
    )
  }

  fun onTitleChange(title: String) = edit(Field.TITLE) { it.copy(title = title) }

  fun onDescriptionChange(description: String) =
      edit(Field.DESCRIPTION) { it.copy(description = description) }

  fun onCategorySelect(category: EventCategory) =
      edit(Field.CATEGORY) { it.copy(category = category) }

  fun onDatePick(date: LocalDate) = edit(Field.DATE) { it.copy(date = date) }

  fun onStartTimePick(time: LocalTime) = edit(Field.DATE) { it.copy(startTime = time) }

  /** Sets the end time, or clears it with null (the end time is optional). */
  fun onEndTimePick(time: LocalTime?) = edit(Field.DATE) { it.copy(endTime = time) }

  /** Called with the place the location picker returns. */
  fun onLocationPick(location: PickedLocation) =
      edit(Field.LOCATION) { it.copy(location = location) }

  fun onCapacityChange(text: String) = edit(Field.CAPACITY) { it.copy(capacityText = text) }

  fun onVisibilityChange(isPrivate: Boolean) = edit(null) { it.copy(isPrivate = isPrivate) }

  /**
   * Picks [section] as one the event is open to, or unpicks it; with none picked the event is open
   * to every section (#369). A code the app doesn't offer is ignored.
   */
  fun onSectionToggle(section: String) {
    if (section !in SECTIONS) return
    edit(null) {
      it.copy(
          allowedSections =
              if (section in it.allowedSections) it.allowedSections - section
              else it.allowedSections + section
      )
    }
  }

  /**
   * Creates the event (or saves the changes, when editing) if the form has no errors; otherwise
   * shows every error and sends nothing. Also used by "Try again" after a failure.
   */
  fun onSubmit() {
    val state = _uiState.value
    if (state.status.isLocked) return
    val errors = currentErrors(state.form)
    val event = state.form.toEvent(clock.zone)
    if (errors.isNotEmpty() || event == null) {
      submitAttempted = true
      publish(state.form, state.status)
      return
    }
    _uiState.update { it.copy(status = CreateEventStatus.Saving, canSubmit = false) }
    viewModelScope.launch {
      val status = editedId?.let { save(event.copy(id = it)) } ?: create(event)
      publish(_uiState.value.form, status)
    }
  }

  private suspend fun save(event: Event): CreateEventStatus {
    val sectionsEdited = event.allowedSections.toSet() != loadedSections
    return when (
        val result =
            repository.updateEvent(event, organizerChanges, sectionsEdited, restoredEditBaseline)
    ) {
      UpdateEventResult.Updated -> CreateEventStatus.Saved
      is UpdateEventResult.Invalid -> refuse(result.errors)
      UpdateEventResult.NetworkError ->
          CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.OFFLINE)
      is UpdateEventResult.InvalidOrganizers -> refuseOrganizers(event.id, result.error)
      // Never reported as saved: the form stays, with Try again (#131).
      UpdateEventResult.NotOrganizer,
      UpdateEventResult.NotFound,
      UpdateEventResult.UnexpectedError ->
          CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.UNEXPECTED)
    }
  }

  /**
   * After the organizer changes were refused for [error] (#443): the block itself never removes the
   * creator or adds a sixth organizer, so a student cancelled since being picked, or another
   * organizer changed the list meanwhile. Trying the same changes again would fail the same way, so
   * they are dropped and the organizers read again from event [id]; the rest of the form is kept.
   * The other errors can't come from the block, and keep section 10's couldn't-save banner.
   */
  private suspend fun refuseOrganizers(id: String, error: OrganizerError): CreateEventStatus {
    val reason =
        when (error) {
          OrganizerError.NOT_REGISTERED -> CreateEventStatus.OrganizersRefused.Reason.NOT_GOING
          OrganizerError.TOO_MANY_ORGANIZERS -> CreateEventStatus.OrganizersRefused.Reason.CHANGED
          OrganizerError.CREATOR_REMOVED,
          OrganizerError.ASSOCIATION_EVENT ->
              return CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.UNEXPECTED)
        }
    organizerChanges = OrganizerChanges.NONE
    storedOrganizers(id)?.let { organizerIds ->
      stored = stored?.copy(organizerIds = organizerIds)
      val unknown = organizerIds - knownProfiles.keys
      if (unknown.isNotEmpty()) {
        profilesLoading = true
        viewModelScope.launch { readOrganizerProfiles(unknown) }
      }
    }
    return CreateEventStatus.OrganizersRefused(reason)
  }

  /**
   * The organizers of event [id] as stored now: the first answer from the server, or within
   * [ORGANIZER_TIMEOUT] the latest from the cache. Null if neither has the event, so the block
   * keeps the organizers read when the form opened.
   */
  private suspend fun storedOrganizers(id: String): List<String>? {
    var latest: List<String>? = null
    withTimeoutOrNull(ORGANIZER_TIMEOUT) {
      repository.getEvent(id).first { result ->
        (result as? EventResult.Found)?.let { latest = it.event.organizerIds }
        result !is EventResult.Found || !result.fromCache
      }
    }
    return latest
  }

  private suspend fun create(event: Event): CreateEventStatus =
      when (val result = repository.createEvent(event)) {
        is CreateEventResult.Created ->
            CreateEventStatus.Created(result.eventId, event.title, event.isPrivate)
        is CreateEventResult.Invalid -> refuse(result.errors)
        CreateEventResult.NetworkError ->
            CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.OFFLINE)
        CreateEventResult.NotSignedIn,
        CreateEventResult.UnexpectedError ->
            CreateEventStatus.Failed(CreateEventStatus.Failed.Reason.UNEXPECTED)
      }

  private fun refuse(errors: List<EventValidationError>): CreateEventStatus {
    submitAttempted = true
    refused = errors.map { it.toFormError() }.toSet()
    return CreateEventStatus.Editing
  }

  private fun edit(field: Field?, change: (CreateEventForm) -> CreateEventForm) {
    val state = _uiState.value
    if (state.status.isLocked) return
    field?.let { changedFields += it }
    refused = emptySet()
    val status = state.status.afterEdit()
    publish(change(state.form), status)
  }

  private fun publish(form: CreateEventForm, status: CreateEventStatus) {
    if (status is CreateEventStatus.Created || status == CreateEventStatus.Saved) {
      discardDraft()
    } else {
      EventFormDraft.save(
          savedStateHandle,
          draftOwner.takeIf { it == auth.currentUser()?.uid },
          editedId,
          stored?.toForm(clock.zone) ?: CreateEventForm(),
          form,
          organizerChanges,
      )
    }
    val errors = currentErrors(form) + refused
    val shown = if (submitAttempted) errors else errors.filter { it.field in changedFields }.toSet()
    // update, not a plain set: the organizer read may answer in between, and must be kept.
    _uiState.update {
      CreateEventUiState(
          today = LocalDate.now(clock),
          isEditing = editedId != null,
          form = form,
          visibleErrors = shown,
          canSubmit =
              status != CreateEventStatus.Saving && !(submitAttempted && errors.isNotEmpty()),
          status = status,
          organizer = it.organizer,
          coOrganizers = coOrganizersState(),
          capacityWarning = capacityWarning(form),
          hasUnsavedChanges = form != initialForm || organizerChanges != OrganizerChanges.NONE,
      )
    }
  }

  /** Removes unfinished input when the form is closed or its save has been confirmed. */
  fun discardDraft() = EventFormDraft.clear(savedStateHandle)

  /** The warning for [form]'s capacity, against the number going when the form opened (#407). */
  private fun capacityWarning(form: CreateEventForm): CapacityWarning? {
    val going = stored?.attendeeCount ?: return null
    return form.capacityBelow(going)?.let { CapacityWarning(going, it) }
  }

  private fun currentErrors(form: CreateEventForm) =
      form.errors(clock.instant(), clock.zone, keptStart = stored?.startTime)

  /**
   * The status once the form changes: a failure or refusal banner goes, as the form isn't the same.
   */
  private fun CreateEventStatus.afterEdit(): CreateEventStatus =
      when (this) {
        is CreateEventStatus.Failed,
        is CreateEventStatus.OrganizersRefused -> CreateEventStatus.Editing
        else -> this
      }

  /** True while the form can't be changed or sent: before it is filled in, or once it is sent. */
  private val CreateEventStatus.isLocked: Boolean
    get() =
        when (this) {
          CreateEventStatus.Editing,
          is CreateEventStatus.Failed,
          is CreateEventStatus.OrganizersRefused -> false
          CreateEventStatus.Loading,
          CreateEventStatus.Saving,
          is CreateEventStatus.Created,
          CreateEventStatus.Saved,
          CreateEventStatus.Unavailable -> true
        }

  companion object {
    /**
     * How long the organizer row waits for its reads before "Organized by you" (#249). It also
     * limits the wait for the server's organizers after a refused organizer change, before the
     * cache's are taken (#443), so changing it changes both.
     */
    val ORGANIZER_TIMEOUT: Duration = 5.seconds
  }

  /** The form field an error is shown under. */
  private enum class Field {
    TITLE,
    DESCRIPTION,
    CATEGORY,
    DATE,
    LOCATION,
    CAPACITY,
  }

  private val CreateEventFormError.field: Field
    get() =
        when (this) {
          CreateEventFormError.MISSING_TITLE,
          CreateEventFormError.TITLE_TOO_LONG -> Field.TITLE
          CreateEventFormError.DESCRIPTION_TOO_LONG -> Field.DESCRIPTION
          CreateEventFormError.MISSING_CATEGORY -> Field.CATEGORY
          CreateEventFormError.MISSING_DATE,
          CreateEventFormError.START_IN_PAST,
          CreateEventFormError.END_SAME_AS_START -> Field.DATE
          CreateEventFormError.MISSING_LOCATION -> Field.LOCATION
          CreateEventFormError.CAPACITY_NOT_A_NUMBER,
          CreateEventFormError.CAPACITY_TOO_SMALL -> Field.CAPACITY
        }
}
