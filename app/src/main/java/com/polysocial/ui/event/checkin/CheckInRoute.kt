// Contributors: OpenAI Codex (GPT-6.2 Sol, high; permission UI for #469 under Lucas Pinto Ricardo’s
// supervision and approval).
// Contributors: Claude (Opus 5.5, Anthropic) (the entrance QR scanner, #470); Ayoub Fechtane
// (directed and owns it).
package com.polysocial.ui.event.checkin

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.ui.common.openAppSettings
import com.polysocial.ui.friend.CameraQrScanner
import com.polysocial.ui.friend.QrScanner
import com.polysocial.ui.friend.rememberCameraAccess

@Composable
internal fun CheckInRoute(
    entry: CheckInEntry,
    onBack: () -> Unit,
    onOpenGroup: (() -> Unit)?,
    modifier: Modifier = Modifier,
    viewModel: CheckInViewModel = hiltViewModel(),
    scanner: QrScanner = CameraQrScanner,
) {
  val context = LocalContext.current
  val activity = LocalActivity.current
  val state by viewModel.state.collectAsStateWithLifecycle()
  val scan by viewModel.scan.collectAsStateWithLifecycle()
  val permissions =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
          grants ->
        viewModel.onPermissionResult(
            precise = grants[ACCESS_FINE_LOCATION] == true,
            approximate = grants[ACCESS_COARSE_LOCATION] == true,
        )
      }
  LaunchedEffect(entry.target) { viewModel.open(entry.target) }
  DisposableEffect(viewModel, activity) {
    onDispose { if (activity?.isChangingConfigurations != true) viewModel.close() }
  }
  LifecycleStartEffect(viewModel) { onStopOrDispose { viewModel.onStop() } }
  val scanState = scan
  if (scanState != null) {
    // The scanner asks for the camera only once it opens (#359).
    BackHandler(onBack = viewModel::closeScan)
    EntranceScanScreen(
        state = scanState,
        access = rememberCameraAccess(),
        scanner = scanner,
        onClose = viewModel::closeScan,
        onCode = viewModel::onCodeScanned,
        onCameraError = viewModel::onCameraError,
        onSheetAction = viewModel::onScanSheetAction,
        onOpenSettings = { context.openAppSettings() },
    )
    return
  }
  BackHandler(onBack = onBack)
  CheckInScreen(
      entry = entry,
      state = state,
      modifier = modifier,
      onBack = onBack,
      onOpenGroup = onOpenGroup,
      onSettings = { context.openAppSettings() },
      onScanQr = viewModel::onScanQr,
      onCheck = {
        val grant = ContextCompat.checkSelfPermission(context, ACCESS_FINE_LOCATION)
        if (viewModel.onLocationAction(grant == PERMISSION_GRANTED)) {
          permissions.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
        }
      },
  )
}
