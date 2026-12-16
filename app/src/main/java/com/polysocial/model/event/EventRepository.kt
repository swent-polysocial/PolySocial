// Contributors: Claude (drafted the EventRepository interface; the creator's profile, #45; the
// public upcoming-events query, #49; reading one event, #112); Mohamed Khellaf (reviewed). Claude
// (updating and deleting, #130; an association's own events, #132); Franciszek Najda (reviewed).
// Claude (NotCached KDoc, #194).
// Contributors: Claude (Opus 5.5, Anthropic) added getReadablePrivateEvents and its result, #320.
// Contributors: Claude (Opus 5.5, Anthropic) added organizer changes to updateEvent, #370.
// Contributors: Claude (Sonnet 5.5, Anthropic) (the upcoming events open to the student's section,
// #369).
// Contributors: Gemini 4 Neon (high; added getOrganizedPublicEvents for My events, #678, under
// Lucas Pinto Ricardo's supervision and approval).
// Contributors: OpenAI Codex (defined the optional restored form baseline, #691).
package com.polysocial.model.event

import kotlinx.coroutines.flow.Flow

/** Outcome of [EventRepository.createEvent]. */
sealed interface CreateEventResult {
  /** The event was saved as `events/[eventId]`. */
  data class Created(val eventId: String) : CreateEventResult

  /** The event breaks the rules in [errors] (see [validateNewEvent]). Nothing was written. */
  data class Invalid(val errors: List<EventValidationError>) : CreateEventResult

  /** No user is signed in, so the event would have no creator. Nothing was written. */
  data object NotSignedIn : CreateEventResult

  /**
   * The device is offline. Nothing was written or queued, so the form keeps its input and the user
   * can try again (the offline error state in Figma).
   */
  data object NetworkError : CreateEventResult

  /** Any other failure, for example a write the Security Rules deny. */
  data object UnexpectedError : CreateEventResult
}

/** Outcome of [EventRepository.updateEvent]. */
sealed interface UpdateEventResult {
  /** The event was saved with the new values. */
  data object Updated : UpdateEventResult

  /** The new values break the rules in [errors] (see [validateNewEvent]). Nothing was written. */
  data class Invalid(val errors: List<EventValidationError>) : UpdateEventResult

  /**
   * The organizer changes break [error]'s rule (see [applyOrganizerChanges]), checked against the
   * stored event. Nothing was written.
   */
  data class InvalidOrganizers(val error: OrganizerError) : UpdateEventResult

  /**
   * The user may not manage this event: they aren't one of its organizers, nobody is signed in, or
   * the Security Rules denied the write. Nothing was written.
   */
  data object NotOrganizer : UpdateEventResult

  /**
   * There is no event the user can read under this ID (see [EventResult.NotFound]), for example
   * because another organizer deleted it. Nothing was written.
   */
  data object NotFound : UpdateEventResult

  /** The device is offline. Nothing was written or queued, so the form keeps its input. */
  data object NetworkError : UpdateEventResult

  /** Any other failure. Nothing was written. */
  data object UnexpectedError : UpdateEventResult
}

/** Outcome of [EventRepository.deleteEvent]. */
sealed interface DeleteEventResult {
  /** The event was deleted. */
  data object Deleted : DeleteEventResult

  /** The user may not manage this event (see [UpdateEventResult.NotOrganizer]). Nothing changed. */
  data object NotOrganizer : DeleteEventResult

  /** There is no event the user can read under this ID (see [EventResult.NotFound]). */
  data object NotFound : DeleteEventResult

  /** The device is offline. Nothing was deleted or queued. */
  data object NetworkError : DeleteEventResult

  /** Any other failure. Nothing was deleted. */
  data object UnexpectedError : DeleteEventResult
}

/** How many days ahead [EventRepository.getUpcomingPublicEvents] looks by default. */
const val DEFAULT_UPCOMING_WINDOW_DAYS = 14

/** What [EventRepository.getUpcomingPublicEvents] emits. */
sealed interface PublicEventsResult {
  /**
   * The current public upcoming events, sorted by start time.
   *
   * @property fromCache true when the list comes from Firestore's offline cache, for example while
   *   the device is offline. It may then miss events created since the last sync.
   */
  data class Events(val events: List<Event>, val fromCache: Boolean) : PublicEventsResult

  /** The events couldn't be read, for example because the Security Rules denied the query. */
  data object Error : PublicEventsResult
}

/**
 * What [EventRepository.getOwnAssociationEvents] and [EventRepository.getOrganizedPublicEvents]
 * emit.
 */
sealed interface OwnEventsResult {
  /**
   * Every event owned or organized by the signed-in account for the query, past and upcoming,
   * sorted by start time (then ID for [EventRepository.getOrganizedPublicEvents]).
   *
   * @property fromCache true when the list comes from Firestore's offline cache, like
   *   [PublicEventsResult.Events].
   */
  data class Events(val events: List<Event>, val fromCache: Boolean) : OwnEventsResult

  /**
   * The events couldn't be read: nobody is signed in, the Security Rules denied the query, or its
   * index is missing.
   */
  data object Error : OwnEventsResult
}

/** What [EventRepository.getReadablePrivateEvents] emits. */
sealed interface PrivateEventsResult {
  /**
   * Every private event the signed-in student may read, past and upcoming, sorted by start time
   * (then ID).
   *
   * @property fromCache true when the list comes from Firestore's offline cache, like
   *   [PublicEventsResult.Events].
   */
  data class Events(val events: List<Event>, val fromCache: Boolean) : PrivateEventsResult

  /**
   * The events couldn't be read, for example because nobody is signed in, the Security Rules denied
   * the query or its index is missing.
   */
  data object Error : PrivateEventsResult
}

/** What [EventRepository.getEvent] emits. */
sealed interface EventResult {
  /**
   * The event as stored now.
   *
   * @property fromCache true when it comes from Firestore's offline cache, for example while the
   *   device is offline. It may then be out of date.
   */
  data class Found(val event: Event, val fromCache: Boolean) : EventResult

  /**
   * There is no event the user can read under this ID: it never existed, it was deleted, it is
   * malformed, or the Security Rules don't let the user read it (a private event they aren't
   * allowed in). These cases look the same on purpose, so a private event doesn't reveal that it
   * exists.
   */
  data object NotFound : EventResult

  /**
   * Firestore considers itself offline (Android may still report a network) and the event isn't in
   * the offline cache, so it can't be read yet. The flow keeps listening and emits the event once
   * Firestore reaches its server again.
   */
  data object NotCached : EventResult
}

/**
 * True if [id] can name a document in `events`: not blank and without a slash, which would point to
 * another path. [EventRepository.getEvent] reads nothing for any other ID.
 */
fun isReadableEventId(id: String): Boolean = id.isNotBlank() && '/' !in id

/** Stores events in `events/{id}`. */
interface EventRepository {
  /**
   * Validates [event] with [validateNewEvent], then saves it as created by the signed-in user (see
   * [withCreator]). The repository picks [Event.id] and sets [Event.createdBy],
   * [Event.organizerIds], [Event.allowedUids] and [Event.isAssociationEvent] itself, ignoring the
   * caller's values.
   *
   * The checks run in this order, and each one stops before anything is written: an invalid event
   * returns [CreateEventResult.Invalid], then a missing user returns
   * [CreateEventResult.NotSignedIn], then an offline device returns
   * [CreateEventResult.NetworkError]. Firestore would queue a write made offline instead of
   * failing, so the repository must not start one.
   *
   * Then the creator's profile decides [Event.isAssociationEvent]: true only for a verified
   * association. If the profile can't be read, nothing is written and the result is
   * [CreateEventResult.NetworkError] or [CreateEventResult.UnexpectedError], so a verified
   * association never publishes without its badge. A user without a profile gets no badge.
   */
  suspend fun createEvent(event: Event): CreateEventResult

  /**
   * Saves [event]'s new values over the stored `events/[Event.id]`, if the signed-in user is one of
   * its organizers. The stored [Event.createdBy], [Event.organizerIds], [Event.allowedUids],
   * [Event.isAssociationEvent] and [Event.allowedSections] are kept, ignoring the caller's values
   * (see [withOwnershipOf]), except for the changes in [organizers].
   *
   * The checks run in this order, and each one stops before anything is written: new values that
   * [validateNewEvent] rejects for another reason than a start in the past return
   * [UpdateEventResult.Invalid], an ID that can't be a document ID (see [isReadableEventId])
   * returns [UpdateEventResult.NotFound], a missing user returns [UpdateEventResult.NotOrganizer],
   * and an offline device returns [UpdateEventResult.NetworkError] without starting a write, like
   * [createEvent]. Then the stored event is read and written in one step, so the organizers checked
   * are the ones the update keeps. A start in the past is refused there with
   * [EventValidationError.START_IN_PAST] only if it differs from the stored start (see
   * [validateEventUpdate]): an event that has started can still be edited, but no event can be
   * moved into the past. Only the fields [Event] holds are written; other stored fields are kept.
   *
   * [organizers] are the co-organizers added and removed on the form (#370), applied in the same
   * step to the stored organizers with [applyOrganizerChanges]. A refused change returns
   * [UpdateEventResult.InvalidOrganizers], also when a student added isn't registered for the event
   * any more ([OrganizerError.NOT_REGISTERED]), and nothing is written.
   *
   * For a restored form, [draftBaseline] is the event as shown when it was restored. Only the
   * fields changed against that baseline are applied to the event read in the transaction.
   */
  suspend fun updateEvent(
      event: Event,
      organizers: OrganizerChanges = OrganizerChanges.NONE,
      sectionsEdited: Boolean = false,
      draftBaseline: Event? = null,
  ): UpdateEventResult

  /**
   * Deletes `events/[id]`, if the signed-in user is one of its organizers. In Sprint 2, cancelling
   * an event deletes it (there is no "cancelled" status).
   *
   * Like [updateEvent], an ID that can't be a document ID returns [DeleteEventResult.NotFound], a
   * missing user [DeleteEventResult.NotOrganizer] and an offline device
   * [DeleteEventResult.NetworkError], each before anything is deleted. An event that no longer
   * exists is [DeleteEventResult.NotFound], not a success.
   */
  suspend fun deleteEvent(id: String): DeleteEventResult

  /**
   * Observes the public events that start within the next [windowDays] days (see
   * [isUpcomingPublicEvent]), for the map. Private events are never returned, and neither are the
   * events restricted to other sections than the signed-in student's
   * ([Event.allowedSections], #369): the Security Rules only accept a query that asks for the
   * events open to their section.
   *
   * The flow emits a new [PublicEventsResult.Events] whenever the events change, including from the
   * offline cache while the device is offline. A slow collector gets only the latest result. It
   * ends after a [PublicEventsResult.Error], which is always delivered first. The window is fixed
   * when collection starts, and cancelling the collection stops listening.
   *
   * @throws IllegalArgumentException if [windowDays] is not positive.
   */
  fun getUpcomingPublicEvents(
      windowDays: Int = DEFAULT_UPCOMING_WINDOW_DAYS
  ): Flow<PublicEventsResult>

  /**
   * Observes the events the signed-in user published as a verified association (`createdBy` is its
   * UID and `isAssociationEvent` is true, the shape #52's read rule requires), for the
   * association's Events tab. Private ones are included: the association organizes them.
   *
   * Like [getUpcomingPublicEvents], the flow emits on every change, including from the offline
   * cache, is conflated, and ends after an [OwnEventsResult.Error], which is always delivered
   * first. The user is read when collection starts.
   */
  fun getOwnAssociationEvents(): Flow<OwnEventsResult>

  /**
   * Observes the private events whose [Event.allowedUids] list the signed-in student (their
   * organizers, members and approved requesters), for My events (#320). Public events are never
   * returned, and there is no time window.
   *
   * Like [getUpcomingPublicEvents], the flow emits on every change, including from the offline
   * cache, is conflated, and ends after a [PrivateEventsResult.Error], which is always delivered
   * first. The student is read when collection starts, so a new account needs a new collection.
   */
  fun getReadablePrivateEvents(): Flow<PrivateEventsResult>

  /**
   * Observes the public events whose [Event.organizerIds] list the signed-in student (creator and
   * co-organizers), for My events (#678). Private events are never returned, and there is no time
   * window, so past, live, and far-ahead events stay reachable for Entrance QR, editing/cancelling,
   * and the Event album.
   *
   * Like [getReadablePrivateEvents], the flow emits on every change, including from the offline
   * cache, is conflated, and ends after an [OwnEventsResult.Error], which is always delivered
   * first. The student is read when collection starts, so a new account needs a new collection.
   */
  fun getOrganizedPublicEvents(): Flow<OwnEventsResult>

  /**
   * Observes the event `events/[id]`, for its detail screen.
   *
   * The flow emits a new result whenever the event changes, including [EventResult.NotFound] once
   * it is deleted, and [EventResult.Found] with `fromCache` from the offline cache while the device
   * is offline. A slow collector gets only the latest result. If the read is denied, the flow emits
   * [EventResult.NotFound] and ends. An ID that can't be a document ID (see [isReadableEventId]) is
   * [EventResult.NotFound] without reading anything. Cancelling the collection stops listening.
   */
  fun getEvent(id: String): Flow<EventResult>
}
