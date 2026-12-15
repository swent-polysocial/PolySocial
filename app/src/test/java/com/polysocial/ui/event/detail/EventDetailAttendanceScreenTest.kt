// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared Kotlin test setup, #502).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared connectivity test doubles, #502).
// Contributors: Claude Opus 5.5 (wrote these tests of "I'm going" on the event detail screen,
// #122; passed the new reminder scheduler fake, second PR of #123; the reminder-cleanup-failed
// Snackbar, #123's second PR review).
// Contributors: Claude (Opus 5.5, Anthropic) (tapping "✓ Going" asks to cancel, also once the event
// has ended, #390); Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.ui.event.detail

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.polysocial.R
import com.polysocial.model.association.FakeAssociationNames
import com.polysocial.model.auth.AuthUser
import com.polysocial.model.auth.FakeAuthRepository
import com.polysocial.model.event.FakeEventRepository
import com.polysocial.model.event.validEvent
import com.polysocial.model.group.FakeGroupRepository
import com.polysocial.model.network.snapshotNetworkMonitor
import com.polysocial.model.registration.CancelRegistrationResult
import com.polysocial.model.registration.FakeRegistrationRepository
import com.polysocial.model.registration.RegisterResult
import com.polysocial.model.reminder.FakeReminderScheduler
import com.polysocial.model.user.FakePublicProfileRepository
import com.polysocial.ui.theme.PolySocialTheme
import com.polysocial.utils.MainDispatcherRule
import com.polysocial.utils.settleCompose
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * "I'm going", "✓ Going" and Cancel registration on the event detail (#122), as in the Figma "Event
 * detail" and "Event detail · registered" frames: first the screen alone, then with its ViewModel
 * and a fake repository.
 */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w360dp-h800dp")
class EventDetailAttendanceScreenTest {

  @get:Rule(order = 0) val mainDispatcherRule = MainDispatcherRule()

  @get:Rule(order = 1) val composeTestRule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()

  private fun string(id: Int) = context.getString(id)

  private val event =
      validEvent(
              startTime = Instant.parse("2026-10-10T13:00:00Z"),
              endTime = Instant.parse("2026-10-10T17:00:00Z"),
          )
          .copy(id = EVENT_ID, createdBy = "organizer", organizerIds = listOf("organizer"))

  private fun loaded(
      attendance: Attendance = Attendance.NOT_GOING,
      saving: Boolean = false,
      isOrganizer: Boolean = false,
      hasEnded: Boolean = false,
      yourGroup: YourGroup? = null,
  ) =
      EventDetailUiState.Loaded(
          EventDetails(
              event,
              LocalDate.of(2026, 10, 10),
              LocalTime.of(13, 0),
              LocalTime.of(17, 0),
              0,
          ),
          isOffline = false,
          isOrganizer = isOrganizer,
          hasEnded = hasEnded,
          yourGroup = yourGroup,
          attendance = attendance,
          isSavingAttendance = saving,
      )

  private val calls = mutableListOf<String>()

  private val actions =
      EventAttendanceActions(
          onImGoing = { calls += "going" },
          onCancelRegistration = { calls += "cancel" },
          onRetryCancelRegistration = { calls += "retryCancel" },
          onRetryReminderCleanup = { calls += "retryReminder" },
          onConfirmCancelRegistration = { calls += "confirmCancel" },
          onKeepRegistration = { calls += "keep" },
          onMessageShown = { calls += "shown ${it.message}" },
      )

  private fun show(
      state: EventDetailUiState.Loaded,
      feedback: AttendanceFeedback? = null,
      registrationSheet: CancelRegistrationState = CancelRegistrationState.Hidden,
  ) {
    composeTestRule.setContent {
      PolySocialTheme {
        EventDetailScreen(
            state,
            onBack = {},
            onRetry = {},
            attendanceFeedback = feedback,
            attendance = actions,
            registrationSheet = registrationSheet,
        )
      }
    }
  }

  private fun node(tag: String) = composeTestRule.onNodeWithTag(tag, useUnmergedTree = true)

  @Test
  fun notGoing_showsImGoingNextToFindAGroup_andTappingItSaysGoing() {
    show(loaded())

    node(EventDetailTags.IM_GOING).assertIsDisplayed().assertIsEnabled()
    composeTestRule.onNodeWithText(string(R.string.event_detail_im_going)).assertIsDisplayed()
    node(EventDetailTags.GOING).assertDoesNotExist()

    node(EventDetailTags.IM_GOING).performClick()
    assertEquals(listOf("going"), calls)
  }

  @Test
  fun notGoing_findAGroupIsGreyedOutAndCantBeTapped() {
    // Matching students for an event nobody confirmed attending doesn't make sense (#244).
    show(loaded())

    node(EventDetailTags.FIND_GROUP).assertIsDisplayed().assertIsNotEnabled()
  }

  @Test
  fun going_findAGroupIsEnabled() {
    show(loaded(Attendance.GOING))

    node(EventDetailTags.FIND_GROUP).assertIsDisplayed().assertIsEnabled()
  }

  @Test
  fun anOrganizer_findAGroupIsAlwaysEnabled() {
    // An organizer counts as going without needing the attendance flow (#244).
    show(loaded(isOrganizer = true))

    node(EventDetailTags.FIND_GROUP).assertIsDisplayed().assertIsEnabled()
  }

  @Test
  fun theTwoButtonsTakeFigmasWidths() {
    show(loaded())

    val going = node(EventDetailTags.IM_GOING).fetchSemanticsNode().boundsInRoot
    val findGroup = node(EventDetailTags.FIND_GROUP).fetchSemanticsNode().boundsInRoot
    // Figma: 137.5 and 172.5 dp, 10 dp apart, on a 360 dp screen with 20 dp margins.
    val density = context.resources.displayMetrics.density
    assertEquals(137.5f, going.width / density, 0.5f)
    assertEquals(172.5f, findGroup.width / density, 0.5f)
    assertEquals(10f, (findGroup.left - going.right) / density, 0.5f)
  }

  @Test
  fun going_tappingGoingAsksToCancel_withoutTheOldLink() {
    show(loaded(Attendance.GOING))

    node(EventDetailTags.IM_GOING).assertDoesNotExist()
    composeTestRule
        .onNodeWithText(string(R.string.event_detail_cancel_registration))
        .assertDoesNotExist()
    // TalkBack says what the tap does, since "✓ Going" alone reads as a status.
    node(EventDetailTags.GOING)
        .assertIsDisplayed()
        .assertIsEnabled()
        .assert(
            SemanticsMatcher("taps to cancel the registration") {
              it.config.getOrNull(SemanticsActions.OnClick)?.label ==
                  string(R.string.event_detail_cancel_registration)
            }
        )
        .performClick()
    assertEquals(listOf("cancel"), calls)
  }

  @Test
  fun whileSaving_aProgressShowsAndNothingCanBeTapped() {
    show(loaded(Attendance.NOT_GOING, saving = true))

    node(EventDetailTags.ATTENDANCE_SAVING).assertIsDisplayed()
    node(EventDetailTags.IM_GOING).assertIsNotEnabled()
  }

  @Test
  fun whileCancelling_goingCantBeTapped() {
    show(loaded(Attendance.GOING, saving = true))

    node(EventDetailTags.ATTENDANCE_SAVING).assertIsDisplayed()
    node(EventDetailTags.GOING).assertIsNotEnabled()
  }

  @Test
  fun beforeTheAttendanceIsKnown_imGoingCantBeTapped() {
    show(loaded(Attendance.UNKNOWN))

    node(EventDetailTags.IM_GOING).assertIsDisplayed().assertIsNotEnabled()
  }

  @Test
  fun anOrganizer_onlyGetsFindAGroup() {
    show(loaded(isOrganizer = true))

    node(EventDetailTags.FIND_GROUP).assertIsDisplayed()
    node(EventDetailTags.IM_GOING).assertDoesNotExist()
    node(EventDetailTags.GOING).assertDoesNotExist()
  }

  @Test
  fun inAGroup_goingTakesTheWholeBar_withoutFindAGroup() {
    show(loaded(Attendance.GOING, yourGroup = YourGroup("g", 4, emptyList(), STUDENT)))

    // Figma "Event detail · in a group": the card replaces Find a group, and "✓ Going" stays.
    node(EventDetailTags.FIND_GROUP).assertDoesNotExist()
    val going = node(EventDetailTags.GOING).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    assertEquals(320f, going.width / context.resources.displayMetrics.density, 0.5f)
  }

  @Test
  fun inAGroup_tappingGoingAsksThroughTheViewModel() {
    // Cancelling also leaves the group, so the screen only forwards the tap: the ViewModel opens
    // the "you'll also leave your group" sheet (#318).
    show(loaded(Attendance.GOING, yourGroup = YourGroup("g", 4, emptyList(), STUDENT)))

    node(EventDetailTags.GOING).performClick()
    assertEquals(listOf("cancel"), calls)
  }

  @Test
  fun theCancelRegistrationSheet_forwardsConfirmAndKeep_andIsNotShownToOrganizers() {
    val inAGroup = loaded(Attendance.GOING, yourGroup = YourGroup("g", 4, emptyList(), STUDENT))
    show(inAGroup, registrationSheet = CancelRegistrationState.Confirming(inGroup = true))

    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertIsDisplayed()
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).performClick()
    node(EventDetailTags.KEEP_REGISTRATION).performClick()
    // Closing slides the sheet away before it reports.
    composeTestRule.waitForIdle()
    assertEquals(listOf("confirmCancel", "keep"), calls)
  }

  @Test
  fun notInAGroup_theSheetSaysTheReminderIsTurnedOff() {
    show(
        loaded(Attendance.GOING),
        registrationSheet = CancelRegistrationState.Confirming(inGroup = false),
    )

    composeTestRule
        .onNodeWithText(
            context.getString(R.string.cancel_registration_body_not_in_group, event.title)
        )
        .assertIsDisplayed()
  }

  @Test
  fun anOrganizer_neverSeesTheCancelRegistrationSheet() {
    show(
        loaded(isOrganizer = true),
        registrationSheet = CancelRegistrationState.Confirming(inGroup = false),
    )

    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertDoesNotExist()
  }

  @Test
  fun anOrganizerInAGroup_hasNoActionBar() {
    show(loaded(isOrganizer = true, yourGroup = YourGroup("g", 4, emptyList(), "organizer")))

    node(EventDetailTags.FIND_GROUP).assertDoesNotExist()
    node(EventDetailTags.IM_GOING).assertDoesNotExist()
  }

  @Test
  fun anEndedEvent_notGoing_offersNeitherImGoingNorCancel() {
    show(loaded(hasEnded = true))

    node(EventDetailTags.GOING).assertDoesNotExist()
    node(EventDetailTags.IM_GOING).assertDoesNotExist()
    node(EventDetailTags.FIND_GROUP).assertDoesNotExist()
  }

  @Test
  fun anEndedEvent_going_keepsGoingAloneAcrossTheBar_whichAsksToCancel() {
    // The privacy notice promises a registration can be cancelled "even after the event", so
    // "✓ Going" stays, though "I'm going", Find a group and the reminder no longer do.
    show(loaded(Attendance.GOING, hasEnded = true))

    node(EventDetailTags.FIND_GROUP).assertDoesNotExist()
    node(EventDetailTags.REMINDER_ROW).assertDoesNotExist()
    val going = node(EventDetailTags.GOING).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    assertEquals(320f, going.width / context.resources.displayMetrics.density, 0.5f)

    node(EventDetailTags.GOING).performClick()
    assertEquals(listOf("cancel"), calls)
  }

  @Test
  fun aFailedRegistration_showsItsMessage_whoseRetryRegistersAgain() {
    show(loaded(), AttendanceFeedback(AttendanceMessage.REGISTER_OFFLINE, id = 0))

    composeTestRule
        .onNodeWithText("Couldn't connect. Try again to say you're going.")
        .assertIsDisplayed()
    composeTestRule.onNodeWithText("Try again").performClick()
    composeTestRule.waitForIdle()

    assertEquals(listOf("shown REGISTER_OFFLINE", "going"), calls)
  }

  @Test
  fun aNetworkErrorOnCancellation_saysCouldntConnect() {
    show(loaded(Attendance.GOING), AttendanceFeedback(AttendanceMessage.CANCEL_OFFLINE, id = 0))

    composeTestRule
        .onNodeWithText("Couldn't connect. Your registration wasn't cancelled.")
        .assertIsDisplayed()
    composeTestRule.onNodeWithText("Try again").performClick()
    composeTestRule.waitForIdle()

    assertEquals(listOf("shown CANCEL_OFFLINE", "retryCancel"), calls)
  }

  @Test
  fun aFailedCancellation_showsItsMessage_whoseRetryCancelsAgain() {
    show(loaded(Attendance.GOING), AttendanceFeedback(AttendanceMessage.CANCEL_FAILED, id = 0))

    composeTestRule
        .onNodeWithText(string(R.string.event_detail_attendance_failed))
        .assertIsDisplayed()
    composeTestRule.onNodeWithText("Try again").performClick()
    composeTestRule.waitForIdle()

    assertEquals(listOf("shown CANCEL_FAILED", "retryCancel"), calls)
  }

  @Test
  fun aFailedReminderCleanup_showsItsMessage_whoseRetryRetriesOnlyTheCleanup() {
    show(
        loaded(Attendance.GOING),
        AttendanceFeedback(AttendanceMessage.REMINDER_CLEANUP_FAILED, id = 0),
    )

    composeTestRule
        .onNodeWithText(string(R.string.event_detail_reminder_cleanup_failed))
        .assertIsDisplayed()
    composeTestRule.onNodeWithText("Try again").performClick()
    composeTestRule.waitForIdle()

    assertEquals(listOf("shown REMINDER_CLEANUP_FAILED", "retryReminder"), calls)
  }

  /** The screen with its real ViewModel, reading [registrations]. */
  private fun showRoute(registrations: FakeRegistrationRepository) {
    val events = FakeEventRepository().apply { seed(event) }
    val viewModel =
        EventDetailViewModel(
            SavedStateHandle(mapOf("eventId" to EVENT_ID)),
            events,
            snapshotNetworkMonitor { true },
            FakeAuthRepository(AuthUser(STUDENT, "student@example.com", true)),
            Clock.fixed(Instant.parse("2026-10-07T10:00:00Z"), ZoneOffset.UTC),
            FakeAssociationNames(),
            registrations,
            FakeGroupRepository(),
            FakePublicProfileRepository(),
            FakeReminderScheduler(
                Clock.fixed(Instant.parse("2026-10-07T10:00:00Z"), ZoneOffset.UTC)
            ),
        )
    composeTestRule.setContent {
      PolySocialTheme { EventDetailRoute(onBack = {}, viewModel = viewModel) }
    }
    settle()
  }

  /** Runs the ViewModel's coroutines, which wait on the test's main dispatcher. */
  private fun settle() =
      settleCompose(composeTestRule) { mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle() }

  private fun registrations() =
      FakeRegistrationRepository(currentUid = STUDENT).apply { readableEventIds += EVENT_ID }

  @Test
  fun route_imGoing_registers_andCancelRestoresImGoing() {
    val registrations = registrations()
    showRoute(registrations)

    node(EventDetailTags.IM_GOING).performClick()
    settle()

    node(EventDetailTags.GOING).assertIsDisplayed()
    assertEquals(setOf(STUDENT), registrations.attendeesOf(EVENT_ID))

    node(EventDetailTags.GOING).performClick()
    settle()
    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertIsDisplayed()
    assertEquals(setOf(STUDENT), registrations.attendeesOf(EVENT_ID))
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).performClick()
    settle()

    node(EventDetailTags.IM_GOING).assertIsDisplayed()
    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertDoesNotExist()
    assertTrue(registrations.attendeesOf(EVENT_ID).isEmpty())
  }

  @Test
  fun route_offline_showsTheError_andTheStateDoesntChange() {
    val registrations = registrations().apply { registerFailure = RegisterResult.NetworkError }
    showRoute(registrations)

    node(EventDetailTags.IM_GOING).performClick()
    settle()

    composeTestRule
        .onNodeWithText(string(R.string.event_detail_register_offline))
        .assertIsDisplayed()
    node(EventDetailTags.IM_GOING).assertIsDisplayed().assertIsEnabled()
    assertTrue(registrations.attendeesOf(EVENT_ID).isEmpty())

    // Back online, Retry registers.
    registrations.registerFailure = null
    composeTestRule.onNodeWithText("Try again").performClick()
    settle()

    node(EventDetailTags.GOING).assertIsDisplayed()
  }

  @Test
  fun route_dismissingTheSheet_changesNothing() {
    val registrations = registrations().apply { seedRegistration(EVENT_ID, STUDENT) }
    showRoute(registrations)

    node(EventDetailTags.GOING).performClick()
    settle()
    node(EventDetailTags.KEEP_REGISTRATION).performClick()
    settle()

    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertDoesNotExist()
    node(EventDetailTags.GOING).assertIsDisplayed()
    assertEquals(setOf(STUDENT), registrations.attendeesOf(EVENT_ID))
  }

  @Test
  fun route_networkError_theSheetSaysYoureStillRegistered_andTryAgainCancels() {
    val registrations =
        registrations().apply {
          seedRegistration(EVENT_ID, STUDENT)
          cancelFailure = CancelRegistrationResult.NetworkError
        }
    showRoute(registrations)

    node(EventDetailTags.GOING).performClick()
    settle()
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).performClick()
    settle()

    composeTestRule
        .onNodeWithText(string(R.string.cancel_registration_network_error_not_in_group))
        .assertIsDisplayed()
    // The sheet says it, so no Snackbar repeats it underneath.
    composeTestRule
        .onNodeWithText(string(R.string.event_detail_cancel_registration_offline))
        .assertDoesNotExist()
    assertEquals(setOf(STUDENT), registrations.attendeesOf(EVENT_ID))

    registrations.cancelFailure = null
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).performClick()
    settle()

    node(EventDetailTags.CANCEL_REGISTRATION_SHEET).assertDoesNotExist()
    node(EventDetailTags.IM_GOING).assertIsDisplayed()
    assertTrue(registrations.attendeesOf(EVENT_ID).isEmpty())
  }

  @Test
  fun route_aFailedCancellation_keepsGoing() {
    val registrations =
        registrations().apply {
          seedRegistration(EVENT_ID, STUDENT)
          cancelFailure = CancelRegistrationResult.UnexpectedError
        }
    showRoute(registrations)

    node(EventDetailTags.GOING).performClick()
    settle()
    node(EventDetailTags.CONFIRM_CANCEL_REGISTRATION).performClick()
    settle()

    composeTestRule
        .onNodeWithText(string(R.string.cancel_registration_unexpected_not_in_group))
        .assertIsDisplayed()
    composeTestRule
        .onNodeWithTag(EventDetailTags.GOING)
        .assertTextEquals(string(R.string.event_detail_going))
    assertEquals(setOf(STUDENT), registrations.attendeesOf(EVENT_ID))
  }

  private companion object {
    const val EVENT_ID = "event-1"
    const val STUDENT = "student-1"
  }
}

/**
 * Retry while still offline, on its own (Mehdi's review of #317): the class above's
 * [MainDispatcherRule] default, a [kotlinx.coroutines.test.StandardTestDispatcher], drains the
 * ViewModel's `launch` with `advanceUntilIdle` before Compose ever reads the intermediate `null`,
 * so the regression this test exists to catch wasn't actually reproduced there — it passed even on
 * the unfixed code. [UnconfinedTestDispatcher] is closer to the app's `Dispatchers.Main.immediate`:
 * the ViewModel's two `attendanceFeedback` writes ("null", then the new failure) happen within the
 * same synchronous call, so Compose can conflate them into one unchanged value unless each failure
 * carries its own id.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class EventDetailOfflineRetryRegressionTest {

  @get:Rule(order = 0) val mainDispatcherRule = MainDispatcherRule(UnconfinedTestDispatcher())

  @get:Rule(order = 1) val composeTestRule = createComposeRule()

  private val context = ApplicationProvider.getApplicationContext<Context>()

  private fun string(id: Int) = context.getString(id)

  private val event =
      validEvent(
              startTime = Instant.parse("2026-10-10T13:00:00Z"),
              endTime = Instant.parse("2026-10-10T17:00:00Z"),
          )
          .copy(id = EVENT_ID, createdBy = "organizer", organizerIds = listOf("organizer"))

  private fun settle() =
      settleCompose(composeTestRule) { mainDispatcherRule.dispatcher.scheduler.advanceUntilIdle() }

  @Test
  fun route_offlineRetryStillOffline_showsTheErrorAgain() {
    val registrations =
        FakeRegistrationRepository(currentUid = STUDENT).apply {
          readableEventIds += EVENT_ID
          registerFailure = RegisterResult.NetworkError
        }
    val events = FakeEventRepository().apply { seed(event) }
    val viewModel =
        EventDetailViewModel(
            SavedStateHandle(mapOf("eventId" to EVENT_ID)),
            events,
            snapshotNetworkMonitor { true },
            FakeAuthRepository(AuthUser(STUDENT, "student@example.com", true)),
            Clock.fixed(Instant.parse("2026-10-07T10:00:00Z"), ZoneOffset.UTC),
            FakeAssociationNames(),
            registrations,
            FakeGroupRepository(),
            FakePublicProfileRepository(),
            FakeReminderScheduler(
                Clock.fixed(Instant.parse("2026-10-07T10:00:00Z"), ZoneOffset.UTC)
            ),
        )
    composeTestRule.setContent {
      PolySocialTheme { EventDetailRoute(onBack = {}, viewModel = viewModel) }
    }
    settle()

    composeTestRule.onNodeWithTag(EventDetailTags.IM_GOING, useUnmergedTree = true).performClick()
    settle()
    composeTestRule
        .onNodeWithText(string(R.string.event_detail_register_offline))
        .assertIsDisplayed()

    // Still offline: the Retry fails the same way, but it must still show its own Snackbar.
    composeTestRule.onNodeWithText("Try again").performClick()
    settle()

    composeTestRule
        .onNodeWithText(string(R.string.event_detail_register_offline))
        .assertIsDisplayed()
  }

  private companion object {
    const val EVENT_ID = "event-1"
    const val STUDENT = "student-1"
  }
}
