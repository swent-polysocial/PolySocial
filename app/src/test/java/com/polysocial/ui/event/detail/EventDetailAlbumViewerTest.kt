// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests, test-first, #426); Konstantinos
// Perdikeas (directed, reviewed and owns them).
package com.polysocial.ui.event.detail

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationNames
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.event.Event
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.ui.event.album.AlbumViewer
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** Who the event detail says views the event, for the album's row (#426). */
@OptIn(ExperimentalCoroutinesApi::class)
class EventDetailAlbumViewerTest {
  @get:Rule val main = MainDispatcherRule()

  private val now = Instant.parse("2026-12-04T18:00:00Z")
  private val event =
      validEvent(startTime = now.plusSeconds(3_600), endTime = now.plusSeconds(10_800))
          .copy(id = "party", organizerIds = listOf("organizer"))
  private val student = AuthUser("student", "fixture@epfl.ch", true)
  private val registrations = FakeRegistrationRepository(currentUid = student.uid)

  private fun detail(user: AuthUser? = student, event: Event = this.event) =
      EventDetailViewModel(
          SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to event.id)),
          FakeEventRepository().apply { seed(event) },
          FakeNetworkMonitor(),
          FakeAuthRepository(user),
          Clock.fixed(now, ZoneOffset.UTC),
          FakeAssociationNames(),
          registrations,
          FakeGroupRepository(),
          FakePublicProfileRepository(),
          FakeReminderScheduler(Clock.fixed(now, ZoneOffset.UTC)),
      )

  private fun TestScope.viewers(
      vm: EventDetailViewModel,
      isStudent: Boolean = true,
  ): List<AlbumViewer?> {
    val values = mutableListOf<AlbumViewer?>()
    backgroundScope.launch { vm.albumViewer(isStudent).collect { values += it } }
    runCurrent()
    return values
  }

  @Test
  fun aRegisteredStudent_isAnAttendee_withTheEventsCheckInWindow() =
      runTest(main.dispatcher) {
        registrations.seedRegistration(event.id, student.uid)

        assertEquals(
            AlbumViewer.Attendee(student.uid, checkInWindow(event)),
            viewers(detail()).last(),
        )
      }

  @Test
  fun aStudentWhoCancels_stopsBeingAnAttendee() =
      runTest(main.dispatcher) {
        registrations.seedRegistration(event.id, student.uid)
        val values = viewers(detail())

        registrations.cancel(event.id)
        runCurrent()

        assertNull(values.last())
      }

  @Test
  fun anOrganizer_isAnOrganizer_studentOrAssociation() =
      runTest(main.dispatcher) {
        val own = event.copy(organizerIds = listOf(student.uid))

        assertEquals(AlbumViewer.Organizer, viewers(detail(event = own)).last())
        assertEquals(AlbumViewer.Organizer, viewers(detail(event = own), isStudent = false).last())
      }

  @Test
  fun anyoneElse_isNoViewer() =
      runTest(main.dispatcher) {
        // Not registered.
        assertNull(viewers(detail()).last())
        registrations.seedRegistration(event.id, student.uid)
        // Registered, but not a verified EPFL student, or an association.
        assertNull(viewers(detail(user = student.copy(isEmailVerified = false))).last())
        assertNull(viewers(detail(user = student.copy(email = "fixture@example.org"))).last())
        assertNull(viewers(detail(), isStudent = false).last())
        assertNull(viewers(detail(user = null)).last())
      }
}
