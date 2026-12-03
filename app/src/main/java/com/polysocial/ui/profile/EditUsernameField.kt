// Contributors: OpenAI Codex (optional username editor from the approved #367 frames, #451).
// Contributors: Claude (Opus 5.5, Anthropic) (Figma review fixes, #451).
package com.polysocial.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.polysocial.R
import com.polysocial.model.user.MIN_USERNAME_LENGTH
import com.polysocial.ui.common.UsernameField
import com.polysocial.ui.common.screenTextStyle
import com.polysocial.ui.theme.Accent
import com.polysocial.ui.theme.AccentText
import com.polysocial.ui.theme.Ink
import com.polysocial.ui.theme.Ink2
import com.polysocial.ui.theme.Surface

@Composable
internal fun EditUsernameField(form: EditProfileState.Editing, onUsername: (String) -> Unit) {
  val label =
      stringResource(
          if (form.original.username == null) R.string.edit_profile_username
          else R.string.edit_profile_existing_username
      )
  val message =
      form.usernameProblem
          ?.takeUnless {
            it == EditProfileState.UsernameProblem.FORMAT &&
                form.username.length in 1 until MIN_USERNAME_LENGTH
          }
          ?.let {
            stringResource(
                when (it) {
                  EditProfileState.UsernameProblem.FORMAT -> R.string.edit_profile_username_format
                  EditProfileState.UsernameProblem.RESERVED ->
                      R.string.edit_profile_username_reserved
                  EditProfileState.UsernameProblem.TAKEN -> R.string.edit_profile_username_taken
                }
            )
          }
  val shape = RoundedCornerShape(12.dp)
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(label, style = screenTextStyle(13, 16f, FontWeight.Bold), color = Ink)
    UsernameField(
        value = form.username,
        onValueChange = onUsername,
        label = label,
        enabled = !form.locked,
        modifier =
            Modifier.fillMaxWidth().testTag(EditProfileTags.USERNAME).semantics {
              if (message != null) error(message)
            },
        fieldDecoration =
            Modifier.heightIn(min = 44.dp)
                .background(Surface, shape)
                .then(if (message != null) Modifier.border(1.dp, Accent, shape) else Modifier)
                .padding(horizontal = 12.dp),
    )
    if (message != null) {
      Text(
          message,
          Modifier.testTag(EditProfileTags.USERNAME_ERROR),
          style = screenTextStyle(12, 15f, FontWeight.Bold),
          color = AccentText,
      )
    }
    Text(
        stringResource(R.string.username_format_hint),
        style = screenTextStyle(12, 15f),
        color = Ink2,
    )
  }
}
