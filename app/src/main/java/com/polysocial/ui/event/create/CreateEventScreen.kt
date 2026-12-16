// Contributors: OpenAI Codex (GPT-6.2 Sol, high; reused the shared chip surface, #302).
// Contributors: Claude (drafted the Create Event screen and restyled it from the Figma, section 04,
// following the Log in and profile screens; opens the location picker, #111; Edit event, #131;
// its field label, failure banner and button shared through ui/common, #251; the organizer row,
// #134).
// Contributors: Claude (Opus 5.5, Anthropic) (Edit event's organizers block, #370).
// Contributors: Claude (Opus 5.5, Anthropic) (Edit event's capacity warning, from Figma's #406
// frame, #407).
// Contributors: Claude (Opus 5.5, Anthropic) (the banner for refused organizer changes, from
// #483's frames, #443).
// Contributors: Claude (Sonnet 5.5, Anthropic) (the sections picker, #369).
// Contributors: Gemini 4 Neon (high; discard-changes confirmation sheet on Close and Back, #647,
// under Lucas Pinto Ricardo's supervision and approval).
// Contributors: OpenAI Codex (cleared discarded drafts and waited for their restored location,
// #691).
package com.polysocial.ui.event.create

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.event.EventCategory
import com.polysocial.model.event.MAX_DESCRIPTION_LENGTH
import com.polysocial.model.event.MAX_TITLE_LENGTH
import com.polysocial.model.event.MIN_CAPACITY
import com.polysocial.resources.C
import com.polysocial.ui.common.CenteredConfirmationSheet
import com.polysocial.ui.common.ErrorBanner
import com.polysocial.ui.common.FieldLabel
import com.polysocial.ui.common.LoadingState
import com.polysocial.ui.common.PRIMARY_BUTTON_HEIGHT
import com.polysocial.ui.common.PrimaryButton
import com.polysocial.ui.common.choiceChipSurface
import com.polysocial.ui.common.secondaryTextStyle
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Ink3
import com.polysocial.ui.theme.SuccessSoft
import com.polysocial.ui.theme.Warning
import com.polysocial.ui.theme.WarningOutline
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Shows the location picker for one opening ([session]), starting on [initial] (the form's place).
 * Tests replace it, because the real one needs Hilt and the native map.
 */
typealias LocationPickerSlot =
    @Composable
    (
        session: Int,
        initial: PickedLocation?,
        onBack: () -> Unit,
        onPicked: (PickedLocation) -> Unit,
    ) -> Unit

/** The real picker, with a new ViewModel for each opening, so a cancelled one leaves nothing. */
private val DefaultLocationPicker: LocationPickerSlot = { session, initial, onBack, onPicked ->
  LocationPickerRoute(
      initial = initial,
      onBack = onBack,
      onPicked = onPicked,
      viewModel = hiltViewModel(key = "location-picker-$session"),
  )
}

/**
 * The Create Event screen: the form, then the "Event created" confirmation.
 *
 * The Location field opens the location picker (#111) full screen over the form: "Use this
 * location" fills the field through [CreateEventViewModel.onLocationPick], and Back returns to the
 * form unchanged. Whether the picker is open survives a rotation.
 */
@Composable
fun CreateEventScreen(
    onClose: () -> Unit,
    onViewEvent: (eventId: String) -> Unit,
    onBackToMap: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CreateEventViewModel = hiltViewModel(),
    locationPicker: LocationPickerSlot = DefaultLocationPicker,
) {
  EventFormScreen(viewModel, onClose, locationPicker, modifier) { created ->
    EventCreated(created, onClose, onViewEvent = { onViewEvent(created.eventId) }, onBackToMap)
  }
}

/**
 * The Edit event screen (Figma section 10, #129): the Create Event form filled in with the event
 * whose ID is the navigation argument, with "Save changes". It closes through [onClose] once the
 * changes are saved (the event detail below it shows them), when the event can't be read, or when
 * the organizer closes it.
 */
@Composable
fun EditEventScreen(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CreateEventViewModel = hiltViewModel(),
    locationPicker: LocationPickerSlot = DefaultLocationPicker,
) {
  // Edit event never creates an event, so it never shows the confirmation.
  EventFormScreen(viewModel, onClose, locationPicker, modifier) {}
}

/** The form of [CreateEventScreen] and [EditEventScreen], with the location picker over it. */
@Composable
private fun EventFormScreen(
    viewModel: CreateEventViewModel,
    onClose: () -> Unit,
    locationPicker: LocationPickerSlot,
    modifier: Modifier,
    created: @Composable (CreateEventStatus.Created) -> Unit,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  var picking by rememberSaveable { mutableStateOf(false) }
  var pickerSession by rememberSaveable { mutableIntStateOf(0) }
  if (
      picking &&
          state.status != CreateEventStatus.Loading &&
          state.status != CreateEventStatus.Unavailable
  ) {
    locationPicker(
        pickerSession,
        state.form.location,
        { picking = false },
        { picked ->
          viewModel.onLocationPick(picked)
          picking = false
        },
    )
    return
  }
  when (val status = state.status) {
    is CreateEventStatus.Created -> created(status)
    CreateEventStatus.Loading ->
        LoadingState(stringResource(R.string.edit_event_loading), modifier.background(Bg))
    CreateEventStatus.Saved,
    CreateEventStatus.Unavailable -> {
      Box(modifier.fillMaxSize().background(Bg))
      LaunchedEffect(status) { onClose() }
    }
    else ->
        CreateEventFormContent(
            state = state,
            actions =
                CreateEventFormActions(
                    onTitleChange = viewModel::onTitleChange,
                    onDescriptionChange = viewModel::onDescriptionChange,
                    onCategorySelect = viewModel::onCategorySelect,
                    onDatePick = viewModel::onDatePick,
                    onStartTimePick = viewModel::onStartTimePick,
                    onEndTimePick = viewModel::onEndTimePick,
                    onCapacityChange = viewModel::onCapacityChange,
                    onVisibilityChange = viewModel::onVisibilityChange,
                    onSectionToggle = viewModel::onSectionToggle,
                    onSubmit = viewModel::onSubmit,
                    onClose = {
                      viewModel.discardDraft()
                      onClose()
                    },
                    onPickLocation = {
                      pickerSession++
                      picking = true
                    },
                ),
            coOrganizerActions =
                CoOrganizerActions(
                    onRemove = viewModel::onRemoveOrganizer,
                    onOpenAdd = viewModel::onOpenAddCoOrganizer,
                    onAdd = viewModel::onAddCoOrganizer,
                    onRetry = viewModel::onRetryAddCoOrganizer,
                    onCloseSheet = viewModel::onCloseAddCoOrganizer,
                ),
            modifier = modifier,
        )
  }
}

/** What the Create Event form reports: field edits, submit, close and the location picker. */
data class CreateEventFormActions(
    val onTitleChange: (String) -> Unit,
    val onDescriptionChange: (String) -> Unit,
    val onCategorySelect: (EventCategory) -> Unit,
    val onDatePick: (LocalDate) -> Unit,
    val onStartTimePick: (LocalTime) -> Unit,
    val onEndTimePick: (LocalTime?) -> Unit,
    val onCapacityChange: (String) -> Unit,
    val onVisibilityChange: (isPrivate: Boolean) -> Unit,
    val onSubmit: () -> Unit,
    val onClose: () -> Unit,
    val onPickLocation: () -> Unit,
    val onSectionToggle: (section: String) -> Unit = {},
)

/**
 * The Create Event form, drawn from [state] alone and reporting through [actions] (and, for Edit
 * event's organizers, [coOrganizerActions]), so it can be previewed and tested without a ViewModel.
 *
 * The layout follows the Figma frames (section 04): the gaps are the frame's, and a taller element
 * (a larger font size, an error message) pushes the ones below it down. The form scrolls above the
 * action bar, which stays at the bottom.
 */
@Composable
fun CreateEventFormContent(
    state: CreateEventUiState,
    actions: CreateEventFormActions,
    modifier: Modifier = Modifier,
    coOrganizerActions: CoOrganizerActions = CoOrganizerActions(),
) {
  val form = state.form
  val editable = state.status != CreateEventStatus.Saving
  // Saveable, so an open picker or discard confirmation stays open when the screen rotates.
  var dialog by rememberSaveable { mutableStateOf<PickerDialog?>(null) }
  var confirmingDiscard by rememberSaveable { mutableStateOf(false) }
  val scroll = rememberScrollState()
  val failed =
      state.status is CreateEventStatus.Failed ||
          state.status is CreateEventStatus.OrganizersRefused

  // Figma puts the failure banner at the end of the form, which is off screen after tapping
  // Create: scroll down so the organizer sees why nothing happened.
  LaunchedEffect(failed) { if (failed) scroll.animateScrollTo(scroll.maxValue) }

  // Leaving while saving would hide the result; with unsaved edits, confirm before discarding.
  BackHandler(enabled = !editable || state.hasUnsavedChanges) {
    if (editable) confirmingDiscard = true
  }

  Box(modifier.fillMaxSize().background(Bg).testTag(C.Tag.create_event_screen)) {
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
      Column(Modifier.weight(1f).verticalScroll(scroll).padding(horizontal = 20.dp)) {
        TopBar(
            if (state.isEditing) R.string.edit_event_title else R.string.create_event_title,
            onClose = {
              if (state.hasUnsavedChanges) confirmingDiscard = true else actions.onClose()
            },
            closeEnabled = editable,
        )
        // While saving, Figma fades the whole form (not the top bar) to 45%.
        Column(Modifier.alpha(if (editable) 1f else SAVING_ALPHA)) {
          Spacer(Modifier.height(4.dp))
          OrganizerRow(state.organizer)

          Section(R.string.create_event_title_label) {
            InputField(
                value = form.title,
                onValueChange = actions.onTitleChange,
                enabled = editable,
                isError =
                    state.hasError(
                        CreateEventFormError.MISSING_TITLE,
                        CreateEventFormError.TITLE_TOO_LONG,
                    ),
                tag = C.Tag.create_event_title,
                placeholder = stringResource(R.string.create_event_title_placeholder),
            )
            Errors(state, CreateEventFormError.MISSING_TITLE, CreateEventFormError.TITLE_TOO_LONG)
          }

          Section(R.string.create_event_description_label) {
            InputField(
                value = form.description,
                onValueChange = actions.onDescriptionChange,
                enabled = editable,
                isError = state.hasError(CreateEventFormError.DESCRIPTION_TOO_LONG),
                tag = C.Tag.create_event_description,
                minHeight = DESCRIPTION_HEIGHT,
            )
            Errors(state, CreateEventFormError.DESCRIPTION_TOO_LONG)
          }

          Section(R.string.create_event_category_label, labelGap = 8.dp) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              EventCategory.entries.forEach { category ->
                CategoryChip(
                    label = category.label,
                    selected = form.category == category,
                    enabled = editable,
                    tag = C.Tag.createEventCategory(category.name),
                ) {
                  actions.onCategorySelect(category)
                }
              }
            }
            Errors(state, CreateEventFormError.MISSING_CATEGORY)
          }

          Spacer(Modifier.height(SECTION_GAP))
          // Figma's Date, Starts and Ends fields are 128, 88 and 88 dp wide.
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PickerField(
                label = R.string.create_event_date_label,
                value = form.date?.let { it.format(dateFormat(it, state.today)) },
                placeholder = R.string.create_event_pick_date,
                enabled = editable,
                isError = state.dateFieldHasError(),
                tag = C.Tag.create_event_date,
                modifier = Modifier.weight(128f),
            ) {
              dialog = PickerDialog.DATE
            }
            PickerField(
                label = R.string.create_event_starts_label,
                value = form.startTime?.format(TIME_FORMAT),
                placeholder = R.string.create_event_pick_date,
                enabled = editable,
                isError = state.startFieldHasError(),
                tag = C.Tag.create_event_start,
                modifier = Modifier.weight(88f),
            ) {
              dialog = PickerDialog.START
            }
            Column(Modifier.weight(88f)) {
              PickerField(
                  label = R.string.create_event_ends_label,
                  value = form.endTime?.format(TIME_FORMAT),
                  placeholder = R.string.create_event_ends_optional,
                  enabled = editable,
                  isError = state.hasError(CreateEventFormError.END_SAME_AS_START),
                  tag = C.Tag.create_event_end,
              ) {
                dialog = PickerDialog.END
              }
              if (form.endsNextDay) {
                Text(
                    stringResource(R.string.create_event_ends_next_day),
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink2,
                    modifier =
                        Modifier.padding(top = 6.dp).testTag(C.Tag.create_event_end_next_day),
                )
              }
            }
          }
          Errors(
              state,
              CreateEventFormError.MISSING_DATE,
              CreateEventFormError.START_IN_PAST,
              CreateEventFormError.END_SAME_AS_START,
          )

          Section(R.string.create_event_location_label) {
            LocationField(
                name = form.location?.name,
                enabled = editable,
                isError = state.hasError(CreateEventFormError.MISSING_LOCATION),
                onClick = actions.onPickLocation,
            )
            Errors(state, CreateEventFormError.MISSING_LOCATION)
          }

          Section(R.string.create_event_capacity_label) {
            InputField(
                value = form.capacityText,
                onValueChange = actions.onCapacityChange,
                enabled = editable,
                isError =
                    state.hasError(
                        CreateEventFormError.CAPACITY_NOT_A_NUMBER,
                        CreateEventFormError.CAPACITY_TOO_SMALL,
                    ),
                tag = C.Tag.create_event_capacity,
                keyboardType = KeyboardType.Number,
                suffix = stringResource(R.string.create_event_capacity_suffix),
                isWarning = state.capacityWarning != null,
            )
            Errors(
                state,
                CreateEventFormError.CAPACITY_NOT_A_NUMBER,
                CreateEventFormError.CAPACITY_TOO_SMALL,
            )
            state.capacityWarning?.let { CapacityWarningNote(it) }
          }

          Section(R.string.create_event_visibility_label, labelGap = 8.dp) {
            VisibilityOption(
                title = R.string.create_event_private,
                hint = R.string.create_event_private_hint,
                unselectedIcon = R.drawable.ic_radio_unselected,
                selected = form.isPrivate,
                enabled = editable,
                tag = C.Tag.create_event_private,
            ) {
              actions.onVisibilityChange(true)
            }
            Spacer(Modifier.height(8.dp))
            VisibilityOption(
                title = R.string.create_event_public,
                // Audience-aware hint (#524 review): say "the picked sections" when the picker has
                // narrowed the audience, so the copy matches what the student will see.
                hint =
                    if (!form.isPrivate && form.allowedSections.isNotEmpty())
                        R.string.create_event_public_restricted_hint
                    else R.string.create_event_public_hint,
                unselectedIcon = R.drawable.ic_globe,
                selected = !form.isPrivate,
                enabled = editable,
                tag = C.Tag.create_event_public,
            ) {
              actions.onVisibilityChange(false)
            }
          }

          // Who can see a public event, by section (#369). An association's event has none.
          if (!form.isPrivate && state.organizer !is Organizer.Association) {
            Section(R.string.create_event_sections_label, labelGap = 8.dp) {
              EventSectionsPicker(form.allowedSections, editable, actions.onSectionToggle)
            }
          }

          // Edit event only, after Visibility as in Figma section 17 (#370).
          state.coOrganizers?.let {
            Spacer(Modifier.height(SECTION_GAP))
            CoOrganizersSection(it, editable, coOrganizerActions)
          }

          (state.status as? CreateEventStatus.Failed)?.let {
            Spacer(Modifier.height(12.dp))
            FailureBanner(it.reason, state.isEditing)
          }
          (state.status as? CreateEventStatus.OrganizersRefused)?.let {
            Spacer(Modifier.height(12.dp))
            OrganizersRefusedBanner(it.reason)
          }
          Spacer(Modifier.height(24.dp))
        }
      }
      ActionBar(state, actions.onSubmit)
    }
  }

  when (dialog) {
    PickerDialog.DATE ->
        DateDialog(form.date, state.today, onDismiss = { dialog = null }) {
          actions.onDatePick(it)
          dialog = null
        }
    PickerDialog.START ->
        TimeDialog(R.string.create_event_starts_label, form.startTime, null, { dialog = null }) {
          actions.onStartTimePick(it)
          dialog = null
        }
    PickerDialog.END ->
        TimeDialog(
            R.string.create_event_ends_label,
            form.endTime,
            onClear =
                form.endTime?.let {
                  {
                    actions.onEndTimePick(null)
                    dialog = null
                  }
                },
            onDismiss = { dialog = null },
        ) {
          actions.onEndTimePick(it)
          dialog = null
        }
    null -> Unit
  }

  if (confirmingDiscard) {
    DiscardChangesSheet(
        isEditing = state.isEditing,
        onDiscard = {
          confirmingDiscard = false
          actions.onClose()
        },
        onKeep = { confirmingDiscard = false },
    )
  }
}

@Composable
private fun DiscardChangesSheet(isEditing: Boolean, onDiscard: () -> Unit, onKeep: () -> Unit) {
  CenteredConfirmationSheet(
      icon = R.drawable.ic_delete_account_alert,
      title =
          stringResource(
              if (isEditing) R.string.edit_event_discard_title
              else R.string.create_event_discard_title
          ),
      body =
          stringResource(
              if (isEditing) R.string.edit_event_discard_body
              else R.string.create_event_discard_body
          ),
      confirm = stringResource(R.string.create_event_discard_confirm),
      keep = R.string.create_event_discard_keep,
      confirmTag = C.Tag.create_event_discard_confirm,
      keepTag = C.Tag.create_event_discard_keep,
      onConfirm = onDiscard,
      onKeep = onKeep,
  )
}

@Composable
private fun TopBar(@StringRes title: Int, onClose: () -> Unit, closeEnabled: Boolean = true) {
  // Close: 22 dp icon at (19, 23), inside a 44 dp touch target; the title starts at x = 56.
  Row(
      Modifier.padding(top = 12.dp).offset(x = (-12).dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
        Modifier.size(44.dp)
            .clickable(enabled = closeEnabled, role = Role.Button, onClick = onClose)
            .testTag(C.Tag.create_event_close),
        contentAlignment = Alignment.Center,
    ) {
      Image(painterResource(R.drawable.ic_close), stringResource(R.string.create_event_close))
    }
    Spacer(Modifier.width(4.dp))
    Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = Ink)
  }
}

/** A field label, the field and its errors, below the previous section. */
@Composable
private fun Section(
    @StringRes label: Int,
    labelGap: Dp = 6.dp,
    content: @Composable () -> Unit,
) {
  Spacer(Modifier.height(SECTION_GAP))
  FieldLabel(label)
  Spacer(Modifier.height(labelGap))
  content()
}

/**
 * The outline every Figma field shares: white, 12 dp corners, a 2 dp accent border on error, or a 2
 * dp amber one on a warning (#407).
 */
private fun Modifier.fieldOutline(
    isError: Boolean,
    shape: RoundedCornerShape,
    isWarning: Boolean = false,
) =
    background(Bg, shape)
        .border(
            if (isError || isWarning) 2.dp else 1.dp,
            when {
              isError -> Accent
              isWarning -> WarningOutline
              else -> Border
            },
            shape,
        )

@Composable
private fun fieldTextStyle(): TextStyle =
    MaterialTheme.typography.bodyLarge.copy(lineHeight = 20.sp, color = Ink)

@Composable
private fun InputField(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    isError: Boolean,
    tag: String,
    placeholder: String = "",
    minHeight: Dp = FIELD_HEIGHT,
    keyboardType: KeyboardType = KeyboardType.Text,
    suffix: String? = null,
    isWarning: Boolean = false,
) {
  val singleLine = minHeight == FIELD_HEIGHT
  val textStyle = fieldTextStyle()
  val shape = RoundedCornerShape(FIELD_RADIUS)
  BasicTextField(
      value = value,
      onValueChange = onValueChange,
      enabled = enabled,
      singleLine = singleLine,
      textStyle = textStyle,
      cursorBrush = SolidColor(Ink),
      keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
      // Figma shows the capacity as "8 people": the unit follows the number once there is one.
      visualTransformation =
          if (suffix == null) VisualTransformation.None else SuffixTransformation(" $suffix"),
      modifier = Modifier.fillMaxWidth().testTag(tag),
      decorationBox = { innerTextField ->
        Row(
            Modifier.fillMaxWidth()
                .heightIn(min = minHeight)
                .fieldOutline(isError, shape, isWarning)
                .padding(horizontal = 14.dp, vertical = if (singleLine) 0.dp else 13.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
        ) {
          Box(Modifier.weight(1f)) {
            if (value.isEmpty() && placeholder.isNotEmpty()) {
              Text(placeholder, style = textStyle, color = Ink3)
            }
            innerTextField()
          }
        }
      },
  )
}

@Composable
private fun PickerField(
    @StringRes label: Int,
    value: String?,
    @StringRes placeholder: Int,
    enabled: Boolean,
    isError: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
  val shape = RoundedCornerShape(FIELD_RADIUS)
  val errorDescription = stringResource(R.string.create_event_field_error)
  Column(modifier) {
    FieldLabel(label)
    Spacer(Modifier.height(6.dp))
    Box(
        Modifier.fillMaxWidth()
            .height(FIELD_HEIGHT)
            .clip(shape)
            .fieldOutline(isError, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (isError) error(errorDescription) }
            .padding(horizontal = 14.dp)
            .testTag(tag),
        contentAlignment = Alignment.CenterStart,
    ) {
      Text(
          value ?: stringResource(placeholder),
          style = fieldTextStyle(),
          color = if (value == null) Ink3 else Ink,
          maxLines = 1,
      )
    }
  }
}

@Composable
private fun LocationField(name: String?, enabled: Boolean, isError: Boolean, onClick: () -> Unit) {
  val shape = RoundedCornerShape(FIELD_RADIUS)
  Row(
      Modifier.fillMaxWidth()
          .height(LOCATION_HEIGHT)
          .clip(shape)
          .fieldOutline(isError, shape)
          .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
          .padding(start = 14.dp, end = 16.dp)
          .testTag(C.Tag.create_event_location),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    // The pin is red once a place is picked, grey on the placeholder (Figma).
    Icon(
        painterResource(R.drawable.ic_pin),
        contentDescription = null,
        tint = if (name == null) Ink3 else AccentText,
    )
    Spacer(Modifier.width(10.dp))
    Text(
        name ?: stringResource(R.string.create_event_location_placeholder),
        style = fieldTextStyle(),
        color = if (name == null) Ink3 else Ink,
        maxLines = 1,
        modifier = Modifier.weight(1f),
    )
    Image(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
  }
}

@Composable
private fun CategoryChip(
    @StringRes label: Int,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onSelect: () -> Unit,
) {
  Box(
      Modifier.height(36.dp)
          .choiceChipSurface(selected, CircleShape)
          .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
          // 14 dp rather than Figma's 16: the rendered font is slightly wider, and 16 would push
          // Party onto the second row, where Figma only has Other.
          .padding(horizontal = 14.dp)
          .testTag(tag),
      contentAlignment = Alignment.Center,
  ) {
    Text(
        stringResource(label),
        style = MaterialTheme.typography.labelLarge,
        color = if (selected) Bg else Ink,
    )
  }
}

@Composable
private fun VisibilityOption(
    @StringRes title: Int,
    @StringRes hint: Int,
    @DrawableRes unselectedIcon: Int,
    selected: Boolean,
    enabled: Boolean,
    tag: String,
    onSelect: () -> Unit,
) {
  val shape = RoundedCornerShape(14.dp)
  Row(
      Modifier.fillMaxWidth()
          .heightIn(min = 85.dp)
          .clip(shape)
          .background(Bg)
          .border(if (selected) 2.dp else 1.dp, if (selected) Ink else Border, shape)
          .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
          .padding(horizontal = 14.dp, vertical = 12.dp)
          .testTag(tag),
  ) {
    // Figma: a filled radio on the selected option; the unselected one shows its own icon.
    if (selected) {
      Box(Modifier.size(20.dp).background(Ink, CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(8.dp).background(Bg, CircleShape))
      }
    } else {
      Image(painterResource(unselectedIcon), contentDescription = null)
    }
    Spacer(Modifier.width(12.dp))
    Column {
      Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = Ink)
      Spacer(Modifier.height(3.dp))
      Text(stringResource(hint), style = secondaryTextStyle(), color = Ink2)
    }
  }
}

/** Shows [suffix] after a non-empty value, without making it part of the value. */
private class SuffixTransformation(private val suffix: String) : VisualTransformation {
  override fun filter(text: AnnotatedString): TransformedText {
    if (text.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
    val length = text.length
    return TransformedText(
        text + AnnotatedString(suffix),
        object : OffsetMapping {
          override fun originalToTransformed(offset: Int) = offset

          override fun transformedToOriginal(offset: Int) = offset.coerceAtMost(length)
        },
    )
  }
}

@Composable
private fun ActionBar(state: CreateEventUiState, onSubmit: () -> Unit) {
  val failed = state.status is CreateEventStatus.Failed
  Column(Modifier.fillMaxWidth().background(Bg)) {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Border))
    Box(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp)) {
      PrimaryButton(
          text =
              stringResource(
                  when {
                    state.status == CreateEventStatus.Saving && state.isEditing ->
                        R.string.edit_event_saving
                    state.status == CreateEventStatus.Saving -> R.string.create_event_saving
                    failed -> R.string.create_event_try_again
                    state.isEditing -> R.string.edit_event_submit
                    state.form.isPrivate -> R.string.create_event_submit_private
                    else -> R.string.create_event_submit_public
                  }
              ),
          enabled = state.canSubmit,
          loading = state.status == CreateEventStatus.Saving,
          tag = C.Tag.create_event_submit,
          onClick = onSubmit,
      )
    }
  }
}

@Composable
private fun FailureBanner(reason: CreateEventStatus.Failed.Reason, isEditing: Boolean) {
  ErrorBanner(
      title =
          stringResource(
              if (isEditing) R.string.edit_event_failed_title
              else R.string.create_event_failed_title
          ),
      message =
          stringResource(
              when (reason) {
                CreateEventStatus.Failed.Reason.OFFLINE ->
                    if (isEditing) R.string.edit_event_offline_body
                    else R.string.create_event_offline_body
                CreateEventStatus.Failed.Reason.UNEXPECTED ->
                    if (isEditing) R.string.edit_event_unexpected_body
                    else R.string.create_event_unexpected_body
              }
          ),
      offline = reason == CreateEventStatus.Failed.Reason.OFFLINE,
      tag = C.Tag.create_event_failure,
  )
}

/**
 * Edit event's banner when the organizer changes were refused (#443, Figma "Edit event · added
 * student not going" and "· organizers changed meanwhile", #483): where section 10's couldn't-save
 * banner goes, saying why and that the block now shows the stored organizers.
 */
@Composable
private fun OrganizersRefusedBanner(reason: CreateEventStatus.OrganizersRefused.Reason) {
  ErrorBanner(
      title = stringResource(R.string.edit_event_organizers_refused_title),
      message =
          stringResource(
              when (reason) {
                CreateEventStatus.OrganizersRefused.Reason.NOT_GOING ->
                    R.string.edit_event_organizers_not_going_body
                CreateEventStatus.OrganizersRefused.Reason.CHANGED ->
                    R.string.edit_event_organizers_changed_body
              }
          ),
      offline = false,
      tag = C.Tag.create_event_failure,
  )
}

/** The visible errors among [errors], each as Figma's red marker and message under its field. */
@Composable
private fun Errors(state: CreateEventUiState, vararg errors: CreateEventFormError) {
  errors
      .filter { it in state.visibleErrors }
      .forEach { error ->
        Row(
            // One semantic node, so the message is read (and found by tests) with its marker.
            Modifier.padding(top = 6.dp)
                .semantics(mergeDescendants = true) {}
                .testTag(C.Tag.createEventError(error.name)),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Image(painterResource(R.drawable.ic_error), contentDescription = null)
          Text(error.message(state), style = MaterialTheme.typography.bodySmall, color = AccentText)
        }
      }
}

/**
 * Edit event's warning under the capacity (#407, Figma "Edit event · capacity below going"): where
 * the field errors go, with an amber marker, the number going and the capacity in bold, then why
 * nothing else happens. It doesn't block Save changes.
 */
@Composable
private fun CapacityWarningNote(warning: CapacityWarning) {
  val headline =
      pluralStringResource(
          R.plurals.edit_event_capacity_below_going,
          warning.going,
          warning.going,
          warning.capacity,
      )
  val detail = stringResource(R.string.edit_event_capacity_below_going_detail)
  Row(
      Modifier.padding(top = 6.dp)
          .semantics(mergeDescendants = true) {}
          .testTag(C.Tag.create_event_capacity_warning),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Image(
        painterResource(R.drawable.ic_warning),
        contentDescription = null,
        // Level with the first line, as in Figma.
        modifier = Modifier.padding(top = 1.dp),
    )
    Text(
        buildAnnotatedString {
          withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(headline) }
          append(" ")
          append(detail)
        },
        style = MaterialTheme.typography.bodySmall,
        color = Warning,
    )
  }
}

@Composable
private fun CreateEventFormError.message(state: CreateEventUiState): String =
    when (this) {
      CreateEventFormError.MISSING_TITLE ->
          stringResource(R.string.create_event_error_missing_title)
      CreateEventFormError.MISSING_CATEGORY ->
          stringResource(R.string.create_event_error_missing_category)
      CreateEventFormError.TITLE_TOO_LONG ->
          pluralStringResource(
              R.plurals.create_event_error_title_too_long,
              MAX_TITLE_LENGTH,
              MAX_TITLE_LENGTH,
          )
      CreateEventFormError.DESCRIPTION_TOO_LONG ->
          pluralStringResource(
              R.plurals.create_event_error_description_too_long,
              MAX_DESCRIPTION_LENGTH,
              MAX_DESCRIPTION_LENGTH,
          )
      CreateEventFormError.MISSING_DATE -> stringResource(R.string.create_event_error_missing_date)
      CreateEventFormError.START_IN_PAST ->
          stringResource(
              if (state.startIsTodayInThePast()) R.string.create_event_error_start_time_in_past
              else R.string.create_event_error_start_in_past
          )
      CreateEventFormError.END_SAME_AS_START ->
          stringResource(R.string.create_event_error_end_same_as_start)
      CreateEventFormError.MISSING_LOCATION ->
          stringResource(R.string.create_event_error_missing_location)
      CreateEventFormError.CAPACITY_NOT_A_NUMBER ->
          stringResource(R.string.create_event_error_capacity_not_a_number)
      CreateEventFormError.CAPACITY_TOO_SMALL ->
          pluralStringResource(
              R.plurals.create_event_error_capacity_too_small,
              MIN_CAPACITY,
              MIN_CAPACITY,
          )
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(
    selected: LocalDate?,
    today: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit,
) {
  val firstDay = today.toEpochDay() * MILLIS_PER_DAY
  val pickerState =
      rememberDatePickerState(
          initialSelectedDateMillis = selected?.let { it.toEpochDay() * MILLIS_PER_DAY },
          selectableDates =
              object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= firstDay

                override fun isSelectableYear(year: Int) = year >= today.year
              },
      )
  DatePickerDialog(
      onDismissRequest = onDismiss,
      confirmButton = {
        TextButton(
            onClick = {
              pickerState.selectedDateMillis?.let {
                onPick(LocalDate.ofEpochDay(it / MILLIS_PER_DAY))
              } ?: onDismiss()
            },
            modifier = Modifier.testTag(C.Tag.create_event_dialog_confirm),
        ) {
          Text(stringResource(R.string.create_event_ok))
        }
      },
      dismissButton = {
        TextButton(onClick = onDismiss, Modifier.testTag(C.Tag.create_event_dialog_dismiss)) {
          Text(stringResource(R.string.create_event_cancel))
        }
      },
  ) {
    DatePicker(pickerState)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(
    @StringRes title: Int,
    selected: LocalTime?,
    onClear: (() -> Unit)?,
    onDismiss: () -> Unit,
    onPick: (LocalTime) -> Unit,
) {
  val pickerState =
      rememberTimePickerState(
          initialHour = selected?.hour ?: DEFAULT_HOUR,
          initialMinute = selected?.minute ?: 0,
          is24Hour = true,
      )
  TimePickerDialog(
      onDismissRequest = onDismiss,
      title = { Text(stringResource(title)) },
      confirmButton = {
        TextButton(
            onClick = { onPick(LocalTime.of(pickerState.hour, pickerState.minute)) },
            modifier = Modifier.testTag(C.Tag.create_event_dialog_confirm),
        ) {
          Text(stringResource(R.string.create_event_ok))
        }
      },
      dismissButton = {
        Row {
          if (onClear != null) {
            TextButton(onClick = onClear, Modifier.testTag(C.Tag.create_event_dialog_clear)) {
              Text(stringResource(R.string.create_event_clear_end_time))
            }
          }
          TextButton(onClick = onDismiss, Modifier.testTag(C.Tag.create_event_dialog_dismiss)) {
            Text(stringResource(R.string.create_event_cancel))
          }
        }
      },
  ) {
    TimePicker(pickerState)
  }
}

@Composable
private fun EventCreated(
    status: CreateEventStatus.Created,
    onClose: () -> Unit,
    onViewEvent: () -> Unit,
    onBackToMap: () -> Unit,
) {
  Box(Modifier.fillMaxSize().background(Bg).testTag(C.Tag.event_created_screen)) {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp, 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(Modifier.fillMaxWidth()) { TopBar(R.string.create_event_title, onClose) }
      // Figma centers the message between the top bar and the buttons.
      Spacer(Modifier.weight(1f))
      Box(Modifier.size(80.dp).background(SuccessSoft, CircleShape), Alignment.Center) {
        Image(painterResource(R.drawable.ic_check), contentDescription = null)
      }
      Spacer(Modifier.height(16.dp))
      Text(
          stringResource(R.string.event_created_title),
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
          color = Ink,
      )
      Spacer(Modifier.height(17.dp))
      Text(
          stringResource(
              if (status.isPrivate) R.string.event_created_private_message
              else R.string.event_created_public_message,
              status.title,
          ),
          style = MaterialTheme.typography.bodyLarge,
          color = Ink2,
          textAlign = TextAlign.Center,
          modifier = Modifier.widthIn(max = 287.dp),
      )
      Spacer(Modifier.weight(1f))
      PrimaryButton(
          text = stringResource(R.string.event_created_view_event),
          enabled = true,
          tag = C.Tag.event_created_view_event,
          onClick = onViewEvent,
      )
      Spacer(Modifier.height(12.dp))
      Box(
          Modifier.fillMaxWidth()
              .height(PRIMARY_BUTTON_HEIGHT)
              .clip(MaterialTheme.shapes.large)
              .background(Bg)
              .border(1.dp, Border, MaterialTheme.shapes.large)
              .clickable(role = Role.Button, onClick = onBackToMap)
              .testTag(C.Tag.event_created_back_to_map),
          contentAlignment = Alignment.Center,
      ) {
        Text(
            stringResource(R.string.event_created_back_to_map),
            style = MaterialTheme.typography.titleSmall,
            color = Ink,
        )
      }
      Spacer(Modifier.height(28.dp))
    }
  }
}

private fun CreateEventUiState.hasError(vararg errors: CreateEventFormError) = errors.any {
  it in visibleErrors
}

/** Today was picked and the start time has already passed: the time is wrong, not the date. */
private fun CreateEventUiState.startIsTodayInThePast() =
    hasError(CreateEventFormError.START_IN_PAST) && form.date == today

// The date and start errors share one message, so outline only the field that causes them: the
// one still missing, or the start time when today's start has already passed.
private fun CreateEventUiState.dateFieldHasError() =
    (hasError(CreateEventFormError.MISSING_DATE) && form.date == null) ||
        (hasError(CreateEventFormError.START_IN_PAST) && !startIsTodayInThePast())

private fun CreateEventUiState.startFieldHasError() =
    (hasError(CreateEventFormError.MISSING_DATE) && form.startTime == null) ||
        startIsTodayInThePast()

private val EventCategory.label: Int
  get() =
      when (this) {
        EventCategory.STUDY -> R.string.create_event_category_study
        EventCategory.SPORTS -> R.string.create_event_category_sports
        EventCategory.CULTURE -> R.string.create_event_category_culture
        EventCategory.PARTY -> R.string.create_event_category_party
        EventCategory.OTHER -> R.string.create_event_category_other
      }

private enum class PickerDialog {
  DATE,
  START,
  END,
}

// The year shows only when it isn't this year's, without the weekday so it fits the date field.
private fun dateFormat(date: LocalDate, today: LocalDate) =
    if (date.year == today.year) DATE_FORMAT else DATE_WITH_YEAR_FORMAT

private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM")
private val DATE_WITH_YEAR_FORMAT = DateTimeFormatter.ofPattern("d MMM yyyy")
private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
private const val MILLIS_PER_DAY = 86_400_000L
private const val DEFAULT_HOUR = 18

// Sizes from the Figma frames (section 04).
private val SECTION_GAP = 14.dp
private val FIELD_HEIGHT = 50.dp
private val DESCRIPTION_HEIGHT = 92.dp
private val LOCATION_HEIGHT = 48.dp
private val FIELD_RADIUS = 12.dp
private const val SAVING_ALPHA = 0.45f
