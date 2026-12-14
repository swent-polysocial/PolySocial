// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared emulator fixtures and seeding, #502).
// Contributors: Claude Opus 5.5 (medium) (chosen events against the rules, #203).
// Contributors: Claude (Opus 5.5, Anthropic) tested readable private events listed once, #320.
// Contributors: Claude (Sonnet 5.5, Anthropic) (the public profile as the section source of the
// upcoming events query, #369).
package com.polysocial.emulator

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.model.event.Event
import com.polysocial.model.event.FirestoreEventRepository
import com.polysocial.model.registration.ChosenEventsRepository
import com.polysocial.model.registration.ChosenEventsResult
import com.polysocial.model.registration.FirestoreRegistrationRepository
import com.polysocial.model.user.FirestorePublicProfileRepository
import com.polysocial.model.user.FirestoreUserProfileRepository
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Tests [ChosenEventsRepository] on the real Firestore repositories against the Firestore and Auth
 * emulators, so the registrations query, the event reads and the private events query run under the
 * real Security Rules. Events and registrations are seeded as an admin would, bypassing the rules.
 */
@EmulatorTest
@RunWith(AndroidJUnit4::class)
class ChosenEventsEmulatorTest {

  @get:Rule val emulator = FirebaseEmulator()

  private val repository by lazy {
    val auth = EmulatorSignedInUser(emulator)
    ChosenEventsRepository(
        FirestoreRegistrationRepository(
            db = emulator.firestore,
            auth = auth,
            network = AlwaysOnline,
        ),
        FirestoreEventRepository(
            db = emulator.firestore,
            auth = auth,
            profiles = FirestoreUserProfileRepository(emulator.firestore),
            publicProfiles = FirestorePublicProfileRepository(emulator.firestore),
            network = AlwaysOnline,
            clock = Clock.fixed(NOW, ZoneOffset.UTC),
        ),
    )
  }

  private suspend fun seed(id: String, event: Event) = emulator.seedEvent(id, event)

  private suspend fun seedRegistration(eventId: String, uid: String) =
      emulator.seedRegistration(eventId, uid, NOW)

  /** The first result where both reads and every registered event have answered from the server. */
  private suspend fun settled(): ChosenEventsResult.Events =
      withTimeout(TIMEOUT_MS) {
        val result =
            repository.observeChosenEvents().first {
              it !is ChosenEventsResult.Events ||
                  (!it.fromCache && !it.waiting && it.pendingIds.isEmpty())
            }
        assertTrue("Expected events, got $result", result is ChosenEventsResult.Events)
        result as ChosenEventsResult.Events
      }

  @Test
  fun theStudentsChosenEvents_includingFarAheadAndAllowedPrivateOnes_inStartOrder() = runBlocking {
    val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid
    seed("far", event(Instant.parse("2030-09-01T18:00:00Z")))
    seed("soon", event(Instant.parse("2030-03-02T18:00:00Z")))
    seed("private", event(Instant.parse("2030-04-01T18:00:00Z")).allowing(uid))
    listOf("far", "soon", "private").forEach { seedRegistration(it, uid) }

    assertEquals(listOf("soon", "private", "far"), settled().events.map { it.id })
  }

  @Test
  fun anotherStudentsRegistrations_areNeverListed() = runBlocking {
    val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid
    seed("mine", event(Instant.parse("2030-03-02T18:00:00Z")))
    seed("theirs", event(Instant.parse("2030-03-03T18:00:00Z")))
    seedRegistration("mine", uid)
    seedRegistration("theirs", OTHER_STUDENT_UID)

    val result = settled()

    assertEquals(listOf("mine"), result.events.map { it.id })
    assertEquals(emptySet<String>(), result.unavailableIds)
  }

  @Test
  fun aDeletedOrNoLongerReadableEvent_isUnavailable_withoutItsDetails() = runBlocking {
    val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid
    seed("readable", event(Instant.parse("2030-03-02T18:00:00Z")))
    // A private event the student isn't allowed in, and one that was deleted.
    seed("private", event(Instant.parse("2030-03-03T18:00:00Z")).copy(isPrivate = true))
    listOf("readable", "private", "deleted").forEach { seedRegistration(it, uid) }

    val result = settled()

    assertEquals(listOf("readable"), result.events.map { it.id })
    assertEquals(setOf("private", "deleted"), result.unavailableIds)
  }

  @Test
  fun privateEventsTheStudentMayRead_areListedOnce_withoutRegistering() = runBlocking {
    val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid
    seed("registered", event(Instant.parse("2030-03-02T18:00:00Z")).allowing(uid))
    seed("organized", event(Instant.parse("2030-01-15T18:00:00Z")).organizedBy(uid))
    seed("member", event(Instant.parse("2030-06-01T18:00:00Z")).allowing(uid))
    // Another student's private event, and a public one nobody registered for.
    seed("theirs", event(Instant.parse("2030-03-03T18:00:00Z")).allowing(OTHER_STUDENT_UID))
    seed("public", event(Instant.parse("2030-03-04T18:00:00Z")))
    seedRegistration("registered", uid)

    val result = settled()

    assertEquals(listOf("organized", "registered", "member"), result.events.map { it.id })
    assertEquals(emptySet<String>(), result.unavailableIds)
    assertFalse(result.failed)
  }

  @Test
  fun organizedPublicEvents_areListedOnce_includingPastLiveSectionRestrictedAndCoOrganizer() =
      runBlocking {
        val uid = emulator.signInVerifiedUser(STUDENT_EMAIL).uid
        seed(
            "pastOrganized",
            event(Instant.parse("2030-01-15T18:00:00Z"))
                .copy(createdBy = uid, organizerIds = listOf(uid), allowedUids = listOf(uid)),
        )
        seed(
            "coOrganizedRegistered",
            event(Instant.parse("2030-02-01T11:30:00Z"))
                .copy(
                    endTime = Instant.parse("2030-02-01T14:00:00Z"),
                    organizerIds = listOf(ORGANIZER_UID, uid),
                    allowedUids = listOf(ORGANIZER_UID, uid),
                    allowedSections = listOf("MA"),
                ),
        )
        seed(
            "farAheadOrganized",
            event(Instant.parse("2030-06-01T18:00:00Z"))
                .copy(createdBy = uid, organizerIds = listOf(uid), allowedUids = listOf(uid)),
        )
        // Another student's public event without registration must not appear.
        seed("otherPublic", event(Instant.parse("2030-03-04T18:00:00Z")))
        seedRegistration("coOrganizedRegistered", uid)

        val result = settled()

        assertEquals(
            listOf("pastOrganized", "coOrganizedRegistered", "farAheadOrganized"),
            result.events.map { it.id },
        )
        assertEquals(emptySet<String>(), result.unavailableIds)
        assertFalse(result.failed)
      }

  private fun Event.organizedBy(uid: String) =
      copy(isPrivate = true, createdBy = uid, organizerIds = listOf(uid), allowedUids = listOf(uid))

  private fun Event.allowing(uid: String) = copy(isPrivate = true, allowedUids = allowedUids + uid)

  private companion object {
    /** Fictional accounts and events: no real user data in tests. */
    const val STUDENT_EMAIL = "test.student@epfl.ch"
    const val ORGANIZER_UID = "fictional-organizer"
    const val OTHER_STUDENT_UID = "fictional-student"
    const val TIMEOUT_MS = 15_000L
    val NOW: Instant = Instant.parse("2030-02-01T12:00:00Z")

    fun event(start: Instant) = emulatorPublicEvent(ORGANIZER_UID, start)
  }
}
