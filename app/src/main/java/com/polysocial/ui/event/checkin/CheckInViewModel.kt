// Contributors: OpenAI Codex (GPT-6.2 Sol, high; check-in flow and session-ended state for #469
// under Lucas Pinto Ricardo’s
// supervision and approval).
// Contributors: Claude (Opus 5.5, Anthropic) (the entrance QR scan, #470; kept the scanner and
// the location check shut while a scanned code is saved, #470 reviews); Ayoub Fechtane (directed
// and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (an unconfirmed check-in as before, #638 review);
// Ayoub Fechtane (directed and owns it).
// Contributors: Gemini 4 Neon (high; split monitor-offline from repository NetworkError on
// check-in and entrance scan, #659, under Lucas Pinto Ricardo's supervision and approval).
package com.polysocial.ui.event.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.polysocial.model.checkin.CheckInRepository
import com.polysocial.model.checkin.CheckInResult
import com.polysocial.model.checkin.CheckInStatus
import com.polysocial.model.checkin.CheckInWindow
import com.polysocial.model.checkin.checkInWindow
import com.polysocial.model.checkin.isAtVenue
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.Event
import com.polysocial.model.location.LocationService
import com.polysocial.model.location.PreciseLocationResult
import com.polysocial.model.network.NetworkMonitor
import com.polysocial.model.qr.QrPayload
import com.polysocial.model.qr.parseQrPayload
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Inputs that affect a pending check-in, independent of unrelated edits to the event. */
internal data class CheckInTarget(
    val eventId: String,
    val uid: String,
    val venue: Coordinates,
    val window: CheckInWindow,
) {
  constructor(event: Event, uid: String) : this(event.id, uid, event.location, checkInWindow(event))
}

internal sealed interface CheckInState {
  enum class Stage : CheckInState {
    LOADING,
    READY,
    AWAITING_PERMISSION,
    CHECKING_LOCATION,
    SAVING,
    DENIED,
    APPROXIMATE_ONLY,
    TOO_FAR,
    NO_FIX,
    TIMED_OUT,
    OFFLINE,
    NETWORK_ERROR,
    STATUS_ERROR,
    SAVE_ERROR,
    WINDOW_CHANGED,
    REGISTRATION_REQUIRED,
    EVENT_UNAVAILABLE,
    SESSION_ENDED,
  }

  data class Confirmed(val time: Instant) : CheckInState

  companion object {
    /**
     * The location's failures, whose screens offer Scan entrance QR next to their own way out: the
     * screen shows the button and [CheckInViewModel.onScanQr] opens the scanner from them.
     */
    val QR_FALLBACK =
        setOf(Stage.DENIED, Stage.APPROXIMATE_ONLY, Stage.TOO_FAR, Stage.NO_FIX, Stage.TIMED_OUT)
  }
}

/** Why a scanned entrance code checked nobody in: the sheets over the paused camera (#470). */
internal enum class EntranceScanProblem {
  /** Not a PolySocial entrance code: a friend code, a web link, damaged text. Nothing written. */
  INVALID_CODE,

  /** Another event's entrance code. Nothing written. */
  WRONG_EVENT,

  /** The rules refused the code: more than 2 minutes old, or never this event's. */
  EXPIRED,

  /** The device is offline: Try again sends the same code again. */
  OFFLINE,

  /** Saving the scanned code hit a repository NetworkError: Try again sends the same code again. */
  NETWORK_ERROR,

  /** Any other failure of the check-in. */
  FAILED,

  /** The camera couldn't start: none on the device, or another app holds it. */
  CAMERA_FAILED,
}

/** What the entrance QR scanner shows over the check-in screen (#470). */
internal sealed interface EntranceScanState {
  /** The camera looks for a code. */
  data object Scanning : EntranceScanState

  /** A code of this event was read and the check-in is being written; the camera is paused. */
  data object Saving : EntranceScanState

  /** The scan checked nobody in; the camera is paused until the sheet's action. */
  data class Problem(val problem: EntranceScanProblem) : EntranceScanState
}

/**
 * Coordinates one foreground venue check and shows the time returned by the repository.
 *
 * Scan entrance QR (#470) opens [scan] over the check-in screen. The camera hands each code it
 * reads to [onCodeScanned]; the first one is handled and the rest ignored until the sheet's action,
 * like Scan a friend's code. A code that isn't an entrance code (#337's `parseQrPayload`), or is
 * another event's, is refused before anything is written; this event's code checks the student in
 * with its token, and only the Security Rules can tell whether it expired. A check-in leaves the
 * scanner for the confirmation, as after the location check.
 */
@HiltViewModel
internal class CheckInViewModel
@Inject
constructor(
    private val location: LocationService,
    private val repository: CheckInRepository,
    private val network: NetworkMonitor,
    private val clock: Clock,
) : ViewModel() {
  private val mutableState = MutableStateFlow<CheckInState>(CheckInState.Stage.LOADING)
  val state = mutableState.asStateFlow()

  private val mutableScan = MutableStateFlow<EntranceScanState?>(null)

  /** The entrance QR scanner, or null when the check-in screen shows. */
  val scan = mutableScan.asStateFlow()

  /** The token of the code being checked in with, so Try again sends it again when offline. */
  private var scannedToken: String? = null

  private var target: CheckInTarget? = null
  private var operation: Job? = null

  /**
   * The write of a scanned code, which goes on when the scanner is closed (see [closeScan]) and
   * stops when the screen is: its result is only shown on the screen it was scanned from.
   */
  private var codeSave: Job? = null

  fun open(target: CheckInTarget) {
    if (this.target == target) return
    close()
    this.target = target
    readStatus(target)
  }

  fun close() {
    operation?.cancel()
    codeSave?.cancel()
    target = null
    closeScan()
    mutableState.value = CheckInState.Stage.LOADING
  }

  /** Cancels a pending fix when the app leaves the foreground. */
  fun onStop() {
    if (state.value != CheckInState.Stage.CHECKING_LOCATION) return
    operation?.cancel()
    mutableState.value = CheckInState.Stage.READY
  }

  /**
   * Returns true when the UI should launch Android's location permission prompt. Ignored while a
   * scanned code is being saved, as [onScanQr] is: a location result would replace its check-in.
   */
  fun onLocationAction(preciseGranted: Boolean): Boolean {
    val target = target ?: return false
    if (codeSave?.isActive == true) return false
    when (state.value) {
      CheckInState.Stage.STATUS_ERROR -> {
        readStatus(target)
        return false
      }
      CheckInState.Stage.READY,
      CheckInState.Stage.DENIED,
      CheckInState.Stage.APPROXIMATE_ONLY,
      CheckInState.Stage.TOO_FAR,
      CheckInState.Stage.NO_FIX,
      CheckInState.Stage.TIMED_OUT,
      CheckInState.Stage.OFFLINE,
      CheckInState.Stage.NETWORK_ERROR,
      CheckInState.Stage.SAVE_ERROR,
      CheckInState.Stage.WINDOW_CHANGED -> Unit
      else -> return false
    }
    if (!canStart(target)) return false
    if (!preciseGranted) {
      mutableState.value = CheckInState.Stage.AWAITING_PERMISSION
      return true
    }
    checkLocation(target)
    return false
  }

  fun onPermissionResult(precise: Boolean, approximate: Boolean) {
    val target = target ?: return
    if (state.value != CheckInState.Stage.AWAITING_PERMISSION || !canStart(target)) return
    when {
      precise -> checkLocation(target)
      approximate -> mutableState.value = CheckInState.Stage.APPROXIMATE_ONLY
      else -> mutableState.value = CheckInState.Stage.DENIED
    }
  }

  /**
   * Scan entrance QR: opens the scanner while the screen offers it, but not while a code scanned
   * before the scanner was closed is still being written, since its result would land under it.
   */
  fun onScanQr() {
    if (target == null || codeSave?.isActive == true) return
    if (state.value != CheckInState.Stage.READY && state.value !in CheckInState.QR_FALLBACK) return
    scannedToken = null
    mutableScan.value = EntranceScanState.Scanning
  }

  /** Handles the camera's first code since scanning (re)started; ignores the rest. */
  fun onCodeScanned(raw: String) {
    val target = target ?: return
    if (scan.value != EntranceScanState.Scanning) return
    val code = parseQrPayload(raw) as? QrPayload.CheckIn
    when {
      code == null -> showScanProblem(EntranceScanProblem.INVALID_CODE)
      code.eventId != target.eventId -> showScanProblem(EntranceScanProblem.WRONG_EVENT)
      else -> {
        scannedToken = code.token
        saveScannedCode(target, code.token)
      }
    }
  }

  /** The camera couldn't start. Shown only while scanning, so a late error hides nothing. */
  fun onCameraError() {
    if (scan.value == EntranceScanState.Scanning) {
      showScanProblem(EntranceScanProblem.CAMERA_FAILED)
    }
  }

  /**
   * The sheet's action: Try again sends the same code when offline, else the camera scans again.
   */
  fun onScanSheetAction() {
    val target = target ?: return
    val problem = (scan.value as? EntranceScanState.Problem)?.problem ?: return
    val token = scannedToken
    if (
        (problem == EntranceScanProblem.OFFLINE || problem == EntranceScanProblem.NETWORK_ERROR) &&
            token != null
    ) {
      saveScannedCode(target, token)
    } else {
      scannedToken = null
      mutableScan.value = EntranceScanState.Scanning
    }
  }

  /**
   * Close, Back or the sheet's way back: leaves the scanner for the check-in screen. A check-in
   * being written isn't cancelled, since it may already have reached the server: when it lands, the
   * check-in screen shows it.
   */
  fun closeScan() {
    scannedToken = null
    mutableScan.value = null
  }

  private fun showScanProblem(problem: EntranceScanProblem) {
    mutableScan.value = EntranceScanState.Problem(problem)
  }

  private fun saveScannedCode(target: CheckInTarget, token: String) {
    if (clock.instant() !in target.window) {
      // The window closed while the camera was open: the check-in screen says so.
      closeScan()
      mutableState.value = CheckInState.Stage.READY
      return
    }
    if (!network.isOnline()) {
      showScanProblem(EntranceScanProblem.OFFLINE)
      return
    }
    mutableScan.value = EntranceScanState.Saving
    val save = viewModelScope.launch {
      val problem =
          when (repository.checkInWithCode(target.eventId, token)) {
            CheckInResult.CheckedIn -> {
              // As after the location check, only the stored server time confirms it.
              mutableState.value = statusOf(target, afterWrite = true)
              null
            }
            CheckInResult.CodeExpired -> EntranceScanProblem.EXPIRED
            CheckInResult.NetworkError -> EntranceScanProblem.NETWORK_ERROR
            CheckInResult.UnexpectedError -> EntranceScanProblem.FAILED
            CheckInResult.OutsideWindow -> leaveScanFor(CheckInState.Stage.WINDOW_CHANGED)
            CheckInResult.NotRegistered -> leaveScanFor(CheckInState.Stage.REGISTRATION_REQUIRED)
            CheckInResult.NotFound -> leaveScanFor(CheckInState.Stage.EVENT_UNAVAILABLE)
            CheckInResult.NotSignedIn -> leaveScanFor(CheckInState.Stage.SESSION_ENDED)
          }
      // A scanner closed meanwhile stays closed.
      if (scan.value == EntranceScanState.Saving) {
        // The token stays for an offline sheet's Try again.
        if (problem == null) scannedToken = null
        mutableScan.value = problem?.let { EntranceScanState.Problem(it) }
      }
    }
    operation = save
    codeSave = save
  }

  /** Shows [stage] on the check-in screen: the scanner's sheets offer no way out of it. */
  private fun leaveScanFor(stage: CheckInState.Stage): EntranceScanProblem? {
    mutableState.value = stage
    return null
  }

  private fun canStart(target: CheckInTarget): Boolean {
    if (clock.instant() !in target.window) {
      mutableState.value = CheckInState.Stage.READY
      return false
    }
    if (!network.isOnline()) {
      mutableState.value = CheckInState.Stage.OFFLINE
      return false
    }
    return true
  }

  private fun readStatus(target: CheckInTarget) {
    mutableState.value = CheckInState.Stage.LOADING
    operation = viewModelScope.launch { mutableState.value = statusOf(target, afterWrite = false) }
  }

  private fun checkLocation(target: CheckInTarget) {
    mutableState.value = CheckInState.Stage.CHECKING_LOCATION
    operation = viewModelScope.launch {
      mutableState.value =
          when (val fix = location.currentPreciseLocation()) {
            PreciseLocationResult.PermissionDenied -> CheckInState.Stage.DENIED
            PreciseLocationResult.Unavailable -> CheckInState.Stage.NO_FIX
            PreciseLocationResult.TimedOut -> CheckInState.Stage.TIMED_OUT
            is PreciseLocationResult.Available ->
                if (isAtVenue(fix.coordinates, fix.accuracyMeters, target.venue)) {
                  saveCheckIn(target)
                } else {
                  CheckInState.Stage.TOO_FAR
                }
          }
    }
  }

  private suspend fun saveCheckIn(target: CheckInTarget): CheckInState {
    if (!canStart(target)) return state.value
    mutableState.value = CheckInState.Stage.SAVING
    return when (repository.checkIn(target.eventId)) {
      // The observer starts only after the transaction returns success, so it cannot show an
      // optimistic timestamp while the server is still deciding.
      CheckInResult.CheckedIn -> statusOf(target, afterWrite = true)
      CheckInResult.OutsideWindow -> CheckInState.Stage.WINDOW_CHANGED
      CheckInResult.NetworkError -> CheckInState.Stage.NETWORK_ERROR
      CheckInResult.NotRegistered -> CheckInState.Stage.REGISTRATION_REQUIRED
      CheckInResult.NotFound -> CheckInState.Stage.EVENT_UNAVAILABLE
      CheckInResult.NotSignedIn -> CheckInState.Stage.SESSION_ENDED
      // A location check-in has no code, so this can't happen; it's a failed save if it does.
      CheckInResult.CodeExpired,
      CheckInResult.UnexpectedError -> CheckInState.Stage.SAVE_ERROR
    }
  }

  private suspend fun statusOf(target: CheckInTarget, afterWrite: Boolean): CheckInState {
    val status =
        withTimeoutOrNull(STATUS_TIMEOUT_MILLIS) {
          val updates = repository.observeCheckIn(target.eventId, target.uid)
          if (afterWrite) {
            updates.firstOrNull { it != CheckInStatus.NotCheckedIn && it != CheckInStatus.Unknown }
          } else updates.firstOrNull()
        }
    return when (status) {
      is CheckInStatus.CheckedIn -> CheckInState.Confirmed(status.checkedInAt)
      // The student can still check in when only the cache says they haven't, as before.
      CheckInStatus.NotCheckedIn,
      CheckInStatus.Unknown -> CheckInState.Stage.READY
      else -> CheckInState.Stage.STATUS_ERROR
    }
  }

  private companion object {
    const val STATUS_TIMEOUT_MILLIS = 10_000L
  }
}
