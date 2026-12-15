// Contributors: OpenAI Codex (GPT-6.2 Sol, high; reused the movable test clock, #502).
// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of the entrance QR scan, #470;
// the scanner and the location check staying shut while saving, #470 reviews); Ayoub Fechtane
// (directed and owns them).
package com.polysocial.ui.event.checkin

import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.CheckInResult
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.location.PreciseLocationResult
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.ui.event.checkin.CheckInState.Stage
import com.polysocial.utils.MainDispatcherRule
import com.polysocial.utils.MutableTestClock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

/** The entrance QR scan of [CheckInViewModel] (#470), with a fake repository and no camera. */
@OptIn(ExperimentalCoroutinesApi::class)
class CheckInScanViewModelTest {
  @get:Rule val mainDispatcher = MainDispatcherRule()

  private val start = Instant.parse("2026-11-25T19:00:00Z")
  private val checkedInAt = start.plusSeconds(12)
  private val event =
      validEvent().copy(id = "venue-event", startTime = start, endTime = start.plusSeconds(3600))
  private val uid = "test-student"
  private val target = CheckInTarget(event, uid)
  private val network = FakeNetworkMonitor()
  private val location =
      FakeLocationService(preciseResult = PreciseLocationResult.Available(event.location, 10.0))
  private val repository =
      FakeCheckInRepository(currentUid = uid, now = checkedInAt).apply {
        readableEvents += event
        seedRegistration(event.id, uid)
        acceptedTokens += TOKEN
      }

  private val clock =
      object : MutableTestClock(start, ZoneOffset.UTC) {
        override fun withZone(zone: ZoneId) = this
      }

  private fun viewModel(repository: CheckInRepository = this.repository) =
      CheckInViewModel(location, repository, network, clock)

  /** A view model showing the scanner over a ready check-in screen. */
  private fun kotlinx.coroutines.test.TestScope.scanning(
      repository: CheckInRepository = this@CheckInScanViewModelTest.repository
  ): CheckInViewModel {
    val vm = viewModel(repository)
    vm.open(target)
    runCurrent()
    vm.onScanQr()
    assertEquals(EntranceScanState.Scanning, vm.scan.value)
    return vm
  }

  private fun problem(problem: EntranceScanProblem) = EntranceScanState.Problem(problem)

  @Test
  fun scanEntranceQr_opensTheScanner_onlyWhereTheScreenOffersIt() = runTest {
    val vm = viewModel()
    vm.onScanQr()
    assertNull(vm.scan.value)

    vm.open(target)
    vm.onScanQr()
    assertNull("Not while loading", vm.scan.value)
    runCurrent()

    vm.onScanQr()
    assertEquals(EntranceScanState.Scanning, vm.scan.value)
    vm.closeScan()

    location.preciseResult = PreciseLocationResult.PermissionDenied
    vm.onLocationAction(true)
    runCurrent()
    assertEquals(Stage.DENIED, vm.state.value)
    vm.onScanQr()
    assertEquals(EntranceScanState.Scanning, vm.scan.value)
  }

  @Test
  fun thisEventsCode_checksInWithItsToken_andShowsTheConfirmation() = runTest {
    val vm = scanning()

    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN\n")
    runCurrent()

    assertNull(vm.scan.value)
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
    assertEquals(listOf(TOKEN), repository.scannedTokens)
    assertEquals(checkedInAt, repository.checkInOf(event.id, uid))
  }

  @Test
  fun aCodeThatIsntAnEntranceCode_cantBeUsed_withoutWriting() = runTest {
    val vm = scanning()
    for (raw in
        listOf(
            "polysocial://friend/someone",
            "https://polysocial.example/checkin/venue-event/$TOKEN",
            "polysocial://checkin/venue-event",
            "polysocial://checkin/venue-event/$TOKEN?x=1",
            "",
        )) {
      vm.onCodeScanned(raw)
      assertEquals(raw, problem(EntranceScanProblem.INVALID_CODE), vm.scan.value)
      vm.onScanSheetAction()
      assertEquals(EntranceScanState.Scanning, vm.scan.value)
    }
    assertEquals(emptyList<String>(), repository.scannedTokens)
    assertNull(repository.checkInOf(event.id, uid))
  }

  @Test
  fun anotherEventsCode_isTheWrongEvent_withoutWriting() = runTest {
    val vm = scanning()

    vm.onCodeScanned("polysocial://checkin/other-event/$TOKEN")

    assertEquals(problem(EntranceScanProblem.WRONG_EVENT), vm.scan.value)
    assertEquals(emptyList<String>(), repository.scannedTokens)
  }

  @Test
  fun aCodeTheRulesRefuse_isExpired_andScanAgainScansAnother() = runTest {
    val vm = scanning()

    vm.onCodeScanned("polysocial://checkin/venue-event/$OLD_TOKEN")
    runCurrent()
    assertEquals(problem(EntranceScanProblem.EXPIRED), vm.scan.value)
    assertNull(repository.checkInOf(event.id, uid))
    assertEquals(Stage.READY, vm.state.value)

    vm.onScanSheetAction()
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
  }

  @Test
  fun offline_isRefusedWithoutWriting_andTryAgainSendsTheSameCode() = runTest {
    val vm = scanning()
    network.online = false

    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    assertEquals(problem(EntranceScanProblem.OFFLINE), vm.scan.value)
    assertEquals(emptyList<String>(), repository.scannedTokens)

    vm.onScanSheetAction()
    assertEquals("Still offline", problem(EntranceScanProblem.OFFLINE), vm.scan.value)

    network.online = true
    vm.onScanSheetAction()
    runCurrent()
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
    assertEquals(listOf(TOKEN), repository.scannedTokens)
  }

  @Test
  fun theServerUnreachable_isNetworkError_andTryAgainSendsTheSameCode() = runTest {
    val vm = scanning()
    repository.checkInFailure = CheckInResult.NetworkError

    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    assertEquals(problem(EntranceScanProblem.NETWORK_ERROR), vm.scan.value)

    repository.checkInFailure = null
    vm.onScanSheetAction()
    runCurrent()
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
    assertEquals(listOf(TOKEN, TOKEN), repository.scannedTokens)
  }

  @Test
  fun anotherFailure_isShownOnTheScanner_andScanAgainScans() = runTest {
    val vm = scanning()
    repository.checkInFailure = CheckInResult.UnexpectedError

    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    assertEquals(problem(EntranceScanProblem.FAILED), vm.scan.value)

    vm.onScanSheetAction()
    assertEquals(EntranceScanState.Scanning, vm.scan.value)
  }

  @Test
  fun refusalsTheScannerCantFix_leaveItForTheCheckInScreensState() = runTest {
    for ((result, stage) in
        listOf(
            CheckInResult.NotRegistered to Stage.REGISTRATION_REQUIRED,
            CheckInResult.OutsideWindow to Stage.WINDOW_CHANGED,
            CheckInResult.NotFound to Stage.EVENT_UNAVAILABLE,
            CheckInResult.NotSignedIn to Stage.SESSION_ENDED,
        )) {
      repository.checkInFailure = null
      val vm = scanning()
      repository.checkInFailure = result

      vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
      runCurrent()

      assertNull(result.toString(), vm.scan.value)
      assertEquals(result.toString(), stage, vm.state.value)
      vm.close()
    }
  }

  @Test
  fun onlyTheFirstCode_isHandled_untilTheSheetsAction() = runTest {
    val written = CompletableDeferred<CheckInResult>()
    val gated =
        object : CheckInRepository by repository {
          override suspend fun checkInWithCode(eventId: String, token: String): CheckInResult {
            repository.scannedTokens += token
            return written.await()
          }
        }
    val vm = scanning(gated)

    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    assertEquals(EntranceScanState.Saving, vm.scan.value)
    vm.onCodeScanned("polysocial://checkin/venue-event/$OLD_TOKEN")
    vm.onCodeScanned("polysocial://friend/someone")
    vm.onCameraError()
    assertEquals(EntranceScanState.Saving, vm.scan.value)

    written.complete(CheckInResult.CodeExpired)
    runCurrent()
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    assertEquals(problem(EntranceScanProblem.EXPIRED), vm.scan.value)
    assertEquals(listOf(TOKEN), repository.scannedTokens)
  }

  @Test
  fun aCameraThatCantStart_isShownOnlyWhileScanning_andTryAgainStartsItAgain() = runTest {
    val vm = scanning()

    vm.onCameraError()
    assertEquals(problem(EntranceScanProblem.CAMERA_FAILED), vm.scan.value)

    vm.onScanSheetAction()
    assertEquals(EntranceScanState.Scanning, vm.scan.value)
  }

  @Test
  fun aWindowThatClosedWhileScanning_leavesTheScannerWithoutWriting() = runTest {
    val vm = scanning()
    clock.now = event.endTime!!

    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")

    assertNull(vm.scan.value)
    assertEquals(Stage.READY, vm.state.value)
    assertEquals(emptyList<String>(), repository.scannedTokens)
  }

  @Test
  fun closingTheScannerWhileSaving_keepsItClosed_andStillShowsTheCheckIn() = runTest {
    val written = CompletableDeferred<CheckInResult>()
    val gated =
        object : CheckInRepository by repository {
          override suspend fun checkInWithCode(eventId: String, token: String): CheckInResult {
            written.await()
            return repository.checkInWithCode(eventId, token)
          }
        }
    val vm = scanning(gated)
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()

    vm.closeScan()
    written.complete(CheckInResult.CheckedIn)
    runCurrent()

    assertNull(vm.scan.value)
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
  }

  @Test
  fun scanEntranceQr_whileAClosedScannersCodeIsSaving_staysShut_untilTheCheckInLands() = runTest {
    val gate = CompletableDeferred<Unit>()
    repository.checkInGate = gate
    val vm = scanning()
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    vm.closeScan()

    vm.onScanQr()
    assertNull("Not over a code still being saved", vm.scan.value)
    assertEquals(Stage.READY, vm.state.value)

    gate.complete(Unit)
    runCurrent()
    assertNull(vm.scan.value)
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
    assertEquals(listOf(TOKEN), repository.scannedTokens)
  }

  @Test
  fun checkMyLocation_whileAClosedScannersCodeIsSaving_isIgnored_soTheCheckInStays() = runTest {
    val gate = CompletableDeferred<Unit>()
    repository.checkInGate = gate
    val vm = scanning()
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    vm.closeScan()

    assertEquals(false, vm.onLocationAction(preciseGranted = true))
    runCurrent()
    assertEquals("No fix over a code still being saved", 0, location.preciseRequestCount)
    assertEquals(Stage.READY, vm.state.value)

    gate.complete(Unit)
    runCurrent()
    assertEquals(CheckInState.Confirmed(checkedInAt), vm.state.value)
  }

  @Test
  fun closingTheScreenWhileACodeIsSaving_dropsItsResult() = runTest {
    val gate = CompletableDeferred<Unit>()
    repository.checkInGate = gate
    val vm = scanning()
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    runCurrent()
    vm.closeScan()
    vm.close()

    gate.complete(Unit)
    runCurrent()
    assertEquals("A closed screen shows no result", Stage.LOADING, vm.state.value)
    assertNull(vm.scan.value)
  }

  @Test
  fun closingTheScanner_orTheScreen_leavesTheCheckInScreenAsItWas() = runTest {
    val vm = scanning()
    vm.closeScan()
    assertNull(vm.scan.value)
    assertEquals(Stage.READY, vm.state.value)

    vm.onScanQr()
    vm.close()
    assertNull(vm.scan.value)
    vm.onCodeScanned("polysocial://checkin/venue-event/$TOKEN")
    vm.onScanSheetAction()
    assertNull(vm.scan.value)
    assertEquals(emptyList<String>(), repository.scannedTokens)
  }

  private companion object {
    const val TOKEN = "abcdefghijklmnopqrstuv"
    const val OLD_TOKEN = "oldtoken_oldtoken_old1"
  }
}
