// Contributors: Claude (Opus 5.5, Anthropic) (the members' check-ins, #471); Ayoub Fechtane
// (directed and owns it).
package com.polysocial.ui.group

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.CheckInStatus
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.model.user.FakeProfilePhotoRepository
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.model.user.PublicProfile
import com.polysocial.ui.event.detail.EventDetailViewModel
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * [YourGroupViewModel]'s members' check-ins (#471): shown from the window's opening, live, one
 * status per member, and never failing the screen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class YourGroupCheckInsTest {
  @get:Rule val main = MainDispatcherRule()

  private val events =
      FakeEventRepository().apply { seed(validEvent(startTime = START).copy(id = EVENT)) }
  private val groups = FakeGroupRepository(ME).apply { readableEventIds += EVENT }
  private val profiles =
      FakePublicProfileRepository(
          mutableMapOf(
              ME to PublicProfile(ME, "Test Student", "IN", "BA3"),
              PEER to PublicProfile(PEER, "Test Peer", "SC", "BA4"),
          )
      )
  private val checkIns = FakeCheckInRepository(currentUid = ME)
  private val network = FakeNetworkMonitor()

  @Test
  fun beforeTheWindow_noCheckInIsShown_thenTheyAppearWhenItOpens() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        // One minute before the window opens (30 min before the start).
        val viewModel = watch(at = START.minusSeconds(31 * 60))

        assertTrue(viewModel.state.value.roster is GroupRoster.Members)
        assertNull(viewModel.state.value.checkIns)

        advanceTimeBy(60_001)
        runCurrent()
        assertEquals(
            GroupCheckIns(
                mapOf(ME to MemberCheckIn.NotCheckedIn, PEER to MemberCheckIn.NotCheckedIn)
            ),
            viewModel.state.value.checkIns,
        )
      }

  @Test
  fun duringTheWindow_aMembersCheckInShowsLiveWithItsLocalTime() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        val viewModel = watch(at = START)
        assertEquals(0, viewModel.state.value.checkIns?.checkedIn)

        // 19:04 UTC is 20:04 in Zurich in March.
        checkIns.seedCheckIn(EVENT, PEER, Instant.parse("2026-03-02T19:04:00Z"))
        runCurrent()

        val shown = viewModel.state.value.checkIns!!
        assertEquals(MemberCheckIn.CheckedIn(LocalTime.of(20, 4)), shown.members[PEER])
        assertEquals(MemberCheckIn.NotCheckedIn, shown.members[ME])
        assertEquals(1, shown.checkedIn)
      }

  @Test
  fun afterTheWindowCloses_theCheckInsStayShown() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        checkIns.seedCheckIn(EVENT, ME, START)
        // validEvent ends 2 h after its start, so this is an hour after the window closed.
        val viewModel = watch(at = START.plusSeconds(3 * 3600))

        assertEquals(1, viewModel.state.value.checkIns?.checkedIn)
      }

  @Test
  fun aMemberWhoLeaves_disappearsWithTheirCheckIn() =
      runTest(main.dispatcher) {
        val group = groups.seedGroup(EVENT, listOf(ME, PEER))
        checkIns.seedCheckIn(EVENT, PEER, START)
        val viewModel = watch(at = START)
        assertEquals(1, viewModel.state.value.checkIns?.checkedIn)

        groups.currentUid = PEER
        groups.leaveGroup(EVENT, group.id)
        groups.currentUid = ME
        runCurrent()

        assertEquals(
            GroupCheckIns(mapOf(ME to MemberCheckIn.NotCheckedIn)),
            viewModel.state.value.checkIns,
        )
      }

  @Test
  fun aCheckInThatCantBeRead_leavesOnlyThatMemberWithoutAStatus() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        checkIns.unreadableUids += PEER
        val viewModel = watch(at = START)

        val state = viewModel.state.value
        assertTrue(state.roster is GroupRoster.Members)
        assertEquals(GroupCheckIns(mapOf(ME to MemberCheckIn.NotCheckedIn)), state.checkIns)
      }

  @Test
  fun aListenerThatThrows_leavesThatMemberWithoutAStatus() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        val throwing =
            object : CheckInRepository by checkIns {
              override fun observeCheckIn(eventId: String, uid: String): Flow<CheckInStatus> =
                  if (uid == PEER) flow { error("Listener failed") }
                  else checkIns.observeCheckIn(eventId, uid)
            }
        val viewModel = watch(at = START, repository = throwing)

        assertEquals(
            GroupCheckIns(mapOf(ME to MemberCheckIn.NotCheckedIn)),
            viewModel.state.value.checkIns,
        )
      }

  @Test
  fun aSlowCheckIn_doesntHoldBackTheOthers() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        checkIns.seedCheckIn(EVENT, ME, START)
        val slow =
            object : CheckInRepository by checkIns {
              override fun observeCheckIn(eventId: String, uid: String): Flow<CheckInStatus> =
                  if (uid == PEER) flow { awaitCancellation() }
                  else checkIns.observeCheckIn(eventId, uid)
            }
        val viewModel = watch(at = START, repository = slow)

        val shown = viewModel.state.value.checkIns!!
        assertEquals(setOf(ME), shown.members.keys)
        assertEquals(1, shown.checkedIn)
      }

  @Test
  fun anEventThatCantBeRead_showsNoCheckIns() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        events.deniedIds += EVENT
        val viewModel = watch(at = START)

        assertTrue(viewModel.state.value.roster is GroupRoster.Members)
        assertNull(viewModel.state.value.checkIns)
      }

  @Test
  fun offline_theCheckInsStillShow() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        checkIns.seedCheckIn(EVENT, PEER, START)
        network.online = false
        val viewModel = watch(at = START)

        assertTrue(viewModel.state.value.offline)
        assertEquals(1, viewModel.state.value.checkIns?.checkedIn)
      }

  @Test
  fun offline_aMemberMissingFromTheCache_hasNoStatus_insteadOfNotCheckedIn() =
      runTest(main.dispatcher) {
        groups.seedGroup(EVENT, listOf(ME, PEER))
        // The peer may have checked in on another device while this one was offline.
        checkIns.unconfirmedUids += PEER
        network.online = false
        val viewModel = watch(at = START)

        assertEquals(
            GroupCheckIns(mapOf(ME to MemberCheckIn.NotCheckedIn)),
            viewModel.state.value.checkIns,
        )

        // Their check-in reaches this device.
        checkIns.seedCheckIn(EVENT, PEER, START)
        runCurrent()
        assertEquals(1, viewModel.state.value.checkIns?.checkedIn)
      }

  private fun TestScope.watch(
      at: Instant,
      repository: CheckInRepository = checkIns,
  ): YourGroupViewModel {
    val viewModel =
        YourGroupViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to EVENT)),
            events,
            groups,
            profiles,
            FakeProfilePhotoRepository(ME),
            repository,
            FakeAuthRepository(AuthUser(ME, "test@epfl.ch", true)),
            network,
            Clock.fixed(at, ZoneId.of("Europe/Zurich")),
        )
    backgroundScope.launch { viewModel.state.collect {} }
    runCurrent()
    return viewModel
  }

  private companion object {
    const val ME = "me"
    const val PEER = "peer"
    const val EVENT = "concert"
    val START: Instant = Instant.parse("2026-03-02T19:00:00Z")
  }
}
