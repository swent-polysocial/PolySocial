// Contributors: Claude Opus 5.5 (drafted the registration interface, #121; the ended-event note
// after review; the attendee count, #131).
// Contributors: Claude (Opus 5.5, Anthropic) (a full event and the counted registration, #373).
// Contributors: Claude (Opus 5.5, Anthropic) (cancelling deletes the check-in, #467).
// Contributors: Claude (Opus 5.5, Anthropic) (a cancel that stops for a group, #390); Ayoub
// Fechtane (directed, reviewed and owns it).
package com.polysocial.model.registration

import kotlinx.coroutines.flow.Flow

/** Outcome of [RegistrationRepository.register]. */
sealed interface RegisterResult {
  /** The student is registered, now or already before (registering twice changes nothing). */
  data object Registered : RegisterResult

  /** No user is signed in. Nothing was written. */
  data object NotSignedIn : RegisterResult

  /**
   * There is no event the student can read under this ID: it never existed, it was deleted, or it
   * is private and the student isn't allowed in. These look the same on purpose, like
   * `EventResult.NotFound`. Nothing was written.
   */
  data object NotFound : RegisterResult

  /**
   * The event has no place left (`Event.isFull`, #372): the Security Rules refused the registration
   * and the event was read back at its capacity. Nothing was written.
   */
  data object Full : RegisterResult

  /** The device is offline. Nothing was written or queued, so the student can try again. */
  data object NetworkError : RegisterResult

  /** Any other failure, for example a write the Security Rules deny. Nothing was written. */
  data object UnexpectedError : RegisterResult
}

/** Outcome of [RegistrationRepository.cancel]. */
sealed interface CancelRegistrationResult {
  /** The student isn't registered anymore, or never was (cancelling twice changes nothing). */
  data object Cancelled : CancelRegistrationResult

  /** No user is signed in. Nothing was deleted. */
  data object NotSignedIn : CancelRegistrationResult

  /** The device is offline. Nothing was deleted or queued. */
  data object NetworkError : CancelRegistrationResult

  /** Any other failure. Nothing was deleted. */
  data object UnexpectedError : CancelRegistrationResult

  /**
   * Only with `unlessInAGroup`: the student was in a group of the event when the cancellation was
   * written, so nothing was deleted.
   */
  data object InGroup : CancelRegistrationResult
}

/** What [RegistrationRepository.observeMyRegistrations] emits. */
sealed interface MyRegistrationsResult {
  /**
   * The IDs of the events the signed-in student is registered for. An event may have been deleted
   * or become unreadable since; the caller reads each event and skips those.
   *
   * @property fromCache true when the IDs come from Firestore's offline cache, for example while
   *   the device is offline. They may then be out of date.
   */
  data class Registrations(val eventIds: Set<String>, val fromCache: Boolean) :
      MyRegistrationsResult

  /** The registrations couldn't be read: nobody is signed in, or the query failed. */
  data object Error : MyRegistrationsResult
}

/** Outcome of [RegistrationRepository.countAttendees]. */
sealed interface AttendeeCountResult {
  /** [count] students are registered for the event, as the server counted them. */
  data class Count(val count: Long) : AttendeeCountResult

  /** The device is offline: the count comes only from the server, never from the cache. */
  data object NetworkError : AttendeeCountResult

  /**
   * Any other failure, for example a count the Security Rules deny because the user doesn't
   * organize the event, or a missing event.
   */
  data object UnexpectedError : AttendeeCountResult
}

/** Outcome of [RegistrationRepository.getAttendeeUids]. */
sealed interface AttendeesResult {
  /** The UIDs of the students registered for the event, as the server listed them. */
  data class Attendees(val uids: List<String>) : AttendeesResult

  /** The device is offline: the list comes only from the server, never from the cache. */
  data object NetworkError : AttendeesResult

  /**
   * Any other failure, for example a list the Security Rules deny because the user doesn't organize
   * the event, or a missing event.
   */
  data object UnexpectedError : AttendeesResult
}

/**
 * Stores students' registrations for events ("I'm going") in `events/{eventId}/attendees/{uid}`,
 * one document per registered student, so an event's organizers can count its attendees.
 *
 * Only a student registers, for an event they can read, and only for themselves; the Security Rules
 * enforce it. Each registration is counted in the event's `attendeeCount` in the same write, and
 * the rules refuse one that would go over the event's capacity (#372, decision 21).
 */
interface RegistrationRepository {
  /**
   * Registers the signed-in student for the event [eventId].
   *
   * The checks run in this order, and each one stops before anything is written: an ID that can't
   * be a document ID returns [RegisterResult.NotFound], a missing user
   * [RegisterResult.NotSignedIn], and an offline device [RegisterResult.NetworkError]. Firestore
   * would queue a write made offline instead of failing, so the repository must not start one. Then
   * the registration and the event's count go up together, without reading the event first. If the
   * rules refuse that, the registration and the event are read to say why: already registered is
   * [RegisterResult.Registered] and nothing changes, an event at its capacity
   * [RegisterResult.Full], and a missing or unreadable one [RegisterResult.NotFound].
   *
   * The Security Rules refuse a registration once the event has ended (its `endTime`, or its
   * `startTime` without one), which returns [RegisterResult.UnexpectedError]: the screens don't
   * offer to register for a past event.
   */
  suspend fun register(eventId: String): RegisterResult

  /**
   * Removes the signed-in student's registration for the event [eventId], if there is one, and
   * gives its place back. Their check-in at the event (#467) is deleted with it. It works even once
   * the event is deleted or no longer readable, so a student can always remove their own
   * registration.
   *
   * Like [register], a missing user returns [CancelRegistrationResult.NotSignedIn] and an offline
   * device [CancelRegistrationResult.NetworkError], before anything is deleted. An ID that can't be
   * a document ID has no registration, so it is [CancelRegistrationResult.Cancelled].
   *
   * With [unlessInAGroup] (the event's own page, #390), the student's group marker is read in the
   * same transaction as the delete, each time one is sent: if they are in a group of the event, the
   * transaction writes nothing and returns [CancelRegistrationResult.InGroup], so joining a group
   * from another device can never leave them in it without a registration. Without it (My events
   * removing an unavailable event), a group doesn't stop the cancellation: deleting an event keeps
   * its markers, and the student must still be able to remove the registration.
   */
  suspend fun cancel(eventId: String, unlessInAGroup: Boolean = false): CancelRegistrationResult

  /**
   * Observes the events the signed-in student is registered for, for "I'm going" and My events.
   *
   * The flow emits on every change, including from the offline cache while the device is offline. A
   * slow collector gets only the latest result. It ends after a [MyRegistrationsResult.Error],
   * which is always delivered first. The user is read when collection starts, and cancelling the
   * collection stops listening.
   */
  fun observeMyRegistrations(): Flow<MyRegistrationsResult>

  /**
   * Counts the students registered for the event [eventId], for its organizers' "Going" count
   * (#131). Only an organizer of the event may count them (the Security Rules' `list` on
   * attendees); the count never says who is registered.
   *
   * It is read once from the server: an offline device returns [AttendeeCountResult.NetworkError]
   * without asking Firestore, and an ID that can't be a document ID
   * [AttendeeCountResult.UnexpectedError].
   */
  suspend fun countAttendees(eventId: String): AttendeeCountResult

  /**
   * Lists the UIDs of the students registered for the event [eventId], so its organizers can pick
   * co-organizers among them (#370, decision 17). Only an organizer of the event may list them (the
   * same `list` rule as [countAttendees]); their names come from their public profiles.
   *
   * Like [countAttendees], it is read once from the server: an offline device returns
   * [AttendeesResult.NetworkError] without asking Firestore, and an ID that can't be a document ID
   * [AttendeesResult.UnexpectedError].
   */
  suspend fun getAttendeeUids(eventId: String): AttendeesResult
}
