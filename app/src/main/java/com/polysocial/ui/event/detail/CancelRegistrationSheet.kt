// Contributors: Claude (Sonnet 5.5, Anthropic) built the "Cancel your registration?" sheet from the
// Figma "Event detail · cancel registration (in a group)" frame, #318.
// Contributors: Claude (Opus 5.5, Anthropic) (the sheet outside a group, from Figma section 30,
// #390); Ayoub Fechtane (directed, reviewed and owns it).
package com.polysocial.ui.event.detail

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.polysocial.R
import com.polysocial.ui.common.ConfirmationSheet
import com.polysocial.ui.common.SheetIcon
import com.polysocial.ui.common.SheetSecondaryButton
import com.polysocial.ui.common.SheetTitle
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.exact

/**
 * The "Cancel your registration?" bottom sheet that tapping "✓ Going" opens for the event titled
 * [title] (Figma section 30, #390). For a student in a group ([CancelRegistrationState.inGroup],
 * Figma "Event detail · cancel registration (in a group)", #318), cancelling also leaves the group,
 * and deletes it if the student is its last member; outside a group, it says the reminder is turned
 * off too. While the group is left or the registration cancelled, the sheet can't be dismissed. A
 * failure shows its reason above Try again, with nothing changed.
 */
@Composable
internal fun CancelRegistrationSheet(
    title: String,
    state: CancelRegistrationState,
    onConfirm: () -> Unit,
    onKeep: () -> Unit,
) {
  val inGroup = state.inGroup
  val busy = state == CancelRegistrationState.Leaving || state == CancelRegistrationState.Cancelling
  ConfirmationSheet(
      locked = busy,
      onDismissRequest = onKeep,
      modifier = Modifier.testTag(EventDetailTags.CANCEL_REGISTRATION_SHEET),
  ) { dismiss ->
    SheetIcon(R.drawable.ic_calendar_cancel, tint = AccentText)
    SheetTitle(R.string.cancel_registration_title)
    Text(
        text =
            stringResource(
                if (inGroup) R.string.cancel_registration_body
                else R.string.cancel_registration_body_not_in_group,
                title,
            ),
        style = MaterialTheme.typography.bodyMedium.exact(),
        color = Ink2,
    )
    if (state is CancelRegistrationState.Failed) {
      Text(
          text =
              stringResource(
                  when (state.reason) {
                    CancelRegistrationState.Failed.Reason.OFFLINE ->
                        if (inGroup) R.string.cancel_registration_offline
                        else R.string.cancel_registration_offline_not_in_group
                    CancelRegistrationState.Failed.Reason.NETWORK_ERROR ->
                        if (inGroup) R.string.cancel_registration_network_error
                        else R.string.cancel_registration_network_error_not_in_group
                    CancelRegistrationState.Failed.Reason.UNEXPECTED ->
                        if (inGroup) R.string.cancel_registration_unexpected
                        else R.string.cancel_registration_unexpected_not_in_group
                  }
              ),
          style = MaterialTheme.typography.bodySmall.exact(),
          color = AccentText,
          modifier = Modifier.testTag(EventDetailTags.CANCEL_REGISTRATION_FAILURE),
      )
    }
    ConfirmButton(
        text =
            when (state) {
              CancelRegistrationState.Leaving -> R.string.cancel_registration_leaving
              CancelRegistrationState.Cancelling -> R.string.cancel_registration_cancelling
              is CancelRegistrationState.Failed -> R.string.create_event_try_again
              else -> R.string.event_detail_cancel_registration
            },
        cancelling = busy,
        onClick = onConfirm,
        tag = EventDetailTags.CONFIRM_CANCEL_REGISTRATION,
    )
    SheetSecondaryButton(
        R.string.cancel_registration_keep,
        enabled = !busy,
        tag = EventDetailTags.KEEP_REGISTRATION,
        onClick = dismiss,
    )
  }
}
