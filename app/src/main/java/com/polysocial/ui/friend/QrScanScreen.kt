// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared student UI primitives, #475).
// Contributors: Claude Opus 5.5 (drafted Scan a friend's code from Figma section 15 and its #359
// states, which this file holds); Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (shared it with the entrance QR scan, #470); Ayoub
// Fechtane (directed and owns that change).
// Contributors: Gemini 4 Neon (high), under @LucasPintoRicardo's supervision and approval
// (full-screen camera preview with translucent viewfinder scrim overlay, #687).
// Contributors: Claude (Opus 5.5, Anthropic) (the camera-denied state on a short screen, #664);
// Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.ui.friend

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.polysocial.R
import com.polysocial.ui.common.PrimaryButton
import com.polysocial.ui.common.screenTextStyle
import com.polysocial.ui.profile.PrivacyHeader
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.WarningSoft

/** Whether the scanner may use the camera. */
enum class CameraAccess {
  /** Not granted yet: the system dialog is up, or about to be. */
  ASKING,
  GRANTED,
  DENIED,
}

/**
 * The camera permission of a scanner screen (#359): asked when the screen opens, never before, and
 * read again each time the screen resumes, so the scanner comes back by itself once the student
 * allowed the camera in Settings.
 */
@Composable
fun rememberCameraAccess(): CameraAccess {
  val context = LocalContext.current
  var granted by rememberSaveable { mutableStateOf(context.hasCameraPermission()) }
  var asked by rememberSaveable { mutableStateOf(false) }
  val request =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asked = true
      }
  LaunchedEffect(Unit) { if (!granted && !asked) request.launch(Manifest.permission.CAMERA) }
  // Back from Settings: the camera may have been allowed there.
  LifecycleResumeEffect(Unit) {
    granted = context.hasCameraPermission()
    onPauseOrDispose {}
  }
  return when {
    granted -> CameraAccess.GRANTED
    asked -> CameraAccess.DENIED
    else -> CameraAccess.ASKING
  }
}

internal fun Context.hasCameraPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED

/** The texts that tell one scanner screen from another (#359's friend code, #470's entrance). */
data class QrScanTexts(
    @StringRes val title: Int,
    @StringRes val heading: Int,
    @StringRes val hint: Int,
    @StringRes val loading: Int,
    @StringRes val cameraOffBody: Int,
    /**
     * The outlined button under each sheet and "Camera access is off", which leaves the scanner.
     */
    @StringRes val back: Int,
)

/** The test tags of one scanner screen, so each screen keeps its own. */
data class QrScanTags(
    val title: String,
    val close: String,
    val camera: String,
    val loading: String,
    val torch: String,
    val cameraOff: String,
    val openSettings: String,
    val sheet: String,
    val sheetTitle: String,
    val sheetAction: String,
    val back: String,
    val viewfinder: String = "${camera}_viewfinder",
)

/** A sheet over the paused camera: why a scan did nothing, and its [action] (Scan again). */
data class QrScanSheet(
    @StringRes val title: Int,
    @StringRes val body: Int,
    @StringRes val action: Int,
)

/**
 * A QR scanner screen, as Figma section 15 draws Scan a friend's code (#336, #359) and section 20
 * reuses it for the entrance QR (#470): the dark camera with its frame and torch, "Camera access is
 * off" while [access] is denied, and a [sheet] over the paused camera. The camera reads codes only
 * while [scanning], and shows a spinner while [loading]; a camera that [cameraFailed] is left out,
 * so its sheet's Try again starts a new one.
 */
@Composable
fun QrScanContent(
    texts: QrScanTexts,
    tags: QrScanTags,
    access: CameraAccess,
    scanner: QrScanner,
    scanning: Boolean,
    loading: Boolean,
    cameraFailed: Boolean,
    sheet: QrScanSheet?,
    onClose: () -> Unit,
    onCode: (String) -> Unit,
    onCameraError: () -> Unit,
    onSheetAction: () -> Unit,
    onOpenSettings: () -> Unit,
) {
  Box(Modifier.fillMaxSize()) {
    if (access == CameraAccess.DENIED) {
      CameraOff(texts, tags, onClose, onOpenSettings)
    } else {
      CameraView(
          texts,
          tags,
          access == CameraAccess.GRANTED && !cameraFailed,
          scanner,
          scanning,
          loading,
          onClose,
          onCode,
          onCameraError,
      )
      if (sheet != null) ProblemSheet(texts, tags, sheet, onSheetAction, onClose)
    }
  }
}

/**
 * Figma "Scan a friend's code · Camera": full-screen live camera behind a translucent dark scrim
 * with a clear rounded viewfinder window, white corner guides, and torch (#687).
 */
@Composable
private fun CameraView(
    texts: QrScanTexts,
    tags: QrScanTags,
    showCamera: Boolean,
    scanner: QrScanner,
    scanning: Boolean,
    loading: Boolean,
    onClose: () -> Unit,
    onCode: (String) -> Unit,
    onCameraError: () -> Unit,
) {
  var torchOn by rememberSaveable { mutableStateOf(false) }
  var containerPosition by remember { mutableStateOf(Offset.Zero) }
  var viewfinderInRoot by remember { mutableStateOf<Rect?>(null) }
  val viewfinderCutout = viewfinderInRoot?.translate(-containerPosition.x, -containerPosition.y)
  Box(
      Modifier.fillMaxSize().background(Ink).onGloballyPositioned {
        containerPosition = it.positionInRoot()
      }
  ) {
    if (showCamera) {
      scanner.Camera(
          scanning = scanning,
          torchOn = torchOn,
          onCode = onCode,
          onError = onCameraError,
          modifier = Modifier.fillMaxSize().testTag(tags.camera),
      )
      CameraScrimOverlay(viewfinderCutout)
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
      ScanHeader(texts.title, tags, onClose, dark = true)
      // Scrolls in a short window (landscape), so the torch below always stays on screen.
      Column(
          Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
          horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Spacer(Modifier.height(128.dp))
        Box(
            Modifier.size(240.dp).testTag(tags.viewfinder).onGloballyPositioned {
              viewfinderInRoot = it.boundsInRoot()
            },
            contentAlignment = Alignment.Center,
        ) {
          if (!showCamera) {
            Box(
                Modifier.fillMaxSize()
                    .background(CameraSurface, RoundedCornerShape(ViewfinderRadius))
            )
          }
          ViewfinderCorners()
          if (loading) LoadingOverlay(texts.loading, tags.loading)
        }
        Spacer(Modifier.height(27.dp))
        Text(
            stringResource(texts.heading),
            color = Bg,
            style = screenTextStyle(20, 25.2f, FontWeight.ExtraBold),
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(texts.hint),
            color = CameraHint,
            textAlign = TextAlign.Center,
            style = screenTextStyle(14, 21f),
            modifier = Modifier.padding(horizontal = 30.dp),
        )
      }
      Spacer(Modifier.height(16.dp))
      TorchButton(torchOn, tags.torch) { torchOn = !torchOn }
      Spacer(Modifier.height(31.dp))
    }
  }
}

/**
 * Dims the full-screen camera preview outside the rounded [cutout] window, leaving the viewfinder
 * area completely clear. Uses [ClipOp.Difference] rather than a clear blend mode so it renders
 * reliably over both SurfaceView and TextureView camera previews without allocating two paths per
 * frame.
 */
@Composable
private fun CameraScrimOverlay(cutout: Rect?) {
  Canvas(Modifier.fillMaxSize()) {
    if (cutout != null && !cutout.isEmpty) {
      val window =
          Path().apply { addRoundRect(RoundRect(cutout, CornerRadius(ViewfinderRadius.toPx()))) }
      clipPath(window, ClipOp.Difference) { drawRect(CameraScrim) }
    } else {
      drawRect(CameraScrim)
    }
  }
}

/** The frame's four white corners and Figma's red scan line, drawn over the camera. */
@Composable
private fun BoxScope.ViewfinderCorners() {
  Canvas(Modifier.matchParentSize()) {
    val stroke = 3.dp.toPx()
    val arm = 46.dp.toPx()
    val radius = ViewfinderRadius.toPx()
    val inset = -stroke / 2
    val right = size.width - inset
    val bottom = size.height - inset
    for ((corner, start, sweep) in
        listOf(
            Triple(Offset(inset, inset), 180f, 90f),
            Triple(Offset(right - radius * 2, inset), 270f, 90f),
            Triple(Offset(inset, bottom - radius * 2), 90f, 90f),
            Triple(Offset(right - radius * 2, bottom - radius * 2), 0f, 90f),
        )) {
      drawArc(
          Bg,
          start,
          sweep,
          useCenter = false,
          topLeft = corner,
          size = androidx.compose.ui.geometry.Size(radius * 2, radius * 2),
          style = Stroke(stroke, cap = StrokeCap.Round),
      )
    }
    val armEnd = arm - radius
    drawLine(
        Bg,
        Offset(inset + radius, inset),
        Offset(inset + radius + armEnd, inset),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(right - radius, inset),
        Offset(right - radius - armEnd, inset),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(inset + radius, bottom),
        Offset(inset + radius + armEnd, bottom),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(right - radius, bottom),
        Offset(right - radius - armEnd, bottom),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(inset, inset + radius),
        Offset(inset, inset + radius + armEnd),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(right, inset + radius),
        Offset(right, inset + radius + armEnd),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(inset, bottom - radius),
        Offset(inset, bottom - radius - armEnd),
        stroke,
        StrokeCap.Round,
    )
    drawLine(
        Bg,
        Offset(right, bottom - radius),
        Offset(right, bottom - radius - armEnd),
        stroke,
        StrokeCap.Round,
    )
    val lineY = size.height / 2
    drawLine(
        ScanLine,
        Offset(20.dp.toPx(), lineY),
        Offset(size.width - 20.dp.toPx(), lineY),
        2.dp.toPx(),
    )
  }
}

@Composable
private fun BoxScope.LoadingOverlay(@StringRes text: Int, tag: String) {
  val description = stringResource(text)
  Box(
      Modifier.matchParentSize()
          .background(Ink.copy(alpha = 0.6f), RoundedCornerShape(ViewfinderRadius))
          .testTag(tag)
          .semantics { contentDescription = description },
      contentAlignment = Alignment.Center,
  ) {
    CircularProgressIndicator(color = Bg, strokeWidth = 3.dp)
  }
}

/** Figma's round Torch button under its label. */
@Composable
private fun TorchButton(on: Boolean, tag: String, onToggle: () -> Unit) {
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(
        Modifier.size(56.dp)
            .clip(CircleShape)
            .background(if (on) Bg else CameraSurface)
            .clickable(role = Role.Switch, onClick = onToggle)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
      Icon(
          painterResource(R.drawable.ic_torch),
          contentDescription = stringResource(R.string.scan_friend_torch),
          tint = if (on) Ink else Bg,
          modifier = Modifier.size(22.dp),
      )
    }
    Spacer(Modifier.height(10.dp))
    Text(
        stringResource(R.string.scan_friend_torch),
        color = CameraHint,
        style = screenTextStyle(12, 15.1f),
    )
  }
}

/** The title row: Close and the title, white on the camera, ink on white screens. */
@Composable
internal fun ScanHeader(
    @StringRes title: Int,
    tags: QrScanTags,
    onClose: () -> Unit,
    dark: Boolean,
) {
  PrivacyHeader(
      title,
      tags.title,
      onClose,
      icon = R.drawable.ic_close,
      iconDescription = R.string.scan_friend_close,
      backTag = tags.close,
      color = if (dark) Bg else Ink,
  )
}

/**
 * Figma "Scan a friend's code · Camera denied": why scanning can't start, and the way out. The
 * buttons sit at the bottom whenever everything fits; on a short screen (a phone in
 * landscape, #664) the explanation moves up and the buttons scroll with it, instead of covering it.
 */
@Composable
private fun CameraOff(
    texts: QrScanTexts,
    tags: QrScanTags,
    onClose: () -> Unit,
    onOpenSettings: () -> Unit,
) {
  Column(Modifier.fillMaxSize().background(Bg).testTag(tags.cameraOff)) {
    ScanHeader(texts.title, tags, onClose, dark = false)
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
      val topGap = if (maxHeight < COMPACT_HEIGHT) CAMERA_OFF_TOP_COMPACT else CAMERA_OFF_TOP
      // At least the space left, so the buttons sit at the bottom whenever everything fits.
      Column(
          Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
          verticalArrangement = Arrangement.SpaceBetween,
      ) {
        CameraOffExplanation(texts, topGap)
        Actions(
            primary = R.string.scan_friend_open_settings,
            primaryTag = tags.openSettings,
            onPrimary = onOpenSettings,
            back = texts.back,
            backTag = tags.back,
            onBack = onClose,
            top = 24.dp,
        )
      }
    }
  }
}

/** The camera icon, the title and why the camera is needed, [topGap] under the header. */
@Composable
private fun CameraOffExplanation(texts: QrScanTexts, topGap: Dp) {
  Column(
      Modifier.fillMaxWidth().padding(horizontal = 20.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Spacer(Modifier.height(topGap))
    Box(
        Modifier.size(64.dp).background(WarningSoft, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
      androidx.compose.foundation.Image(
          painterResource(R.drawable.ic_camera),
          null,
          Modifier.size(28.dp),
      )
    }
    Spacer(Modifier.height(20.dp))
    Title(R.string.scan_friend_camera_off_title, TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Body(stringResource(texts.cameraOffBody), TextAlign.Center)
  }
}

/** Figma's 150 dp between the header and the camera icon, on its 800 dp frame. */
private val CAMERA_OFF_TOP = 150.dp

/** That gap on a short screen, so the explanation starts near the top. */
private val CAMERA_OFF_TOP_COMPACT = 24.dp

/** Below this height (Material's compact height, a phone in landscape), the screen is short. */
private val COMPACT_HEIGHT = 480.dp

/** Figma's sheet over the paused camera when a scan does nothing (#336 and #359's states). */
@Composable
private fun BoxScope.ProblemSheet(
    texts: QrScanTexts,
    tags: QrScanTags,
    sheet: QrScanSheet,
    onAction: () -> Unit,
    onBack: () -> Unit,
) {
  Box(Modifier.matchParentSize().background(Ink.copy(alpha = 0.6f)))
  Column(
      Modifier.align(Alignment.BottomCenter)
          .fillMaxWidth()
          .background(Bg, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
          .testTag(tags.sheet),
  ) {
    Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
      Box(Modifier.size(width = 36.dp, height = 4.dp).background(Border, RoundedCornerShape(2.dp)))
      Spacer(Modifier.height(13.dp))
      Icon(painterResource(R.drawable.ic_alert), null, Modifier.size(20.dp), tint = AccentText)
      Spacer(Modifier.height(13.dp))
      Title(sheet.title, TextAlign.Start, Modifier.testTag(tags.sheetTitle))
      Spacer(Modifier.height(13.dp))
      Body(stringResource(sheet.body), TextAlign.Start)
    }
    Actions(sheet.action, tags.sheetAction, onAction, texts.back, tags.back, onBack, top = 20.dp)
  }
}

/** Figma's two stacked buttons: a dark primary one, then the way back, outlined. */
@Composable
private fun Actions(
    @StringRes primary: Int,
    primaryTag: String,
    onPrimary: () -> Unit,
    @StringRes back: Int,
    backTag: String,
    onBack: () -> Unit,
    top: Dp = 0.dp,
) {
  Column(Modifier.padding(start = 20.dp, end = 20.dp, top = top, bottom = 28.dp)) {
    PrimaryButton(stringResource(primary), enabled = true, tag = primaryTag, onClick = onPrimary)
    Spacer(Modifier.height(10.dp))
    Box(
        Modifier.fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .border(BorderStroke(1.dp, Border), RoundedCornerShape(26.dp))
            .background(Bg)
            .clickable(role = Role.Button, onClick = onBack)
            .testTag(backTag),
        contentAlignment = Alignment.Center,
    ) {
      Text(stringResource(back), style = MaterialTheme.typography.titleSmall, color = Ink)
    }
  }
}

@Composable
private fun Title(@StringRes text: Int, align: TextAlign, modifier: Modifier = Modifier) {
  Text(
      stringResource(text),
      color = Ink,
      textAlign = align,
      style = screenTextStyle(22, 27.7f, FontWeight.ExtraBold),
      modifier = modifier.fillMaxWidth().semantics { heading() },
  )
}

@Composable
private fun Body(text: String, align: TextAlign) {
  Text(
      text,
      color = Ink2,
      textAlign = align,
      style = screenTextStyle(14, 18f),
      modifier = Modifier.fillMaxWidth(),
  )
}

/** Figma's camera surfaces: the empty preview and the torch's circle. */
private val CameraSurface = Color(0xFF2A2A31)

/** Figma's hint and Torch label on the camera. */
private val CameraHint = Color(0xFFC9C9D1)

/** Figma's red scan line. */
private val ScanLine = Color(0xFFFF6B72)

/**
 * Translucent veil over the full-screen camera outside the viewfinder square (#687). At 0.75 alpha,
 * `CameraHint` still meets WCAG AA (≥4.5:1) even when the camera faces a pure white surface.
 */
private val CameraScrim = Ink.copy(alpha = 0.75f)

/** Shared corner radius of the viewfinder cutout, loading overlay, and corner arcs. */
private val ViewfinderRadius = 24.dp
