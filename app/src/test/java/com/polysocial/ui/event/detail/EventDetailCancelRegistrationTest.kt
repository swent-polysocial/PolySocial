// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude (Sonnet 5.5, Anthropic) wrote these tests of cancelling a registration from
// a group, and of the sheet that asks first, #318.
// Contributors: Gemini 4 Neon (high), under @LucasPintoRicardo's supervision and approval (split
// offline vs network-error cancel-registration reason tests, #659).
// Contributors: Claude (Opus 5.5, Anthropic) (the sheet outside a group, which cancels and reports
// its failures itself, #390; a group joined while the sheet shows, and the Snackbar's Retry after
// rejoining one, and a group joined, or the one just left rejoined after the server confirmed the
// leave, while the cancellation waits, and a rejoin the screen never saw, stopped by the cancel's
// transaction, after Mehdi's reviews); Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.ui.event.detail

import androidx.lifecycle.SavedStateHandle
import com.polysocial.model.association.FakeAssociationNames
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.group.GroupRepository
import com.polysocial.model.group.GroupWriteResult
import com.polysocial.model.group.MyGroupResult
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.model.registration.CancelRegistrationResult
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.registration.RegistrationRepository
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/**
 * Tapping "✓ Going" asks to cancel the registration (#390). For a student in a group, confirming
 * leaves it first (#318); outside a group, the sheet cancels and shows any failure itself.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EventDetailCancelRegistrationTest {

  @get:Rule val mainDispatcherRule = MainDispatcherRule()

  private val clock = Clock.fixed(Instant.parse("2026-10-01T10:00:00Z"), ZoneId.of("Europe/Zurich"))
  private val events = FakeEventRepository()
  private val registrations =
      FakeRegistrationRepository(currentUid = ME).apply {
        readableEventIds += EVENT
        seedRegistration(EVENT, ME)
      }
  private val groups = FakeGroupRepository(currentUid = ME).apply { readableEventIds += EVENT }

  private val reminders = FakeReminderScheduler(clock)

  private fun TestScope.open(
      groupRepository: GroupRepository = groups,
      online: Boolean = true,
      isOnline: () -> Boolean = { online },
      registrationRepository: RegistrationRepository = registrations,
  ): EventDetailViewModel {
    events.seed(validEvent().copy(id = EVENT, title = "Balélec warm-up"))
    val vm =
        EventDetailViewModel(
            SavedStateHandle(mapOf(EventDetailViewModel.EVENT_ID_ARG to EVENT)),
            events,
            snapshotNetworkMonitor(isOnline),
            FakeAuthRepository(AuthUser(ME, "fictional.student@epfl.ch", true)),
            clock,
            FakeAssociationNames(),
            registrationRepository,
            groupRepository,
            FakePublicProfileRepository(),
            reminders,
        )
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.uiState.collect {} }
    runCurrent()
    return vm
  }

  private val EventDetailViewModel.loaded
    get() = uiState.value as EventDetailUiState.Loaded

  /** [registrations], whose cancel waits for [gate], as when the rules' rate limit holds it. */
  private fun gatedRegistrations(gate: CompletableDeferred<Unit>) =
      object : RegistrationRepository by registrations {
        override suspend fun cancel(
            eventId: String,
            unlessInAGroup: Boolean,
        ): CancelRegistrationResult {
          gate.await()
          return registrations.cancel(eventId, unlessInAGroup)
        }
      }

  @Test
  fun notInAGroup_tappingGoingOnlyAsks_andChangesNothing() = runTest {
    val vm = open()
    assertEquals(Attendance.GOING, vm.loaded.attendance)

    vm.onCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Confirming(inGroup = false), vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
  }

  @Test
  fun notInAGroup_keepGoing_closesTheSheet_andChangesNothing() = runTest {
    val vm = open()
    vm.onCancelRegistration()

    vm.onKeepRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun notInAGroup_confirming_cancelsTheRegistrationAndItsReminder() = runTest {
    val vm = open()
    vm.onReminderToggle(true)
    runCurrent()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(emptySet<String>(), registrations.attendeesOf(EVENT))
    assertEquals(false, vm.loaded.reminderOn)
    assertNull(vm.attendanceFeedback.value)
  }

  @Test
  fun notInAGroup_whileCancelling_theSheetStaysAndCantBeClosed() = runTest {
    val gate = CompletableDeferred<Unit>()
    val vm =
        open(
            registrationRepository =
                object : RegistrationRepository by registrations {
                  override suspend fun cancel(
                      eventId: String,
                      unlessInAGroup: Boolean,
                  ): CancelRegistrationResult {
                    // As when the rate limit makes it wait for a registration made seconds ago.
                    gate.await()
                    return registrations.cancel(eventId, unlessInAGroup)
                  }
                }
        )
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()
    vm.onKeepRegistration()
    vm.onConfirmCancelRegistration()
    vm.onCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Cancelling, vm.registrationSheet.value)
    assertEquals(true, vm.loaded.isSavingAttendance)
    assertEquals(Attendance.GOING, vm.loaded.attendance)

    gate.complete(Unit)
    runCurrent()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun aGroupJoinedWhileTheCancellationWaits_stopsIt_andTheSheetWarnsFirst() = runTest {
    val gate = CompletableDeferred<Unit>()
    val vm = open(registrationRepository = gatedRegistrations(gate))
    vm.onCancelRegistration()
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(CancelRegistrationState.Cancelling, vm.registrationSheet.value)

    // Joined from another device while the cancellation still waits to be sent.
    val joined = groups.seedGroup(EVENT, listOf("lea", ME))
    runCurrent()

    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(false, vm.loaded.isSavingAttendance)
    assertNull(vm.attendanceFeedback.value)
    // The wait ending later sends nothing: the cancellation was stopped.
    gate.complete(Unit)
    runCurrent()
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
    assertEquals(Attendance.GOING, vm.loaded.attendance)

    // A fresh confirmation, with the group's warning shown, leaves it and cancels.
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(listOf("lea"), groups.memberUidsOf(EVENT, joined.id))
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun anotherGroupJoinedWhileTheCancellationWaitsAfterLeaving_stopsIt_andTheSheetWarns() = runTest {
    val left = groups.seedGroup(EVENT, listOf("lea", ME))
    val gate = CompletableDeferred<Unit>()
    val vm = open(registrationRepository = gatedRegistrations(gate))
    vm.onCancelRegistration()
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(listOf("lea"), groups.memberUidsOf(EVENT, left.id))

    val joined = groups.seedGroup(EVENT, listOf("noah", ME))
    runCurrent()
    gate.complete(Unit)
    runCurrent()

    // Never in a group without being registered: the new group stopped the cancellation.
    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(joined.id, vm.loaded.yourGroup?.groupId)
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun theGroupJustLeft_rejoinedWhileTheCancellationWaits_stopsIt_andTheSheetWarns() = runTest {
    val left = groups.seedGroup(EVENT, listOf("lea", ME))
    val gate = CompletableDeferred<Unit>()
    val vm = open(registrationRepository = gatedRegistrations(gate))
    vm.onCancelRegistration()
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(listOf("lea"), groups.memberUidsOf(EVENT, left.id))
    assertNull(vm.loaded.yourGroup)

    // Rejoined from another device while the cancellation still waits to be sent.
    groups.joinGroup(EVENT, left.id)
    runCurrent()
    gate.complete(Unit)
    runCurrent()

    // Not mistaken for the left group still showing: the rejoin stopped the cancellation.
    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(left.id, vm.loaded.yourGroup?.groupId)
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun theGroupJustLeft_showingAgainAfterAFailedRead_isStale_andDoesNotStopIt() = runTest {
    val group = groups.seedGroup(EVENT, listOf("lea", ME))
    val reads = MutableSharedFlow<MyGroupResult>(replay = 1)
    reads.tryEmit(MyGroupResult.Success(group, fromCache = false))
    val gate = CompletableDeferred<Unit>()
    val vm =
        open(
            object : GroupRepository by groups {
              override fun observeMyGroup(eventId: String) = reads
            },
            registrationRepository = gatedRegistrations(gate),
        )
    vm.onCancelRegistration()
    vm.onConfirmCancelRegistration()
    runCurrent()

    // Left, but the read fails (no confirmed absence), then shows the old snapshot again.
    reads.emit(MyGroupResult.NetworkError)
    runCurrent()
    assertNull(vm.loaded.yourGroup)
    reads.emit(MyGroupResult.Success(group, fromCache = false))
    runCurrent()
    gate.complete(Unit)
    runCurrent()

    // Not taken for a rejoin: the cancellation goes through without asking again.
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(emptySet<String>(), registrations.attendeesOf(EVENT))
  }

  @Test
  fun theGroupJustLeft_stillShowingWhileTheCancellationRuns_doesNotStopIt() = runTest {
    val group = groups.seedGroup(EVENT, listOf("lea", ME))
    val vm =
        open(
            object : GroupRepository by groups {
              // Left, but the live read hasn't caught up yet and still shows the group.
              override suspend fun leaveGroup(eventId: String, groupId: String) =
                  GroupWriteResult.Success(groupId)
            }
        )
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(group.id, vm.loaded.yourGroup?.groupId)
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun theGroupJustLeft_rejoinedBeforeTheScreenSawTheLeave_theTransactionStopsIt() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm =
        open(
            object : GroupRepository by groups {
              // Left, but the live read never shows it before the rejoin: no empty snapshot.
              override suspend fun leaveGroup(eventId: String, groupId: String) =
                  GroupWriteResult.Success(groupId)
            }
        )
    // Rejoined from another device: the marker the cancel's transaction reads is back.
    registrations.inGroupEventIds += EVENT
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    // Never in a group without being registered: nothing was cancelled, and the sheet warns.
    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(false, vm.loaded.isSavingAttendance)
    assertNull(vm.attendanceFeedback.value)
  }

  @Test
  fun notInAGroup_networkError_theSheetSaysNothingChanged_withoutASnackbar_andTryAgainWorks() =
      runTest {
        registrations.cancelFailure = CancelRegistrationResult.NetworkError
        val vm = open()
        vm.onCancelRegistration()

        vm.onConfirmCancelRegistration()
        runCurrent()

        assertEquals(
            CancelRegistrationState.Failed(
                CancelRegistrationState.Failed.Reason.NETWORK_ERROR,
                inGroup = false,
            ),
            vm.registrationSheet.value,
        )
        assertEquals(Attendance.GOING, vm.loaded.attendance)
        assertNull(vm.attendanceFeedback.value)

        registrations.cancelFailure = null
        vm.onConfirmCancelRegistration()
        runCurrent()

        assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
        assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
      }

  @Test
  fun notInAGroup_anUnexpectedFailure_keepsTheSheetWithItsReason_andKeepGoingCloses() = runTest {
    registrations.cancelFailure = CancelRegistrationResult.UnexpectedError
    val vm = open()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = false,
        ),
        vm.registrationSheet.value,
    )
    assertNull(vm.attendanceFeedback.value)

    vm.onKeepRegistration()
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun notInAGroup_aFailedReminderCleanup_closesTheSheet_andTheSnackbarSaysIt() = runTest {
    val vm = open()
    vm.onCancelRegistration()
    reminders.fail = true

    vm.onConfirmCancelRegistration()
    runCurrent()

    // The registration is gone, so the sheet has nothing left to ask; the reminder may still fire.
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(
        AttendanceMessage.REMINDER_CLEANUP_FAILED,
        vm.attendanceFeedback.value?.message,
    )
  }

  @Test
  fun tappingGoing_isIgnoredWhenTheStudentIsNotGoing() = runTest {
    registrations.cancel(EVENT)
    val vm = open()
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)

    vm.onCancelRegistration()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
  }

  @Test
  fun inAGroup_cancellingOnlyAsks_andChangesNothing() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm = open()

    vm.onCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun keepGoing_closesTheSheet_andChangesNothing() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm = open()
    vm.onCancelRegistration()

    vm.onKeepRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun confirming_leavesTheGroup_thenCancelsTheRegistration_theOthersStay() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm = open()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertNull(vm.loaded.yourGroup)
    assertEquals(listOf("lea"), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun theLastMember_confirming_deletesTheGroup() = runTest {
    groups.seedGroup(EVENT, listOf(ME))
    val vm = open()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(emptyList<Any>(), groups.groupsOf(EVENT))
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun networkError_theGroupIsntLeft_nothingChanges_andTryAgainWorks() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    groups.writeFailure = GroupWriteResult.NetworkError
    val vm = open()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.NETWORK_ERROR,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)

    groups.writeFailure = null
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun offlineWithUnknownGroup_failsWithOfflineReason() = runTest {
    var online = true
    groups.seedGroup(EVENT, listOf("lea", ME))
    groups.readFailure = FakeGroupRepository.ReadFailure.UNEXPECTED
    val vm = open(isOnline = { online })
    vm.onCancelRegistration()
    runCurrent()

    online = false
    events.readFromCache = true
    events.seed(validEvent().copy(id = EVENT, title = "Balélec warm-up"))
    runCurrent()
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.OFFLINE,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun anUnexpectedFailure_keepsTheSheetWithItsReason_andKeepGoingStillCloses() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    groups.writeFailure = GroupWriteResult.UnexpectedError
    val vm = open()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )

    vm.onKeepRegistration()
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun ifOnlyTheCancellationFails_theStudentIsOutOfTheGroupButStillRegistered_withRetry() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    registrations.cancelFailure = CancelRegistrationResult.NetworkError
    val vm = open()
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    // Never in a group without being registered: the group went first.
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertNull(vm.loaded.yourGroup)
    assertEquals(AttendanceMessage.CANCEL_OFFLINE, vm.attendanceFeedback.value?.message)

    // The Snackbar's Retry cancels straight away: there is no group left to leave.
    registrations.cancelFailure = null
    vm.onRetryCancelRegistration()
    runCurrent()
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun retryingAFailedCancellation_afterRejoiningAGroup_asksAgain_andCancelsNothing() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    registrations.cancelFailure = CancelRegistrationResult.NetworkError
    val vm = open()
    vm.cancelThroughTheSheet()
    runCurrent()
    assertEquals(AttendanceMessage.CANCEL_OFFLINE, vm.attendanceFeedback.value?.message)

    // Back in a group (from another device) while the Snackbar shows.
    registrations.cancelFailure = null
    val rejoined = groups.seedGroup(EVENT, listOf("noah", ME))
    runCurrent()
    vm.onRetryCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
    assertEquals(rejoined.id, vm.loaded.yourGroup?.groupId)
    assertEquals(listOf("noah", ME), groups.memberUidsOf(EVENT, rejoined.id))
  }

  @Test
  fun aGroupJoinedWhileTheNoGroupSheetShows_isNotLeftOnConfirm_theSheetWarnsFirst() = runTest {
    val vm = open()
    vm.onCancelRegistration()
    assertEquals(CancelRegistrationState.Confirming(inGroup = false), vm.registrationSheet.value)

    // Joined from another device while the sheet only warns about the registration.
    val joined = groups.seedGroup(EVENT, listOf("lea", ME))
    runCurrent()
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(listOf("lea", ME), groups.memberUidsOf(EVENT, joined.id))
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))

    // A fresh confirmation, with the group's warning shown, leaves it and cancels.
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
    assertEquals(listOf("lea"), groups.memberUidsOf(EVENT, joined.id))
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
  }

  @Test
  fun aGroupJoinedAfterTheNoGroupSheetFailed_isNotLeftOnTryAgain_theSheetWarnsFirst() = runTest {
    registrations.cancelFailure = CancelRegistrationResult.NetworkError
    val vm = open()
    vm.cancelThroughTheSheet()
    runCurrent()
    assertEquals(
        CancelRegistrationState.Failed(CancelRegistrationState.Failed.Reason.NETWORK_ERROR, false),
        vm.registrationSheet.value,
    )

    registrations.cancelFailure = null
    val joined = groups.seedGroup(EVENT, listOf("lea", ME))
    runCurrent()
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(listOf("lea", ME), groups.memberUidsOf(EVENT, joined.id))
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun confirmingWithoutTheSheet_doesNothing() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm = open()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun aLeaveThatThrows_isAnUnexpectedFailure_notACrash() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm =
        open(
            object : GroupRepository by groups {
              override suspend fun leaveGroup(eventId: String, groupId: String): GroupWriteResult =
                  throw IllegalStateException("a stored field had the wrong type")
            }
        )
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun aCancelledLeave_putsTheSheetBackAsItWas() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm =
        open(
            object : GroupRepository by groups {
              override suspend fun leaveGroup(eventId: String, groupId: String): GroupWriteResult =
                  throw CancellationException("the screen went away")
            }
        )
    vm.onCancelRegistration()

    vm.onConfirmCancelRegistration()
    runCurrent()

    // Not stuck on "Leaving": the confirmation is back, and nothing was cancelled.
    assertEquals(CancelRegistrationState.Confirming(inGroup = true), vm.registrationSheet.value)
    assertEquals(Attendance.GOING, vm.loaded.attendance)
  }

  @Test
  fun theGroupDisappearsWhileTheSheetIsOpen_confirmStillCancelsTheRegistration() = runTest {
    val group = groups.seedGroup(EVENT, listOf("lea", ME))
    val vm = open()
    vm.onCancelRegistration()
    groups.leaveGroup(EVENT, group.id)
    runCurrent()
    assertNull(vm.loaded.yourGroup)

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
  }

  @Test
  fun retryingAfterAFailure_whenTheGroupIsGoneMeanwhile_cancelsWithoutLeaving() = runTest {
    val group = groups.seedGroup(EVENT, listOf("lea", ME))
    groups.writeFailure = GroupWriteResult.NetworkError
    val vm = open()
    vm.onCancelRegistration()
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.NETWORK_ERROR,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )

    // The failure is only on the next write; the group was left from another device.
    groups.writeFailure = null
    groups.leaveGroup(EVENT, group.id)
    groups.writeFailure = GroupWriteResult.NetworkError
    runCurrent()
    assertNull(vm.loaded.yourGroup)

    vm.onConfirmCancelRegistration()
    runCurrent()

    // No leave was needed, so the failing group write never ran.
    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
  }

  @Test
  fun theGroupCantBeRead_cancellingDoesNotCancel_thenRetryAfterTheReadRecovers() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    groups.readFailure = FakeGroupRepository.ReadFailure.NETWORK
    val vm = open()
    assertNull(vm.loaded.yourGroup)

    vm.onCancelRegistration()
    runCurrent()

    // The student is still in a group, so the failed read must not look like "no group".
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)

    // Retry restarts the read. Once it works, the group is known and Retry leaves it, then cancels.
    groups.readFailure = null
    vm.onConfirmCancelRegistration()
    runCurrent()
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(listOf("lea", ME), vm.loaded.yourGroup?.members?.map { it.uid })
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(listOf("lea"), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun theGroupIsStillBeingRead_cancellingDoesNotCancel() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    val vm =
        open(
            object : GroupRepository by groups {
              override fun observeMyGroup(eventId: String) = flowOf(MyGroupResult.Loading)
            }
        )

    vm.onCancelRegistration()
    runCurrent()

    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
  }

  @Test
  fun retryingWhileTheGroupStillCantBeRead_staysFailed_andLeavesNothingCancelled() = runTest {
    groups.seedGroup(EVENT, listOf("lea", ME))
    groups.readFailure = FakeGroupRepository.ReadFailure.UNEXPECTED
    val vm = open()
    vm.onCancelRegistration()
    runCurrent()

    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun anEmptyAnswerFromTheCache_isNotAbsence_untilTheServerAnswers() = runTest {
    val group = groups.seedGroup(EVENT, listOf("lea", ME))
    val serverAnswer = MutableSharedFlow<MyGroupResult>()
    val vm =
        open(
            object : GroupRepository by groups {
              override fun observeMyGroup(eventId: String) = flow {
                // The cache has nothing yet: they joined from another device.
                emit(MyGroupResult.Success(null, fromCache = true))
                emitAll(serverAnswer)
              }
            }
        )
    assertNull(vm.loaded.yourGroup)

    vm.onCancelRegistration()
    runCurrent()

    // Nothing is cancelled on the cache's word: the student is still in a group.
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.UNEXPECTED,
            inGroup = true,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(listOf("lea", ME), groups.groupsOf(EVENT).single().memberUids)

    // The server answers with the group: Retry now leaves it, then cancels.
    serverAnswer.emit(MyGroupResult.Success(group, fromCache = false))
    runCurrent()
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(listOf("lea"), groups.groupsOf(EVENT).single().memberUids)
  }

  @Test
  fun anEmptyAnswerFromTheServer_isAbsence_andAsksAsOutsideAGroup() = runTest {
    val vm =
        open(
            object : GroupRepository by groups {
              override fun observeMyGroup(eventId: String) =
                  flowOf(MyGroupResult.Success(null, fromCache = false))
            }
        )

    vm.onCancelRegistration()
    runCurrent()
    assertEquals(CancelRegistrationState.Confirming(inGroup = false), vm.registrationSheet.value)
    vm.onConfirmCancelRegistration()
    runCurrent()

    assertEquals(Attendance.NOT_GOING, vm.loaded.attendance)
    assertEquals(CancelRegistrationState.Hidden, vm.registrationSheet.value)
  }

  @Test
  fun offlineWithAnEmptyCache_theSheetAsksAsOutsideAGroup_andSaysNothingChanged() = runTest {
    groups.readFromCache = true
    val vm = open(online = false)
    assertNull(vm.loaded.yourGroup)

    vm.onCancelRegistration()
    runCurrent()
    assertEquals(CancelRegistrationState.Confirming(inGroup = false), vm.registrationSheet.value)
    vm.onConfirmCancelRegistration()
    runCurrent()

    // The cancellation can't happen offline, and the student may still be in a group: nothing is
    // cancelled, and the sheet says why.
    assertEquals(
        CancelRegistrationState.Failed(
            CancelRegistrationState.Failed.Reason.OFFLINE,
            inGroup = false,
        ),
        vm.registrationSheet.value,
    )
    assertEquals(Attendance.GOING, vm.loaded.attendance)
    assertEquals(setOf(ME), registrations.attendeesOf(EVENT))
  }

  private companion object {
    const val EVENT = "party"
    const val ME = "me"
  }
}
