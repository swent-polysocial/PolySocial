// Contributors: OpenAI Codex (friends list audience controls and recovery, #449).
// Contributors: Claude (Opus 5.5, Anthropic) (pointed the controls at their own ViewModel and
// applied the Figma review fixes, #449).
package com.polysocial.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.model.user.ProfileVisibility
import com.polysocial.ui.common.screenTextStyle
import com.polysocial.ui.theme.Border
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2

internal object ProfileVisibilityTags {
  const val PRIVATE = "profile_visibility_private"
  const val PUBLIC = "profile_visibility_public"
  const val RETRY = "profile_visibility_retry"
  const val ERROR = "profile_visibility_error"
}

/** View-only friends-list audience controls; [ProfileVisibilityViewModel] loads and saves. */
@Composable
internal fun ProfileVisibilitySettings(
    state: ProfileVisibilityState,
    onRetry: () -> Unit,
    onChoice: (ProfileVisibility) -> Unit,
) {
  if (state == ProfileVisibilityState.Hidden) return
  Column(
      Modifier.fillMaxWidth().padding(vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(
        stringResource(R.string.profile_visibility_title),
        style = screenTextStyle(22, 28f, FontWeight.ExtraBold),
    )
    when (val form = state) {
      ProfileVisibilityState.Hidden -> Unit
      ProfileVisibilityState.Loading -> Text(stringResource(R.string.edit_profile_loading))
      ProfileVisibilityState.CouldNotLoad ->
          VisibilityError(R.string.edit_profile_load_failed, onRetry)
      is ProfileVisibilityState.Ready -> {
        Text(
            stringResource(R.string.profile_visibility_audience),
            style = screenTextStyle(14, 18f),
            color = Ink2,
        )
        Column(
            Modifier.fillMaxWidth()
                .selectableGroup()
                .border(1.dp, Border, RoundedCornerShape(14.dp))
                .padding(1.dp)
        ) {
          VisibilityChoice(
              R.string.profile_visibility_private,
              R.string.profile_visibility_friends,
              ProfileVisibility.PRIVATE,
              form,
              ProfileVisibilityTags.PRIVATE,
              onChoice,
          )
          HorizontalDivider(color = Border)
          VisibilityChoice(
              R.string.profile_visibility_public,
              R.string.profile_visibility_students,
              ProfileVisibility.PUBLIC,
              form,
              ProfileVisibilityTags.PUBLIC,
              onChoice,
          )
        }
        if (form.saving) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        val requested = form.requested
        if (form.failure != null && requested != null) {
          VisibilityError(
              if (form.failure == ProfileVisibilityState.Failure.OFFLINE)
                  R.string.profile_visibility_offline
              else R.string.profile_visibility_failed,
              onRetry,
          )
        }
      }
    }
    Text(
        stringResource(R.string.profile_visibility_always),
        style = screenTextStyle(16, 20f, FontWeight.Bold),
    )
    Text(
        stringResource(R.string.profile_visibility_fields),
        style = screenTextStyle(14, 18f),
        color = Ink2,
    )
    Text(
        stringResource(R.string.profile_visibility_email),
        style = screenTextStyle(13, 17f),
        color = Ink2,
    )
    HorizontalDivider(color = Border)
    Text(
        stringResource(R.string.profile_visibility_when_private),
        style = screenTextStyle(16, 20f, FontWeight.Bold),
    )
    Text(
        stringResource(R.string.profile_visibility_public_friend),
        style = screenTextStyle(14, 18f),
        color = Ink2,
    )
    HorizontalDivider(color = Border)
  }
}

@Composable
private fun VisibilityChoice(
    @StringRes label: Int,
    @StringRes audience: Int,
    choice: ProfileVisibility,
    form: ProfileVisibilityState.Ready,
    tag: String,
    onChoice: (ProfileVisibility) -> Unit,
) {
  val selected = form.original.profileVisibility == choice
  Row(
      Modifier.fillMaxWidth()
          .heightIn(min = 60.dp)
          .selectable(
              selected = selected,
              enabled = !form.saving,
              role = Role.RadioButton,
              onClick = { onChoice(choice) },
          )
          .padding(horizontal = 14.dp)
          .testTag(tag),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    RadioButton(
        selected = selected,
        enabled = !form.saving,
        onClick = null,
        colors = RadioButtonDefaults.colors(selectedColor = Ink, unselectedColor = Ink2),
    )
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
      Text(stringResource(label), style = screenTextStyle(15, 19f, FontWeight.Bold))
      Text(stringResource(audience), style = screenTextStyle(13, 17f), color = Ink2)
    }
  }
}

@Composable
private fun VisibilityError(@StringRes message: Int, onRetry: () -> Unit) {
  Text(
      stringResource(message),
      Modifier.testTag(ProfileVisibilityTags.ERROR),
      color = MaterialTheme.colorScheme.error,
  )
  TextButton(onClick = onRetry, modifier = Modifier.testTag(ProfileVisibilityTags.RETRY)) {
    Text(stringResource(R.string.try_again))
  }
}
