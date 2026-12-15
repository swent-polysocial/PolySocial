// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared student UI primitives, #475).
// Contributors: Claude Opus 5.5 (drafted Scan a friend's code from Figma section 15 and its #359
// states and the review fixes; moved its card to StudentProfileCard, #368); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (its card moved to the shared FriendCardScreen, #452).
// Contributors: Claude (Opus 5.5, Anthropic) (its camera, sheets and permission moved to the shared
// QrScanScreen.kt, #470); Ayoub Fechtane (directed and owns that change).
// Contributors: OpenAI Codex (forwarded Settings launch results, #664).
package com.polysocial.ui.friend

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.resources.C
import com.polysocial.ui.common.openAppSettings

/**
 * Navigation boundary for Scan a friend's code (#359): asks for the camera when it opens, never
 * before; a refusal shows "Camera access is off", and the scanner comes back by itself once the
 * permission is granted in Settings. Close, Back and "Back to my code" call [onBack].
 */
@Composable
fun ScanFriendRoute(
    onBack: () -> Unit,
    viewModel: ScanFriendViewModel = hiltViewModel(),
    scanner: QrScanner = CameraQrScanner,
) {
  val context = LocalContext.current
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val access = rememberCameraAccess()
  BackHandler(onBack = onBack)
  ScanFriendScreen(
      state = state,
      access = access,
      scanner = scanner,
      onClose = onBack,
      onCode = viewModel::onCodeScanned,
      onScanAgain = viewModel::onScanAgain,
      onButton = viewModel::onButton,
      onOpenSettings = { context.openAppSettings() },
      onCameraError = viewModel::onCameraError,
  )
}

/**
 * Scan a friend's code, as in Figma section 15 (#336) and its #359 states: the camera, "Camera
 * access is off", a sheet over the paused camera when a scan opens no card, or the scanned
 * student's public profile with the button their friendship gives.
 */
@Composable
fun ScanFriendScreen(
    state: ScanFriendUiState,
    access: CameraAccess,
    scanner: QrScanner,
    onClose: () -> Unit,
    onCode: (String) -> Unit,
    onScanAgain: () -> Unit,
    onButton: () -> Unit,
    onOpenSettings: () -> Boolean,
    onCameraError: () -> Unit,
) {
  Box(Modifier.fillMaxSize().testTag(C.Tag.scan_friend_screen)) {
    if (state is ScanFriendUiState.Card) {
      FriendCardScreen(state.toFriendCard(), onClose, onButton)
    } else {
      val problem = (state as? ScanFriendUiState.Problem)?.problem
      QrScanContent(
          texts = FriendScanTexts,
          tags = FriendScanTags,
          access = access,
          scanner = scanner,
          scanning = state == ScanFriendUiState.Scanning,
          loading = state == ScanFriendUiState.Loading,
          cameraFailed = problem == ScanProblem.CAMERA_FAILED,
          sheet = problem?.sheet,
          onClose = onClose,
          onCode = onCode,
          onCameraError = onCameraError,
          onSheetAction = onScanAgain,
          onOpenSettings = onOpenSettings,
      )
    }
  }
}

private val FriendScanTexts =
    QrScanTexts(
        title = R.string.scan_friend_title,
        heading = R.string.scan_friend_heading,
        hint = R.string.scan_friend_hint,
        loading = R.string.scan_friend_loading,
        cameraOffBody = R.string.scan_friend_camera_off_body,
        back = R.string.scan_friend_back_to_my_code,
    )

/** Scan a friend's code's test tags, also its card's header (FriendCardScreen). */
internal val FriendScanTags =
    QrScanTags(
        title = C.Tag.scan_friend_screen + "_title",
        close = C.Tag.scan_friend_close,
        camera = C.Tag.scan_friend_camera,
        loading = C.Tag.scan_friend_loading,
        torch = C.Tag.scan_friend_torch,
        cameraOff = C.Tag.scan_friend_camera_off,
        openSettings = C.Tag.scan_friend_open_settings,
        sheet = C.Tag.scan_friend_problem,
        sheetTitle = C.Tag.scan_friend_problem_title,
        sheetAction = C.Tag.scan_friend_scan_again,
        back = C.Tag.scan_friend_back_to_my_code,
    )

private val ScanProblem.sheet: QrScanSheet
  get() =
      when (this) {
        ScanProblem.INVALID_CODE ->
            QrScanSheet(
                R.string.scan_friend_invalid_title,
                R.string.scan_friend_invalid_body,
                R.string.scan_friend_scan_again,
            )
        ScanProblem.OWN_CODE ->
            QrScanSheet(
                R.string.scan_friend_own_title,
                R.string.scan_friend_own_body,
                R.string.scan_friend_scan_again,
            )
        ScanProblem.NOT_FOUND ->
            QrScanSheet(
                R.string.scan_friend_not_found_title,
                R.string.scan_friend_not_found_body,
                R.string.scan_friend_scan_again,
            )
        ScanProblem.COULD_NOT_LOAD ->
            QrScanSheet(
                R.string.scan_friend_not_loaded_title,
                R.string.scan_friend_not_loaded_body,
                R.string.scan_friend_scan_again,
            )
        ScanProblem.CAMERA_FAILED ->
            QrScanSheet(
                R.string.scan_friend_camera_failed_title,
                R.string.scan_friend_camera_failed_body,
                R.string.scan_friend_try_again,
            )
      }
