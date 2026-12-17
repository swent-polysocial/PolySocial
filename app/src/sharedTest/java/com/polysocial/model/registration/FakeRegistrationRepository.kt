// Contributors: Claude Opus 5.5 (wrote this fake for tests, #121; matched the real checks' order
// after review; the attendee count, #131).
// Contributors: Claude (Opus 5.5, Anthropic) (listing the attendees, #370; full events, #373; a
// cancel that stops for a group, #390); Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.model.registration

import com.polysocial.model.event.isReadableEventId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * In-memory [RegistrationRepository] for tests. It follows the [RegistrationRepository] contracts
 * and checks in the same order as `FirestoreRegistrationRepository`: an ID that can't be a document
 * ID, then the signed-in user, then [registerFailure] or [cancelFailure], then the stored
 * registrations. Only the events in [readableEventIds] can be registered for; any other ID is
 * [RegisterResult.NotFound], like a missing or private event. A student who isn't registered yet
 * gets [RegisterResult.Full] for the events in [fullEventIds], like an event at its capacity.
 *
 * @property currentUid the signed-in student, or null when nobody is signed in.
 */
class FakeRegistrationRepository(var currentUid: String? = "test-student") :
    RegistrationRepository {
  /** The events a student may register for, like the events they can read. */
  val readableEventIds = mutableSetOf<String>()

  /** The events with no place left, where a student who isn't registered yet is refused. */
  val fullEventIds = mutableSetOf<String>()

  /** The stored registrations, as event ID to the UIDs of its registered students. */
  private val attendees = MutableStateFlow<Map<String, Set<String>>>(emptyMap())

  /** When set, [register] returns this result instead of registering, like a failed write. */
  var registerFailure: RegisterResult? = null

  /** When set, [cancel] returns this result instead of cancelling, like a failed write. */
  var cancelFailure: CancelRegistrationResult? = null

  /**
   * The events where the student is in a group, as their `groupMembers` marker says: a cancel
   * `unlessInAGroup` returns [CancelRegistrationResult.InGroup] there and deletes nothing.
   */
  val inGroupEventIds = mutableSetOf<String>()

  /**
   * When true, [observeMyRegistrations] emits [MyRegistrationsResult.Error], like a failed query.
   */
  var readFailure = false

  /** The `fromCache` flag [observeMyRegistrations] reports, to simulate being offline. */
  var readFromCache = false

  /** When set, [countAttendees] returns this result instead of counting, like a failed read. */
  var countFailure: AttendeeCountResult? = null

  /** How many times [countAttendees] was called, to check when a screen counts again. */
  var countCalls = 0
    private set

  /** When set, [getAttendeeUids] returns this result instead of listing, like a failed read. */
  var attendeesFailure: AttendeesResult? = null

  /** Registers [uid] for [eventId] directly, like another student's registration. */
  fun seedRegistration(eventId: String, uid: String) {
    attendees.value += eventId to (attendeesOf(eventId) + uid)
  }

  /** The UIDs registered for [eventId]. */
  fun attendeesOf(eventId: String): Set<String> = attendees.value[eventId].orEmpty()

  override suspend fun register(eventId: String): RegisterResult {
    if (!isReadableEventId(eventId)) return RegisterResult.NotFound
    val uid = currentUid ?: return RegisterResult.NotSignedIn
    registerFailure?.let {
      return it
    }
    if (eventId !in readableEventIds) return RegisterResult.NotFound
    if (uid !in attendeesOf(eventId) && eventId in fullEventIds) return RegisterResult.Full
    attendees.value += eventId to (attendeesOf(eventId) + uid)
    return RegisterResult.Registered
  }

  override suspend fun cancel(
      eventId: String,
      unlessInAGroup: Boolean,
  ): CancelRegistrationResult {
    if (!isReadableEventId(eventId)) return CancelRegistrationResult.Cancelled
    val uid = currentUid ?: return CancelRegistrationResult.NotSignedIn
    cancelFailure?.let {
      return it
    }
    if (unlessInAGroup && eventId in inGroupEventIds) return CancelRegistrationResult.InGroup
    attendees.value += eventId to (attendeesOf(eventId) - uid)
    return CancelRegistrationResult.Cancelled
  }

  override fun observeMyRegistrations(): Flow<MyRegistrationsResult> {
    val uid = currentUid
    if (uid == null || readFailure) return flowOf(MyRegistrationsResult.Error)
    return attendees.map { stored ->
      MyRegistrationsResult.Registrations(
          stored.filterValues { uid in it }.keys,
          readFromCache,
      )
    }
  }

  /** Counts for anyone: unlike the rules, it doesn't check that the caller organizes the event. */
  override suspend fun countAttendees(eventId: String): AttendeeCountResult {
    countCalls++
    if (!isReadableEventId(eventId)) return AttendeeCountResult.UnexpectedError
    countFailure?.let {
      return it
    }
    return AttendeeCountResult.Count(attendeesOf(eventId).size.toLong())
  }

  /** Lists for anyone, like [countAttendees], sorted like Firestore's document IDs. */
  override suspend fun getAttendeeUids(eventId: String): AttendeesResult {
    if (!isReadableEventId(eventId)) return AttendeesResult.UnexpectedError
    attendeesFailure?.let {
      return it
    }
    return AttendeesResult.Attendees(attendeesOf(eventId).sorted())
  }
}
