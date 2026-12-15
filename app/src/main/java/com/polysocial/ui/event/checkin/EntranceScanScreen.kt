// Contributors: Claude (Opus 5.5, Anthropic) (the entrance QR scan on #359's shared scanner, #470);
// Ayoub Fechtane (directed and owns it).
package com.polysocial.ui.event.checkin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.polysocial.R
import com.polysocial.ui.friend.CameraAccess
import com.polysocial.ui.friend.QrScanContent
import com.polysocial.ui.friend.QrScanSheet
import com.polysocial.ui.friend.QrScanTags
import com.polysocial.ui.friend.QrScanTexts
import com.polysocial.ui.friend.QrScanner

/** The entrance QR scanner's test tags. */
internal object EntranceScanTags {
  const val SCREEN = "entrance_scan_screen"
  val scanner =
      QrScanTags(
          title = "entrance_scan_title",
          close = "entrance_scan_close",
          camera = "entrance_scan_camera",
          loading = "entrance_scan_loading",
          torch = "entrance_scan_torch",
          cameraOff = "entrance_scan_camera_off",
          openSettings = "entrance_scan_open_settings",
          sheet = "entrance_scan_sheet",
          sheetTitle = "entrance_scan_sheet_title",
          sheetAction = "entrance_scan_sheet_action",
          back = "entrance_scan_back",
      )
}

/**
 * Scan entrance QR (#470, Figma section 20): #359's scanner with the entrance code's texts. The
 * camera reads codes only while [state] is scanning; a spinner covers it while the check-in is
 * written; a sheet over the paused camera says why a scan checked nobody in.
 */
@Composable
internal fun EntranceScanScreen(
    state: EntranceScanState,
    access: CameraAccess,
    scanner: QrScanner,
    onClose: () -> Unit,
    onCode: (String) -> Unit,
    onCameraError: () -> Unit,
    onSheetAction: () -> Unit,
    onOpenSettings: () -> Unit,
) {
  val problem = (state as? EntranceScanState.Problem)?.problem
  Box(Modifier.fillMaxSize().testTag(EntranceScanTags.SCREEN)) {
    QrScanContent(
        texts = EntranceScanTexts,
        tags = EntranceScanTags.scanner,
        access = access,
        scanner = scanner,
        scanning = state == EntranceScanState.Scanning,
        loading = state == EntranceScanState.Saving,
        cameraFailed = problem == EntranceScanProblem.CAMERA_FAILED,
        sheet = problem?.sheet,
        onClose = onClose,
        onCode = onCode,
        onCameraError = onCameraError,
        onSheetAction = onSheetAction,
        onOpenSettings = onOpenSettings,
    )
  }
}

private val EntranceScanTexts =
    QrScanTexts(
        title = R.string.check_in_scan_qr,
        heading = R.string.check_in_scan_heading,
        hint = R.string.check_in_scan_hint,
        loading = R.string.check_in_scan_loading,
        cameraOffBody = R.string.check_in_scan_camera_off_body,
        back = R.string.check_in_scan_back,
    )

private val EntranceScanProblem.sheet: QrScanSheet
  get() =
      when (this) {
        EntranceScanProblem.INVALID_CODE ->
            QrScanSheet(
                R.string.check_in_scan_invalid,
                R.string.check_in_scan_invalid_body,
                R.string.scan_friend_scan_again,
            )
        EntranceScanProblem.WRONG_EVENT ->
            QrScanSheet(
                R.string.check_in_scan_wrong_event,
                R.string.check_in_scan_wrong_event_body,
                R.string.scan_friend_scan_again,
            )
        EntranceScanProblem.EXPIRED ->
            QrScanSheet(
                R.string.check_in_scan_expired,
                R.string.check_in_scan_expired_body,
                R.string.scan_friend_scan_again,
            )
        EntranceScanProblem.OFFLINE ->
            QrScanSheet(
                R.string.check_in_offline,
                R.string.check_in_scan_offline_body,
                R.string.check_in_try_again,
            )
        EntranceScanProblem.NETWORK_ERROR ->
            QrScanSheet(
                R.string.check_in_network_error,
                R.string.check_in_scan_network_error_body,
                R.string.check_in_try_again,
            )
        EntranceScanProblem.FAILED ->
            QrScanSheet(
                R.string.check_in_save_error,
                R.string.check_in_scan_failed_body,
                R.string.scan_friend_scan_again,
            )
        EntranceScanProblem.CAMERA_FAILED ->
            QrScanSheet(
                R.string.scan_friend_camera_failed_title,
                R.string.scan_friend_camera_failed_body,
                R.string.scan_friend_try_again,
            )
      }
