// Contributors: Claude (Opus 5.5, Anthropic) (wrote these tests of the entrance QR scan, #470;
// read the camera-off text from its resource, #470 review); Ayoub Fechtane (directed and owns
// them).
// Contributors: OpenAI Codex (covered unavailable scanner Settings, #664).
package com.polysocial.ui.event.checkin

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.checkin.FakeCheckInRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.location.FakeLocationService
import com.polysocial.model.network.FakeNetworkMonitor
import com.polysocial.ui.friend.CameraAccess
import com.polysocial.ui.friend.QrScanner
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.MainDispatcherRule
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A camera that reports codes by hand, since CI's emulators have none. */
private class FakeQrScanner : QrScanner {
  var scanning: Boolean? = null
  var onCode: ((String) -> Unit)? = null

  @Composable
  override fun Camera(
      scanning: Boolean,
      torchOn: Boolean,
      onCode: (String) -> Unit,
      onError: () -> Unit,
      modifier: Modifier,
  ) {
    this.scanning = scanning
    this.onCode = onCode
    Box(modifier)
  }
}

/** Scan entrance QR (#470): its states on screen, and the whole scan from the check-in screen. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp")
class EntranceScanScreenTest {
  @get:Rule(order = 0) val main = MainDispatcherRule(UnconfinedTestDispatcher())
  @get:Rule(order = 1) val compose = createAndroidComposeRule<ComponentActivity>()

  private val scanner = FakeQrScanner()
  private val calls = mutableListOf<String>()
  private val tags = EntranceScanTags.scanner
  private var settingsAvailable = true

  private fun show(state: EntranceScanState, access: CameraAccess = CameraAccess.GRANTED) {
    compose.setContent {
      PolySocialTheme {
        EntranceScanScreen(
            state = state,
            access = access,
            scanner = scanner,
            onClose = { calls += "close" },
            onCode = { calls += "code" },
            onCameraError = { calls += "camera error" },
            onSheetAction = { calls += "action" },
            onOpenSettings = {
              calls += "settings"
              settingsAvailable
            },
        )
      }
    }
  }

  @Test
  fun scanning_showsTheLiveCameraWithTheEntranceTexts() {
    show(EntranceScanState.Scanning)

    compose.onNodeWithTag(tags.camera).assertIsDisplayed()
    compose.onNodeWithText("Scan the entrance QR code").assertIsDisplayed()
    compose.onNodeWithTag(tags.sheet).assertDoesNotExist()
    assertEquals(true, scanner.scanning)
  }

  @Test
  fun saving_pausesTheCamera_underASpinner() {
    show(EntranceScanState.Saving)

    compose.onNodeWithTag(tags.loading).assertIsDisplayed()
    assertEquals(false, scanner.scanning)
  }

  @Test
  fun eachProblem_showsItsSheet_withItsActionAndTheWayBack() {
    val state = mutableStateOf<EntranceScanState>(EntranceScanState.Scanning)
    compose.setContent {
      PolySocialTheme {
        EntranceScanScreen(
            state = state.value,
            access = CameraAccess.GRANTED,
            scanner = scanner,
            onClose = { calls += "close" },
            onCode = {},
            onCameraError = {},
            onSheetAction = { calls += "action" },
            onOpenSettings = { true },
        )
      }
    }
    val sheets =
        listOf(
            EntranceScanProblem.INVALID_CODE to ("Can’t use this code" to "Scan again"),
            EntranceScanProblem.WRONG_EVENT to ("Wrong event" to "Scan again"),
            EntranceScanProblem.EXPIRED to ("This code has expired" to "Scan again"),
            EntranceScanProblem.OFFLINE to ("You’re offline" to "Try again"),
            EntranceScanProblem.FAILED to ("Couldn’t confirm your check-in" to "Scan again"),
            EntranceScanProblem.CAMERA_FAILED to ("Camera couldn’t start" to "Try again"),
        )
    for ((problem, texts) in sheets) {
      compose.runOnIdle { state.value = EntranceScanState.Problem(problem) }
      compose.onNodeWithTag(tags.sheetTitle).assertTextEquals(texts.first)
      compose.onNodeWithText(texts.second).assertIsDisplayed()
      compose.onNodeWithTag(tags.sheetAction).performClick()
      compose.onNodeWithTag(tags.back).performClick()
    }

    assertEquals(List(sheets.size) { listOf("action", "close") }.flatten(), calls)
    assertEquals("The camera is paused under a sheet", false, scanner.scanning)
  }

  @Test
  fun unavailableSettings_leavesTheScannerClosedAndLetsTheStudentRetry() {
    settingsAvailable = false
    show(EntranceScanState.Scanning, CameraAccess.DENIED)

    compose.onNodeWithTag(tags.openSettings).performClick()
    compose.onNodeWithText("Couldn’t open Settings.").assertIsDisplayed()
    compose.onNodeWithTag(tags.camera).assertDoesNotExist()

    compose.runOnIdle { settingsAvailable = true }
    compose.onNodeWithTag(tags.openSettings).performClick()
    compose.onNodeWithText("Couldn’t open Settings.").assertDoesNotExist()
  }

  @Test
  fun aDeniedCamera_showsCameraAccessIsOff_withSettingsAndTheWayBack() {
    show(EntranceScanState.Scanning, CameraAccess.DENIED)

    compose.onNodeWithTag(tags.cameraOff).assertIsDisplayed()
    compose
        .onNodeWithText(compose.activity.getString(R.string.check_in_scan_camera_off_body))
        .assertIsDisplayed()
    compose.onNodeWithTag(tags.openSettings).performClick()
    compose.onNodeWithTag(tags.back).performClick()
    compose.onNodeWithTag(tags.close).performClick()

    assertEquals(listOf("settings", "close", "close"), calls)
  }

  // The whole scan, from the check-in screen (CheckInRoute)

  private val start = Instant.parse("2026-11-25T19:00:00Z")
  private val event =
      validEvent(title = "Balélec warm-up", startTime = start)
          .copy(id = "venue-event", locationName = "Satellite", endTime = start.plusSeconds(3600))
  private val entry =
      CheckInEntry(
          event,
          CheckInTarget(event, "test-student"),
          CheckInAvailability.OPEN,
          ZoneOffset.UTC,
      )

  private val requested = mutableListOf<Any?>()

  /** A permission dialog that answers at once that the camera is allowed. */
  private val allowing =
      object : ActivityResultRegistryOwner {
        override val activityResultRegistry =
            object : ActivityResultRegistry() {
              override fun <I, O> onLaunch(
                  requestCode: Int,
                  contract: ActivityResultContract<I, O>,
                  input: I,
                  options: ActivityOptionsCompat?,
              ) {
                requested += input
                dispatchResult(requestCode, true)
              }
            }
      }

  @Test
  fun scanningTheEntranceCode_fromTheCheckInScreen_checksTheStudentIn() {
    val repository =
        FakeCheckInRepository(currentUid = "test-student", now = start).apply {
          readableEvents += event
          seedRegistration(event.id, "test-student")
          acceptedTokens += TOKEN
        }
    val viewModel =
        CheckInViewModel(
            FakeLocationService(),
            repository,
            FakeNetworkMonitor(),
            Clock.fixed(start, ZoneOffset.UTC),
        )
    var back = 0
    compose.setContent {
      PolySocialTheme {
        CompositionLocalProvider(LocalActivityResultRegistryOwner provides allowing) {
          CheckInRoute(
              entry = entry,
              onBack = { back++ },
              onOpenGroup = null,
              viewModel = viewModel,
              scanner = scanner,
          )
        }
      }
    }
    assertEquals("No camera before the tap", emptyList<Any?>(), requested)

    compose.onNodeWithTag(CheckInTags.QR).performClick()
    compose.onNodeWithTag(tags.camera).assertIsDisplayed()
    assertEquals(listOf(Manifest.permission.CAMERA), requested)

    compose.onNodeWithTag(tags.close).performClick()
    compose.onNodeWithTag(CheckInTags.LOCATION).assertIsDisplayed()
    assertEquals("Close leaves the scanner, not the check-in", 0, back)

    compose.onNodeWithTag(CheckInTags.QR).performClick()
    val report = checkNotNull(scanner.onCode)
    compose.runOnIdle { report("polysocial://checkin/venue-event/$TOKEN") }

    compose.onNodeWithText("You’re checked in").assertIsDisplayed()
    assertEquals(start, repository.checkInOf(event.id, "test-student"))
  }

  private companion object {
    const val TOKEN = "abcdefghijklmnopqrstuv"
  }
}
