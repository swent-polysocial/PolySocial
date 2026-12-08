// Contributors: OpenAI Codex (GPT-6.2 Sol, high; shared student UI primitives, #475).
// Contributors: OpenAI Codex (student-only visibility controls within Privacy and data, #449);
// Claude (Opus 5.5, Anthropic) (the controls take their own ViewModel after review, #449).
// Contributors: OpenAI Codex (Profile privacy entry, dated offline notice, Figma UI and contact,
// #103).
// Contributors: OpenAI Codex (offline group and chat collection/access notice, #241).
// Contributors: Claude (Opus 5.5, Anthropic) (the notice's check-in section, #473); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude Opus 5.5 (an optional header color for the dark scanner, #359); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) connected Delete account to its flow, #207; Mohamed
// Khellaf (reviewed and revised).
// Contributors: Claude Opus 5.5 (shared the header and row with My friend code, #339); Konstantinos
// Perdikeas (directed, reviewed and owns it).
// Contributors: Claude (Opus 5.5, Anthropic) (the Event photos entries, #388); Konstantinos
// Perdikeas (directed, reviewed and owns it).
package com.polysocial.ui.profile

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.polysocial.R
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.resources.C
import com.polysocial.ui.common.screenTextStyle
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Bg
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Ink3

/** Profile menu entry, independent of account data and the future full Profile tab. */
@Composable
fun ProfilePrivacyEntry(onOpenPrivacy: () -> Unit, modifier: Modifier = Modifier) {
  PrivacyActionRow(
      R.string.privacy_title,
      R.drawable.ic_shield,
      C.Tag.profile_privacy_entry,
      onOpenPrivacy,
      modifier,
      dividerAtBottom = true,
  )
}

/**
 * Navigation boundary for the privacy screen. Its notice works offline. For a [student], it also
 * shows the friends-list audience editor, backed by [visibilityViewModel]; an association's route
 * never creates that ViewModel, so it reads no profile. Delete account opens its sheet (#207). Once
 * this device is cleared and signed out, [onSessionEnded] leaves the app for Welcome, told whether
 * the server confirmed the deletion (false after a lost session).
 */
@Composable
fun PrivacyRoute(
    onBack: () -> Unit,
    onFullNotice: () -> Unit,
    onSessionEnded: (accountDeleted: Boolean) -> Unit,
    viewModel: PrivacyViewModel = hiltViewModel(),
    deleteViewModel: DeleteAccountViewModel = hiltViewModel(),
    student: Boolean = false,
    visibilityViewModel: ProfileVisibilityViewModel? =
        if (student) hiltViewModel<ProfileVisibilityViewModel>() else null,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val visibility =
      visibilityViewModel?.uiState?.collectAsStateWithLifecycle()?.value
          ?: ProfileVisibilityState.Hidden
  val deleteState by deleteViewModel.uiState.collectAsStateWithLifecycle()
  val ended by rememberUpdatedState(onSessionEnded)
  LaunchedEffect(deleteState.step) {
    if (deleteState.step == DeleteAccountStep.Done) ended(deleteState.deleted)
  }
  val context = LocalContext.current
  val subject = stringResource(R.string.privacy_contact_subject)
  val actions =
      remember(viewModel, deleteViewModel, context, subject) {
        DeleteAccountActions(
            onConfirm = deleteViewModel::confirm,
            onCancel = {
              viewModel.onContactMessageDismissed()
              deleteViewModel.cancel()
            },
            onPasswordChange = deleteViewModel::onPasswordChange,
            onTogglePassword = deleteViewModel::togglePasswordVisibility,
            onSubmitPassword = deleteViewModel::submitPassword,
            onGoogle = { deleteViewModel.continueWithGoogle(context) },
            onRetry = deleteViewModel::retry,
            onContact = { viewModel.onContactRequested(subject) },
        )
      }
  PrivacyScreen(
      state,
      onBack,
      onFullNotice,
      viewModel::onUnavailableAction,
      viewModel::onMessageDismissed,
      deleteViewModel::request,
      visibility = visibility,
      onVisibilityRetry = { visibilityViewModel?.retry() },
      onVisibilityChoice = { visibilityViewModel?.setVisibility(it) },
  )
  if (deleteState.step != DeleteAccountStep.Hidden) {
    DeleteAccountSheet(deleteState, state.contactMessage, actions)
  }
}

/**
 * Notice summary, the student-only audience editor, unavailable export/matching actions, and the
 * Delete account entry ([onDeleteAccount]).
 */
@Composable
fun PrivacyScreen(
    state: PrivacyUiState,
    onBack: () -> Unit,
    onFullNotice: () -> Unit,
    onUnavailableAction: () -> Unit,
    onMessageDismissed: () -> Unit,
    onDeleteAccount: () -> Unit,
    modifier: Modifier = Modifier,
    visibility: ProfileVisibilityState = ProfileVisibilityState.Hidden,
    onVisibilityRetry: () -> Unit = {},
    onVisibilityChoice: (ProfileVisibility) -> Unit = {},
) {
  val unavailable = stringResource(R.string.privacy_unavailable)
  val matchingLabel = stringResource(R.string.privacy_matching)
  val snackbar =
      privacySnackbar(if (state.showUnavailable) unavailable else null, onMessageDismissed)
  Scaffold(
      modifier = modifier.testTag(C.Tag.privacy_screen),
      containerColor = Bg,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = { SnackbarHost(snackbar, Modifier.testTag(C.Tag.privacy_snackbar)) },
  ) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
      PrivacyHeader(R.string.privacy_title, C.Tag.privacy_heading, onBack)
      Column(Modifier.padding(horizontal = 20.dp)) {
        ProfileVisibilitySettings(visibility, onVisibilityRetry, onVisibilityChoice)
        Text(
            stringResource(R.string.privacy_summary),
            style = screenTextStyle(13, 16.4f, FontWeight.Bold),
            color = Ink2,
        )
        Spacer(Modifier.height(12.dp))
        Column(
            Modifier.fillMaxWidth().border(1.dp, Border, RoundedCornerShape(16.dp)).padding(1.dp)
        ) {
          PrivacyDataRow(
              R.string.privacy_profile_title,
              R.string.privacy_profile_body,
              R.drawable.privacy_person,
          )
          HorizontalDivider(color = Border)
          PrivacyDataRow(
              R.string.privacy_location_title,
              R.string.privacy_location_body,
              R.drawable.ic_pin,
          )
          HorizontalDivider(color = Border)
          PrivacyDataRow(
              R.string.privacy_reminders_title,
              R.string.privacy_reminders_body,
              R.drawable.privacy_message,
          )
          HorizontalDivider(color = Border)
          PrivacyDataRow(
              R.string.privacy_attendance_title,
              R.string.privacy_attendance_body,
              R.drawable.ic_check,
          )
          HorizontalDivider(color = Border)
          PrivacyDataRow(
              R.string.privacy_groups_title,
              R.string.privacy_groups_body,
              R.drawable.privacy_person,
              Modifier.testTag(C.Tag.privacy_groups),
          )
          HorizontalDivider(color = Border)
          PrivacyDataRow(
              R.string.privacy_photos_title,
              R.string.privacy_photos_body,
              R.drawable.ic_album_photo,
              Modifier.testTag(C.Tag.privacy_photos),
          )
          HorizontalDivider(color = Border)
          PrivacyDataRow(
              R.string.privacy_chats_title,
              R.string.privacy_chats_body,
              R.drawable.privacy_message,
              Modifier.testTag(C.Tag.privacy_chats),
          )
        }
        Spacer(Modifier.height(20.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(
                matchingLabel,
                style = screenTextStyle(15, 18.9f, FontWeight.SemiBold),
            )
            Text(
                stringResource(R.string.privacy_matching_unavailable),
                style = screenTextStyle(12, 15.1f),
                color = Ink3,
            )
          }
          Switch(
              checked = false,
              onCheckedChange = { onUnavailableAction() },
              modifier =
                  Modifier.testTag(C.Tag.privacy_matching).semantics {
                    contentDescription = matchingLabel
                  },
          )
        }
        Spacer(Modifier.height(16.dp))
        PrivacyActionRow(
            R.string.privacy_download,
            R.drawable.privacy_download,
            C.Tag.privacy_download,
            onUnavailableAction,
        )
        Spacer(Modifier.height(10.dp))
        PrivacyActionRow(
            R.string.privacy_full_notice,
            R.drawable.ic_info,
            C.Tag.privacy_full_notice,
            onFullNotice,
            subtitle = R.string.privacy_updated,
        )
        Spacer(Modifier.height(10.dp))
        PrivacyActionRow(
            R.string.privacy_delete,
            R.drawable.privacy_delete,
            C.Tag.privacy_delete,
            onDeleteAccount,
            color = AccentText,
            showChevron = false,
        )
        Spacer(Modifier.height(24.dp))
      }
    }
  }
}

/** Supplies the private email action without querying account data or sending a message. */
@Composable
fun FullPrivacyNoticeRoute(
    onBack: () -> Unit,
    viewModel: PrivacyViewModel = hiltViewModel(),
) {
  val subject = stringResource(R.string.privacy_contact_subject)
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  FullPrivacyNoticeScreen(
      onBack,
      state,
      { viewModel.onContactRequested(subject) },
      viewModel::onContactMessageDismissed,
  )
}

/** Full notice is bundled with the app and readable without an account query or a network. */
@Composable
fun FullPrivacyNoticeScreen(
    onBack: () -> Unit,
    state: PrivacyUiState,
    onContact: () -> Unit,
    onMessageDismissed: () -> Unit,
    modifier: Modifier = Modifier,
) {
  val message =
      when (state.contactMessage) {
        PrivacyContactMessage.NotConfigured -> stringResource(R.string.privacy_contact_pending)
        PrivacyContactMessage.NoEmailApp -> stringResource(R.string.privacy_contact_no_app)
        null -> null
      }
  val snackbar = privacySnackbar(message, onMessageDismissed)
  Scaffold(
      modifier = modifier.testTag(C.Tag.privacy_notice_screen),
      containerColor = Bg,
      contentWindowInsets = WindowInsets(0, 0, 0, 0),
      snackbarHost = { SnackbarHost(snackbar, Modifier.testTag(C.Tag.privacy_snackbar)) },
  ) { padding ->
    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())) {
      PrivacyHeader(R.string.privacy_full_notice, C.Tag.privacy_notice_heading, onBack)
      SelectionContainer {
        Column(Modifier.padding(horizontal = 20.dp)) {
          Text(
              stringResource(R.string.privacy_updated),
              color = Ink3,
              style = screenTextStyle(12, 16f),
              modifier = Modifier.testTag(C.Tag.privacy_notice_date),
          )
          NoticeSection(R.string.privacy_notice_draft_title, R.string.privacy_notice_draft_body)
          NoticeSection(R.string.privacy_notice_account_title, R.string.privacy_notice_account_body)
          NoticeSection(R.string.privacy_notice_events_title, R.string.privacy_notice_events_body)
          NoticeSection(
              R.string.privacy_notice_location_title,
              R.string.privacy_notice_location_body,
          )
          NoticeSection(
              R.string.privacy_notice_check_in_title,
              R.string.privacy_notice_check_in_body,
              Modifier.testTag(C.Tag.privacy_notice_check_in),
          )
          NoticeSection(
              R.string.privacy_notice_photos_title,
              R.string.privacy_notice_photos_body,
              Modifier.testTag(C.Tag.privacy_notice_photos),
          )
          NoticeSection(
              R.string.privacy_notice_services_title,
              R.string.privacy_notice_services_body,
          )
          NoticeSection(
              R.string.privacy_notice_attendance_title,
              R.string.privacy_notice_attendance_body,
          )
          NoticeSection(R.string.privacy_notice_device_title, R.string.privacy_notice_device_body)
          NoticeSection(
              R.string.privacy_groups_title,
              R.string.privacy_notice_groups_body,
              Modifier.testTag(C.Tag.privacy_notice_groups),
          )
          NoticeSection(
              R.string.privacy_chats_title,
              R.string.privacy_notice_chats_body,
              Modifier.testTag(C.Tag.privacy_notice_chats),
          )
          NoticeSection(
              R.string.privacy_notice_deletion_title,
              R.string.privacy_notice_deletion_body,
          )
        }
      }
      Column(Modifier.padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(16.dp))
        PrivacyActionRow(
            R.string.privacy_contact_team,
            R.drawable.privacy_message,
            C.Tag.privacy_contact,
            onContact,
        )
        Spacer(Modifier.height(24.dp))
      }
    }
  }
}

/**
 * Both notices clear feedback after dismissal or navigation. The owner callback is a key because
 * two successive ViewModels can show the same text, but must dismiss their own state.
 */
@Composable
private fun privacySnackbar(message: String?, onMessageDismissed: () -> Unit): SnackbarHostState {
  val snackbar = remember { SnackbarHostState() }
  val dismiss = stringResource(R.string.privacy_dismiss)
  LaunchedEffect(message, onMessageDismissed) {
    if (message != null) {
      try {
        snackbar.showSnackbar(message, actionLabel = dismiss, duration = SnackbarDuration.Short)
      } finally {
        onMessageDismissed()
      }
    }
  }
  return snackbar
}

/**
 * The title row of the Profile screens opened from the Profile tab: a 22 dp [icon] button that
 * calls [onBack] (the back arrow by default; My friend code uses Figma's close icon, #339) and the
 * [title], tagged [tag].
 */
@Composable
internal fun PrivacyHeader(
    @StringRes title: Int,
    tag: String,
    onBack: () -> Unit,
    @DrawableRes icon: Int = R.drawable.ic_back,
    @StringRes iconDescription: Int = R.string.privacy_back,
    backTag: String = C.Tag.privacy_back,
    color: Color? = null,
) {
  Row(
      Modifier.fillMaxWidth().padding(start = 6.dp, top = 10.dp, end = 20.dp).height(48.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    IconButton(onBack, Modifier.testTag(backTag)) {
      Image(
          painterResource(icon),
          stringResource(iconDescription),
          Modifier.size(22.dp),
          colorFilter = color?.let { ColorFilter.tint(it) },
      )
    }
    Spacer(Modifier.width(2.dp))
    Text(
        stringResource(title),
        style = screenTextStyle(17, 21.4f, FontWeight.Bold),
        color = color ?: Color.Unspecified,
        modifier = Modifier.semantics { heading() }.testTag(tag),
    )
  }
}

@Composable
private fun PrivacyDataRow(
    @StringRes title: Int,
    @StringRes body: Int,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
) {
  Row(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
    Image(
        painterResource(icon),
        null,
        Modifier.padding(top = 2.dp).size(18.dp),
        colorFilter = ColorFilter.tint(Ink),
    )
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
      Text(stringResource(title), style = screenTextStyle(14, 17.6f, FontWeight.Bold))
      Spacer(Modifier.height(3.dp))
      Text(stringResource(body), color = Ink2, style = screenTextStyle(13, 18f))
    }
  }
}

/**
 * A Profile row: a 20 dp [icon], a [title] (and an optional [subtitle]) and a chevron, tagged
 * [tag]. Shared by the Privacy screen and the Profile tab's entries (Privacy & data, My friend
 * code, #339).
 */
@Composable
internal fun PrivacyActionRow(
    @StringRes title: Int,
    @DrawableRes icon: Int,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @StringRes subtitle: Int? = null,
    color: Color = Ink,
    showChevron: Boolean = true,
    dividerAtBottom: Boolean = false,
) {
  Column(modifier.fillMaxWidth()) {
    if (!dividerAtBottom) HorizontalDivider(color = Border)
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = 50.dp)
            .testTag(tag)
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Image(
          painterResource(icon),
          null,
          Modifier.size(20.dp),
          colorFilter = ColorFilter.tint(color),
      )
      Spacer(Modifier.width(14.dp))
      Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
        Text(
            stringResource(title),
            color = color,
            style = screenTextStyle(15, 18.9f, FontWeight.SemiBold),
        )
        if (subtitle != null)
            Text(stringResource(subtitle), color = Ink3, style = screenTextStyle(12, 15.1f))
      }
      if (showChevron)
          Image(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(18.dp))
    }
    if (dividerAtBottom) HorizontalDivider(color = Border)
  }
}

@Composable
private fun NoticeSection(
    @StringRes title: Int,
    @StringRes body: Int,
    modifier: Modifier = Modifier,
) {
  Spacer(Modifier.height(20.dp))
  Text(stringResource(title), style = screenTextStyle(15, 20f, FontWeight.Bold))
  Spacer(Modifier.height(6.dp))
  Text(stringResource(body), modifier = modifier, color = Ink2, style = screenTextStyle(14, 21f))
}
