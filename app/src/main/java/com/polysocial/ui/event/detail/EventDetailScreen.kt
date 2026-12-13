// Contributors: OpenAI Codex (GPT-6.2 Sol, high; single-event map in detail, #389).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; render actual detail verification, #386).
// Contributors: OpenAI Codex (GPT-6.2 Sol, high; venue check-in for #469 under Lucas Pinto
// Ricardo’s supervision and approval).
// Contributors: Claude (event detail screen from the Figma "Event detail" Sprint 2 frames, #112;
// Retry in the offline "not saved" state, #194; Edit and Cancel event for organizers, #131;
// the association's name, #128).
// Contributors: Claude (the shared offline banner, #251; the association's manage event, #131).
// Contributors: Claude (Opus 5.5, Anthropic) opened Find a group from the action bar, hid it once
// the event has ended, and showed the student's group card instead, #233.
// Contributors: Claude Opus 5.5 ("I'm going" and Cancel registration from the Figma "Event
// detail", "· registered" and "· in a group" frames, #122).
// Contributors: OpenAI Codex (connected the group card to the roster route, #234).
// Contributors: Claude (Sonnet 5.5, Anthropic) gave a student in a group the Cancel registration
// link and its confirmation sheet, #318.
// Contributors: Claude (Sonnet 5, Anthropic) greyed out Find a group until the student is going,
// #244.
// Contributors: Claude Opus 5.5 (the "Remind me" toggle, its permission explanation sheet and
// denied note, from Figma 558:2, 558:119 and 558:186, second PR of #123).
// Contributors: Claude Opus 5.5 (a Snackbar and Retry for a failed reminder cleanup after
// cancelling the registration, second PR's review).
// Contributors: Claude Fable 5.2 (the "by <name>" text on its own, shared with a student
// organizer's name, shown to the students going and the organizers, #281).
// Contributors: Claude (Opus 5.5, Anthropic) (the organizer's row holds its place while the name is
// read, at any font size, #281's review).
// Contributors: Claude (Opus 5.5, Anthropic) (every organizer's name in the row, each in bold, from
// the Figma "Organizers on the detail" frames, #371).
// Contributors: Claude (Opus 5.5, Anthropic) ("Event full" and its note, from the Figma "Event
// detail · full" frame, #407; not while the attendance loads, after review).
// Contributors: Claude (Opus 5.5, Anthropic) (the organizer's way to the Entrance QR, #468);
// Konstantinos Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Sonnet 5.5, Anthropic) (no reminder switch within the hour before the
// start, #381).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the Directions button under the place, #391).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the pill of the sections an event is open to,
// #369).
// Contributors: Claude (Opus 5.5, Anthropic) (the album's row, which opens Check in while it is
// locked, #426); Konstantinos Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.event.detail

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.association.badgeFor
import com.polysocial.model.directions.transitDirectionsLink
import com.polysocial.model.event.Coordinates
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.isGeographic
import com.polysocial.model.event.isOpenToAllSections
import com.polysocial.ui.common.ConfirmationSheet
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.common.OfflineBanner
import com.polysocial.ui.common.SheetIcon
import com.polysocial.ui.common.SheetSecondaryButton
import com.polysocial.ui.common.SheetTitle
import com.polysocial.ui.common.StateButton
import com.polysocial.ui.event.VERIFIED_PILL_HEIGHT
import com.polysocial.ui.event.VerifiedPill
import com.polysocial.ui.event.album.AlbumEntry
import com.polysocial.ui.event.album.AlbumEntryRow
import com.polysocial.ui.event.album.AlbumEntryViewModel
import com.polysocial.ui.event.checkin.CheckInPrompt
import com.polysocial.ui.event.checkin.CheckInRoute
import com.polysocial.ui.event.style
import com.polysocial.ui.group.YourGroupCard
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.AccentPale
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Disabled
import com.polysocial.ui.theme.Info
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Ink3
import com.polysocial.ui.theme.PlusJakartaSans
import com.polysocial.ui.theme.Surface
import com.polysocial.ui.theme.exact
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Test tags of the event detail screen. */
object EventDetailTags {
  const val SCREEN = "event_detail_screen"
  const val BACK = "event_detail_back"
  const val CATEGORY = "event_detail_category"
  const val TITLE = "event_detail_title"
  const val VERIFIED_BADGE = "event_detail_verified_badge"
  const val ASSOCIATION_NAME = "event_detail_association_name"
  const val ORGANIZER_NAME = "event_detail_organizer_name"
  const val DATE = "event_detail_date"
  const val TIME = "event_detail_time"
  const val LOCATION = "event_detail_location"
  const val DIRECTIONS = "event_detail_directions"
  const val CAPACITY = "event_detail_capacity"
  const val DESCRIPTION = "event_detail_description"
  const val OFFLINE_BANNER = "event_detail_offline_banner"
  const val FIND_GROUP = "event_detail_find_group"
  const val YOUR_GROUP = "event_detail_your_group"
  const val NOT_FOUND = "event_detail_not_found"
  const val NOT_FOUND_BACK = "event_detail_not_found_back"
  const val OFFLINE_NOT_SAVED = "event_detail_offline_not_saved"
  const val RETRY = "event_detail_retry"
  const val EDIT = "event_detail_edit"
  const val ORGANIZED_BY_YOU = "event_detail_organized_by_you"
  const val SECTIONS = "event_detail_sections"
  const val CANCEL_EVENT = "event_detail_cancel_event"
  const val SHOW_ENTRANCE_QR = "event_detail_show_entrance_qr"
  const val CANCEL_SHEET = "event_detail_cancel_sheet"
  const val CONFIRM_CANCEL = "event_detail_confirm_cancel"
  const val KEEP_EVENT = "event_detail_keep_event"
  const val CANCEL_FAILURE = "event_detail_cancel_failure"
  const val IM_GOING = "event_detail_im_going"
  const val GOING = "event_detail_going"
  const val ATTENDANCE_SAVING = "event_detail_attendance_saving"
  const val REGISTERED_NOTE = "event_detail_registered_note"
  const val EVENT_FULL = "event_detail_event_full"
  const val FULL_NOTE = "event_detail_full_note"
  const val CANCEL_REGISTRATION = "event_detail_cancel_registration"
  const val CANCEL_REGISTRATION_SHEET = "event_detail_cancel_registration_sheet"
  const val CONFIRM_CANCEL_REGISTRATION = "event_detail_confirm_cancel_registration"
  const val KEEP_REGISTRATION = "event_detail_keep_registration"
  const val CANCEL_REGISTRATION_FAILURE = "event_detail_cancel_registration_failure"
  const val REMINDER_ROW = "event_detail_reminder_row"
  const val REMINDER_SWITCH = "event_detail_reminder_switch"
  const val REMINDER_DENIED_NOTE = "event_detail_reminder_denied_note"
  const val REMINDER_OPEN_SETTINGS = "event_detail_reminder_open_settings"
  const val REMINDER_EXPLANATION_SHEET = "event_detail_reminder_explanation_sheet"
  const val REMINDER_EXPLANATION_CONTINUE = "event_detail_reminder_explanation_continue"
  const val REMINDER_EXPLANATION_NOT_NOW = "event_detail_reminder_explanation_not_now"
}

/**
 * What a student can do about going to the event (#122): say "I'm going", cancel it, and mark a
 * save failure's Snackbar as shown.
 *
 * Reminders (second PR of #123): [onReminderSwitchChange] is called with the switch's new value;
 * the screen decides itself (it owns the permission UI) whether that needs the explanation sheet
 * first. [onReminderExplanationContinue] and [onReminderExplanationDismiss] are the sheet's two
 * buttons, and [onOpenNotificationSettings] is the denied note's link.
 */
data class EventAttendanceActions(
    val onImGoing: () -> Unit = {},
    val onCancelRegistration: () -> Unit = {},
    val onConfirmCancelRegistration: () -> Unit = {},
    val onKeepRegistration: () -> Unit = {},
    val onMessageShown: (AttendanceFeedback) -> Unit = {},
    val onReminderSwitchChange: (Boolean) -> Unit = {},
    val onReminderExplanationContinue: () -> Unit = {},
    val onReminderExplanationDismiss: () -> Unit = {},
    val onOpenNotificationSettings: () -> Unit = {},
)

/**
 * What an organizer can do on the detail (#131): open Edit event, and cancel the event through its
 * confirmation.
 */
data class EventOrganizerActions(
    val onEdit: () -> Unit = {},
    val onShowEntranceQr: () -> Unit = {},
    val onCancelEvent: () -> Unit = {},
    val onConfirmCancel: () -> Unit = {},
    val onKeepEvent: () -> Unit = {},
)

/**
 * The album's row (#426): [entry], or none when null, and [onOpen] for its tap, which opens the
 * album, or Check in while it is locked.
 */
data class EventAlbumEntry(val entry: AlbumEntry? = null, val onOpen: () -> Unit = {})

/**
 * The event detail screen for the event in the navigation arguments (see [EventDetailViewModel]).
 * The album's row comes from [albumEntryViewModel], and opening it calls [onOpenAlbum]; without the
 * ViewModel there is no row. An organizer's Edit calls [onEdit], [onCancelled] is called once the
 * event is cancelled, to leave the screen, and Find a group calls [onFindGroup] (#233), until the
 * event has ended.
 *
 * Android permission UI boundary for reminders (second PR of #123, like
 * [com.polysocial.ui.map .MapRoute] for location): device permission reads and the system prompt
 * live here, not in the ViewModel. Turning the switch on checks the current grant itself to decide
 * between the fast path and the explanation sheet; "Open settings" opens the app's settings;
 * resuming the screen while blocked rechecks the grant, so returning from Settings clears it
 * without reopening the detail.
 */
@Composable
fun EventDetailRoute(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onEdit: () -> Unit = {},
    onCancelled: () -> Unit = {},
    onFindGroup: () -> Unit = {},
    onOpenGroup: () -> Unit = {},
    onShowEntranceQr: () -> Unit = {},
    viewModel: EventDetailViewModel = hiltViewModel(),
    isStudent: Boolean = false,
    onOpenAlbum: () -> Unit = {},
    albumEntryViewModel: AlbumEntryViewModel? = null,
    directions: DirectionsViewModel = rememberDirectionsViewModel(),
    locationMaps: EventLocationMaps? = null,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val cancelState by viewModel.cancelState.collectAsStateWithLifecycle()
  val registrationSheet by viewModel.registrationSheet.collectAsStateWithLifecycle()
  val attendanceFeedback by viewModel.attendanceFeedback.collectAsStateWithLifecycle()
  val directionsUnavailable by directions.unavailable.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  fun hasNotificationPermission() =
      Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
          ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
              PackageManager.PERMISSION_GRANTED
  val notificationPermissionLauncher =
      rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.onReminderPermissionResult(granted)
      }
  LaunchedEffect(cancelState) { if (cancelState == CancelEventState.Cancelled) onCancelled() }
  LaunchedEffect(state) {
    val loaded = state as? EventDetailUiState.Loaded ?: return@LaunchedEffect
    if (loaded.requestReminderPermission) {
      viewModel.onReminderPermissionRequested()
      // hasNotificationPermission() already keeps this flag false below API 33 (the permission
      // doesn't exist there), but the launcher call itself still needs its own guard so lint can
      // see it is never reached pre-33, like ReminderWorker's canPostNotifications(). Acknowledging
      // the flag unconditionally above, instead of inside this guard, keeps it from getting stuck.
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }
  val currentState by rememberUpdatedState(state)
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      val loaded = currentState as? EventDetailUiState.Loaded
      if (
          event == Lifecycle.Event.ON_RESUME &&
              loaded?.remindersBlocked == true &&
              hasNotificationPermission()
      ) {
        viewModel.onReminderPermissionResult(true)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }
  val checkInEntry by
      remember(viewModel, isStudent) { viewModel.checkInEntry(isStudent) }
          .collectAsStateWithLifecycle(initialValue = null)
  // Keep check-in on this destination so eligibility and group updates come from the same detail.
  var checkInOpen by rememberSaveable { mutableStateOf(false) }
  val albumEntry by
      remember(albumEntryViewModel, viewModel, isStudent) {
            albumEntryViewModel?.entry(viewModel.albumViewer(isStudent)) ?: flowOf(null)
          }
          .collectAsStateWithLifecycle(initialValue = null)
  val entry = checkInEntry
  if (checkInOpen && entry != null) {
    val hasGroup = (state as? EventDetailUiState.Loaded)?.yourGroup != null
    CheckInRoute(
        entry = entry,
        modifier = modifier,
        onBack = { checkInOpen = false },
        onOpenGroup =
            if (hasGroup) {
              {
                checkInOpen = false
                onOpenGroup()
              }
            } else null,
    )
    return
  }
  EventDetailScreen(
      state,
      onBack,
      viewModel::retry,
      modifier,
      cancelState,
      EventOrganizerActions(
          onEdit = onEdit,
          onShowEntranceQr = onShowEntranceQr,
          onCancelEvent = viewModel::onCancelEvent,
          onConfirmCancel = viewModel::onConfirmCancel,
          onKeepEvent = viewModel::onKeepEvent,
      ),
      onRetryGoing = viewModel::retryGoingCount,
      locationMaps = locationMaps,
      onFindGroup = onFindGroup,
      onOpenGroup = onOpenGroup,
      checkInPrompt = { entry?.let { CheckInPrompt(it, onOpen = { checkInOpen = true }) } },
      album =
          EventAlbumEntry(albumEntry) {
            // Locked only for a registered student during check-in, so its entry exists then.
            if (albumEntry == AlbumEntry.Locked) checkInOpen = true else onOpenAlbum()
          },
      directions =
          EventDirections(
              onOpen = directions::onDirections,
              unavailable = directionsUnavailable,
              onUnavailableShown = directions::onUnavailableShown,
          ),
      attendanceFeedback = attendanceFeedback,
      registrationSheet = registrationSheet,
      attendance =
          EventAttendanceActions(
              onImGoing = viewModel::onImGoing,
              onCancelRegistration = viewModel::onCancelRegistration,
              onConfirmCancelRegistration = viewModel::onConfirmCancelRegistration,
              onKeepRegistration = viewModel::onKeepRegistration,
              onMessageShown = viewModel::onAttendanceFeedbackShown,
              onReminderSwitchChange = { on ->
                when {
                  !on -> viewModel.onReminderToggle(false)
                  hasNotificationPermission() -> viewModel.onReminderToggle(true)
                  else -> viewModel.onReminderExplanationRequested()
                }
              },
              onReminderExplanationContinue = viewModel::onReminderExplanationContinue,
              onReminderExplanationDismiss = viewModel::onReminderExplanationDismiss,
              onOpenNotificationSettings = {
                context.startActivity(
                    Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
              },
          ),
  )
}

/**
 * Draws [state] as in the Figma "Event detail" Sprint 2 frames (section 03): the event, or its
 * loading, not-found and offline states. Every state keeps the Back button, and the offline "not
 * saved" state has Retry, which calls [onRetry]. "Find a group" calls [onFindGroup] (#233).
 *
 * An organizer also sees Edit, "Organized by you" and Cancel event (Figma section 10, "Event detail
 * · organizer"), and the confirmation while [cancelState] isn't hidden. An association sees its own
 * events as Figma's "Association · manage event" instead ([ManageEventContent], #131), where
 * tapping a "Going" count that couldn't be read calls [onRetryGoing].
 *
 * A student who doesn't organize the event sees "I'm going" next to Find a group, and once going,
 * "✓ Going" with "You're going. Cancel registration" above it (Figma "Event detail" and "·
 * registered", #122). [attendanceFeedback] is shown once in a Snackbar whose Retry saves again.
 *
 * A student's event shows "by <name>" under its title when [state] has the organizer's name (#281),
 * and holds its place while it is read.
 */
@Composable
fun EventDetailScreen(
    state: EventDetailUiState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    cancelState: CancelEventState = CancelEventState.Hidden,
    organizer: EventOrganizerActions = EventOrganizerActions(),
    onRetryGoing: () -> Unit = {},
    onFindGroup: () -> Unit = {},
    attendanceFeedback: AttendanceFeedback? = null,
    registrationSheet: CancelRegistrationState = CancelRegistrationState.Hidden,
    attendance: EventAttendanceActions = EventAttendanceActions(),
    onOpenGroup: () -> Unit = {},
    checkInPrompt: @Composable () -> Unit = {},
    directions: EventDirections = EventDirections(),
    locationMaps: EventLocationMaps? = null,
    album: EventAlbumEntry = EventAlbumEntry(),
) {
  var showLocationMap by rememberSaveable { mutableStateOf(false) }
  val detailScroll = rememberScrollState()
  val snackbarHostState = remember { SnackbarHostState() }
  val scope = rememberCoroutineScope()
  val manageUnavailable = stringResource(R.string.manage_event_not_available)
  /** Shows [message], replacing a message already shown instead of queueing one per tap. */
  fun showSnackbar(message: String) {
    snackbarHostState.currentSnackbarData?.dismiss()
    scope.launch { snackbarHostState.showSnackbar(message) }
  }
  AttendanceSnackbar(attendanceFeedback, attendance, snackbarHostState)
  DirectionsSnackbar(directions, snackbarHostState)
  Box(modifier.fillMaxSize().background(Bg).testTag(EventDetailTags.SCREEN)) {
    when (state) {
      EventDetailUiState.Loading -> {
        // Centred on the whole screen like the app's other loading states, under the header.
        LoadingState(stringResource(R.string.event_detail_loading))
        Header(Surface, onBack)
      }
      is EventDetailUiState.Loaded ->
          if (state.isManaged) {
            ManageEventContent(
                state,
                onBack,
                snackbarHostState,
                organizer,
                onRetryGoing = onRetryGoing,
                onUnavailable = { showSnackbar(manageUnavailable) },
                album = album,
            )
          } else {
            val maps = locationMaps?.takeIf { state.details.event.location.isGeographic() }
            if (showLocationMap && maps != null) {
              FullEventLocationMap(state, maps, snackbarHostState, directions.onOpen) {
                showLocationMap = false
              }
            } else {
              EventContent(
                  state,
                  onBack,
                  snackbarHostState,
                  organizer,
                  onFindGroup = onFindGroup,
                  onOpenGroup = onOpenGroup,
                  attendance = attendance,
                  checkInPrompt = checkInPrompt,
                  album = album,
                  onDirections = directions.onOpen,
                  scrollState = detailScroll,
                  locationMaps = maps,
                  onOpenMap = { showLocationMap = true },
              )
            }
          }
      EventDetailUiState.NotFound ->
          MessageState(
              icon = R.drawable.ic_tab_events,
              iconTint = Ink2,
              title = stringResource(R.string.event_detail_not_found_title),
              body = stringResource(R.string.event_detail_not_found_body),
              onBack = onBack,
              tag = EventDetailTags.NOT_FOUND,
          ) {
            StateButton(
                stringResource(R.string.event_detail_navigate_back),
                onBack,
                Modifier.testTag(EventDetailTags.NOT_FOUND_BACK),
            )
          }
      EventDetailUiState.OfflineNotSaved ->
          MessageState(
              icon = R.drawable.ic_offline,
              iconTint = AccentText,
              title = stringResource(R.string.event_detail_offline_not_saved_title),
              body = stringResource(R.string.event_detail_offline_not_saved_body),
              onBack = onBack,
              tag = EventDetailTags.OFFLINE_NOT_SAVED,
          ) {
            StateButton(
                stringResource(R.string.retry),
                onRetry,
                Modifier.testTag(EventDetailTags.RETRY),
            )
          }
    }
    if (
        state is EventDetailUiState.Loaded &&
            !state.isOrganizer &&
            registrationSheet != CancelRegistrationState.Hidden
    ) {
      CancelRegistrationSheet(
          title = state.details.event.title,
          state = registrationSheet,
          onConfirm = attendance.onConfirmCancelRegistration,
          onKeep = attendance.onKeepRegistration,
      )
    }
    if (state is EventDetailUiState.Loaded && state.isOrganizer) {
      if (cancelState != CancelEventState.Hidden) {
        CancelEventSheet(
            title = state.details.event.title,
            state = cancelState,
            onConfirm = organizer.onConfirmCancel,
            onKeep = organizer.onKeepEvent,
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventContent(
    state: EventDetailUiState.Loaded,
    onBack: () -> Unit,
    snackbarHostState: SnackbarHostState,
    organizer: EventOrganizerActions,
    onFindGroup: () -> Unit,
    onOpenGroup: () -> Unit,
    attendance: EventAttendanceActions,
    checkInPrompt: @Composable () -> Unit,
    album: EventAlbumEntry,
    onDirections: (Coordinates) -> Unit,
    scrollState: ScrollState,
    locationMaps: EventLocationMaps?,
    onOpenMap: () -> Unit,
) {
  val details = state.details
  val event = details.event
  val category = event.category.style
  Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f)) {
      Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
        // The category tile overlaps the bottom of the header, as in Figma.
        Box {
          Header(category.tileColor, onBack, onEdit = organizer.onEdit.takeIf { state.isOrganizer })
          CategoryTile(
              event.category,
              Modifier.windowInsetsPadding(WindowInsets.statusBars)
                  .padding(start = 20.dp, top = 88.dp),
          )
        }
        Column(Modifier.padding(horizontal = 20.dp)) {
          Spacer(Modifier.height(16.dp))
          FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Pill(
                text = stringResource(category.label),
                color = category.color,
                background = category.tileColor,
                height = 24.dp,
                horizontalPadding = 10.dp,
                modifier = Modifier.testTag(EventDetailTags.CATEGORY),
            )
            // An event restricted to sections says which (#369). Nobody outside them reads it.
            if (!event.isOpenToAllSections()) {
              Pill(
                  text =
                      stringResource(
                          R.string.event_detail_sections_only,
                          sectionsSummary(event.allowedSections),
                      ),
                  color = Ink2,
                  background = Disabled,
                  height = 24.dp,
                  horizontalPadding = 10.dp,
                  modifier = Modifier.testTag(EventDetailTags.SECTIONS),
              )
            }
            if (state.isOrganizer) {
              Pill(
                  text = stringResource(R.string.event_detail_organized_by_you),
                  color = Ink2,
                  background = Disabled,
                  height = 24.dp,
                  horizontalPadding = 10.dp,
                  modifier = Modifier.testTag(EventDetailTags.ORGANIZED_BY_YOU),
              )
            }
          }
          Spacer(Modifier.height(14.dp))
          Text(
              text = event.title,
              style = TITLE_STYLE,
              color = Ink,
              modifier = Modifier.semantics { heading() }.testTag(EventDetailTags.TITLE),
          )
          val badge = state.associationIdentity.badgeFor(event)
          if (badge != null) {
            Spacer(Modifier.height(6.dp))
            AssociationRow(badge.name)
          } else if (
              !event.isAssociationEvent &&
                  (state.organizerNames.isNotEmpty() || state.isReadingOrganizerNames)
          ) {
            Spacer(Modifier.height(6.dp))
            OrganizerRow(state.organizerNames)
          }
          Spacer(Modifier.height(14.dp))
          InfoRow(
              icon = R.drawable.ic_tab_events,
              title = details.date.format(DATE_FORMAT),
              subtitle = timeText(details),
              titleTag = EventDetailTags.DATE,
              subtitleTag = EventDetailTags.TIME,
          )
          Spacer(Modifier.height(12.dp))
          val openMapLabel = locationMaps?.let { stringResource(R.string.event_detail_open_map) }
          InfoRow(
              icon = R.drawable.ic_pin,
              title =
                  event.locationName.ifBlank {
                    stringResource(R.string.event_detail_unnamed_location)
                  },
              titleTag = EventDetailTags.LOCATION,
              trailingLabel = openMapLabel,
              modifier =
                  if (openMapLabel == null) Modifier
                  else
                      Modifier.fillMaxWidth()
                          .heightIn(min = 48.dp)
                          .clickable(
                              onClickLabel = openMapLabel,
                              role = Role.Button,
                              onClick = onOpenMap,
                          )
                          .testTag(EventDetailTags.LOCATION),
          )
          if (locationMaps != null) {
            Spacer(Modifier.height(12.dp))
            EventLocationCard(event, locationMaps, onOpenMap)
          }
          // Nobody plans a trip to an event that is over, nor to a place with no usable
          // coordinates.
          if (!state.hasEnded && transitDirectionsLink(event.location) != null) {
            Spacer(Modifier.height(12.dp))
            DirectionsButton(onClick = { onDirections(event.location) })
          }
          event.capacity?.let {
            Spacer(Modifier.height(12.dp))
            InfoRow(
                icon = R.drawable.ic_people,
                title = pluralStringResource(R.plurals.event_detail_capacity, it, it),
                titleTag = EventDetailTags.CAPACITY,
            )
          }
          if (event.description.isNotBlank()) {
            Spacer(Modifier.height(17.dp))
            Text(
                text = event.description,
                style = MaterialTheme.typography.bodyLarge.figmaExact(),
                color = Ink2,
                modifier = Modifier.testTag(EventDetailTags.DESCRIPTION),
            )
          }
          checkInPrompt()
          state.yourGroup?.let {
            Spacer(Modifier.height(20.dp))
            YourGroupCard(it, onOpenGroup, Modifier.testTag(EventDetailTags.YOUR_GROUP))
          }
          album.entry?.let {
            Spacer(Modifier.height(12.dp))
            AlbumEntryRow(it, album.onOpen)
          }
          Spacer(Modifier.height(20.dp))
        }
      }
      SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
    }
    if (state.isOffline)
        DetailOfflineBanner(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
    // Frame 17 (#468): until check-in closes, which may be after the event's start when it has no
    // end time; before the window opens, the Entrance QR says when it does.
    if (state.isOrganizer && !state.checkInClosed) {
      ShowEntranceQrButton(
          organizer.onShowEntranceQr,
          Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
      )
    }
    if (state.isOrganizer) {
      CancelEventButton(
          organizer.onCancelEvent,
          Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
      )
    }
    // An ended event no longer offers Find a group or "I'm going": nobody plans to go anymore. In a
    // group, its card replaces Find a group (#233), and "✓ Going" takes the whole bar (Figma "Event
    // detail · in a group").
    val isGoing = !state.isOrganizer && state.attendance == Attendance.GOING
    // A full event can't take this student (#407); one going keeps "✓ Going", and while their
    // registrations load, the disabled "I'm going" stays instead of flashing "Event full".
    val showFull = state.isFull && !state.isOrganizer && state.attendance == Attendance.NOT_GOING
    val findGroup = onFindGroup.takeIf { state.yourGroup == null }
    // Matching other students for an event nobody confirmed attending doesn't make sense (#244);
    // an organizer counts as going without needing the attendance flow.
    val findGroupEnabled = state.isOrganizer || isGoing
    // In a group, the link asks first, since cancelling also leaves the group (#318).
    val onCancelRegistration = attendance.onCancelRegistration.takeIf { isGoing }
    if (state.hasEnded || (state.isOrganizer && findGroup == null)) {
      // The privacy notice says a registration can be cancelled at any time, even after the event
      // (the rules already allow it), so the note stays even once the event has ended. A reminder
      // for an event that's over makes no sense, so the toggle doesn't show here at all.
      if (isGoing) {
        RegisteredNote(
            enabled = !state.isSavingAttendance,
            onCancelRegistration = onCancelRegistration,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 7.dp),
        )
      }
      Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
    } else {
      if (isGoing) {
        // Within the hour before the start no reminder can be scheduled, so the switch would flip
        // back off without a word: it isn't offered then, unless a reminder is already on and can
        // still be turned off.
        if (!state.reminderTooLate || state.reminderOn) {
          ReminderRow(
              on = state.reminderOn,
              blocked = state.remindersBlocked,
              enabled = !state.isSavingAttendance,
              onCheckedChange = attendance.onReminderSwitchChange,
              modifier = Modifier.padding(horizontal = 20.dp, vertical = 11.dp),
          )
          if (state.remindersBlocked) {
            ReminderDeniedNote(
                onOpenSettings = attendance.onOpenNotificationSettings,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 11.dp),
            )
          }
        }
        RegisteredNote(
            enabled = !state.isSavingAttendance,
            onCancelRegistration = onCancelRegistration,
            // Figma leaves 23 dp above the bar; the link's 48 dp touch area takes 16 dp of it.
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 7.dp),
        )
        if (state.showReminderExplanation) {
          ReminderExplanationSheet(
              onContinue = attendance.onReminderExplanationContinue,
              onDismiss = attendance.onReminderExplanationDismiss,
          )
        }
      }
      if (showFull) {
        FullNote(
            capacity = state.details.event.capacity,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
        )
      }
      ActionBar(state, showFull, attendance.onImGoing, findGroup, findGroupEnabled)
    }
  }
}

/**
 * Shows [feedback] once in a Snackbar whose Retry saves the same change again. Keyed on
 * [feedback]'s id, not just its message, so a Retry that fails the same way (for example still
 * offline) shows the Snackbar again instead of being silently dropped as an unchanged state.
 */
@Composable
private fun AttendanceSnackbar(
    feedback: AttendanceFeedback?,
    actions: EventAttendanceActions,
    snackbarHostState: SnackbarHostState,
) {
  val text = feedback?.let { stringResource(it.message.text) }
  val retryLabel = stringResource(R.string.try_again)
  val currentActions by rememberUpdatedState(actions)
  LaunchedEffect(feedback) {
    val shown = feedback ?: return@LaunchedEffect
    val result =
        try {
          snackbarHostState.showSnackbar(
              requireNotNull(text),
              actionLabel = retryLabel,
              duration = SnackbarDuration.Long,
          )
        } finally {
          // Before Retry, so a new failure with the same message isn't cleared by this one.
          currentActions.onMessageShown(shown)
        }
    if (result == SnackbarResult.ActionPerformed) {
      when (shown.message) {
        AttendanceMessage.REGISTER_OFFLINE,
        AttendanceMessage.REGISTER_FAILED -> currentActions.onImGoing()
        AttendanceMessage.CANCEL_OFFLINE,
        AttendanceMessage.CANCEL_FAILED,
        // The registration is already cancelled; retrying it only retries the reminder cleanup,
        // which is idempotent.
        AttendanceMessage.REMINDER_CLEANUP_FAILED -> currentActions.onCancelRegistration()
      }
    }
  }
}

private val AttendanceMessage.text: Int
  @StringRes
  get() =
      when (this) {
        AttendanceMessage.REGISTER_OFFLINE -> R.string.event_detail_register_offline
        AttendanceMessage.CANCEL_OFFLINE -> R.string.event_detail_cancel_registration_offline
        AttendanceMessage.REGISTER_FAILED,
        AttendanceMessage.CANCEL_FAILED -> R.string.event_detail_attendance_failed
        AttendanceMessage.REMINDER_CLEANUP_FAILED -> R.string.event_detail_reminder_cleanup_failed
      }

/**
 * Figma "Event detail · registered": "You're going." and its "Cancel registration" link, which a
 * student in a group also gets: it opens the sheet that says cancelling leaves the group (#318).
 */
@Composable
private fun RegisteredNote(
    enabled: Boolean,
    onCancelRegistration: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
  Row(
      modifier.fillMaxWidth().testTag(EventDetailTags.REGISTERED_NOTE),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(stringResource(R.string.event_detail_youre_going), style = NOTE_STYLE, color = Ink2)
    if (onCancelRegistration != null) {
      Text(
          stringResource(R.string.event_detail_cancel_registration),
          style =
              NOTE_STYLE.copy(
                  fontWeight = FontWeight.Bold,
                  textDecoration = TextDecoration.Underline,
              ),
          color = AccentText,
          modifier =
              Modifier.minimumInteractiveComponentSize()
                  .clickable(enabled = enabled, role = Role.Button, onClick = onCancelRegistration)
                  .testTag(EventDetailTags.CANCEL_REGISTRATION),
      )
    }
  }
}

/**
 * Figma "Event detail · full" (558:60): the "Full" chip and "All [capacity] places are taken." A
 * [capacity] of null (the event shown has none yet, but the server refused a registration as full)
 * leaves the number out.
 */
@Composable
private fun FullNote(capacity: Int?, modifier: Modifier = Modifier) {
  Row(
      modifier
          .fillMaxWidth()
          .semantics(mergeDescendants = true) {}
          .testTag(EventDetailTags.FULL_NOTE),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Pill(
        text = stringResource(R.string.event_detail_full),
        color = Ink2,
        background = Disabled,
        height = 23.dp,
        horizontalPadding = 10.dp,
    )
    Text(
        if (capacity == null) stringResource(R.string.event_detail_all_places_taken_no_count)
        else pluralStringResource(R.plurals.event_detail_all_places_taken, capacity, capacity),
        style = NOTE_STYLE,
        color = Ink2,
    )
  }
}

/**
 * Figma "Event detail · registered" (558:2): the bell icon, "Remind me 1 h before", a subtitle that
 * reads [blocked]'s state, and a [Switch]. [onCheckedChange] gets the switch's new value as-is; the
 * route decides whether that needs the permission explanation first.
 */
@Composable
private fun ReminderRow(
    on: Boolean,
    blocked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
  val title = stringResource(R.string.reminder_toggle_title)
  Row(
      modifier.fillMaxWidth().testTag(EventDetailTags.REMINDER_ROW),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(R.drawable.ic_bell), contentDescription = null, tint = Ink)
    Column(Modifier.weight(1f)) {
      Text(title, style = ROW_TITLE_STYLE, color = Ink)
      Text(
          stringResource(
              if (blocked) R.string.reminder_toggle_subtitle_blocked
              else R.string.reminder_toggle_subtitle
          ),
          style = ROW_SUBTITLE_STYLE,
          color = Ink2,
      )
    }
    Switch(
        checked = on,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier =
            Modifier.testTag(EventDetailTags.REMINDER_SWITCH).semantics {
              contentDescription = title
            },
    )
  }
}

/**
 * Figma "Reminder · notifications denied" (558:186): a pale red note above the action bar, with a
 * bold underlined "Open settings" link, like [RegisteredNote]'s "Cancel registration".
 */
@Composable
private fun ReminderDeniedNote(onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
  Row(
      modifier
          .fillMaxWidth()
          .background(AccentPale, RoundedCornerShape(14.dp))
          .padding(horizontal = 12.dp, vertical = 10.dp)
          .testTag(EventDetailTags.REMINDER_DENIED_NOTE),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
        stringResource(R.string.reminder_denied_note),
        style = NOTE_STYLE,
        color = AccentText,
        modifier = Modifier.weight(1f),
    )
    Text(
        stringResource(R.string.reminder_open_settings),
        style =
            NOTE_STYLE.copy(
                fontWeight = FontWeight.Bold,
                textDecoration = TextDecoration.Underline,
            ),
        color = AccentText,
        modifier =
            Modifier.minimumInteractiveComponentSize()
                .clickable(role = Role.Button, onClick = onOpenSettings)
                .testTag(EventDetailTags.REMINDER_OPEN_SETTINGS),
    )
  }
}

/**
 * Figma "Reminder · permission explanation" (558:119): the bottom sheet shown before Android's own
 * prompt, the first time the toggle turns on without a known granted permission.
 */
@Composable
private fun ReminderExplanationSheet(onContinue: () -> Unit, onDismiss: () -> Unit) {
  ConfirmationSheet(
      locked = false,
      onDismissRequest = onDismiss,
      modifier = Modifier.testTag(EventDetailTags.REMINDER_EXPLANATION_SHEET),
  ) { dismiss ->
    SheetIcon(R.drawable.ic_bell, tint = AccentText)
    SheetTitle(R.string.reminder_explanation_title)
    Text(
        text = stringResource(R.string.reminder_explanation_body),
        style = MaterialTheme.typography.bodyMedium.exact(),
        color = Ink2,
    )
    Row(
        Modifier.fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Accent)
            // Not dismiss(): Continue has its own outcome (requests the system permission), unlike
            // Back/the scrim/"Not now", which all just close the sheet via onDismissRequest.
            .clickable(role = Role.Button, onClick = onContinue)
            .testTag(EventDetailTags.REMINDER_EXPLANATION_CONTINUE),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
          stringResource(R.string.reminder_explanation_continue),
          style = MaterialTheme.typography.titleSmall,
          color = Bg,
      )
    }
    SheetSecondaryButton(
        R.string.reminder_explanation_not_now,
        enabled = true,
        tag = EventDetailTags.REMINDER_EXPLANATION_NOT_NOW,
        onClick = dismiss,
    )
  }
}

/**
 * The colored top of the screen with the round Back button, and the organizer's Edit button when
 * [onEdit] isn't null. Its color runs behind the status bar, and its Figma height starts below it.
 * The Back button is Figma's 44 dp circle inside a 48 dp touch area, Android's minimum, and Edit's
 * 36 dp pill has a 48 dp touch area too.
 */
@Composable
private fun Header(color: Color, onBack: () -> Unit, onEdit: (() -> Unit)? = null) {
  Box(
      Modifier.fillMaxWidth()
          .background(color)
          .windowInsetsPadding(WindowInsets.statusBars)
          .height(HEADER_HEIGHT)
  ) {
    Box(
        modifier =
            Modifier.padding(10.dp)
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onBack)
                .testTag(EventDetailTags.BACK),
        contentAlignment = Alignment.Center,
    ) {
      Box(Modifier.size(44.dp).background(Bg, CircleShape), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_back),
            contentDescription = stringResource(R.string.event_detail_navigate_back),
            tint = Ink,
            modifier = Modifier.size(20.dp),
        )
      }
    }
    if (onEdit != null) {
      Box(
          modifier =
              Modifier.align(Alignment.TopEnd)
                  .padding(top = 10.dp, end = 12.dp)
                  .height(48.dp)
                  .clip(RoundedCornerShape(24.dp))
                  .clickable(role = Role.Button, onClick = onEdit)
                  .padding(horizontal = 4.dp)
                  .testTag(EventDetailTags.EDIT),
          contentAlignment = Alignment.Center,
      ) {
        Box(
            Modifier.height(36.dp)
                .background(Bg, RoundedCornerShape(18.dp))
                .border(1.dp, Border, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
          Text(stringResource(R.string.event_detail_edit), style = EDIT_STYLE, color = Ink)
        }
      }
    }
  }
}

/**
 * Figma frame 17's outlined "Show entrance QR" (#468), above "Cancel event": like it, but with the
 * QR icon and dark text, as it isn't destructive.
 */
@Composable
private fun ShowEntranceQrButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
  Row(
      modifier =
          modifier
              .fillMaxWidth()
              .height(48.dp)
              .clip(RoundedCornerShape(24.dp))
              .background(Bg)
              .border(1.dp, Border, RoundedCornerShape(24.dp))
              .clickable(role = Role.Button, onClick = onClick)
              .testTag(EventDetailTags.SHOW_ENTRANCE_QR),
      horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Image(
        painterResource(R.drawable.ic_qr),
        contentDescription = null,
        modifier = Modifier.size(18.dp),
        colorFilter = ColorFilter.tint(Ink),
    )
    Text(stringResource(R.string.event_detail_show_entrance_qr), style = CANCEL_STYLE, color = Ink)
  }
}

/** The organizer's outlined "Cancel event" button, above the action bar. */
@Composable
internal fun CancelEventButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tag: String = EventDetailTags.CANCEL_EVENT,
) {
  Box(
      modifier =
          modifier
              .fillMaxWidth()
              .height(48.dp)
              .clip(RoundedCornerShape(24.dp))
              .background(Bg)
              .border(1.dp, Border, RoundedCornerShape(24.dp))
              .clickable(role = Role.Button, onClick = onClick)
              .testTag(tag),
      contentAlignment = Alignment.Center,
  ) {
    Text(
        stringResource(R.string.event_detail_cancel_event),
        style = CANCEL_STYLE,
        color = AccentText,
    )
  }
}

/**
 * The large category tile: the category's icon in white on a saturated tile with a white border.
 * Figma's detail frame uses the accent red for parties; the other categories have no detail frame,
 * so they use their category color.
 */
@Composable
private fun CategoryTile(category: EventCategory, modifier: Modifier = Modifier) {
  val fill = if (category == EventCategory.PARTY) Accent else category.style.color
  Box(
      modifier =
          modifier
              .size(72.dp)
              .clip(RoundedCornerShape(18.dp))
              .background(fill)
              .border(4.dp, Bg, RoundedCornerShape(18.dp)),
      contentAlignment = Alignment.Center,
  ) {
    // The category is read from the label below, so the icon is decorative.
    Icon(
        painterResource(category.style.icon),
        contentDescription = null,
        tint = Bg,
        modifier = Modifier.size(28.dp),
    )
  }
}

/** A rounded label of Figma's fixed [height], with its text centred. */
@Composable
private fun Pill(
    text: String,
    color: Color,
    background: Color,
    height: Dp,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
  Box(
      modifier =
          modifier
              // Read as one label, the text it holds.
              .semantics(mergeDescendants = true) {}
              .height(height)
              .background(background, RoundedCornerShape(50))
              .padding(horizontal = horizontalPadding),
      contentAlignment = Alignment.Center,
  ) {
    Text(text = text, style = PILL_STYLE, color = color)
  }
}

/**
 * Who publishes an association's event (#128): "by <name>" and the Verified badge 9 dp after it
 * (Figma "Event detail · Sprint 2 · association name"), or "Verified association" alone while or
 * when its [name] can't be read (Figma "Event detail · Sprint 2").
 */
@Composable
private fun AssociationRow(name: String?) {
  if (name == null) {
    VerifiedPill(
        stringResource(R.string.event_detail_verified),
        Modifier.testTag(EventDetailTags.VERIFIED_BADGE),
    )
    return
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    ByNames(
        listOf(name),
        Modifier.weight(1f, fill = false).testTag(EventDetailTags.ASSOCIATION_NAME),
    )
    Spacer(Modifier.width(9.dp))
    VerifiedPill(
        stringResource(R.string.event_verified_badge),
        Modifier.testTag(EventDetailTags.VERIFIED_BADGE),
    )
  }
}

/**
 * Who organizes a student's event (#281), for the students going and its organizers: the
 * association row's "by <name>" without the Verified badge, in the same place, with every
 * organizer's name (#371, Figma "Organizers on the detail"). It keeps that row's height (the
 * badge's), which leaves the rows below where they are on an association's event. While the [names]
 * are read (empty), the row also holds the height of one line of "by <name>", which grows with the
 * font size, without drawing or saying it, so the rows below don't move when the names arrive.
 * Names that wrap onto a second line (often with five organizers) still move them once, by that
 * line.
 */
@Composable
private fun OrganizerRow(names: List<String>) {
  Box(Modifier.heightIn(min = VERIFIED_PILL_HEIGHT), contentAlignment = Alignment.CenterStart) {
    if (names.isNotEmpty()) {
      ByNames(names, Modifier.testTag(EventDetailTags.ORGANIZER_NAME))
    } else {
      // One line of "by <name>", invisible and silent, for its height (like Create Event's, #134).
      Text(
          stringResource(R.string.event_detail_by, ""),
          style = BY_STYLE,
          maxLines = 1,
          modifier = Modifier.alpha(0f).clearAndSetSemantics {},
      )
    }
  }
}

/**
 * "by <names>" under the title, as Figma sets it: each of [names] in bold Ink, in a regular "by A,
 * B and C". The sentence is built from the string resources with a marker for each name
 * ([nameMarker]), so each name is set in bold wherever a translation puts it, and a name that reads
 * like "by" or "and" isn't mistaken for them.
 */
@Composable
private fun ByNames(names: List<String>, modifier: Modifier = Modifier) {
  val markers = names.indices.map(::nameMarker)
  var joined = markers.first()
  for (marker in markers.drop(1).dropLast(1)) {
    joined = stringResource(R.string.event_detail_names_list, joined, marker)
  }
  if (markers.size > 1) {
    joined = stringResource(R.string.event_detail_names_and, joined, markers.last())
  }
  Text(
      text = withBoldNames(stringResource(R.string.event_detail_by, joined), names),
      style = BY_STYLE,
      color = Ink2,
      modifier = modifier,
  )
}

/**
 * The marker [ByNames] puts where the name at [index] goes: a character of Unicode's private use
 * area.
 */
internal fun nameMarker(index: Int): String = (FIRST_NAME_MARKER + index).toString()

private const val FIRST_NAME_MARKER = '\uE000'

/**
 * [text] with each name marker ([nameMarker]) replaced by its name from [names], in bold Ink. Other
 * characters, and a marker without a name, are kept as they are.
 */
internal fun withBoldNames(text: String, names: List<String>): AnnotatedString =
    buildAnnotatedString {
      for (char in text) {
        val name = names.getOrNull(char - FIRST_NAME_MARKER)
        if (name == null) append(char)
        else withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Ink)) { append(name) }
      }
    }

/** Figma's "by <name>": 13 sp on a 16.4 sp line, glyphs placed like Figma's (see CONTEXT.md). */
private val BY_STYLE =
    TextStyle(fontFamily = PlusJakartaSans, fontSize = 13.sp, lineHeight = 16.4.sp).exact()

/** A row of the details: an icon tile, a bold line and an optional second line. */
@Composable
private fun InfoRow(
    @DrawableRes icon: Int,
    title: String,
    titleTag: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    subtitleTag: String? = null,
    trailingLabel: String? = null,
) {
  Row(
      modifier =
          if (trailingLabel == null) modifier
          else modifier.clearAndSetSemantics { text = AnnotatedString(title) },
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        modifier = Modifier.size(40.dp).background(Surface, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
      Icon(
          painterResource(icon),
          contentDescription = null,
          tint = Ink,
          modifier = Modifier.size(18.dp),
      )
    }
    Column(if (trailingLabel == null) Modifier else Modifier.weight(1f)) {
      Text(
          title,
          style = ROW_TITLE_STYLE,
          color = Ink,
          modifier = if (trailingLabel == null) Modifier.testTag(titleTag) else Modifier,
      )
      if (subtitle != null) {
        Text(
            subtitle,
            style = ROW_SUBTITLE_STYLE,
            color = Ink2,
            modifier = subtitleTag?.let { Modifier.testTag(it) } ?: Modifier,
        )
      }
    }
    if (trailingLabel != null) {
      Text(trailingLabel, style = ROW_SUBTITLE_STYLE, color = Info)
    }
  }
}

/** "20:00", "20:00 – 23:00", or "20:00 – 01:00 (+1 day)" when it ends on a later day. */
@Composable
internal fun timeText(details: EventDetails): String {
  val start = details.startTime.format(TIME_FORMAT)
  val end: LocalTime = details.endTime ?: return start
  val endText =
      if (details.endDayOffset > 0) {
        pluralStringResource(
            R.plurals.event_detail_end_later,
            details.endDayOffset,
            end.format(TIME_FORMAT),
            details.endDayOffset,
        )
      } else {
        end.format(TIME_FORMAT)
      }
  return stringResource(R.string.events_time_range, start, endText)
}

/** The detail's offline banner: its text can wrap, so the icon stays on the first line. */
@Composable
internal fun DetailOfflineBanner(
    modifier: Modifier = Modifier,
    tag: String = EventDetailTags.OFFLINE_BANNER,
) {
  OfflineBanner(
      message = stringResource(R.string.event_detail_offline),
      tag = tag,
      modifier = modifier,
      textStyle = MaterialTheme.typography.labelMedium.figmaExact(),
      verticalAlignment = Alignment.Top,
  )
}

/**
 * The bottom bar, with a top border, above the navigation bar: "I'm going" (or "✓ Going") and "Find
 * a group" in Figma's 137.5 : 172.5 widths. An organizer gets only "Find a group" (Figma "Event
 * detail · organizer"), and without [onFindGroup], for a student in a group, the attendance button
 * takes the whole width (Figma "Event detail · in a group"). While visible but not
 * [findGroupEnabled] (not yet going), it shows greyed out instead of hidden, so a student knows the
 * option exists (#244). With [showFull], "Event full" takes the attendance button's place (#407).
 */
@Composable
private fun ActionBar(
    state: EventDetailUiState.Loaded,
    showFull: Boolean,
    onImGoing: () -> Unit,
    onFindGroup: (() -> Unit)?,
    findGroupEnabled: Boolean,
) {
  Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)) {
    HorizontalDivider(color = Border)
    Row(
        Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (showFull) {
        EventFullButton(Modifier.weight(137.5f))
      } else if (!state.isOrganizer) {
        AttendanceButton(
            state.attendance,
            state.isSavingAttendance,
            onImGoing,
            Modifier.weight(137.5f),
        )
      }
      if (onFindGroup != null) {
        Box(
            modifier =
                Modifier.weight(172.5f)
                    .height(52.dp)
                    .clip(ACTION_SHAPE)
                    .background(if (findGroupEnabled) Accent else Disabled)
                    .clickable(
                        enabled = findGroupEnabled,
                        role = Role.Button,
                        onClick = onFindGroup,
                    )
                    .testTag(EventDetailTags.FIND_GROUP),
            contentAlignment = Alignment.Center,
        ) {
          Text(
              stringResource(R.string.event_detail_find_group),
              style = MaterialTheme.typography.titleSmall,
              color = if (findGroupEnabled) Bg else Ink2,
          )
        }
      }
    }
  }
}

/**
 * "I'm going", white with a border, or "✓ Going" in ink once the student is going. While a save
 * runs it shows a progress indicator instead. It can't be tapped while the attendance is unknown or
 * saving. Once going, it is a status, not a control (the note above it cancels), so it isn't
 * clickable at all: a disabled button there would read as "button, disabled" to TalkBack.
 */
@Composable
private fun AttendanceButton(
    attendance: Attendance,
    saving: Boolean,
    onImGoing: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val going = attendance == Attendance.GOING
  val content = if (going) Bg else Ink
  Box(
      modifier =
          modifier
              .height(52.dp)
              .clip(ACTION_SHAPE)
              .background(if (going) Ink else Bg)
              .then(if (going) Modifier else Modifier.border(1.dp, Border, ACTION_SHAPE))
              .then(
                  if (going) Modifier.semantics(mergeDescendants = true) {}
                  else
                      Modifier.clickable(
                          enabled = attendance == Attendance.NOT_GOING && !saving,
                          role = Role.Button,
                          onClick = onImGoing,
                      )
              )
              .testTag(if (going) EventDetailTags.GOING else EventDetailTags.IM_GOING),
      contentAlignment = Alignment.Center,
  ) {
    if (saving) {
      CircularProgressIndicator(
          color = content,
          strokeWidth = 2.dp,
          modifier = Modifier.size(20.dp).testTag(EventDetailTags.ATTENDANCE_SAVING),
      )
    } else {
      Text(
          stringResource(
              if (going) R.string.event_detail_going else R.string.event_detail_im_going
          ),
          style = MaterialTheme.typography.titleSmall,
          color = content,
      )
    }
  }
}

/**
 * Figma "Event detail · full": "Event full" in grey where "I'm going" was (#407). It is a status,
 * not a control, so like "✓ Going" it isn't clickable, and TalkBack reads it as text.
 */
@Composable
private fun EventFullButton(modifier: Modifier = Modifier) {
  Box(
      modifier =
          modifier
              .height(52.dp)
              .clip(ACTION_SHAPE)
              .background(Disabled)
              .semantics(mergeDescendants = true) {}
              .testTag(EventDetailTags.EVENT_FULL),
      contentAlignment = Alignment.Center,
  ) {
    Text(
        stringResource(R.string.event_detail_event_full),
        style = MaterialTheme.typography.titleSmall,
        color = Ink3,
    )
  }
}

private val ACTION_SHAPE = RoundedCornerShape(26.dp)

/**
 * A full-screen message centred on the screen, with a neutral header, as in the Figma "Event detail
 * · not found" and "· offline, not saved" frames: an icon in a round tile, a title, a short text,
 * and a [button] below it (Back when not found, Retry when offline and not saved).
 */
@Composable
private fun MessageState(
    @DrawableRes icon: Int,
    iconTint: Color,
    title: String,
    body: String,
    onBack: () -> Unit,
    tag: String,
    button: @Composable () -> Unit,
) {
  Box(Modifier.fillMaxSize().testTag(tag)) {
    // Centred on the whole screen like the app's other full-screen states. The same padding above
    // and below keeps it centred while leaving room for the header on short screens.
    Column(
        modifier =
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 40.dp, vertical = HEADER_HEIGHT),
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(
          Modifier.size(72.dp).background(Surface, CircleShape),
          contentAlignment = Alignment.Center,
      ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(30.dp),
        )
      }
      // Figma's texts here use the font's own line height ("auto"), like ErrorState's.
      Text(
          text = title,
          style =
              MaterialTheme.typography.titleMedium
                  .copy(lineHeight = TextUnit.Unspecified)
                  .figmaExact(),
          color = Ink,
          textAlign = TextAlign.Center,
          modifier = Modifier.widthIn(max = 280.dp).semantics { heading() },
      )
      Text(
          text = body,
          style =
              MaterialTheme.typography.bodyLarge
                  .copy(lineHeight = TextUnit.Unspecified)
                  .figmaExact(),
          color = Ink2,
          textAlign = TextAlign.Center,
          modifier = Modifier.widthIn(max = 280.dp),
      )
      button()
    }
    Header(Surface, onBack)
  }
}

/** Height of the colored header with the Back button. */
private val HEADER_HEIGHT = 132.dp

/**
 * Draws this style like Figma (see "Matching Figma in Compose" in CONTEXT.md): glyphs aren't
 * rounded to whole pixels, and the first and last lines of a multi-line text aren't trimmed.
 */
internal fun TextStyle.figmaExact(): TextStyle =
    copy(
        textMotion = TextMotion.Animated,
        lineHeightStyle =
            LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE d MMMM")
private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")

// Figma's text styles on this screen; the shared type scale has no 24 sp title or 12 sp bold label.
private val TITLE_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 24.sp,
            lineHeight = 30.sp,
        )
        .figmaExact()
private val PILL_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            lineHeight = 15.1.sp,
        )
        .figmaExact()
private val ROW_TITLE_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            lineHeight = 18.9.sp,
        )
        .figmaExact()
private val EDIT_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
            lineHeight = 16.4.sp,
        )
        .figmaExact()
private val CANCEL_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            lineHeight = 17.6.sp,
        )
        .figmaExact()
// Figma's "Registered note" uses the font's own line height ("auto").
private val NOTE_STYLE =
    TextStyle(fontFamily = PlusJakartaSans, fontWeight = FontWeight.Normal, fontSize = 13.sp)
        .figmaExact()
private val ROW_SUBTITLE_STYLE =
    TextStyle(
            fontFamily = PlusJakartaSans,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 16.4.sp,
        )
        .figmaExact()
